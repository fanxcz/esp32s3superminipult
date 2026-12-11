/*
 * hid.c — USB HID keyboard/mouse/consumer через TinyUSB (ESP-IDF).
 * Отчёты: keyboard report_id=1, mouse=2, consumer=3.
 */
#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "esp_log.h"
#include "tinyusb.h"
#include "class/hid/hid_device.h"

#include "hid.h"

static const char *TAG = "hid";

/************* дескрипторы *************/

#define TUSB_DESC_TOTAL_LEN (TUD_CONFIG_DESC_LEN + CFG_TUD_HID * TUD_HID_DESC_LEN)

static const uint8_t hid_report_descriptor[] = {
    TUD_HID_REPORT_DESC_KEYBOARD(HID_REPORT_ID(HID_ITF_PROTOCOL_KEYBOARD)),   // id=1
    TUD_HID_REPORT_DESC_MOUSE  (HID_REPORT_ID(HID_ITF_PROTOCOL_MOUSE)),     // id=2
    TUD_HID_REPORT_DESC_CONSUMER(HID_REPORT_ID(3)),                          // id=3
};

static const char *hid_string_descriptor[] = {
    (char[]){0x09, 0x04},
    "PULT ESP32",
    "ESP32-S3 HID Remote",
    "PULT001",
    "HID Remote",
};

static const uint8_t hid_configuration_descriptor[] = {
    TUD_CONFIG_DESCRIPTOR(1, 1, 0, TUSB_DESC_TOTAL_LEN,
                          TUSB_DESC_CONFIG_ATT_REMOTE_WAKEUP, 100),
    TUD_HID_DESCRIPTOR(0, 4, false, sizeof(hid_report_descriptor), 0x81, 16, 10),
};

uint8_t const *tud_hid_descriptor_report_cb(uint8_t instance)
{
    (void)instance;
    return hid_report_descriptor;
}

uint16_t tud_hid_get_report_cb(uint8_t instance, uint8_t report_id,
                               hid_report_type_t report_type, uint8_t *buffer, uint16_t reqlen)
{
    (void)instance; (void)report_id; (void)report_type; (void)buffer; (void)reqlen;
    return 0;
}

void tud_hid_set_report_cb(uint8_t instance, uint8_t report_id,
                           hid_report_type_t report_type, uint8_t const *buffer, uint16_t bufsize)
{
    (void)instance; (void)report_id; (void)report_type; (void)buffer; (void)bufsize;
}

void tud_hid_report_complete_cb(uint8_t instance, uint8_t const *report,
                                uint16_t len)
{
    (void)instance; (void)report; (void)len;
}

/************* состояние клавиатуры *************/

#define KBD_REPORT_ID   HID_ITF_PROTOCOL_KEYBOARD   // 1
#define MOUSE_REPORT_ID HID_ITF_PROTOCOL_MOUSE      // 2
#define CONS_REPORT_ID  3

static uint8_t mod_bits;                 // HID modifier bitmask
static uint8_t keys_down[6];             // нажатые non-modifier клавиши
static int     nkeys;

static void kbd_send(void)
{
    if (!tud_mounted()) return;
    tud_hid_keyboard_report(KBD_REPORT_ID, mod_bits, keys_down);
}

static void mod_set(uint8_t bit, bool on)
{
    if (on) mod_bits |= bit; else mod_bits &= (uint8_t)~bit;
    kbd_send();
}

static void key_add(uint8_t usage)
{
    for (int i = 0; i < nkeys; i++) if (keys_down[i] == usage) return;
    if (nkeys < 6) keys_down[nkeys++] = usage;
    kbd_send();
}

static void key_del(uint8_t usage)
{
    for (int i = 0; i < nkeys; i++) {
        if (keys_down[i] == usage) {
            memmove(&keys_down[i], &keys_down[i + 1], (size_t)(nkeys - i - 1));
            nkeys--;
            kbd_send();
            return;
        }
    }
}

void hid_release_all(void)
{
    mod_bits = 0;
    nkeys = 0;
    memset(keys_down, 0, sizeof(keys_down));
    kbd_send();
}

void hid_down(uint8_t usage, bool shift)
{
    if (usage >= 0xE0 && usage <= 0xE7) {           // модификаторы как клавиши
        static const uint8_t modmap[8] = {0x01,0x04,0x02,0x40,0x08,0x10,0x20,0x80};
        mod_set(modmap[usage - 0xE0], true);
        return;
    }
    if (shift) mod_set(0x02, true);                 // LEFT_SHIFT
    key_add(usage);
}

void hid_up(uint8_t usage, bool shift)
{
    if (usage >= 0xE0 && usage <= 0xE7) {
        static const uint8_t modmap[8] = {0x01,0x04,0x02,0x40,0x08,0x10,0x20,0x80};
        mod_set(modmap[usage - 0xE0], false);
        return;
    }
    key_del(usage);
    if (shift) mod_set(0x02, false);
}

void hid_tap(uint8_t usage, bool shift)
{
    hid_down(usage, shift);
    esp_rom_delay_us(20000);
    hid_up(usage, shift);
    esp_rom_delay_us(8000);
}

/************* мышь *************/

void hid_mouse_move(int16_t dx, int16_t dy)
{
    if (!tud_mounted()) return;
    while (dx || dy) {
        int8_t sx = dx > 127 ? 127 : (dx < -127 ? -127 : (int8_t)dx);
        int8_t sy = dy > 127 ? 127 : (dy < -127 ? -127 : (int8_t)dy);
        tud_hid_mouse_report(MOUSE_REPORT_ID, 0, sx, sy, 0, 0);
        dx -= sx; dy -= sy;
    }
}

void hid_mouse_down(uint8_t btn)  { if (tud_mounted()) tud_hid_mouse_report(MOUSE_REPORT_ID, btn, 0, 0, 0, 0); }
void hid_mouse_up(uint8_t btn)    { hid_mouse_down(0); (void)btn; }
void hid_mouse_click(uint8_t btn)
{
    hid_mouse_down(btn);
    esp_rom_delay_us(40000);
    hid_mouse_up(btn);
}
void hid_mouse_wheel(int8_t w)
{
    if (tud_mounted()) tud_hid_mouse_report(MOUSE_REPORT_ID, 0, 0, 0, w, 0);
}

/************* consumer (медиа) *************/

void hid_consumer(uint16_t usage)
{
    if (!tud_mounted()) return;
    uint8_t rep[2] = { usage & 0xFF, (usage >> 8) & 0xFF };
    tud_hid_report(CONS_REPORT_ID, rep, sizeof(rep));
    esp_rom_delay_us(30000);
    uint8_t rel[2] = {0, 0};
    tud_hid_report(CONS_REPORT_ID, rel, sizeof(rel));
}

/************* раскладка RU/EN (Alt+Shift) *************/

static bool layout_ru = false;

void hid_set_layout(bool ru)
{
    if (layout_ru == ru) return;
    if (!tud_mounted()) { layout_ru = ru; return; }
    // LEFT_ALT(0x80) + LEFT_SHIFT(0x02)
    mod_set(0x80 | 0x02, true);
    esp_rom_delay_us(60000);
    mod_set(0x80 | 0x02, false);
    layout_ru = ru;
    esp_rom_delay_us(150000);
}

bool hid_layout_ru(void) { return layout_ru; }

/************* инициализация *************/

void hid_init(void)
{
    const tinyusb_config_t tusb_cfg = {
        .device_descriptor = NULL,
        .string_descriptor = hid_string_descriptor,
        .string_descriptor_count = sizeof(hid_string_descriptor) / sizeof(hid_string_descriptor[0]),
        .external_phy = false,
#if TUD_OPT_HIGH_SPEED
        .fs_configuration_descriptor = hid_configuration_descriptor,
        .hs_configuration_descriptor = hid_configuration_descriptor,
        .qualifier_descriptor = NULL,
#else
        .configuration_descriptor = hid_configuration_descriptor,
#endif
    };
    esp_err_t err = tinyusb_driver_install(&tusb_cfg);
    if (err != ESP_OK) ESP_LOGE(TAG, "tinyusb_driver_install failed: %s", esp_err_to_name(err));
    else ESP_LOGI(TAG, "USB HID ready (kbd/mouse/consumer)");
}
