# Pult 6.0.0-dev.1 — Native Edition

**Development prerelease, not a stable update.** ESP32-S3 SuperMini, 4 MiB Flash, 2 MiB expected PSRAM. No physical-board validation is claimed. Keep the existing 4.x/5.x recovery releases.

## What's new

- Independent Arduino-free ESP-IDF target using the N++ embedded C backend and pinned SDK. N++ handles packet validation, HID reports, capability flags and release policy. Hardware adapters remain C.
- USB mouse, keyboard and four-axis / 16-button gamepad; authenticated WPA2 local web controller; release of held reports on timeout.
- Experimental BLE mailbox; encrypted Just Works pairing plus a per-boot token. Android V6 presently uses Wi-Fi.
- Dedicated writable HTTP FAT storage, read-only USB mass storage, and dual-slot OTA profiles. These are separate images, not simultaneous features.
- OTA staging with SHA-256 integrity verification, explicit activation, bootloader rollback and operator confirmation. SHA-256 alone is not a signature.
- Android V6 development UI, desktop Tk client, web controls, bounded macros, chip/heap/PSRAM/temperature diagnostics and local screen viewer improvements in source.
- Automated host codec tests and flash-map, digest and source-revision audit of the five firmware bundles.

## Assets

Five firmware ZIPs (USB, BLE, storage, OTA, MSC), SHA256SUMS.txt, candidate.json, and the development desktop client source bundle. Android APK is not attached by this firmware release workflow; its independent Android build produces an unsigned development APK. A signed APK and desktop installers are not included.

## Important installation warnings

These images use different partition tables from legacy Pult. Do not flash them over existing data without a verified complete 4 MiB backup. The factory FAT/MSC images replace the corresponding storage. USB MSC is read-only. The OTA image requires the matching dual-slot profile. Follow firmware/native/README.md in this tag. Local HTTP is not TLS; use only the private AP. Physical UART setup credentials change on reboot.

## Validation scope

Publication requires all five native firmware matrix builds, host tests, and exact-source artifact audit to succeed. It does not certify the full N++ compiler or Android build matrix, USB hardware, radio, rollback, or peripheral behavior. Remaining gates for stable v6.0.0 are tracked in ci/pult6-audit.md. No stable tag or main-branch merge is implied.
