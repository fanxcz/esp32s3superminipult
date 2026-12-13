# Architecture and verification

[Project overview](../README.md) · [User guide](guide.md)

## Design decisions

| Problem | Implementation | Trade-off |
| --- | --- | --- |
| Send input from a phone without a host driver | Android sends commands over WebSocket or BLE. The ESP32-S3 emits native USB HID reports | The gamepad uses standard HID. Applications that require XInput need a separate compatibility solution |
| Reuse the same drive on a phone and computer | ESP32 presents USB Mass Storage to the PC. After host eject, the board mounts the volume for uploads and returns it to USB on request | One owner at a time prevents simultaneous writes. Some hosts may require a USB reconnect after the handoff |
| Store files in limited onboard flash | The internal volume is FAT12 on a sector abstraction. The firmware writes a new flash page before publishing its header | The choice of partition layout trades file space for a second firmware slot |
| Update a board without formatting its drive | The Windows updater reads and checks the partition table, then writes app data to the existing layout. FULL also updates the boot selector | A new partition layout needs a clean installation and a separate backup of user files |

## Where to start in the code

- [Firmware entry point](../firmware/esp32_hid/esp32_hid.ino) wires up USB, BLE, Wi-Fi, the command parser and the main loop.
- [Drive.h](../firmware/esp32_hid/Drive.h), [PocketDisk.h](../firmware/esp32_hid/PocketDisk.h) and [PhoneFiles.h](../firmware/esp32_hid/PhoneFiles.h) implement USB ownership, flash storage and the browser upload route.
- [Android entry point](../apk/src/com/esp/pult/MainActivity.java) connects the UI to the transport implementations and stores control panels.
- [Panel editor](../site/panels.html) reads and writes the same backup format as Android.

## Verification

| Area | Evidence |
| --- | --- |
| Android APK and transport logic | The build workflow compiles the app, verifies the published APK signature and runs protocol, queue, panel and OTA-related host tests |
| USB input and storage | Software tests cover mouse and gamepad reports, FAT12 images, remounts and interrupted flash-page writes. The Windows updater was also exercised with a mock flasher |
| UI and browser editor | Android screenshots were captured in an Android 9 emulator. Preset selection, button reordering, download and import were exercised in Chromium |
| Physical hardware | BLE connected on a real ESP32-S3 with 4.0.1. Physical verification of 4.1.0 file upload through to the remounted disk is pending |

For a hardware smoke test of 4.1.0, use a small sample document. Check trackpad and BLE reconnect, eject PULT, upload the document, return PULT to USB and open the document on the PC. Repeat with microSD if installed. Record the board, phone, host OS and versions alongside the result.

The board upload page uses HTTP with a Wi-Fi PIN. Use it on the local board network. See [connection and safety](guide.md#connect-your-phone).

## ESP-IDF USB limitation

The ESP-IDF implementation in `espidf/src/main.c` deliberately keeps native USB HID disabled while using USB Serial/JTAG for diagnostics. It is not a drop-in replacement for the Arduino firmware's combined USB HID/storage behavior. Hardware tests are required before enabling USB OTG and choosing a compatible console path.
