# Pult 6 — development roadmap

Current source: 6.0.0-dev.1. [Native implementation](../firmware/native/README.md) · [Release audit](../ci/pult6-audit.md).

| Area | Implemented in source | Remaining |
|---|---|---|
| Compiler and SDK | Typed scalar/aggregate embedded C emission; GPIO, USB HID, Wi-Fi, BLE, FAT and OTA adapters | Independent machine backend, standalone vendor-free hardware SDK, qualification |
| Firmware | Binary v6 admission, HID policies, diagnostics and five profiles | Complete migration of remaining application logic, writable USB disk with exclusive ownership, hardware tests |
| Clients | Web, Android V6 Wi-Fi screen, desktop, local file/OTA controls | Native BLE/OTA Android flows, screen-sharing integration, signed APK, installers |
| Release | Exact-revision checks, ZIP validation, platform flasher builds, immutable prerelease publication | Passing all checks, physical test record, final stable version |

The earlier FULL/STORAGE and portable variants remain recovery paths, not interchangeable with Native. Stable 6.0.0 requires the acceptance criteria in the audit. No test is considered passed merely because its workflow exists.
