# Pult 6.0.0 — N++ Native Edition

Maintainer: fanxcz. Development only; no claim of complete native firmware.

## Stage 1 — Embedded SDK and compiler

- Signed 64-bit scalar support and generated-code tests: N++ feature/pult6-sdk.
- Allocation-free codec: CRC-16/CCITT-FALSE and bounded axis encoding.
- Remaining: typed buffers, structures, pointers, volatile MMIO, interrupt ABI, startup, persistent flash images, USB and networking SDK bindings, Studio integration and measured hardware tests.

## Stage 2 — N++ application firmware

- Native IDF Portable command recognition, authorization, signed axis parser and dispatch live in controller.npp.
- FULL N++ policy now computes bounded USB mouse report counts, interpolation and cumulative positions. Host tests exercise both policy engines and the actual generated C through the complete input simulator.
- Remaining: migrate FULL command dispatcher, USB HID, BLE, networking, storage ownership, FAT and OTA application logic. Native drivers may use explicit vendor FFI while the independent SDK is developed.
- Keep 5.0.0 Arduino FULL/STORAGE and its recovery binaries intact. Native IDF Portable cannot replace FULL on a production board.

## Stage 3 — clients, integration and release

- Report protocol and firmware engine to Android diagnostics; reject OTA before partition discovery; align limit with both FULL slots; do not claim success without image hash confirmation.
- Remaining: client feature negotiation, configurable gamepad, discovery/reconnect, desktop packages, Studio flashing and debugging, localization, benchmarks and actual-device testing.

## Release gate (not yet satisfied)

1. All CI checks pass for both pinned source commits and all declared targets.
2. Test full S3 HID (keyboard, mouse, four independent gamepad axes and release), BLE, Wi-Fi, file transfer, storage remount, FULL OTA, backup/restore and reset on physical hardware.
3. Test supported desktop OS and Android devices. Record board model, flash layout, versions, commit IDs, results and unresolved defects.
4. Verify the final firmware images fit both layouts. Build the APK from exactly that verified firmware and sign with the original private release key; compare the signing certificate with 4.1.0.
5. Publish version 6.0.0 only after all required features and tests are verified. Preserve historical releases, and include checksums and installation/recovery instructions.

No fabricated test evidence or relabeled 5.0.0 binaries should be released as 6.0.0.
