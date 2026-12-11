/**
 * PULT ESP32 — ESP-IDF порт (фундамент).
 *
 * Архитектура (FreeRTOS-задачи):
 *   - main       : инициализация NVS/Wi-Fi/BLE/USB, запуск задач
 *   - net_task   : Wi-Fi AP + HTTP(:80) + WebSocket(:8765) + UDP beacon(:8767)
 *   - cmd_task   : единый обработчик команд (тот же текстовый протокол, что и Arduino)
 *   - hid        : USB-CDC HID keyboard/mouse (TinyUSB / esp_tinyusb)
 *
 * Отличия от Arduino-версии:
 *   - нет String/динамической памяти в горячем пути — статические буферы
 *   - WS-сервер на ws transport IDF или esp_websocket_client (server side — свой фрейм-парсер)
 *   - BLE GATT — своя служба NUS (был Nordic UART)
 *   - NVS вместо Preferences, esp_timer вместо delay/millis
 */
#include <stdio.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "nvs_flash.h"
#include "esp_log.h"

static const char *TAG = "pult";

void app_main(void)
{
    /* NVS — настройки сети/расписания (аналог Preferences) */
    esp_err_t err = nvs_flash_init();
    if (err == ESP_ERR_NVS_NO_FREE_PAGES || err == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        nvs_flash_erase();
        err = nvs_flash_init();
    }
    ESP_ERROR_CHECK(err);

    /* TODO по мере переноса из esp32_hid.ino:
     *   net_init()      — Wi-Fi AP (SSID/PASS/канал из NVS, country RU, tx power)
     *   http_init()     — / /stats /x /save (esp_http_server)
     *   ws_init()       — WebSocket :8765 (свой фрейм-кодек, уже есть наработки)
     *   udp_beacon()    — UDP :8767 раз в секунду
     *   ble_init()      — NUS GATT service, Nordic UART UUIDs
     *   usb_hid_init()  — TinyUSB HID keyboard+mouse (esp_tinyusb)
     *   sched_task()    — AT-расписание (NVS "sched", проверка раз в минуту)
     *   sd_init()       — SPI SD (когда приедет модуль)
     *   cmd_handle()    — парсер команд: press/type/move/click/at/settime/layout...
     */

    ESP_LOGI(TAG, "PULT ESP32 — ESP-IDF skeleton. Перенос функций из Arduino-версии.");

    /* Главный цикл заменён на задачи: cmd_task + net_task крутятся вечно */
    for (;;) {
        vTaskDelay(pdMS_TO_TICKS(1000));
    }
}
