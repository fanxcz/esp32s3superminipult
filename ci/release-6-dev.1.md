# Pult 6.0.0-dev.1 — Stage 1: Performance and security

**Development prerelease, not a stable update.** ESP32-S3 SuperMini, 4 MiB Flash, 2 MiB expected PSRAM. No physical-board validation is claimed. Keep the existing 4.x/5.x recovery releases.

## What's new

- Independent Arduino-free ESP-IDF target using the N++ embedded C backend and pinned SDK. N++ handles packet validation, HID reports, capability flags and release policy. Hardware adapters remain C.
- USB mouse, keyboard and four-axis / 16-button gamepad; authenticated WPA2 local web controller; release of held reports on timeout.
- Experimental BLE mailbox; encrypted Just Works pairing plus a per-boot token. Android V6 presently uses Wi-Fi.
- Expanded 2.5 MiB raw HTTP FAT storage, dedicated volatile PSRAM file store, read-only USB mass storage, and dual-slot OTA profiles. These are separate images, not simultaneous features.
- OTA staging with SHA-256 integrity verification, explicit activation, bootloader rollback and operator confirmation. SHA-256 alone is not a signature.
- 1 ms requested USB polling, 12 ms scheduled press, 8 ms client scheduling, measured-on-board telemetry and an asynchronous file worker.
- Android V6 development UI, desktop Tk client, web controls, bounded macros, chip/heap/PSRAM/temperature diagnostics and local screen viewer improvements in source.
- Automated host codec tests and flash-map, digest and source-revision audit of the five firmware bundles.

## Assets

Five firmware ZIPs (USB, BLE, storage, OTA, MSC), SHA256SUMS.txt, candidate.json, and the development desktop client source bundle. The exact-main Android build contributes an unsigned 6.0.0-dev.1 APK. It is not installable without signing; the legacy embedded recovery image is not the native firmware. A clean-install Windows BAT verifies the published assets and requests high-speed USB flashing after double backup. Three exact-main Pult Flasher executables are attached (Windows, Linux and macOS); each accepts a validated native ZIP with a trusted SHA-256 and requires a double-read backup before writing. A signed APK and desktop client installers are not included.

## Important installation warnings

These images use different partition tables from legacy Pult. Do not flash them over existing data without a verified complete 4 MiB backup. The factory FAT/MSC images replace the corresponding storage. USB MSC is read-only. The OTA image requires the matching dual-slot profile. Follow firmware/native/README.md in this tag. Local HTTP is not TLS; use only the private AP. Physical UART setup credentials change on reboot.

## Validation scope

Publication requires main, all five native firmware matrix builds, host tests, exact-source artifact audit, Android/desktop/legacy/flasher checks, and the published N++ prerelease containing the pinned SDK. This still does not certify physical USB hardware, radio, rollback, or peripheral behavior. Remaining gates for stable v6.0.0 are tracked in ci/pult6-audit.md. No stable tag is implied.

The release job waits for the published N++ development prerelease for up to 30 minutes after its own checks pass. If this prerequisite is still unavailable, rerun the failed release job once N++ is published; no unverified artifact is promoted.


Stage 1 includes binary WebSocket with a single-use browser ticket, compressed UI, CPU scaling 80–240 MHz without light sleep, a dedicated HID worker, bounded input queue, volatile RAM/Flash copy and host F8 latency probe. Measure-Pult-Latency.bat is available in the release and desktop source bundle. Stage 2 (v6.0.0-dev.2) must descend from this published candidate and pass all checks again. Neither candidate is a stable firmware.
