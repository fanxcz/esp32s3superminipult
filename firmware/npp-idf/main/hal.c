/* ESP-IDF hardware adapter. No Arduino core or Arduino libraries. */
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "bootloader_random.h"
#include "driver/usb_serial_jtag.h"
#include "esp_event.h"
#include "esp_http_server.h"
#include "esp_mac.h"
#include "esp_netif.h"
#include "esp_random.h"
#include "esp_timer.h"
#include "esp_wifi.h"
#include "freertos/FreeRTOS.h"
#include "freertos/semphr.h"
#include "freertos/task.h"
#include "mbedtls/base64.h"
#include "nvs_flash.h"

void npp_fw_run(void);
uint64_t npp_fw_handle_request(bool authenticated, bool same_origin, bool connected,
                               uint64_t elapsed_ms);

extern const char page_html_start[] asm("_binary_page_html_start");

static char wifi_name[24], wifi_password[33], remote_pin[17], authorization[64];
static char request[19];
static size_t request_length;
static SemaphoreHandle_t serial_lock;
static portMUX_TYPE heartbeat_lock = portMUX_INITIALIZER_UNLOCKED;
static bool desktop_seen;
static uint64_t last_ping;

static const char *const action_names[] = {
    "", "move", "scroll", "left", "right", "next", "previous", "escape"
};

static bool serial_send(const char *text) {
    if (xSemaphoreTake(serial_lock, pdMS_TO_TICKS(100)) != pdTRUE) return false;
    size_t length = strlen(text);
    int sent = usb_serial_jtag_write_bytes(text, length, pdMS_TO_TICKS(100));
    xSemaphoreGive(serial_lock);
    return sent == (int)length;
}

static void send_setup(void) {
    char message[180];
    snprintf(message, sizeof(message),
             "PULT_SETUP Wi-Fi=%s password=%s login=pult pin=%s address=http://192.168.4.1/\n",
             wifi_name, wifi_password, remote_pin);
    serial_send(message);
}

static uint64_t now_ms(void) {
    return (uint64_t)esp_timer_get_time() / 1000;
}

void npp_hal_serial_poll(void) {
    static char line[12];
    static size_t length;
    static bool overflow;
    uint8_t bytes[64];
    int count = usb_serial_jtag_read_bytes(bytes, sizeof(bytes), 0);
    for (int i = 0; i < count; ++i) {
        uint8_t c = bytes[i];
        if (c == '\n') {
            line[length] = '\0';
            if (!overflow && strcmp(line, "HELLO") == 0) send_setup();
            if (!overflow && strcmp(line, "PING") == 0) {
                uint64_t stamp = now_ms();
                portENTER_CRITICAL(&heartbeat_lock);
                last_ping = stamp;
                desktop_seen = true;
                portEXIT_CRITICAL(&heartbeat_lock);
            }
            length = 0;
            overflow = false;
        } else if (c != '\r') {
            if (c == 0 || length >= sizeof(line) - 1) overflow = true;
            if (!overflow) line[length++] = (char)c;
        }
    }
}

void npp_hal_idle(void) { vTaskDelay(pdMS_TO_TICKS(5)); }
uint64_t npp_hal_request_length(void) { return request_length; }
uint64_t npp_hal_request_byte(uint64_t index) {
    return index < request_length ? (uint8_t)request[index] : 256;
}
uint64_t npp_hal_command_kind(void) {
    if (strncmp(request, "move ", 5) == 0) return 1;
    if (strncmp(request, "scroll ", 7) == 0) return 2;
    for (unsigned i = 3; i <= 7; ++i) {
        if (strcmp(request, action_names[i]) == 0) return i;
    }
    return 0;
}

bool npp_hal_emit_action(uint64_t kind, uint64_t x, uint64_t y) {
    if (kind < 1 || kind > 7 || x > 254 || y > 254) return false;
    char message[64];
    snprintf(message, sizeof(message), "PULT_INPUT %s %d %d\n",
             action_names[kind], (int)x - 127, (int)y - 127);
    return serial_send(message);
}

static bool header_matches(httpd_req_t *req, const char *name, const char *expected) {
    char value[96];
    if (httpd_req_get_hdr_value_str(req, name, value, sizeof(value)) != ESP_OK) return false;
    size_t n = strlen(expected);
    if (strlen(value) != n) return false;
    unsigned difference = 0;
    for (size_t i = 0; i < n; ++i) difference |= (unsigned char)value[i] ^ (unsigned char)expected[i];
    return difference == 0;
}

static esp_err_t root_get(httpd_req_t *req) {
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    if (!header_matches(req, "Authorization", authorization)) {
        httpd_resp_set_status(req, "401 Unauthorized");
        httpd_resp_set_hdr(req, "WWW-Authenticate", "Basic realm=\"Pult\"");
        return httpd_resp_sendstr(req, "Enter the credentials shown in the desktop companion.");
    }
    httpd_resp_set_type(req, "text/html; charset=utf-8");
    return httpd_resp_sendstr(req, page_html_start);
}

static esp_err_t action_post(httpd_req_t *req) {
    const bool authenticated = header_matches(req, "Authorization", authorization);
    const bool same_origin = header_matches(req, "Origin", "http://192.168.4.1");
    if (!authenticated || !same_origin) {
        httpd_resp_set_status(req, "403 Forbidden");
        return httpd_resp_sendstr(req, "Sign in on the private Pult Wi-Fi.");
    }
    if (req->content_len == 0 || req->content_len >= sizeof(request)) {
        return httpd_resp_send_err(req, HTTPD_400_BAD_REQUEST, "Invalid action length");
    }
    size_t length = 0;
    while (length < req->content_len) {
        int received = httpd_req_recv(req, request + length, req->content_len - length);
        if (received <= 0) return ESP_FAIL;
        length += (size_t)received;
    }
    if (memchr(request, 0, length)) return httpd_resp_send_err(req, HTTPD_400_BAD_REQUEST, "Invalid action");
    request[length] = 0;
    request_length = length;
    portENTER_CRITICAL(&heartbeat_lock);
    bool seen = desktop_seen;
    uint64_t stamp = last_ping;
    portEXIT_CRITICAL(&heartbeat_lock);
    uint64_t result = npp_fw_handle_request(authenticated, same_origin, seen, now_ms() - stamp);
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    if (result == 200) return httpd_resp_sendstr(req, "Sent");
    if (result == 409) {
        httpd_resp_set_status(req, "409 Conflict");
        return httpd_resp_sendstr(req, "Start the desktop companion.");
    }
    if (result == 503) {
        httpd_resp_set_status(req, "503 Service Unavailable");
        return httpd_resp_sendstr(req, "Serial output unavailable.");
    }
    return httpd_resp_send_err(req, HTTPD_400_BAD_REQUEST, "Invalid action");
}

static void random_hex(char *out, size_t count) {
    const char digits[] = "0123456789abcdef";
    uint8_t data[16];
    esp_fill_random(data, count);
    for (size_t i = 0; i < count; ++i) {
        out[i * 2] = digits[data[i] >> 4];
        out[i * 2 + 1] = digits[data[i] & 15];
    }
    out[count * 2] = 0;
}

bool npp_hal_start(void) {
    // Entropy source is enabled only before ADC/Wi-Fi initialization.
    bootloader_random_enable();
    random_hex(wifi_password, 16);
    random_hex(remote_pin, 8);
    bootloader_random_disable();
    uint8_t mac[6];
    if (esp_read_mac(mac, ESP_MAC_WIFI_SOFTAP) != ESP_OK) return false;
    snprintf(wifi_name, sizeof(wifi_name), "Pult-NPP-%02X%02X%02X", mac[3], mac[4], mac[5]);
    char credential[32];
    snprintf(credential, sizeof(credential), "pult:%s", remote_pin);
    unsigned char encoded[48];
    size_t encoded_length = 0;
    if (mbedtls_base64_encode(encoded, sizeof(encoded) - 1, &encoded_length,
                              (const unsigned char *)credential, strlen(credential)) != 0) return false;
    encoded[encoded_length] = 0;
    snprintf(authorization, sizeof(authorization), "Basic %s", (const char *)encoded);

    serial_lock = xSemaphoreCreateMutex();
    if (!serial_lock) return false;
    usb_serial_jtag_driver_config_t serial = USB_SERIAL_JTAG_DRIVER_CONFIG_DEFAULT();
    if (usb_serial_jtag_driver_install(&serial) != ESP_OK) return false;

    // Never erase existing NVS automatically if initialization fails.
    if (nvs_flash_init() != ESP_OK || esp_netif_init() != ESP_OK ||
        esp_event_loop_create_default() != ESP_OK) return false;
    if (!esp_netif_create_default_wifi_ap()) return false;
    wifi_init_config_t init = WIFI_INIT_CONFIG_DEFAULT();
    if (esp_wifi_init(&init) != ESP_OK) return false;
    wifi_config_t config = {0};
    memcpy(config.ap.ssid, wifi_name, strlen(wifi_name));
    config.ap.ssid_len = strlen(wifi_name);
    memcpy(config.ap.password, wifi_password, strlen(wifi_password));
    config.ap.channel = 1;
    config.ap.max_connection = 2;
    config.ap.authmode = WIFI_AUTH_WPA2_PSK;
    if (esp_wifi_set_mode(WIFI_MODE_AP) != ESP_OK ||
        esp_wifi_set_config(WIFI_IF_AP, &config) != ESP_OK || esp_wifi_start() != ESP_OK) return false;

    httpd_config_t server_config = HTTPD_DEFAULT_CONFIG();
    server_config.max_uri_handlers = 2;
    server_config.recv_wait_timeout = 3;
    server_config.send_wait_timeout = 3;
    httpd_handle_t server = NULL;
    if (httpd_start(&server, &server_config) != ESP_OK) return false;
    const httpd_uri_t root = {.uri = "/", .method = HTTP_GET, .handler = root_get};
    const httpd_uri_t action = {.uri = "/action", .method = HTTP_POST, .handler = action_post};
    if (httpd_register_uri_handler(server, &root) != ESP_OK ||
        httpd_register_uri_handler(server, &action) != ESP_OK) {
        httpd_stop(server);
        return false;
    }
    return true;
}

void app_main(void) { npp_fw_run(); }
