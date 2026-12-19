# Pult 6 architecture and verification

[Overview](../README.md) · [Native setup](../firmware/native/README.md) · [Protocol source](../firmware/native/main/controller.npp)

## Native data flow

```mermaid
flowchart TD
    clients["Android, browser and desktop"] --> ap["WPA2 and authenticated HTTP"]
    ap --> packet["N++ packet validation"]
    ble["Optional BLE mailbox"] --> packet
    packet --> hid["Report packing and release timer"]
    hid --> usb["TinyUSB HID"]
    usb --> host["Host operating system"]
    ap --> storage["Profile-specific FAT or OTA routes"]
```

The optional BLE mailbox accepts a token plus the same eight-byte packet; its write acknowledgement does not certify report delivery. The browser has separate authenticated routes for diagnostics, FAT and OTA. The N++ compiler emits C and ESP-IDF compiles/links the application.

| Layer | Source |
|---|---|
| Protocol and policy | [controller.npp](../firmware/native/main/controller.npp) |
| HTTP, USB and device initialization | [hal.c](../firmware/native/main/hal.c) |
| HTTP FAT | [storage.c](../firmware/native/main/storage.c) |
| OTA | [ota.c](../firmware/native/main/ota.c) |
| Browser | [page.html](../firmware/native/main/page.html) |
| Android and desktop | [apk](../apk), [companion](../companion) |

## One input from browser to firmware

An application panel maps Ctrl+A to `{ "label": "A", "code": 4, "mod": 1 }`.
Saving that JSON only updates the browser. A click produces eight bytes:
`06 03 01 04 00 00 00 00` (protocol, operation, modifier, key, padding).
Trace `validateProfile` → `enqueue` → `send` in the page, then follow the
packet through the protocol and adapter links above.

An acknowledgement can be lost after the device acts. Replaying a key then
risks a duplicate. The client retries explicit busy responses, clears pending
input on ambiguous failure, and ignores stale replies after “Release all”.
The device also expires held reports independently of the browser.

Run the mobile-sized browser scenario with Python 3.12 from the repository root:

```sh
python -m pip install playwright
python -m playwright install chromium
python tests/panel_browser.py
```

The test loads the embedded page, persists a profile, checks the exact frame,
rejects a request and delays a reply across a release. All network I/O is
mocked. USB enumeration, radio reliability and end-to-end latency need a board.

## Flash layouts

The default USB and optional BLE variants use a single app. Storage uses a 2.5 MiB FAT partition and MSC a separate 1.75 MiB read-only FAT partition; OTA uses two 1.875 MiB app slots. Never mix them without verified backup. The MSC volume is deliberately immutable, avoiding concurrent host/HTTP writes.

## Trust boundaries

Private AP, per-boot credentials, HTTP Basic authorization and origin validation; no TLS. BLE Just Works is not MITM-resistant. OTA digest is integrity rather than publisher authentication. No remote reboot; operator confirms a new boot. USB serial and USB OTG share the PHY; use physical UART for setup credentials.

## Verification

The generated-C controller, Java and Python codec tests, image/partition audits, backup tests and release workflows are separate from physical USB/radio validation. See [release audit](../ci/pult6-audit.md). Historical 4.x design and measurements below describe the legacy firmware, not this Native target.

---

# Historical 4.x architecture

[Project overview](../README.md) · [Legacy user guide](guide.md)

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

The native file worker serializes transfers off the HTTP HID dispatcher. A capability-only PSRAM allocation supplies a bounded volatile RAM disk, while the N++ controller enforces frame and file admission. A scheduled release timer separates press acceptance from release completion.

## Controller integration check (Linux)

With sibling `npp` and `pultesp32s3` checkouts, from the Pult root:

```sh
cmake -S ../npp -B ../build-npp -G Ninja -DNPP_BUILD_TESTS=OFF -DNPP_USE_CLANG=OFF
cmake --build ../build-npp --target npp --parallel 2
sh ci/check-controller.sh ../build-npp/npp ../npp
```

This compiles the actual N++ controller to C, links a mock HAL and checks
report payloads, rejection paths, release timing, storage and OTA policy.
Native firmware CI uses the pinned compiler and SDK. The separate manually triggered
workflow runs this check on N++ main without changing release inputs.
Neither check establishes USB timing or validates a physical board.

## Native 6 panel interchange (development builds)

[Panel format and walkthrough](../panels/README.md) · [V2 fixture](../panels/studio.json).
Unlike legacy app backups, the V1/V2 interchange files are a single local
keyboard/media panel. The packet format stays at V6. Open/import never plays a
sequence; explicit presses use the existing bounded command path. Web drafts
are separate from active profiles. Desktop starts every import in preview mode.
Android opens a content URI via the system picker and retains only a bounded
local JSON copy, not permission to read the original file.
