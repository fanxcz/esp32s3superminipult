/* PSRAM file endpoints. Only one file worker may touch the store at a time. */
#include "ramdisk.h"
#include "file_worker.h"
#include "esp_heap_caps.h"
#include <stdatomic.h>
#include <stdio.h>
#include <string.h>

bool pult_native_authorized(httpd_req_t *);
bool pult_native_trusted(httpd_req_t *);
uint64_t npp_fw_native_file_allowed(bool,bool,bool,uint64_t);
static pult_ramdisk disk;
static atomic_uint used;
#define MAX_RAM (2u*1024u*1024u)
bool pult_native_ram_start(void) {
    size_t available=heap_caps_get_largest_free_block(MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT);
    if (available>MAX_RAM) available=MAX_RAM;
    // Keep an allocator margin; no fallback to internal RAM.
    available=available>4096 ? (available-4096)&~(size_t)4095 : 0;
    void *memory=available ? heap_caps_malloc(available,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT) : NULL;
    pult_ram_init(&disk,memory,available);
    atomic_store(&used,0);
    return memory!=NULL;
}
size_t pult_native_ram_capacity(void) { return disk.capacity; }
size_t pult_native_ram_used(void) { return atomic_load(&used); }
static esp_err_t reply(httpd_req_t *r,unsigned code,const char *message) {
    const char *status=code==403?"403 Forbidden":code==404?"404 Not Found":code==409?"409 Conflict":code==507?"507 Insufficient Storage":code==400?"400 Bad Request":"200 OK";
    httpd_resp_set_status(r,status);
    httpd_resp_set_hdr(r,"Cache-Control","no-store");
    return httpd_resp_sendstr(r,message);
}
static bool name_of(httpd_req_t *r,char name[PULT_RAM_NAME]) {
    char query[32];
    if (httpd_req_get_url_query_str(r,query,sizeof(query))!=ESP_OK ||
        strncmp(query,"name=",5) || !pult_ram_name(query+5)) return false;
    strcpy(name,query+5); return true;
}
static esp_err_t operate(httpd_req_t *r) {
    unsigned code=(unsigned)npp_fw_native_file_allowed(pult_native_authorized(r),
        r->method==HTTP_GET || pult_native_trusted(r),disk.bytes!=NULL,r->content_len);
    if (code!=200) return reply(r,code,"File request rejected");
    if (r->method==HTTP_GET && !strcmp(r->uri,"/ram/files")) {
        httpd_resp_set_type(r,"application/json");
        httpd_resp_set_hdr(r,"Cache-Control","no-store");
        if(httpd_resp_send_chunk(r,"[",1)!=ESP_OK) return ESP_FAIL;
        for(size_t i=0;i<disk.count;++i) {
            char line[64]; pult_ram_file *f=&disk.files[i];
            int n=snprintf(line,sizeof(line),"%s{\"name\":\"%s\",\"size\":%u}",i?",":"",f->name,(unsigned)f->size);
            if(n<0 || n>=(int)sizeof(line) || httpd_resp_send_chunk(r,line,n)!=ESP_OK) return ESP_FAIL;
        }
        if(httpd_resp_send_chunk(r,"]",1)!=ESP_OK) return ESP_FAIL;
        return httpd_resp_send_chunk(r,NULL,0);
    }
    char name[PULT_RAM_NAME];
    if (!name_of(r,name)) return reply(r,400,"Invalid 8.3 name");
    if(r->method==HTTP_POST) {
        if (!r->content_len) return reply(r,400,"Empty file");
        if(pult_ram_find(&disk,name)>=0) return reply(r,409,"File exists");
        uint8_t *target=pult_ram_reserve(&disk,name,r->content_len);
        if(!target) return reply(r,507,"RAM disk full");
        size_t offset=0;
        while(offset<r->content_len) {
            size_t left=r->content_len-offset;
            int n=httpd_req_recv(r,(char *)target+offset,left>4096?4096:left);
            if(n<=0) return ESP_FAIL; // No metadata published for incomplete upload.
            offset+=(size_t)n;
        }
        if(!pult_ram_commit(&disk,name,offset)) return ESP_FAIL;
    } else if(r->method==HTTP_DELETE) {
        if(r->content_len) return reply(r,400,"Unexpected body");
        if(!pult_ram_remove(&disk,name)) return reply(r,404,"Not found");
    } else {
        int i=pult_ram_find(&disk,name);
        if(i<0) return reply(r,404,"Not found");
        char disposition[48];
        snprintf(disposition,sizeof(disposition),"attachment; filename=\"%s\"",name);
        httpd_resp_set_type(r,"application/octet-stream");
        httpd_resp_set_hdr(r,"Content-Disposition",disposition);
        httpd_resp_set_hdr(r,"Cache-Control","no-store");
        pult_ram_file f=disk.files[i];
        for(size_t offset=0;offset<f.size;) {
            size_t n=f.size-offset; if(n>4096)n=4096;
            if(httpd_resp_send_chunk(r,(const char*)disk.bytes+f.offset+offset,n)!=ESP_OK)return ESP_FAIL;
            offset+=n;
        }
        return httpd_resp_send_chunk(r,NULL,0);
    }
    atomic_store(&used,(unsigned)disk.used);
    return reply(r,200,"ok");
}
static esp_err_t submit(httpd_req_t *r) {
    if (!pult_native_authorized(r) || (r->method!=HTTP_GET && !pult_native_trusted(r)))
        return reply(r,403,"File request rejected");
    return pult_native_file_submit(r,operate);
}
bool pult_native_ram_routes(httpd_handle_t server) {
    const httpd_uri_t routes[]={
        {.uri="/ram/files",.method=HTTP_GET,.handler=submit},
        {.uri="/ram/file",.method=HTTP_GET,.handler=submit},
        {.uri="/ram/file",.method=HTTP_POST,.handler=submit},
        {.uri="/ram/file",.method=HTTP_DELETE,.handler=submit},
    };
    for(unsigned i=0;i<sizeof(routes)/sizeof(*routes);++i)
        if(httpd_register_uri_handler(server,&routes[i])!=ESP_OK)return false;
    return true;
}
