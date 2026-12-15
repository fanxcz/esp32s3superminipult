/* Local OTA: explicit operator authorization, trusted digest, inactive slot only. */
#include <stdbool.h>
#include <stdint.h>
#include <string.h>
#include "esp_ota_ops.h"
#include "esp_http_server.h"
#include "esp_system.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
bool pult_native_authorized(httpd_req_t *);
bool pult_native_trusted(httpd_req_t *);
bool npp_hal_sdk_ota_begin(uint64_t,uint8_t *,uint64_t);
bool npp_hal_sdk_ota_write(uint8_t *,uint64_t);
bool npp_hal_sdk_ota_finish(void);
bool npp_hal_sdk_ota_activate(void);
void npp_hal_sdk_ota_abort(void);
uint64_t npp_hal_sdk_ota_capacity(void);
uint64_t npp_fw_native_ota_admit(bool,bool,uint64_t,uint64_t);
static uint8_t buffer[4096];
static bool staged;
static bool activated;

bool pult_native_ota_pending_verify(void) {
    esp_ota_img_states_t state;
    return esp_ota_get_state_partition(esp_ota_get_running_partition(), &state) == ESP_OK &&
        state == ESP_OTA_IMG_PENDING_VERIFY;
}
static int nibble(char c) {
    if(c >= '0' && c <= '9') return c-'0';
    if(c >= 'a' && c <= 'f') return c-'a'+10;
    return -1;
}
static esp_err_t reply(httpd_req_t *req,unsigned status) {
    const char *line=status==200?"200 OK":status==403?"403 Forbidden":status==409?"409 Conflict":status==400?"400 Bad Request":"500 Internal Server Error";
    httpd_resp_set_status(req,line);
    httpd_resp_set_hdr(req,"Cache-Control","no-store");
    return httpd_resp_sendstr(req,line);
}
static esp_err_t upload(httpd_req_t *req) {
    unsigned code=(unsigned)npp_fw_native_ota_admit(pult_native_authorized(req),pult_native_trusted(req),req->content_len,npp_hal_sdk_ota_capacity());
    if(code!=200)return reply(req,code);
    char hex[65];uint8_t digest[32];
    if(httpd_req_get_hdr_value_len(req,"X-Pult-SHA256")!=64 ||
       httpd_req_get_hdr_value_str(req,"X-Pult-SHA256",hex,sizeof(hex))!=ESP_OK)return reply(req,400);
    for(unsigned i=0;i<32;++i){
        int hi=nibble(hex[i*2]),lo=nibble(hex[i*2+1]);
        if(hi<0||lo<0)return reply(req,400);
        digest[i]=(uint8_t)((hi<<4)|lo);
    }
    if(staged || activated || pult_native_ota_pending_verify())return reply(req,409);
    if(!npp_hal_sdk_ota_begin(req->content_len,digest,32))return reply(req,409);
    size_t left=req->content_len;
    while(left){
        size_t count=left<sizeof(buffer)?left:sizeof(buffer);
        int got=httpd_req_recv(req,(char *)buffer,count);
        if(got<=0||!npp_hal_sdk_ota_write(buffer,(uint64_t)got)){
            npp_hal_sdk_ota_abort();return ESP_FAIL;
        }
        left-=(size_t)got;
    }
    if(!npp_hal_sdk_ota_finish()){npp_hal_sdk_ota_abort();return reply(req,400);}
    staged=true;return reply(req,200);
}
static esp_err_t activate(httpd_req_t *req){
    if(!pult_native_authorized(req)||!pult_native_trusted(req))return reply(req,403);
    if(req->content_len)return reply(req,400);
    if(!staged||!npp_hal_sdk_ota_activate())return reply(req,409);
    staged=false;
    activated=true;
    // Activation selects next boot only. No remote restart.
    return reply(req,200);
}
static esp_err_t abort_update(httpd_req_t *req){
    if(!pult_native_authorized(req)||!pult_native_trusted(req))return reply(req,403);
    if(req->content_len)return reply(req,400);
    if(activated)return reply(req,409); // Reboot to the selected slot first.
    npp_hal_sdk_ota_abort();staged=false;return reply(req,200);
}
static esp_err_t confirm_update(httpd_req_t *req) {
    if(!pult_native_authorized(req)||!pult_native_trusted(req))return reply(req,403);
    if(req->content_len)return reply(req,400);
    if(!pult_native_ota_pending_verify())return reply(req,409);
    return reply(req,esp_ota_mark_app_valid_cancel_rollback()==ESP_OK?200:500);
}
bool pult_native_ota_routes(httpd_handle_t server){
    const httpd_uri_t routes[]={
        {.uri="/ota",.method=HTTP_POST,.handler=upload},
        {.uri="/ota/activate",.method=HTTP_POST,.handler=activate},
        {.uri="/ota/abort",.method=HTTP_POST,.handler=abort_update},
        {.uri="/ota/confirm",.method=HTTP_POST,.handler=confirm_update}
    };
    for(unsigned i=0;i<sizeof(routes)/sizeof(*routes);++i)
        if(httpd_register_uri_handler(server,&routes[i])!=ESP_OK)return false;
    return true;
}
