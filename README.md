**English** · [Русский](README.ru.md)

# Pult for ESP32-S3 SuperMini

**Author** · [fanxcz](https://github.com/fanxcz) · [Hardware & verification](docs/demo.md)

**An Android remote and USB drive built around one ESP32-S3.** Plug the board into a computer and use your phone as a trackpad, keyboard, presentation clicker or gamepad. Send a presentation to the board over Wi-Fi, then open it on the computer from the PULT drive.

[Download 4.1.0](https://github.com/fanxcz/pultesp32s3/releases) · [Setup guide](docs/guide.md) · [Panel editor](site/panels.html) · [Builds and tests](https://github.com/fanxcz/pultesp32s3/actions/workflows/build.yml)

| Phone remote | Custom control panels |
| --- | --- |
| ![Android trackpad and shortcuts](docs/remote40.png) | ![Android control panel editor](docs/panels40.png) |

Android 9 emulator screenshots from 4.0. No board connected in these captures.

## What you can do

- **Present from a single board.** Copy a file from your phone onto PULT, open it on the computer and switch slides from Android.
- **Control a computer over Wi-Fi or Bluetooth LE.** Use the phone as a mouse, keyboard, media remote or standard USB HID gamepad.
- **Build a custom remote.** Arrange buttons, record macros and export all three pages with their macros. Edit the same backup on a computer with the browser-based panel editor.

## How it works

```mermaid
flowchart LR
    A["Android phone"] -->|"Wi-Fi or Bluetooth LE controls"| B["ESP32-S3 SuperMini"]
    A -->|"Wi-Fi file upload"| B
    B -->|"USB HID and mass storage"| C["Computer"]
```

The board exposes standard USB device interfaces. The phone never writes to the storage volume while the computer owns it. Eject PULT on the computer before uploading, then return it to USB from the upload page. [Design and verification](docs/architecture.md)

## Quick start

**Hardware:** an ESP32-S3 SuperMini with 4 MiB flash, a USB data cable, and a phone running Android 8 or later. A microSD module is optional.

1. For a new board, follow the [firmware installation guide](docs/guide.md#set-up-a-new-board). For an existing Pult board, use `UPDATE-BLE.bat` from the 4.1.0 USB updater to keep your storage layout.
2. Install [the signed Android APK](https://github.com/fanxcz/pultesp32s3/releases) and open **Board → Connection**. Choose Wi-Fi or Bluetooth LE.
3. Try the trackpad. To send a file, join the board Wi-Fi, set a Wi-Fi PIN, eject PULT on the computer and open [the board upload page](http://192.168.4.1/files).

| Layout | Space for files on an empty PULT drive | Firmware updates |
| --- | ---: | --- |
| STORAGE | About 2 MiB | USB |
| FULL | About 651.5 KiB | USB or Wi-Fi |

Changing layouts or using the clean web installer erases the drive. The release includes a separate updater for existing FULL and STORAGE boards. [Release files and instructions](https://github.com/fanxcz/pultesp32s3/releases)

## Pult Portable

[Pult Portable](firmware/portable/README.md) is a separate experimental mouse and slide remote for ESP32-S3, S2, C3 and classic ESP32. It uses a phone browser and a Windows, Linux (X11) or macOS companion over USB serial.

## Source code and checks

| Component | Source |
| --- | --- |
| ESP32 firmware (C++ / Arduino) | [firmware/esp32_hid](firmware/esp32_hid/) |
| Native Android app (Java) | [apk](apk/) |
| Project site and panel editor (HTML / JavaScript) | [site](site/) |
| Windows install and update scripts | [installer](installer/) · [build.ps1](build.ps1) |
| Host tests for USB reports, FAT12 and Android code | [tests](tests/) |

The Android build and automated tests run in GitHub Actions. Bluetooth was tested on a physical board in 4.0.1. The end-to-end file transfer and USB remount in 4.1.0 still need a hardware test. [Build instructions](docs/guide.md#updates-and-development)

[Changelog](CHANGELOG.md) · [Report a bug](https://github.com/fanxcz/pultesp32s3/issues/new?template=bug-en.yml) · [Suggest a feature](https://github.com/fanxcz/pultesp32s3/issues/new?template=feature-en.yml)

## Maintainer / Сопровождение

Maintained by [fanxcz](https://github.com/fanxcz). Firmware and Android release artifacts must be verified before installation. ESP-IDF in `espidf/` is experimental and currently does not enable USB HID; production users should follow the documented Arduino firmware path.

## N++ firmware variant

See [Pult N++](firmware/npp/README.md) for a separate experimental build generated from `.npp` application logic with an Arduino hardware adapter. The full Arduino S3 firmware is unchanged. The portable builds target ESP32, S2, S3, C3 and C6.

Full ESP32-S3 builds can also select the N++ policy engine via `python3 companion/build_full.py --engine npp --npp /path/to/npp`. The native drivers and application subsystems remain C++ while gamepad validation and input safety policies are compiled from `firmware/npp/full.npp`.

## Pult 5 development builds

See the [development guide](docs/pult-5.md) for both firmware engines, the cross-platform flash manager, desktop tools and physical-board release gates.

## Native N++ / ESP-IDF

[Experimental Arduino-free S3 portable firmware](firmware/npp-idf/README.md) with an N++ controller and ESP-IDF hardware adapter. Not a replacement for the existing HID/BLE/storage firmware.
