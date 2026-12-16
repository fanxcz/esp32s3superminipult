/* Pult 6 native hardware adapter: private Wi-Fi and USB-OTG, no Arduino. */
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include "bootloader_random.h"
#ifdef PULT_PRIVATE_LOGIN
#include "private_login.h"
#endif
#include "esp_random.h"
#include "esp_mac.h"
#include "esp_chip_info.h"
#include "esp_flash.h"
#include "driver/temperature_sensor.h"
#include "esp_timer.h"
#include "esp_pm.h"
#include "esp_http_server.h"
#include "esp_heap_caps.h"
#include "lwip/sockets.h"
#include "lwip/tcp.h"
#include "mbedtls/base64.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/semphr.h"
#include "freertos/task.h"

bool npp_hal_sdk_wifi_ap_start(uint8_t *, uint64_t, uint8_t *, uint64_t, uint64_t);
bool npp_hal_sdk_usb_start(void);
bool npp_hal_sdk_usb_ready(void);
bool npp_hal_sdk_usb_mounted(void);
#if PULT_MSC
uint64_t npp_hal_sdk_msc_bytes(void);
#endif
#if PULT_ENABLE_BLE
bool npp_hal_sdk_ble_start(uint8_t *, uint64_t);
int64_t npp_hal_sdk_ble_take(uint8_t *, uint64_t);
static bool ble_started;
#endif
bool npp_hal_sdk_usb_report(uint64_t, uint64_t);
uint64_t npp_fw_native_admission(bool, bool, uint64_t, bool);
uint64_t npp_fw_native_handle(bool, bool, uint64_t, bool);
bool npp_fw_native_release_due(uint64_t);
uint64_t npp_fw_native_pulse_ms(void);
uint64_t npp_fw_native_capabilities(bool, bool, bool, bool);
bool pult_native_storage_start(void);
bool pult_native_storage_ready(void);
size_t pult_native_storage_capacity(void);
size_t pult_native_storage_free(void);
bool pult_native_storage_routes(httpd_handle_t);
bool pult_native_ram_start(void);
bool pult_native_ram_routes(httpd_handle_t);
size_t pult_native_ram_capacity(void);
size_t pult_native_ram_used(void);
bool pult_native_file_worker_start(void);
bool pult_native_ota_routes(httpd_handle_t);
bool pult_native_ota_pending_verify(void);
uint64_t npp_hal_sdk_ota_capacity(void);
static temperature_sensor_handle_t temp_sensor;
static uint64_t accepted, rejected, transport_errors, input_total_us, input_peak_us;

#include "pult_page.h"
static char ws_ticket[33];
static uint64_t ticket_expiry, rate_start;
static unsigned rate_count;
static void random_hex(char *out, unsigned count);
static uint8_t request[8];
static char auth[64];
static SemaphoreHandle_t lock;
static QueueHandle_t hid_requests, hid_replies;
static TaskHandle_t hid_task;
typedef struct { uint8_t bytes[8]; uint64_t deadline_ms; } hid_job_t;
static bool http_inflight; // Accessed only by the single HTTP server task.
static esp_pm_lock_handle_t cpu_lock;
static bool dfs_enabled;
static uint64_t queue_timeouts;
static void hid_worker(void *arg);
static bool initialized, pending[4], pulsing[4];
static uint64_t last[4], release_at[4];

static uint64_t now_ms(void) { return (uint64_t)esp_timer_get_time() / 1000; }
static bool send_report(uint64_t report, uint64_t payload) {
    // Raise frequency only during HID submission. No light sleep, no overclock.
    bool boosted = cpu_lock && esp_pm_lock_acquire(cpu_lock) == ESP_OK;
    bool sent = false;
    for (unsigned i = 0; i < 3; ++i) {
        if (npp_hal_sdk_usb_report(report, payload)) { sent = true; break; }
        if (i < 2) vTaskDelay(pdMS_TO_TICKS(1));
    }
    if (boosted) (void)esp_pm_lock_release(cpu_lock);
    return sent;
}
static bool neutral_report(unsigned report) {
    if (!send_report(report, 0)) { pending[report] = true; pulsing[report] = true; release_at[report] = 0; return false; }
    pending[report] = false; pulsing[report] = false;
    return true;
}
bool npp_hal_native_neutral(void) {
    if (!initialized || !npp_hal_sdk_usb_mounted()) return false;
    // Schedule all neutral reports; completion is serviced without blocking HTTP.
    for (unsigned i=1;i<=3;++i) {
        pending[i]=true; pulsing[i]=true; release_at[i]=0;
    }
    return true;
}
uint64_t npp_hal_native_byte(uint64_t index) {
    return index < sizeof(request) ? request[index] : 256;
}
bool npp_hal_native_emit(uint64_t report, uint64_t payload, bool pulse) {
    if (report < 1 || report > 3 || !initialized || pulsing[report] || !send_report(report, payload)) return false;
    pending[report] = true;
    last[report] = now_ms();
    if (pulse) {
        // Return immediately after the press; the 2 ms service loop releases it.
        pulsing[report] = true;
        release_at[report] = last[report] + npp_fw_native_pulse_ms();
    } else if (report == 2 && !(payload & 31)) {
        // Relative motion is not a held state.
        pending[report] = false;
    } else if (!payload) {
        pending[report] = false;
    }
    return true;
}
static bool matches(httpd_req_t *req, const char *name, const char *expected) {
    char value[96];
    const size_t length = strlen(expected);
    if (httpd_req_get_hdr_value_len(req, name) != length ||
        httpd_req_get_hdr_value_str(req, name, value, sizeof(value)) != ESP_OK) return false;
    unsigned diff = 0;
    for (size_t i = 0; i < length; ++i) diff |= (uint8_t)value[i] ^ (uint8_t)expected[i];
    return diff == 0;
}
static bool trusted_host(httpd_req_t *req) {
    return matches(req, "Host", "192.168.4.1") || matches(req, "Host", "192.168.4.1:80");
}
bool pult_native_trusted(httpd_req_t *req) {
    if (!trusted_host(req)) return false;
    if (httpd_req_get_hdr_value_len(req, "Origin"))
        return matches(req, "Origin", "http://192.168.4.1");
    return matches(req, "X-Pult-Client", "native-v6");
}
static esp_err_t status_reply(httpd_req_t *req, uint64_t code) {
    const char *status = "500 Internal Server Error", *message = "Internal error";
    switch (code) {
        case 200: status = "200 OK"; message = "ok"; break;
        case 400: status = "400 Bad Request"; message = "Invalid v6 frame"; break;
        case 403: status = "403 Forbidden"; message = "Authentication or origin rejected"; break;
        case 409: status = "409 Conflict"; message = "Connect USB HID host"; break;
        case 429: status = "429 Too Many Requests"; message = "Input rate limit"; break;
        case 503: status = "503 Service Unavailable"; message = "HID busy; retry"; break;
    }
    httpd_resp_set_status(req, status);
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    return httpd_resp_sendstr(req, message);
}
bool pult_native_authorized(httpd_req_t *req) {
#ifdef PULT_WIFI_ONLY
    // Private WPA2 AP only. Writes still require the local origin or native header.
    return trusted_host(req) && (!httpd_req_get_hdr_value_len(req, "Origin") || pult_native_trusted(req));
#else
    return trusted_host(req) && matches(req, "Authorization", auth);
#endif
}
static esp_err_t artwork(httpd_req_t *req) {
    extern const uint8_t _binary_board_webp_start[], _binary_board_webp_end[];
    extern const uint8_t _binary_icons_webp_start[], _binary_icons_webp_end[];
    bool board = !strcmp(req->uri,"/board.webp");
    const uint8_t *start = board ? _binary_board_webp_start : _binary_icons_webp_start;
    const uint8_t *end = board ? _binary_board_webp_end : _binary_icons_webp_end;
    httpd_resp_set_type(req,"image/webp");
    httpd_resp_set_hdr(req,"Cache-Control","private, max-age=86400");
    return httpd_resp_send(req,(const char*)start,end-start);
}
static esp_err_t root_get(httpd_req_t *req) {
    if (!pult_native_authorized(req)) {
        httpd_resp_set_status(req, "401 Unauthorized");
        httpd_resp_set_hdr(req, "WWW-Authenticate", "Basic realm=\"Pult 6\"");
        return httpd_resp_sendstr(req, "Use the private UART setup credentials.");
    }
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    httpd_resp_set_hdr(req, "X-Content-Type-Options", "nosniff");
    httpd_resp_set_type(req, "text/html; charset=utf-8");
    httpd_resp_set_hdr(req, "Content-Encoding", "gzip");
    httpd_resp_set_hdr(req, "Content-Security-Policy", PULT_PAGE_CSP);
    httpd_resp_set_hdr(req, "X-Frame-Options", "DENY");
    httpd_resp_set_hdr(req, "Referrer-Policy", "no-referrer");
    return httpd_resp_send(req, (const char *)pult_page_gzip, sizeof(pult_page_gzip));
}
static esp_err_t status_get(httpd_req_t *req) {
    if (!pult_native_authorized(req)) return status_reply(req, 403);
    bool ready = false;
    uint64_t ok_count = 0, bad_count = 0, errors = 0, mean_us = 0, peak_us = 0, expired = 0;
    if (xSemaphoreTake(lock, pdMS_TO_TICKS(150)) == pdTRUE) {
        ready = initialized && npp_hal_sdk_usb_mounted();
        ok_count = accepted; bad_count = rejected; errors = transport_errors;
        mean_us = accepted ? input_total_us / accepted : 0; peak_us = input_peak_us; expired = queue_timeouts;
        xSemaphoreGive(lock);
    }
    bool ble = false;
#if PULT_ENABLE_BLE
    ble = ble_started;
#endif
    float temp = 0;
    bool temp_ok = temp_sensor && temperature_sensor_get_celsius(temp_sensor, &temp) == ESP_OK &&
        temp >= -40.0f && temp <= 125.0f;
    char temperature[24] = "null";
    if (temp_ok) snprintf(temperature, sizeof(temperature), "%d", (int)(temp * 1000));
    uint32_t flash = 0;
    (void)esp_flash_get_size(NULL, &flash);
    esp_chip_info_t chip;
    esp_chip_info(&chip);
    size_t psram = heap_caps_get_total_size(MALLOC_CAP_SPIRAM);
    uint64_t features = npp_fw_native_capabilities(ready, ble, psram != 0, temp_ok);
    uint64_t disk_bytes = 0;
#if PULT_MSC
    disk_bytes = npp_hal_sdk_msc_bytes();
#endif
    char data[1024];
    int length = snprintf(data, sizeof(data),
             "{\"version\":\"6.0.0-dev.2\",\"protocol\":6,\"usb\":%s,\"ble\":%s,"
             "\"usb_disk_bytes\":%llu,\"ota_capacity\":%llu,\"ota_pending_verify\":%s,\"storage\":%s,\"features\":%llu,\"chip_model\":%d,\"cores\":%d,\"revision\":%d,"
             "\"flash_bytes\":%lu,\"uptime_ms\":%llu,\"free_heap\":%lu,\"psram_free\":%lu,"
             "\"fat_capacity\":%lu,\"fat_free\":%lu,\"psram_total\":%lu,\"ramdisk_capacity\":%lu,\"ramdisk_used\":%lu,\"input_mean_us\":%llu,\"input_peak_us\":%llu,\"temperature_milli_c\":%s,"
             "\"accepted\":%llu,\"rejected\":%llu,\"transport_errors\":%llu,\"dfs\":%s,\"cpu_min_mhz\":%u,\"cpu_max_mhz\":240,\"queue_expired\":%llu,"
             "\"heap_largest\":%lu,\"heap_min_free\":%lu,\"hid_stack_free\":%lu,\"http_stack_free\":%lu,\"hardware_validated\":false}",
             ready ? "true" : "false", ble ? "true" : "false",
             (unsigned long long)disk_bytes, (unsigned long long)npp_hal_sdk_ota_capacity(), pult_native_ota_pending_verify() ? "true" : "false",
             pult_native_storage_ready() ? "true" : "false",
             (unsigned long long)features,
             (int)chip.model, (int)chip.cores, (int)chip.revision, (unsigned long)flash,
             (unsigned long long)now_ms(),
             (unsigned long)heap_caps_get_free_size(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT),
             (unsigned long)heap_caps_get_free_size(MALLOC_CAP_SPIRAM),
             (unsigned long)pult_native_storage_capacity(), (unsigned long)pult_native_storage_free(), (unsigned long)psram,
             (unsigned long)pult_native_ram_capacity(), (unsigned long)pult_native_ram_used(),
             (unsigned long long)mean_us, (unsigned long long)peak_us, temperature, (unsigned long long)ok_count, (unsigned long long)bad_count, (unsigned long long)errors,
             dfs_enabled ? "true" : "false", dfs_enabled ? 80u : 240u, (unsigned long long)expired,
             (unsigned long)heap_caps_get_largest_free_block(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT),
             (unsigned long)heap_caps_get_minimum_free_size(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT),
             (unsigned long)uxTaskGetStackHighWaterMark(hid_task),
             (unsigned long)uxTaskGetStackHighWaterMark(NULL));
    if (length < 0 || length >= (int)sizeof(data)) return status_reply(req, 500);
    httpd_resp_set_type(req, "application/json");
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    return httpd_resp_sendstr(req, data);
}
static uint64_t dispatch_input_locked(const uint8_t input[8]) {
    uint64_t start = (uint64_t)esp_timer_get_time();
    uint64_t ms = now_ms();
    if (ms - rate_start >= 1000) { rate_start = ms; rate_count = 0; }
    // Neutral reports bypass throttling, so release is always possible.
    bool neutral = input[0] == 6 && input[1] == 4;
    for (unsigned i=2; i<8; ++i) if (input[i]) neutral = false;
    if (!neutral && rate_count >= 250) { ++rejected; return 429; }
    if (!neutral) ++rate_count;
    memcpy(request, input, sizeof(request));
    uint64_t result = npp_fw_native_handle(true, true, sizeof(request),
                                           initialized && npp_hal_sdk_usb_mounted());
    if (result == 200) {
        uint64_t elapsed = (uint64_t)esp_timer_get_time() - start;
        ++accepted; input_total_us += elapsed; if (elapsed > input_peak_us) input_peak_us = elapsed;
    }
    else if (result == 503) ++transport_errors;
    else ++rejected;
    return result;
}
#ifdef PULT_PC_CHANNEL
// One pending USB packet. Never wait for HID delivery from a TinyUSB callback.
static portMUX_TYPE pc_mux = portMUX_INITIALIZER_UNLOCKED;
static hid_job_t pc_job;
static uint16_t pc_pending, pc_ack, pc_result;
static bool pc_ready;

void npp_usb_feature_write(const uint8_t data[15]) {
    uint16_t seq = data[2] | ((uint16_t)data[3] << 8);
    if (data[0]!='P' || data[1]!=6 || !seq || data[4]!=6 || data[12] || data[13] || data[14]) return;
    uint64_t deadline = now_ms() + 60;
    portENTER_CRITICAL(&pc_mux);
    if (pc_ready && !pc_pending && seq != pc_ack) {
        memcpy(pc_job.bytes, data+4, 8);
        pc_job.deadline_ms = deadline;
        pc_pending = seq;
    }
    portEXIT_CRITICAL(&pc_mux);
}

void npp_usb_feature_read(uint8_t data[15]) {
    data[0]='P'; data[1]=6;
    portENTER_CRITICAL(&pc_mux);
    memcpy(data+2, &pc_ack, 2);
    memcpy(data+4, &pc_result, 2);
    data[6] = pc_ready;
    portEXIT_CRITICAL(&pc_mux);
    uint32_t capacity = pult_native_storage_capacity(), available = pult_native_storage_free();
    memcpy(data+7, &capacity, 4);
    memcpy(data+11, &available, 4);
}

static void pc_service_locked(void) {
    portENTER_CRITICAL(&pc_mux);
    pc_ready = initialized;
    uint16_t seq = pc_pending;
    hid_job_t job = pc_job;
    portEXIT_CRITICAL(&pc_mux);
    if (!seq) return;
    uint16_t code = initialized && now_ms() < job.deadline_ms ? dispatch_input_locked(job.bytes) : 409;
    portENTER_CRITICAL(&pc_mux);
    pc_ack = seq;
    pc_result = code;
    pc_pending = 0;
    portEXIT_CRITICAL(&pc_mux);
}
#endif

// Only the HTTP task submits network work. One outstanding request, no dynamic backlog.
// 0 denotes ambiguous completion: close transport rather than return retryable 503.
static uint64_t dispatch_input(const uint8_t input[8]) {
    uint64_t result;
    if (http_inflight) {
        if (xQueueReceive(hid_replies, &result, 0) != pdTRUE) return 503;
        http_inflight = false; // Discard the late ACK, never replay the old request.
    }
    hid_job_t job = {.deadline_ms=now_ms()+60};
    memcpy(job.bytes, input, 8);
    if (xQueueSend(hid_requests, &job, 0) != pdTRUE) return 503;
    http_inflight = true;
    if (xQueueReceive(hid_replies, &result, pdMS_TO_TICKS(80)) != pdTRUE) return 0;
    http_inflight = false;
    return result;
}
static esp_err_t input_post(httpd_req_t *req) {
    bool auth_ok = pult_native_authorized(req), origin_ok = pult_native_trusted(req);
    uint64_t admission = npp_fw_native_admission(auth_ok, origin_ok, req->content_len, true);
    if (admission != 200) return status_reply(req, admission);
    if (!matches(req, "Content-Type", "application/octet-stream")) return status_reply(req, 400);
    uint8_t input[8];
    size_t read = 0;
    while (read < sizeof(input)) {
        int n = httpd_req_recv(req, (char *)input + read, sizeof(input) - read);
        if (n <= 0) return ESP_FAIL;
        read += (size_t)n;
    }
    uint64_t result = dispatch_input(input);
    return result ? status_reply(req, result) : ESP_FAIL;
}
static void random_hex(char *out, unsigned count) {
    const char digits[] = "0123456789abcdef";
    uint8_t raw[16];
    esp_fill_random(raw, count);
    for (unsigned i = 0; i < count; ++i) {
        out[2*i] = digits[raw[i] >> 4]; out[2*i+1] = digits[raw[i] & 15];
    }
    out[count*2] = 0;
}
// A short-lived, single-use browser ticket avoids credentials in URLs.
static bool browser_origin(httpd_req_t *req) {
    return trusted_host(req) && matches(req, "Origin", "http://192.168.4.1");
}
static esp_err_t ws_ticket_post(httpd_req_t *req) {
    if (!browser_origin(req) || !pult_native_authorized(req) || req->content_len)
        return status_reply(req, 403);
    random_hex(ws_ticket, 16);
    ticket_expiry = now_ms() + 10000;
    char cookie[112];
    snprintf(cookie, sizeof(cookie), "PultWS=%s; Path=/ws; HttpOnly; SameSite=Strict; Max-Age=10", ws_ticket);
    httpd_resp_set_hdr(req, "Set-Cookie", cookie);
    return status_reply(req, 200);
}
static esp_err_t ws_pre_handshake(httpd_req_t *req) {
    if (!browser_origin(req) || !ticket_expiry || now_ms() >= ticket_expiry) return ESP_FAIL;
    char cookie[192], expected[40];
    if (httpd_req_get_hdr_value_str(req, "Cookie", cookie, sizeof(cookie)) != ESP_OK) return ESP_FAIL;
    snprintf(expected, sizeof(expected), "PultWS=%s", ws_ticket);
    bool valid = false;
    char *save = NULL;
    for (char *part = strtok_r(cookie, ";", &save); part; part = strtok_r(NULL, ";", &save)) {
        while (*part == ' ') ++part;
        if (strlen(part) != strlen(expected)) continue;
        unsigned diff = 0;
        for (size_t j=0; j<strlen(expected); ++j) diff |= (unsigned char)part[j] ^ (unsigned char)expected[j];
        if (!diff) valid = true;
    }
    if (!valid) return ESP_FAIL;
    ticket_expiry = 0;
    memset(ws_ticket, 0, sizeof(ws_ticket));
    return ESP_OK;
}
static esp_err_t ws_input(httpd_req_t *req) {
    if (req->method == HTTP_GET) return ESP_OK;
    httpd_ws_frame_t frame = {0};
    if (httpd_ws_recv_frame(req, &frame, 0) != ESP_OK ||
        frame.type != HTTPD_WS_TYPE_BINARY || !frame.final || frame.len != 8) return ESP_FAIL;
    uint8_t input[8];
    frame.payload = input;
    if (httpd_ws_recv_frame(req, &frame, sizeof(input)) != ESP_OK) return ESP_FAIL;
    uint64_t result = dispatch_input(input);
    if (!result) return ESP_FAIL;
    uint8_t reply[2] = {(uint8_t)result, (uint8_t)(result >> 8)};
    httpd_ws_frame_t response = {.final=true, .type=HTTPD_WS_TYPE_BINARY, .payload=reply, .len=sizeof(reply)};
    return httpd_ws_send_frame(req, &response);
}
static esp_err_t low_latency_socket(httpd_handle_t server, int fd) {
    (void)server;
    int enabled=1;
    // Small HID replies should not wait for Nagle coalescing on a TCP connection.
    (void)setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &enabled, sizeof(enabled));
    return ESP_OK;
}
static bool start_server(void) {
    httpd_config_t config = HTTPD_DEFAULT_CONFIG();
    config.max_uri_handlers = 22;
    config.core_id = 0;
    config.lru_purge_enable = true;
    config.open_fn = low_latency_socket;
    config.recv_wait_timeout = 3;
    config.send_wait_timeout = 3;
    httpd_handle_t server = NULL;
    if (httpd_start(&server, &config) != ESP_OK) return false;
    const httpd_uri_t root = {.uri="/", .method=HTTP_GET, .handler=root_get};
    const httpd_uri_t status = {.uri="/status", .method=HTTP_GET, .handler=status_get};
    const httpd_uri_t input = {.uri="/input", .method=HTTP_POST, .handler=input_post};
    const httpd_uri_t ticket = {.uri="/ws-ticket", .method=HTTP_POST, .handler=ws_ticket_post};
    const httpd_uri_t ws = {.uri="/ws", .method=HTTP_GET, .handler=ws_input, .is_websocket=true, .ws_pre_handshake_cb=ws_pre_handshake};
    const httpd_uri_t board = {.uri="/board.webp", .method=HTTP_GET, .handler=artwork};
    const httpd_uri_t icons = {.uri="/icons.webp", .method=HTTP_GET, .handler=artwork};
    if (httpd_register_uri_handler(server, &board) == ESP_OK &&
        httpd_register_uri_handler(server, &icons) == ESP_OK &&
        httpd_register_uri_handler(server, &ticket) == ESP_OK &&
        httpd_register_uri_handler(server, &ws) == ESP_OK &&
        httpd_register_uri_handler(server, &root) == ESP_OK &&
        httpd_register_uri_handler(server, &status) == ESP_OK &&
        httpd_register_uri_handler(server, &input) == ESP_OK &&
        pult_native_storage_routes(server) && pult_native_ram_routes(server) && pult_native_ota_routes(server)) return true;
    httpd_stop(server); return false;
}
static void configure_power(void) {
    const esp_pm_config_t config = {.max_freq_mhz=240, .min_freq_mhz=80, .light_sleep_enable=false};
    if (esp_pm_lock_create(ESP_PM_CPU_FREQ_MAX, 0, "pult-hid", &cpu_lock) != ESP_OK) return;
    if (esp_pm_configure(&config) == ESP_OK) dfs_enabled = true;
    else { (void)esp_pm_lock_delete(cpu_lock); cpu_lock = NULL; }
}
void app_main(void) {
    configure_power();
    char ssid[24], password[64], pin[33], credential[40];
    unsigned char encoded[60];
    size_t encoded_length = 0;
    uint8_t mac[6];
#ifdef PULT_PRIVATE_LOGIN
    memcpy(password, PRIVATE_WIFI, sizeof(PRIVATE_WIFI));
    memcpy(pin, PRIVATE_PIN, sizeof(PRIVATE_PIN));
#else
    bootloader_random_enable();
    random_hex(password, 16); random_hex(pin, 16);
    bootloader_random_disable();
#endif
    if (esp_read_mac(mac, ESP_MAC_WIFI_SOFTAP) != ESP_OK) return;
    snprintf(ssid, sizeof(ssid), "Pult6-%02X%02X%02X", mac[3], mac[4], mac[5]);
    snprintf(credential, sizeof(credential), "pult:%s", pin);
    if (mbedtls_base64_encode(encoded, sizeof(encoded)-1, &encoded_length,
                              (const uint8_t *)credential, strlen(credential)) != 0) return;
    if (encoded_length >= sizeof(auth) - 6) return;
    memcpy(auth, "Basic ", 6);
    memcpy(auth + 6, encoded, encoded_length);
    auth[6 + encoded_length] = '\0';
    lock = xSemaphoreCreateMutex();
    if (!lock || !npp_hal_sdk_usb_start() ||
        !npp_hal_sdk_wifi_ap_start((uint8_t *)ssid, strlen(ssid), (uint8_t *)password, strlen(password), 1)) return;
    if (pult_native_file_worker_start()) {
        (void)pult_native_storage_start();
        (void)pult_native_ram_start();
    }
    #if PULT_ENABLE_BLE
    uint8_t token[16];
    for (unsigned i = 0; i < 16; ++i) {
        unsigned hi = pin[2*i] <= '9' ? (unsigned)(pin[2*i]-'0') : (unsigned)(pin[2*i]-'a'+10);
        unsigned lo = pin[2*i+1] <= '9' ? (unsigned)(pin[2*i+1]-'0') : (unsigned)(pin[2*i+1]-'a'+10);
        token[i] = (uint8_t)((hi << 4) | lo);
    }
    ble_started = npp_hal_sdk_ble_start(token, sizeof(token));
    memset(token, 0, sizeof(token));
    printf("PULT6_BLE %s\n", ble_started ? "mailbox enabled" : "unavailable");
    #endif
    temperature_sensor_config_t temp_config = TEMPERATURE_SENSOR_CONFIG_DEFAULT(10, 80);
    if (temperature_sensor_install(&temp_config, &temp_sensor) == ESP_OK) {
        if (temperature_sensor_enable(temp_sensor) != ESP_OK) {
            temperature_sensor_uninstall(temp_sensor); temp_sensor = NULL;
        }
    }
    for (unsigned i=1;i<=3;++i) pending[i]=true;
    hid_requests = xQueueCreate(1, sizeof(hid_job_t));
    hid_replies = xQueueCreate(1, sizeof(uint64_t));
    if (!hid_requests || !hid_replies) return;
    if (xTaskCreatePinnedToCore(hid_worker, "pult-hid", 4096, NULL, 6, &hid_task, 1) != pdPASS) return;
    if (!start_server()) return;
#ifndef PULT_PRIVATE_LOGIN
    // Physical UART only. USB-OTG uses the shared internal PHY.
    printf("PULT6_SETUP Wi-Fi=%s password=%s login=pult pin=%s address=http://192.168.4.1/\n",
           ssid, password, pin);
#endif
    memset(pin, 0, sizeof(pin)); memset(password, 0, sizeof(password)); memset(credential, 0, sizeof(credential));
}
static void hid_worker(void *arg) {
    (void)arg;
    for (;;) {
        if (xSemaphoreTake(lock, pdMS_TO_TICKS(2)) == pdTRUE) {
            if (!npp_hal_sdk_usb_mounted()) {
                initialized = false;
                for (unsigned i = 1; i <= 3; ++i) { pending[i] = true; pulsing[i] = false; }
            } else if (!npp_hal_sdk_usb_ready()) {
                // Endpoint backpressure is not a disconnect.
            } else if (!initialized) {
                // Initialize report IDs one by one; a busy endpoint cannot restart the sequence.
                for (unsigned i=1;i<=3;++i) if (pending[i]) { neutral_report(i); break; }
                initialized=!pending[1]&&!pending[2]&&!pending[3];
            } else {
                uint64_t stamp = now_ms();
                for (unsigned i = 1; i <= 3; ++i)
                    if (pending[i] && ((pulsing[i] && stamp >= release_at[i]) ||
                        (!pulsing[i] && npp_fw_native_release_due(stamp - last[i])))) { neutral_report(i); break; }
            }
            #ifdef PULT_PC_CHANNEL
            pc_service_locked();
            #endif
            #if PULT_ENABLE_BLE
            if (ble_started) {
                uint8_t packet[128];
                int64_t length = npp_hal_sdk_ble_take(packet, sizeof(packet));
                if (length == (int64_t)sizeof(request) && initialized && npp_hal_sdk_usb_ready()) {
                    (void)dispatch_input_locked(packet);
                }
            }
            #endif
            xSemaphoreGive(lock);
        }
        hid_job_t job;
        if (xQueueReceive(hid_requests, &job, pdMS_TO_TICKS(2)) == pdTRUE) {
            uint64_t result = 503;
            if (xSemaphoreTake(lock, pdMS_TO_TICKS(10)) == pdTRUE) {
                if (now_ms() < job.deadline_ms) result = dispatch_input_locked(job.bytes);
                else ++queue_timeouts; // Expired before dispatch; no HID action occurred.
                xSemaphoreGive(lock);
            }
            // Only one HTTP request is outstanding; overwrite not needed.
            (void)xQueueSend(hid_replies, &result, 0);
        }
    }
}
