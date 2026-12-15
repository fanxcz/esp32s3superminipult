/* Optional FAT file manager on the SDK-owned nppfat partition. Never formats. */
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <dirent.h>
#include <sys/stat.h>
#include "esp_http_server.h"

bool npp_hal_sdk_fat_mount(void);
int64_t npp_hal_sdk_fat_write(uint8_t *, uint64_t, uint64_t, uint8_t *, uint64_t);
int64_t npp_hal_sdk_fat_read(uint8_t *, uint64_t, uint64_t, uint8_t *, uint64_t);
bool npp_hal_sdk_fat_remove(uint8_t *, uint64_t);
uint64_t npp_fw_native_file_allowed(bool, bool, bool, uint64_t);
bool pult_native_authorized(httpd_req_t *);
bool pult_native_trusted(httpd_req_t *);

static bool mounted;
static uint8_t buffer[4096];
#define ROOT "/nppfat"
#define FILE_LIMIT UINT64_C(655360)

bool pult_native_storage_start(void) { mounted = npp_hal_sdk_fat_mount(); return mounted; }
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
    uint64_t offset = 0;
    while (offset < (uint64_t)st.st_size) {
        uint64_t left = (uint64_t)st.st_size - offset;
        uint64_t length = left < sizeof(buffer) ? left : sizeof(buffer);
        int64_t n = npp_hal_sdk_fat_read((uint8_t *)name, strlen(name), offset, buffer, length);
        if (n <= 0 || (uint64_t)n > length) return ESP_FAIL;
        if (httpd_resp_send_chunk(req, (const char *)buffer, (size_t)n) != ESP_OK) return ESP_FAIL;
        offset += (uint64_t)n;
    }
    return httpd_resp_send_chunk(req, NULL, 0);
}

static esp_err_t upload(httpd_req_t *req) {
    unsigned status = admit(req, true);
    if (status != 200) return fail(req, status);
    char name[13], path[32];
    if (!query_name(req, name) || !req->content_len) return fail(req, 400);
    snprintf(path, sizeof(path), ROOT "/%s", name);
    struct stat st;
    if (!stat(path, &st)) return fail(req, 409); // Never silently overwrite.
    uint64_t offset = 0;
    while (offset < req->content_len) {
        uint64_t left = req->content_len - offset;
        size_t length = left < sizeof(buffer) ? (size_t)left : sizeof(buffer);
        int n = httpd_req_recv(req, (char *)buffer, length);
        if (n <= 0 || npp_hal_sdk_fat_write((uint8_t *)name, strlen(name), offset, buffer, (uint64_t)n) != n) {
            (void)npp_hal_sdk_fat_remove((uint8_t *)name, strlen(name));
            return ESP_FAIL;
        }
        offset += (uint64_t)n;
    }
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    return httpd_resp_sendstr(req, "ok");
}

static esp_err_t remove_file(httpd_req_t *req) {
    unsigned status = admit(req, true);
    if (status != 200) return fail(req, status);
    char name[13];
    if (req->content_len || !query_name(req, name)) return fail(req, 400);
    if (!npp_hal_sdk_fat_remove((uint8_t *)name, strlen(name))) return fail(req, 404);
    return httpd_resp_sendstr(req, "ok");
}

bool pult_native_storage_routes(httpd_handle_t server) {
    const httpd_uri_t routes[] = {
        {.uri="/files", .method=HTTP_GET, .handler=list_get},
        {.uri="/file", .method=HTTP_GET, .handler=download},
        {.uri="/file", .method=HTTP_POST, .handler=upload},
        {.uri="/file", .method=HTTP_DELETE, .handler=remove_file},
    };
    for (unsigned i=0;i<sizeof(routes)/sizeof(*routes);++i)
        if (httpd_register_uri_handler(server, &routes[i]) != ESP_OK) return false;
    return true;
}
