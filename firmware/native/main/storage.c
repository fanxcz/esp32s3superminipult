/* Optional FAT file manager on the SDK-owned nppfat partition. Never formats. */
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <dirent.h>
#include <sys/stat.h>
#include <stdatomic.h>
#include "esp_vfs_fat.h"
#include "esp_http_server.h"
#include "file_worker.h"

bool npp_hal_sdk_fat_mount(void);
int64_t npp_hal_sdk_fat_write(uint8_t *, uint64_t, uint64_t, uint8_t *, uint64_t);
int64_t npp_hal_sdk_fat_read(uint8_t *, uint64_t, uint64_t, uint8_t *, uint64_t);
bool npp_hal_sdk_fat_remove(uint8_t *, uint64_t);
uint64_t npp_fw_native_file_allowed(bool, bool, bool, uint64_t);
bool pult_native_authorized(httpd_req_t *);
bool pult_native_trusted(httpd_req_t *);

static bool mounted;
static atomic_uint fat_total, fat_free;
#ifdef PULT_PC_CHANNEL
#include "tinyusb.h"
#include "tusb.h"
#include "esp_crc.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
static void usb_files(void *arg);
#endif
static uint8_t buffer[4096];
#define ROOT "/nppfat"
#define FILE_LIMIT UINT64_C(2097152)
#define TEMP_PATH ROOT "/PULTTMP.$$$"

static void refresh_capacity(void) {
    uint64_t total=0, free_bytes=0;
    if (mounted && esp_vfs_fat_info(ROOT,&total,&free_bytes)==ESP_OK) {
        atomic_store(&fat_total,(unsigned)total);
        atomic_store(&fat_free,(unsigned)free_bytes);
    }
}
size_t pult_native_storage_capacity(void) { return atomic_load(&fat_total); }
size_t pult_native_storage_free(void) { return atomic_load(&fat_free); }
bool pult_native_storage_start(void) {
    mounted = npp_hal_sdk_fat_mount();
    if (mounted) { (void)remove(TEMP_PATH); refresh_capacity(); }
#ifdef PULT_PC_CHANNEL
    if (mounted) xTaskCreate(usb_files, "usb-files", 6144, NULL, 3, NULL);
#endif
    return mounted;
}
bool pult_native_storage_ready(void) { return mounted; }

static bool valid_name(const char *name) {
    unsigned base = 0, ext = 0;
    bool dot = false;
    size_t len = strlen(name);
    if (!len || len > 12) return false;
    for (size_t i = 0; i < len; ++i) {
        unsigned char ch = (unsigned char)name[i];
        if (ch == '.') { if (dot || !base) return false; dot = true; continue; }
        if (!((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') ||
              (ch >= '0' && ch <= '9') || ch == '_' || ch == '-')) return false;
        if (dot) { if (++ext > 3) return false; }
        else if (++base > 8) return false;
    }
    return base && (!dot || ext);
}

#ifdef PULT_PC_CHANNEL
// One command per exchange. Only hold the shared file slot during a transfer.
static bool transfer(void *data, size_t size, bool send) {
    uint8_t *p = data;
    TickType_t last = xTaskGetTickCount();
    while (size) {
        if (!tud_cdc_connected() || xTaskGetTickCount()-last > pdMS_TO_TICKS(3000)) return false;
        size_t n = send ? tud_cdc_write(p,size) : tud_cdc_read(p,size);
        if (send) tud_cdc_write_flush();
        if (!n) { vTaskDelay(1); continue; }
        p += n;
        size -= n;
        last = xTaskGetTickCount();
    }
    return true;
}

static bool reply(uint32_t code) { return transfer(&code,4,true); }

typedef struct {
    char magic[4], op, name[13];
    uint8_t reserved[2];
    uint32_t size, crc, header_crc;
} request_t;
_Static_assert(sizeof(request_t)==32, "USB file header");

static void execute_file(const request_t *req) {
    if (req->op=='L') {
        DIR *dir=opendir(ROOT);
        if (!dir) { reply(500); return; }
        struct dirent *entry;
        bool ok=reply(200);
        while (ok && (entry=readdir(dir))) {
            if (!valid_name(entry->d_name)) continue;
            char path[32], name[13]={0};
            struct stat st;
            snprintf(path,sizeof(path),ROOT "/%.12s",entry->d_name);
            if (stat(path,&st) || !S_ISREG(st.st_mode)) continue;
            strcpy(name,entry->d_name);
            ok=transfer(name,13,true) && reply(st.st_size);
        }
        closedir(dir);
        if (ok) { char end[13]={0}; transfer(end,13,true); }
        return;
    }
    if (req->name[12] || !valid_name(req->name)) { reply(400); return; }
    char path[32];
    snprintf(path,sizeof(path),ROOT "/%s",req->name);
    struct stat st;
    bool exists=stat(path,&st)==0;
    bool put=req->op=='P';
    if (!put && (!exists || !S_ISREG(st.st_mode))) { reply(404); return; }
    if (req->op=='D') {
        bool removed=npp_hal_sdk_fat_remove((uint8_t*)req->name,strlen(req->name));
        refresh_capacity();
        reply(removed ? 200 : 500);
        return;
    }
    if (!put && req->op!='G') { reply(400); return; }
    if (put && (exists || req->size>atomic_load(&fat_free))) { reply(409); return; }
    uint32_t left=put ? req->size : st.st_size;
    if (left>FILE_LIMIT || (put && !left)) { reply(400); return; }
    FILE *f=fopen(put ? TEMP_PATH : path,put ? "wb" : "rb");
    if (!f) { reply(500); return; }
    bool ok=reply(200) && (put || reply(left));
    uint32_t crc=0;
    while (ok && left) {
        size_t n=left>sizeof(buffer) ? sizeof(buffer) : left;
        ok=put ? transfer(buffer,n,false) && fwrite(buffer,1,n,f)==n
               : fread(buffer,1,n,f)==n && transfer(buffer,n,true);
        if (ok) crc=esp_crc32_le(crc,buffer,n);
        left-=n;
    }
    if (fclose(f)) ok=false;
    if (put) {
        ok=ok && crc==req->crc && !rename(TEMP_PATH,path);
        if (!ok) remove(TEMP_PATH);
        refresh_capacity();
        reply(ok ? 200 : 500);
    } else if (ok) reply(crc);
}

static void usb_files(void *arg) {
    (void)arg;
    for (;;) {
        if (!tud_cdc_connected() || !tud_cdc_available()) { vTaskDelay(pdMS_TO_TICKS(5)); continue; }
        request_t req;
        if (!transfer(&req,sizeof(req),false) || memcmp(req.magic,"PF6!",4) ||
            req.header_crc!=esp_crc32_le(0,(uint8_t*)&req,28)) {
            tud_cdc_read_flush();
            continue;
        }
        if (!pult_files_take()) { reply(503); continue; }
        execute_file(&req);
        pult_files_release();
    }
}
#endif

static esp_err_t fail(httpd_req_t *req, unsigned status) {
    const char *line = status == 403 ? "403 Forbidden" :
        status == 409 ? "409 Conflict" : status == 404 ? "404 Not Found" :
        status == 500 ? "500 Internal Server Error" : "400 Bad Request";
    httpd_resp_set_status(req, line);
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    return httpd_resp_sendstr(req, line);
}

static unsigned admit(httpd_req_t *req, bool change) {
    return (unsigned)npp_fw_native_file_allowed(pult_native_authorized(req),
        !change || pult_native_trusted(req), mounted, req->content_len);
}

static bool query_name(httpd_req_t *req, char name[13]) {
    char query[32];
    if (httpd_req_get_url_query_str(req, query, sizeof(query)) != ESP_OK) return false;
    // The protocol intentionally accepts unescaped ASCII 8.3 names only.
    if (strncmp(query, "name=", 5) != 0 || !valid_name(query + 5)) return false;
    strcpy(name, query + 5);
    return true;
}

static esp_err_t list_get(httpd_req_t *req) {
    unsigned status = admit(req, false);
    if (status != 200) return fail(req, status);
    DIR *dir = opendir(ROOT);
    if (!dir) return fail(req, 500);
    httpd_resp_set_type(req, "application/json");
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    esp_err_t result = httpd_resp_send_chunk(req, "[", 1);
    unsigned count = 0;
    struct dirent *entry;
    while (result == ESP_OK && count < 128 && (entry = readdir(dir))) {
        if (!valid_name(entry->d_name)) continue;
        char path[32], record[80];
        struct stat st;
        snprintf(path, sizeof(path), ROOT "/%.12s", entry->d_name);
        if (stat(path, &st) || !S_ISREG(st.st_mode)) continue;
        int n = snprintf(record, sizeof(record), "%s{\"name\":\"%.12s\",\"size\":%lu}",
                         count ? "," : "", entry->d_name, (unsigned long)st.st_size);
        if (n <= 0 || n >= (int)sizeof(record)) { result = ESP_FAIL; break; }
        result = httpd_resp_send_chunk(req, record, n);
        ++count;
    }
    closedir(dir);
    if (result != ESP_OK) return result;
    result = httpd_resp_send_chunk(req, "]", 1);
    return result == ESP_OK ? httpd_resp_send_chunk(req, NULL, 0) : result;
}

static esp_err_t download(httpd_req_t *req) {
    unsigned status = admit(req, false);
    if (status != 200) return fail(req, status);
    char name[13], path[32], disposition[48];
    if (!query_name(req, name)) return fail(req, 400);
    snprintf(path, sizeof(path), ROOT "/%s", name);
    struct stat st;
    if (stat(path, &st) || !S_ISREG(st.st_mode)) return fail(req, 404);
    if (st.st_size < 0 || (uint64_t)st.st_size > FILE_LIMIT) return fail(req, 400);
    snprintf(disposition, sizeof(disposition), "attachment; filename=\"%s\"", name);
    httpd_resp_set_type(req, "application/octet-stream");
    httpd_resp_set_hdr(req, "Content-Disposition", disposition);
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    FILE *file=fopen(path,"rb");
    if (!file) return fail(req,500);
    esp_err_t result=ESP_OK;
    uint64_t offset=0;
    while (offset<(uint64_t)st.st_size) {
        size_t length=(uint64_t)st.st_size-offset<sizeof(buffer)?(size_t)((uint64_t)st.st_size-offset):sizeof(buffer);
        size_t n=fread(buffer,1,length,file);
        if(n!=length || httpd_resp_send_chunk(req,(const char*)buffer,n)!=ESP_OK) {result=ESP_FAIL;break;}
        offset+=n;
    }
    if(fclose(file)!=0) result=ESP_FAIL;
    return result==ESP_OK ? httpd_resp_send_chunk(req,NULL,0) : result;
}

static esp_err_t upload(httpd_req_t *req) {
    unsigned status = admit(req, true);
    if (status != 200) return fail(req, status);
    char name[13], path[32];
    if (!query_name(req, name) || !req->content_len) return fail(req, 400);
    snprintf(path, sizeof(path), ROOT "/%s", name);
    struct stat st;
    if (!stat(path, &st)) return fail(req, 409); // Never silently overwrite.
    if(req->content_len>atomic_load(&fat_free)) return fail(req,409);
    FILE *file=fopen(TEMP_PATH,"wb");
    if(!file) return fail(req,500);
    uint64_t offset=0;
    bool ok=true;
    while(offset<req->content_len) {
        size_t length=req->content_len-offset<sizeof(buffer)?(size_t)(req->content_len-offset):sizeof(buffer);
        int n=httpd_req_recv(req,(char*)buffer,length);
        if(n<=0 || fwrite(buffer,1,(size_t)n,file)!=(size_t)n) {ok=false;break;}
        offset+=(uint64_t)n;
    }
    if(fclose(file)!=0)ok=false;
    if(!ok || rename(TEMP_PATH,path)!=0) {
        (void)remove(TEMP_PATH);
        refresh_capacity();
        return ESP_FAIL;
    }
    refresh_capacity();
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    return httpd_resp_sendstr(req, "ok");
}

static esp_err_t remove_file(httpd_req_t *req) {
    unsigned status = admit(req, true);
    if (status != 200) return fail(req, status);
    char name[13];
    if (req->content_len || !query_name(req, name)) return fail(req, 400);
    if (!npp_hal_sdk_fat_remove((uint8_t *)name, strlen(name))) return fail(req, 404);
    refresh_capacity();
    return httpd_resp_sendstr(req, "ok");
}

static esp_err_t submit_file(httpd_req_t *req, pult_file_handler handler) {
    if (!pult_native_authorized(req) || (req->method != HTTP_GET && !pult_native_trusted(req)))
        return fail(req, 403);
    return pult_native_file_submit(req, handler);
}
static esp_err_t async_list(httpd_req_t *r) { return submit_file(r, list_get); }
static esp_err_t async_download(httpd_req_t *r) { return submit_file(r, download); }
static esp_err_t async_upload(httpd_req_t *r) { return submit_file(r, upload); }
static esp_err_t async_remove(httpd_req_t *r) { return submit_file(r, remove_file); }

bool pult_native_storage_routes(httpd_handle_t server) {
    const httpd_uri_t routes[] = {
        {.uri="/files", .method=HTTP_GET, .handler=async_list},
        {.uri="/file", .method=HTTP_GET, .handler=async_download},
        {.uri="/file", .method=HTTP_POST, .handler=async_upload},
        {.uri="/file", .method=HTTP_DELETE, .handler=async_remove},
    };
    for (unsigned i=0;i<sizeof(routes)/sizeof(*routes);++i)
        if (httpd_register_uri_handler(server, &routes[i]) != ESP_OK) return false;
    return true;
}
