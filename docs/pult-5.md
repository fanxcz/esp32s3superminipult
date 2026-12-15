# Pult 5 development

Maintainer: [fanxcz](https://github.com/fanxcz).

## Firmware variants

| Build | Targets | Scope |
| --- | --- | --- |
| Full Arduino | ESP32-S3 | Existing HID, BLE, storage and Android protocol |
| Full N++ policy | ESP32-S3 | Same native hardware code, generated N++ input policies |
| Portable Arduino | ESP32, S2, S3, C3, C6 | Local browser remote with desktop serial companion |
| Portable N++ | ESP32, S2, S3, C3, C6 | N++ polling loop and input policies with native Arduino transport |

Install Arduino CLI, Espressif core 4.0.0 and WebSockets 2.7.2. Compile full S3 with
`python companion/build_full.py --engine arduino` or
`python companion/build_full.py --engine npp --npp /path/to/npp`.
For Portable, use `python companion/build_portable.py esp32s3 --engine arduino`
or `python companion/build_portable.py esp32s3 --engine npp --npp /path/to/npp`.

The N++ embedded backend is restricted to scalar types and native bindings.
Full independent N++ device drivers, BLE/USB HID and filesystem stacks are not implemented.
CI-built, checksum-verified binaries can be shared as prerelease candidates.
Promotion to a stable release also requires physical-board checks.

## Windows: ESP32-S3 SuperMini (4 MiB)

Run `build_all.bat all` from the repository root. This builds the current Arduino FULL-compatible app and Android 5.0.0 APK. Use `Flash-ESP32.bat`, enter ROM download mode (hold BOOT, tap RESET, release BOOT), choose the actual COM port and existing FULL/STORAGE layout. The script backs up and verifies flash before writing. Changing layout deletes the internal drive. Disconnect and reconnect without BOOT after flashing. Do not use the historical `firmware/prebuilt` images as 5.0.0.

## Desktop tools

Use Python 3.11+ on Windows, Linux or macOS and run `python companion/setup.py`
(or `python3` on Unix). This creates .pult-venv; use its Python executable in the following commands.

- Companion: `python companion/pult_portable.py COM3` (replace COM3 with the board port).
- Firmware manager: `python tools/flasher/pult_flasher.py list` and see its README.
- PC-to-phone screen sharing: `python companion/screen_share.py --bind 192.168.4.2`
  (replace with the private IPv4 address of your computer on the shared Wi-Fi network).
  Select SHARE, then open the printed secret URL on the phone. This is a read-only local browser stream.
  Linux requires a supported capture session, usually X11; macOS requires screen recording permission.
  No public bind, file upload or remote input is provided by this screen server. Local HTTP is not encrypted.

## Android and diagnostics

The existing Android app implements S3 FULL-layout OTA with PIN and BIN validation,
phone-to-browser screen sharing, monitor graphs for response time, temperature,
heap, signal, HID counts and packet gaps, and CSV export. STORAGE updates require USB.
The new desktop share does not require the Android APK.

## Release gate

- Host compiler and generated C policy tests pass.
- Arduino and N++ full S3 and all portable target builds succeed.
- Windows/Linux/macOS flasher packages build and pass validation tests.
- Test full S3 on an actual spare board: enumerate keyboard, mouse, gamepad and storage;
  verify horizontal, vertical and diagonal movement, button release and disconnect;
  check BLE, Wi-Fi, file transfer and FULL OTA with a recoverable backup.
- Test portable on each actual board and host OS before claiming support.
- Verify backup and restore, PC-to-phone sharing and device-specific flash images.
- Generate checksums and publish only verified release artifacts.
