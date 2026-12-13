/*
 * main.c — PULT ESP32 (ESP-IDF)
 * USB HID keyboard/mouse/consumer + Wi-Fi AP + HTTP + WS + serial + AT.
 */
#include <string.h>
#include <unistd.h>
#include <fcntl.h>

#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "esp_log.h"
#include "esp_system.h"
#include "nvs_flash.h"
#include "driver/usb_serial_jtag.h"

#include "hid.h"
#include "net.h"

void ws_server_start(void);
void cmd_handle(char *line);
const char *cmd_reply(void);
void cmd_reply_clear(void);
void cmd_restore_time(void);
void cmd_check_schedule(void);

static const char *TAG = "pult";

// ---------------------------------------------------------------- serial (USB-Serial/JTAG)

static void serial_cmd_task(void *arg)
{
    // драйвер usb_serial_jtag уже установлен консолью (USB_SERIAL_JTAG)
    static char buf[600];
    size_t len = 0;
    uint8_t c;
    for (;;) {
        int r = usb_serial_jtag_read_bytes(&c, 1, pdMS_TO_TICKS(50));
        if (r <= 0) continue;
        if (c == '\n' || c == '\r') {
            if (len) {
                buf[len] = 0;
                cmd_reply_clear();
                cmd_handle(buf);
                const char *rep = cmd_reply();
                if (rep && *rep) usb_serial_jtag_write_bytes((const uint8_t *)rep, strlen(rep), pdMS_TO_TICKS(100));
                usb_serial_jtag_write_bytes((const uint8_t *)"\r\n", 2, pdMS_TO_TICKS(100));
                len = 0;
            }
        } else if (len < sizeof(buf) - 1) {
            buf[len++] = (char)c;
        }
    }
}

// ---------------------------------------------------------------- tasks

static void sched_task(void *arg)
{
    for (;;) {
        cmd_check_schedule();
        vTaskDelay(pdMS_TO_TICKS(500));
    }
}

// ---------------------------------------------------------------- main

void app_main(void)
{
    esp_err_t err = nvs_flash_init();
    if (err == ESP_ERR_NVS_NO_FREE_PAGES || err == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        nvs_flash_erase();
        err = nvs_flash_init();
    }
    ESP_ERROR_CHECK(err);
    ESP_LOGI(TAG, "nvs ok");

    net_init();
    ws_server_start();
    cmd_restore_time();
    // hid_init();  // HID временно выключен: USB-OTG гасит USB-JTAG и плата становится невидимой
    ESP_LOGW(TAG, "ESP-IDF variant uses USB Serial/JTAG; USB HID is disabled");

    xTaskCreate(serial_cmd_task, "serial", 4096, NULL, 4, NULL);
    xTaskCreate(sched_task, "sched", 3072, NULL, 3, NULL);

    ESP_LOGI(TAG, "PULT ESP32-IDF running");

    for (;;) {
        vTaskDelay(pdMS_TO_TICKS(100));
    }
}
