# Pult 6.0.0-dev.2

First Native 6 firmware candidate after the [controller preview](https://github.com/fanxcz/pultesp32s3/releases/tag/clients-6.0.0-dev.2). The earlier dev.1 firmware was never published. Keep your recovery copy. This prerelease is for ESP32-S3 with 4 MiB flash and has no physical validation.

[Installation and recovery](https://github.com/fanxcz/pultesp32s3/blob/v6.0.0-dev.2/firmware/native/README.md). Verify SHA256SUMS.txt before opening a package. Choose one profile only. The Android artifact is unsigned and requires signing before installation.

## Changes

- Remove simulated boards and the separate Android simulator connection. The offline web page only previews input.
- Check every firmware bundle with the same partition and image reader used during installation.
- PowerPoint and Blender button panels, user-configurable OBS panel, and a custom panel editor in the web interface.
- Strict bounded JSON import/edit and export; one explicit key press per button. No code execution, remote fetch during import, background actions, stored credentials or automatic macro execution.
- Per-axis inversion, configurable dead zone and a unique permutation of all 16 gamepad buttons. Changes release held reports before applying. Settings are browser-local and optional; no PSRAM or Flash space reserved for configuration.
- CPU DFS 80–240 MHz and separate HID service inherited from Stage 1. Host latency probe and its Windows BAT included in the desktop source ZIP.
- USB Consumer Control: volume, mute, transport and display brightness on supported hosts. Android adds precision, acceleration and multi-touch shortcuts.
- Android build 62 uses Native 6 for the launcher, widget and Quick Settings. [Signed controllers](https://github.com/fanxcz/pultesp32s3/releases/tag/pult-6-controllers) · The CI APK below is unsigned.
- Clean-install Storage BAT pins v6.0.0-dev.2 and checks the published digest before any erase, with verified backup required by the flasher.

## Limitations

OBS hotkeys are assigned by the user; no assumed defaults. Voice and phone-motion control, native Android profile editing, compiler optimization and full debugger/profiler remain separate development tasks. Measure real latency and memory use on an actual ESP32-S3 before stable promotion. Local HTTP is not TLS. Use private WPA2 only. Factory Flash storage is replaced by a clean install; back up all data first.
