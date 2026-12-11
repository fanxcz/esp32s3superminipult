#pragma once
#include <stdint.h>
#include <stdbool.h>
#include "freertos/FreeRTOS.h"

void hid_init(void);

// keyboard: usage ID (HID Usage Tables), shift = модификатор
void hid_tap(uint8_t usage, bool shift);
void hid_down(uint8_t usage, bool shift);
void hid_up(uint8_t usage, bool shift);
void hid_release_all(void);

// mouse: dx/dy в "клипах" -127..127
void hid_mouse_move(int16_t dx, int16_t dy);
void hid_mouse_down(uint8_t btn);   // 1=left 2=right 4=middle
void hid_mouse_up(uint8_t btn);
void hid_mouse_click(uint8_t btn);
void hid_mouse_wheel(int8_t w);

// consumer (media): usage 0xE9..0xEF, 0x230
void hid_consumer(uint16_t usage);

// раскладка RU/EN на хосте (Alt+Shift)
void hid_set_layout(bool ru);
bool hid_layout_ru(void);

// утилиты
int key_name_to_usage(const char *name);   // "ctrl"->0xE0, "a"->0x04, ... -1 если нет
void press_combo(const char *combo);        // "CTRL+C" / "WIN+L"
void type_text(const char *utf8, int delay_ms);
