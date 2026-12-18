**English** · [Русский](README.ru.md)

# Pult 6 — Native Edition



[Download Panels Preview](https://github.com/fanxcz/pultesp32s3/releases/tag/pult-panels-1) · Try **Studio + Media** on Android or the desktop Panels tab without a board. Preview is on by default for panel buttons only. Connect and uncheck preview to send real input.

A phone-controlled USB HID device for ESP32-S3 SuperMini, with N++ application logic and an ESP-IDF hardware layer. Maintained by [fanxcz](https://github.com/fanxcz).

[![Native firmware](https://github.com/fanxcz/pultesp32s3/actions/workflows/native-v6.yml/badge.svg?branch=main)](https://github.com/fanxcz/pultesp32s3/actions/workflows/native-v6.yml)
[![Android](https://github.com/fanxcz/pultesp32s3/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/fanxcz/pultesp32s3/actions/workflows/build.yml)

[Releases](https://github.com/fanxcz/pultesp32s3/releases) · [Native setup](firmware/native/README.md) · [Installation (Russian)](docs/install-native.ru.md) · [Architecture](docs/architecture.md) · [N++ compiler](https://github.com/fanxcz/npp)

**[Download Native 6 controllers](https://github.com/fanxcz/pultesp32s3/releases/tag/pult-6-controllers)** · [Android APK](https://github.com/fanxcz/pultesp32s3/releases/download/pult-6-controllers/Pult-Android.apk) · [Windows x64](https://github.com/fanxcz/pultesp32s3/releases/download/pult-6-controllers/Pult-PC.exe) · [Linux / macOS](https://github.com/fanxcz/pultesp32s3/releases/download/pult-6-controllers/Pult-Desktop.zip)

On iPhone or iPad, join the board's Wi-Fi and open http://192.168.4.1/. Version 6.0.0-dev.2 is a development preview.

[V2 panel designer, Android, Desktop and N++ Studio (RU)](panels/README.md) · [Sample panel](panels/studio.json)

[Scope 02](https://fanxcz.github.io/npp/scope/) — Open GPIO NDJSON or a Pult JSON recording. HID traces use packet order because the export contains no timestamps.

[Android virtual board](companion/VIRTUAL.md) · [CoreForge](https://fanxcz.github.io/npp/coreforge/) — capture and replay Native V6 input without physical hardware.

## Virtual controller

Open the [virtual controller](https://fanxcz.github.io/pultesp32s3/simulator.html), press ← and look for `06 03 00 50 00 00 00 00`. Clear the log before recording a scenario. The JSON button exports the last 64 accepted packets in chronological order.

[Download the standalone HTML](site/simulator.html) for offline use. RESET clears RAM. Reloading clears both disks. In OTA mode, the model checks SHA-256. Activate, reset and confirm, or reset again to simulate rollback. No CPU, radio or USB emulation. Uploaded binaries never run.

[Signal Lab · controller.npp](https://github.com/fanxcz/npp#pult-traces) · `python ci/build_sim.py` · `node tests/sim_model.js`

## Try it without hardware

Open the downloaded `firmware/native/main/page.html` directly from disk.
Choose YouTube and press the first button to see `06 03 00 0e 00 00 00 00`.
File mode previews packets without a network or USB device. Edit button labels,
HID codes, modifiers and order, then save locally or export JSON to transfer
it to the board's browser origin. Paste the JSON in the editor and save.


From the repository root, run `node tests/test_panel_model.js` (Node 22+) and
`python tests/test_native_v6.py` (Python 3.12). The first tests the actual browser
mapping code; the second checks desktop protocol behavior.
[Follow one input through the stack](docs/architecture.md#one-input-from-browser-to-firmware)
or [run the browser regression](tests/panel_browser.py).

## What Native 6 contains

| Area | Implementation and scope |
|---|---|
| Input | USB keyboard, mouse, four-axis/16-button HID gamepad; 700 ms held-report expiry |
| Firmware | N++ protocol validation and report policies, generated C, ESP-IDF 5.5.2 adapters; no Arduino in this target |
| Connection | Private WPA2 access point, authenticated local HTTP, optional experimental BLE mailbox |
| Clients | Embedded Web interface, Android V6 Wi-Fi screen, Python/Tk desktop client |
| Storage | 2.5 MiB HTTP FAT partition in Storage profile; dedicated volatile PSRAM disk on all profiles when available; separate read-only USB MSC |
| Updates | Dual-slot OTA with SHA-256 integrity, explicit activation and confirmation |
| Diagnostics | Live Flash and RAM disk usage, input processing timing, heap, chip revision, uptime and internal temperature |
| Installation | Native ZIP validation, double-read backup, board identity checks and cross-platform flasher builds |

The firmware profiles are alternatives, not simultaneous features. Android uses Wi-Fi for Native V6; the BLE mailbox is not integrated into that client. Screen sharing is a separate, user-started desktop server. This is not a full remote desktop, writable Native MSC or fully independent hardware SDK.

## Select a profile

| Profile | Purpose |
|---|---|
| USB | Default HID + Web controller |
| BLE | HID + experimental BLE mailbox |
| Storage | Writable HTTP FAT, 2.5 MiB raw partition (filesystem overhead applies) |
| OTA | Two 1.875 MiB application slots |
| MSC | Read-only USB FAT image, 1.75 MiB |

Target: ESP32-S3, 4 MiB Flash, 2 MiB expected PSRAM. See the [native guide](firmware/native/README.md) for per-profile build options. Changing layouts may destroy files. Always make and verify a full backup first.

## Performance-focused candidate

- USB HID descriptor requests 1 ms polling instead of 5 ms; browser/Android/desktop input schedules at 8 ms instead of 35 ms.
- The N++ policy schedules a 12 ms press with a separate release service; the 700 ms held-state safety timeout remains.
- File transfer runs in a bounded worker, streaming FAT once per file and PSRAM directly without staging an extra file in internal RAM.
- The Storage profile reserves 1.375 MiB for application growth and 2.5 MiB for FAT (raw); PSRAM uses explicit allocation and gets a dedicated volatile file store.
- [Windows clean-install BAT](Flash-Pult6-Storage.bat) downloads only the published candidate, validates SHA-256, performs two matching backup reads, and offers high-speed flashing.
- [Performance and validation](docs/performance.md): design targets, previous measured binary size, CI budget, board-test procedure.

The timings above are configured intervals, **not measured end-to-end click latency**. RAM disk data disappears at reboot or power loss.

## Install and connect

1. Check [Releases](https://github.com/fanxcz/pultesp32s3/releases) for a published matching candidate and its SHA-256 list. If it is absent, use the [source build instructions](docs/install-native.ru.md); do not install an unrelated legacy image as V6.
2. Connect the board in ROM download mode and use the [Pult Flasher](tools/flasher/README.md) with the actual serial port and trusted ZIP digest. The flasher requires explicit confirmation before writing.
3. After boot, retrieve the generated WPA2 credentials and PIN through physical 3.3 V UART. USB OTG and USB Serial/JTAG share the internal PHY.
4. Join the board's private Wi-Fi and open http://192.168.4.1/ with login pult and the generated PIN. Do not expose local HTTP to the internet.
5. The desktop client can also be started from the checkout with Python/Tk: `python companion/pult_native.py gui`. Install the signed `Pult-Android.apk` from the controller kit. CI artifacts are unsigned.

## Source and verification

| Path | Contents |
|---|---|
| [firmware/native](firmware/native) | Native V6 profiles, N++ controller, hardware adapters and Web UI |
| [firmware/native/pult.toml](firmware/native/pult.toml) | Exact compiler/SDK revision and board metadata |
| [apk](apk) | Android source, V6 and recovery screens |
| [companion](companion) | Desktop client, packet codec and explicit screen viewer |
| [tools/flasher](tools/flasher) | Firmware installation and recovery tools |
| [tests](tests) | Host and client regression tests |
| [ci](ci) | Artifact audit, candidate metadata and release gates |

The [Native release audit](ci/pult6-audit.md) distinguishes host tests, builds and physical validation. [Actions](https://github.com/fanxcz/pultesp32s3/actions) shows live results; a build in the queue is not a passed test. [Changelog](CHANGELOG.md) · [Release notes](ci/release-6-dev.2.md) · [Roadmap](docs/pult-6.md).

## Legacy compatibility and recovery

Previous releases and their documentation remain available: [signed 4.1.0](https://github.com/fanxcz/pultesp32s3/releases/tag/v4.1.0), [5.0.0-rc.1](https://github.com/fanxcz/pultesp32s3/releases/tag/v5.0.0-rc.1), [legacy user guide](docs/guide.md), [portable firmware](firmware/portable/README.md), [Arduino-backed N++ variant](firmware/npp/README.md), [earlier IDF portable variant](firmware/npp-idf/README.md). The [legacy panel editor](site/panels.html) uses the older client protocol, not Native V6. Historical screenshots are not V6 screenshots.

[Report a defect](https://github.com/fanxcz/pultesp32s3/issues). Include the firmware profile, exact revision and reproducible steps; never attach private Flash backups or pairing credentials.
