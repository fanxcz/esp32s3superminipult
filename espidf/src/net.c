/*
 * net.c — Wi-Fi AP + HTTP(:80) + UDP-маяк(:8767).
 * Настройки сети в NVS "net": ssid/pass/chan.
 */
#include <string.h>
#include <strings.h>
#include <stdlib.h>

#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "esp_log.h"
#include "esp_event.h"
#include "esp_netif.h"
#include "esp_wifi.h"
#include "esp_mac.h"
#include "nvs.h"
#include "nvs_flash.h"
#include "esp_http_server.h"
#include "esp_system.h"
#include "esp_timer.h"
#include "lwip/sockets.h"
#include "lwip/inet.h"

#include "cmd.h"

void net_apply_saved(void);

static const char *TAG = "net";

static char g_ssid[33] = "ESP32-HID-AP";
static char g_pass[65] = "12345678";
static int  g_chan = 6;

void net_get_ssid(char *out, size_t n) { strlcpy(out, g_ssid, n); }
void net_get_pass(char *out, size_t n) { strlcpy(out, g_pass, n); }

static void load_net(void)
{
    nvs_handle_t h;
    if (nvs_open("net", NVS_READONLY, &h) != ESP_OK) return;
    size_t len = sizeof(g_ssid);
    if (nvs_get_str(h, "ssid", g_ssid, &len) != ESP_OK) strlcpy(g_ssid, "ESP32-HID-AP", sizeof(g_ssid));
    len = sizeof(g_pass);
    if (nvs_get_str(h, "pass", g_pass, &len) != ESP_OK) strlcpy(g_pass, "12345678", sizeof(g_pass));
    int32_t ch = 6;
    if (nvs_get_i32(h, "chan", &ch) == ESP_OK && ch >= 1 && ch <= 13) g_chan = ch;
    nvs_close(h);
}

// ---------------------------------------------------------------- HTTP

static const char REMOTE_HTML[] =
"<!doctype html><html><head>"
"<meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1,user-scalable=no\">"
"<title>PULT — веб-пульт</title><style>"
"*{box-sizing:border-box;margin:0}"
"body{background:#0d1420;color:#eef2f7;font-family:system-ui,sans-serif;display:flex;flex-direction:column;align-items:center;padding:10px}"
"h1{font-size:20px;color:#66eeaa;margin:6px 0 12px}"
"#pad{width:100%;max-width:560px;height:38vh;min-height:180px;background:#000;border:2px solid #2b3b46;border-radius:14px;touch-action:none;position:relative;display:flex;align-items:center;justify-content:center;color:#33404c;font-size:15px;user-select:none}"
"#pad:active{border-color:#66eeaa}"
".grid{display:grid;grid-template-columns:repeat(4,1fr);gap:6px;width:100%;max-width:560px;margin-top:10px}"
"button{background:#1c2632;color:#eef2f7;border:1px solid #2b3b46;border-radius:10px;padding:12px 4px;font-size:14px;cursor:pointer}"
"button:active{background:#66eeaa;color:#0d1420}"
"input{width:100%;max-width:560px;margin-top:10px;padding:12px;border-radius:10px;border:1px solid #2b3b46;background:#121a24;color:#eef2f7;font-size:15px}"
"#log{width:100%;max-width:560px;min-height:30px;margin-top:8px;font-size:12px;color:#8fa8b8;white-space:pre-wrap}"
".row{display:flex;gap:6px;width:100%;max-width:560px;margin-top:6px}"
"</style></head><body>"
"<h1>PULT · ESP32</h1>"
"<div id=pad>Трекпад — веди пальцем</div>"
"<div class=grid>"
"<button onclick=\"send('click l')\">ЛКМ</button><button onclick=\"send('click r')\">ПКМ</button><button onclick=\"send('click m')\">СКМ</button><button onclick=\"send('dclick')\">2×КЛИК</button>"
"<button onclick=\"send('scroll 4')\">S↑</button><button onclick=\"send('scroll -4')\">S↓</button><button onclick=\"send('press WIN+L')\">WIN+L</button><button onclick=\"send('press ALT+TAB')\">ALT+TAB</button>"
"<button onclick=\"send('press WIN+D')\">WIN+D</button><button onclick=\"send('press CTRL+SHIFT+ESC')\">ДИСП.ТК</button><button onclick=\"send('layout toggle')\">РАСКЛАДКА</button><button onclick=\"send('panic')\">PANIC</button>"
"</div>"
"<input id=txt placeholder=\"Текст для печати на ПК…\">"
"<div class=row><button style=\"flex:1\" onclick=\"send('type '+encodeURIComponent(document.getElementById('txt').value))\">ПЕЧАТЬ</button>"
"<button style=\"flex:1\" onclick=\"send('typed '+encodeURIComponent(document.getElementById('txt').value)+' 12')\">ПЛАВНО</button></div>"
"<div id=log></div>"
"<script>"
"var pad=document.getElementById('pad'),log=document.getElementById('log');"
"function send(c){fetch('/x?c='+encodeURIComponent(c)).then(function(r){return r.text()}).then(function(t){log.textContent=t}).catch(function(){log.textContent='нет связи'})}"
"var lx=0,ly=0,ax=0,ay=0,last=0,downX=0,downY=0,downT=0;"
"pad.addEventListener('pointerdown',function(e){pad.setPointerCapture(e.pointerId);lx=e.clientX;ly=e.clientY;ax=0;ay=0;downX=e.clientX;downY=e.clientY;downT=Date.now()});"
"pad.addEventListener('pointermove',function(e){if(!e.buttons)return;ax+=e.clientX-lx;ay+=e.clientY-ly;lx=e.clientX;ly=e.clientY;var n=performance.now();if(n-last>40){send('move '+Math.round(ax*1.6)+' '+Math.round(ay*1.6));ax=0;ay=0;last=n}});"
"pad.addEventListener('pointerup',function(e){var d=Math.hypot(e.clientX-downX,e.clientY-downY);if(d<12&&Date.now()-downT<350)send('click l')});"
"</script></body></html>";

static esp_err_t root_get(httpd_req_t *req)
{
    httpd_resp_set_type(req, "text/html; charset=utf-8");
    httpd_resp_send(req, REMOTE_HTML, strlen(REMOTE_HTML));
    return ESP_OK;
}

static esp_err_t remote_get(httpd_req_t *req)
{
    return root_get(req);
}

static esp_err_t stats_get(httpd_req_t *req)
{
    wifi_sta_list_t sl;
    esp_wifi_ap_get_sta_list(&sl);
    uint8_t mac[6];
    esp_wifi_get_mac(WIFI_IF_AP, mac);
    char j[512];
    snprintf(j, sizeof(j),
        "{\"ssid\":\"%s\",\"ip\":\"192.168.4.1\",\"channel\":%d,\"uptime_ms\":%lld,"
        "\"heap\":%u,\"mac\":\"%02x:%02x:%02x:%02x:%02x:%02x\"}",
        g_ssid, g_chan, (long long)(esp_timer_get_time()/1000),
        (unsigned)esp_get_free_heap_size(),
        mac[0],mac[1],mac[2],mac[3],mac[4],mac[5]);
    (void)sl;
    httpd_resp_set_type(req, "application/json");
    return httpd_resp_send(req, j, strlen(j));
}

// /x?c=cmd  (GET)  или  POST /x с text/plain телом
static esp_err_t x_handler(httpd_req_t *req)
{
    char buf[700] = {0};
    if (req->method == HTTP_GET) {
        char q[256] = {0};
        if (httpd_req_get_url_query_str(req, q, sizeof(q)) == ESP_OK) {
            char c[600] = {0};
            if (httpd_query_key_value(q, "c", c, sizeof(c)) == ESP_OK)
                snprintf(buf, sizeof(buf), "%s", c);
        }
    } else {
        size_t rl = req->content_len;
        if (rl >= sizeof(buf)) rl = sizeof(buf) - 1;
        int r = httpd_req_recv(req, buf, rl);
        if (r <= 0) buf[0] = 0;
    }
    if (!buf[0]) {
        return httpd_resp_send(req, "usage: /x?c=cmd", 16);
    }
    cmd_reply_clear();
    cmd_handle(buf);
    httpd_resp_set_type(req, "text/plain; charset=utf-8");
    return httpd_resp_send(req, cmd_reply(), strlen(cmd_reply()));
}

static void urldec(char *s)
{
    // %XX и + -> пробел, in-place
    char *r = s, *w = s;
    while (*r) {
        if (*r == '%' && r[1] && r[2]) {
            int v = 0;
            sscanf(r + 1, "%2x", &v);
            *w++ = (char)v;
            r += 3;
        } else if (*r == '+') { *w++ = ' '; r++; }
        else *w++ = *r++;
    }
    *w = 0;
}

// POST /save (form: ssid=&pass=&chan=) — сохранить и перезапустить AP
static esp_err_t save_post(httpd_req_t *req)
{
    char body[512] = {0};
    int len = httpd_req_recv(req, body, sizeof(body) - 1);
    if (len <= 0) return httpd_resp_send(req, "bad", 3);
    body[len] = 0;
    char ssid[33]={0}, pass[65]={0}, chs[8]={0};
    char *p = strstr(body, "ssid=");
    if (p) { p += 5; char *e = strchr(p,'&'); if(e)*e=0; urldec(p); strlcpy(ssid, p, sizeof(ssid)); }
    p = strstr(body, "pass=");
    if (p) { p += 5; char *e = strchr(p,'&'); if(e)*e=0; urldec(p); strlcpy(pass, p, sizeof(pass)); }
    p = strstr(body, "chan=");
    if (p) { p += 5; char *e = strchr(p,'&'); if(e)*e=0; strlcpy(chs, p, sizeof(chs)); }
    if (!ssid[0] || !pass[0] || strlen(pass) < 8)
        return httpd_resp_send(req, "bad ssid/pass", 13);
    int chan = atoi(chs); if (chan < 1 || chan > 13) chan = 6;
    nvs_handle_t h;
    if (nvs_open("net", NVS_READWRITE, &h) == ESP_OK) {
        nvs_set_str(h, "ssid", ssid);
        nvs_set_str(h, "pass", pass);
        nvs_set_i32(h, "chan", chan);
        nvs_commit(h);
        nvs_close(h);
    }
    httpd_resp_send(req, "saved. AP restarting", 21);
    vTaskDelay(pdMS_TO_TICKS(300));
    net_apply_saved();
    return ESP_OK;
}

// GET / — веб-пульт (удобнее, чем настройки на главной)
static esp_err_t index_get(httpd_req_t *req)
{
    return root_get(req);
}

// ---------------------------------------------------------------- Wi-Fi AP

static void wifi_event_handler(void *arg, esp_event_base_t base, int32_t id, void *data)
{
    (void)arg; (void)base; (void)id; (void)data;
}

static void start_ap(void)
{
    ESP_ERROR_CHECK(esp_netif_init());
    ESP_ERROR_CHECK(esp_event_loop_create_default());
    esp_netif_create_default_wifi_ap();

    wifi_init_config_t cfg = WIFI_INIT_CONFIG_DEFAULT();
    ESP_ERROR_CHECK(esp_wifi_init(&cfg));
    ESP_ERROR_CHECK(esp_event_handler_register(WIFI_EVENT, ESP_EVENT_ANY_ID, wifi_event_handler, NULL));
    ESP_ERROR_CHECK(esp_event_handler_register(IP_EVENT, IP_EVENT_AP_STAIPASSIGNED, wifi_event_handler, NULL));

    wifi_config_t w = {0};
    strlcpy((char *)w.ap.ssid, g_ssid, sizeof(w.ap.ssid));
    strlcpy((char *)w.ap.password, g_pass, sizeof(w.ap.password));
    w.ap.ssid_len = strlen(g_ssid);
    w.ap.channel = (uint8_t)g_chan;
    w.ap.authmode = WIFI_AUTH_WPA2_PSK;
    w.ap.max_connection = 4;

    ESP_ERROR_CHECK(esp_wifi_set_mode(WIFI_MODE_AP));
    ESP_ERROR_CHECK(esp_wifi_set_config(WIFI_IF_AP, &w));

    // регуляторика RU + мощность
    wifi_country_t cc = {0};
    cc.cc[0] = 'R'; cc.cc[1] = 'U'; cc.cc[2] = 0;
    cc.schan = 1; cc.nchan = 13; cc.max_tx_power = 20;
    cc.policy = WIFI_COUNTRY_POLICY_MANUAL;
    esp_wifi_set_country(&cc);
    esp_wifi_set_max_tx_power(78);   // ~19.5 dBm (единицы 0.25 dBm)
    esp_wifi_set_ps(WIFI_PS_NONE);
    ESP_ERROR_CHECK(esp_wifi_start());
}

void net_apply_saved(void)
{
    load_net();

    // Reconfigure the existing Wi-Fi driver. Re-running start_ap() would
    // initialize esp_netif and the default event loop a second time.
    wifi_config_t config = {0};
    strlcpy((char *)config.ap.ssid, g_ssid, sizeof(config.ap.ssid));
    strlcpy((char *)config.ap.password, g_pass, sizeof(config.ap.password));
    config.ap.ssid_len = strlen(g_ssid);
    config.ap.channel = (uint8_t)g_chan;
    config.ap.authmode = WIFI_AUTH_WPA2_PSK;
    config.ap.max_connection = 4;

    ESP_ERROR_CHECK(esp_wifi_stop());
    ESP_ERROR_CHECK(esp_wifi_set_config(WIFI_IF_AP, &config));
    ESP_ERROR_CHECK(esp_wifi_start());
}

// ---------------------------------------------------------------- UDP-маяк

static void udp_beacon_task(void *arg)
{
    int fd = socket(AF_INET, SOCK_DGRAM, 0);
    int bcast = 1;
    setsockopt(fd, SOL_SOCKET, SO_BROADCAST, &bcast, sizeof(bcast));
    struct sockaddr_in dst = {0};
    dst.sin_family = AF_INET;
    dst.sin_port = htons(8767);
    dst.sin_addr.s_addr = htonl(INADDR_BROADCAST);
    char pkt[128];
    int n = snprintf(pkt, sizeof(pkt), "{\"type\":\"esp32-hid\",\"name\":\"ESP32-S3-IDF\",\"port\":8765}");
    for (;;) {
        sendto(fd, pkt, n, 0, (struct sockaddr *)&dst, sizeof(dst));
        vTaskDelay(pdMS_TO_TICKS(1000));
    }
}

void udp_beacon_start(void)
{
    xTaskCreate(udp_beacon_task, "udp_beacon", 3072, NULL, 3, NULL);
}

// ---------------------------------------------------------------- init

void net_init(void)
{
    load_net();
    start_ap();

    httpd_config_t hc = HTTPD_DEFAULT_CONFIG();
    hc.server_port = 80;
    hc.max_uri_handlers = 8;
    httpd_handle_t srv = NULL;
    if (httpd_start(&srv, &hc) == ESP_OK) {
        httpd_uri_t u;
        u.uri = "/";       u.method = HTTP_GET;  u.handler = root_get;    u.user_ctx = NULL;
        httpd_register_uri_handler(srv, &u);
        u.uri = "/remote"; u.method = HTTP_GET;  u.handler = remote_get;  u.user_ctx = NULL;
        httpd_register_uri_handler(srv, &u);
        u.uri = "/stats";  u.method = HTTP_GET;  u.handler = stats_get;   u.user_ctx = NULL;
        httpd_register_uri_handler(srv, &u);
        u.uri = "/x";      u.method = HTTP_GET;  u.handler = x_handler;   u.user_ctx = NULL;
        httpd_register_uri_handler(srv, &u);
        u.uri = "/x";      u.method = HTTP_POST; u.handler = x_handler;   u.user_ctx = NULL;
        httpd_register_uri_handler(srv, &u);
        u.uri = "/save";   u.method = HTTP_POST; u.handler = save_post;   u.user_ctx = NULL;
        httpd_register_uri_handler(srv, &u);
        u.uri = "/index";  u.method = HTTP_GET;  u.handler = index_get;   u.user_ctx = NULL;
        httpd_register_uri_handler(srv, &u);
    }
    udp_beacon_start();
    ESP_LOGI(TAG, "AP %s up, http :80, udp :8767", g_ssid);
}
