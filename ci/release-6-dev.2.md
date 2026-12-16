# Pult 6.0.0-dev.2 — Stage 2: Custom Controls

Development prerelease, not a stable release. Stage 1 (v6.0.0-dev.1) must already be published from an earlier commit. The same five firmware profiles, exact-main build checks, checksums and pinned N++ SDK gate must pass again. Neither candidate certifies physical hardware; keep the existing recovery releases.

## Changes after Stage 1

- PowerPoint and Blender button panels, user-configurable OBS panel, and a custom panel editor in the web interface.
- Strict bounded JSON import/edit and export; one explicit key press per button. No code execution, remote fetch during import, background actions, stored credentials or automatic macro execution.
- Per-axis inversion, configurable dead zone and a unique permutation of all 16 gamepad buttons. Changes release held reports before applying. Settings are browser-local and optional; no PSRAM or Flash space reserved for configuration.
- CPU DFS 80–240 MHz and separate HID service inherited from Stage 1. Host latency probe and its Windows BAT included in the desktop source ZIP.
- Android candidate uses version code 61 and version name 6.0.0-dev.2; its interfaces remain compatible with protocol 6. The unsigned APK needs signing before installation.
- Clean-install Storage BAT pins v6.0.0-dev.2 and checks the published digest before any erase, with verified backup required by the flasher.

## Limitations

The profile editor is currently web-only. OBS hotkeys are assigned by the user; no assumed defaults. Voice and phone-motion control, native Android profile editing, compiler optimization and full debugger/profiler remain separate development tasks. Measure real latency and memory use on an actual ESP32-S3 before stable promotion. Local HTTP is not TLS. Use private WPA2 only. Factory Flash storage is replaced by a clean install; back up all data first.
