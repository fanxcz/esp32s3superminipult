#pragma once
#include "USBHID.h"
#include "HidPointer.h"

class RelativeMouse : public USBHIDDevice {
  // Register this device before USBHIDKeyboard. The shared interface must
  // use the report protocol for all devices and preserve each report ID.
  USBHID hid{HID_ITF_PROTOCOL_NONE};
  uint8_t buttons = 0;
  bool pendingSync = false;
  uint32_t delivered = 0, failures = 0;
  static constexpr uint8_t descriptor[] = {
    TUD_HID_REPORT_DESC_MOUSE(HID_REPORT_ID(HID_REPORT_ID_MOUSE))
  };

  bool send(uint8_t mask, int8_t x = 0, int8_t y = 0, int8_t wheel = 0, int8_t pan = 0) {
    // Match TinyUSB's full mouse descriptor, including the AC Pan field.
    const PultPointer::Report report{mask, x, y, wheel, pan};
    const uint32_t start = millis();
    while (!hid.ready() && millis() - start < 30) delay(1);
    // Do not retransmit relative motion after a completion timeout.
    if (!hid.ready() || !hid.SendReport(HID_REPORT_ID_MOUSE, &report, sizeof(report), 100)) {
      ++failures;
      return false;
    }
    ++delivered;
    return true;
  }

 public:
  RelativeMouse() { hid.addDevice(this, sizeof(descriptor)); }
  uint16_t _onGetDescriptor(uint8_t *dest) override {
    memcpy(dest, descriptor, sizeof(descriptor));
    return sizeof(descriptor);
  }
  void begin() { hid.begin(); }
  bool ready() { return hid.ready(); }
  uint32_t sentCount() const { return delivered; }
  uint32_t errorCount() const { return failures; }
  bool isPressed(uint8_t mask) const { return (buttons & mask) != 0; }

  bool move(int8_t x, int8_t y, int8_t wheel = 0) {
    const bool ok = send(buttons, x, y, wheel);
    if (ok) pendingSync = false;
    return ok;
  }

  bool pan(int8_t n){return send(buttons,0,0,0,n);}
  bool press(uint8_t mask) {
    const uint8_t next = buttons | mask;
    if (next == buttons && !pendingSync) return true;
    if (!send(next)) {
      pendingSync = true;
      return false;
    }
    buttons = next;
    pendingSync = false;
    return true;
  }

  bool release(uint8_t mask) {
    const uint8_t next = buttons & ~mask;
    if (next == buttons && !pendingSync) return true;
    buttons = next;
    pendingSync = !send(buttons);
    return !pendingSync;
  }

  void syncIfReady() {
    if (pendingSync && hid.ready() && send(buttons)) pendingSync = false;
  }

  bool click(uint8_t mask) {
    const bool held = isPressed(mask);
    if (held) {
      if (!release(mask)) return false;
      delay(18);
    }
    if (!press(mask)) return false;
    delay(24);
    if (!release(mask)) return false;
    if (!held) return true;
    delay(18);
    return press(mask);
  }
};
