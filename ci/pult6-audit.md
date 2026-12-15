# Pult 6.0.0 — release gate

Status: development candidate; stable release blocked. The candidate artifact is not a GitHub Release until the separate publication job succeeds.

## Source and build audit

- N++ compiler and SDK are pinned independently by full SHA in firmware/native/pult.toml. The native workflow must use those same pins.
- Native profile matrix: USB, BLE, writable HTTP FAT, dual-slot OTA, read-only USB MSC. All five must compile and pass generated-C controller tests. Java and Python codec tests, screen viewer tests, and partition-label tests must pass.
- The release-audit job validates the flash map, image bounds, per-file SHA256, exact source revision, profile, and compiler/SDK identity of all five bundles. No hardware validation claim may be present.
- Legacy FULL/STORAGE and portable variants remain recovery paths and are not interchangeable with native profiles. Android 5.x APK still contains legacy firmware; V6 control is a separate development screen. Do not silently relabel the old embedded binary as 6.0.0.
- The new firmware's HTTP/Basic auth runs only on a private AP, without TLS. OTA digest is an integrity check, not a signature. BLE Just Works is not MITM-resistant. USB MSC is read-only, not a replacement for the writable legacy disk.

## Mandatory gates before merging or publishing a stable release

1. Latest exact-head CI success on both N++ and Pult PRs; no failed, queued, cancelled-only, or missing required checks. Build Android and desktop on all supported platforms; validate the five native images.
2. On physical ESP32-S3 SuperMini (4 MiB Flash, 2 MiB PSRAM), verify a full backup by two independent reads, boot each profile, USB mouse/keyboard/gamepad, neutral reports on disconnect, AP reconnect, BLE authentication, FAT integrity, USB read-only behavior, and OTA interrupted transfer, first-boot confirmation and rollback. Record the exact SHA and image digest for each test.
3. Complete remaining native functionality: writable USB mass storage with exclusive ownership, native Android BLE and firmware manager, screen-sharing integration, and outstanding application logic migration. Confirm compiler/SDK limitations in release notes.
4. Only then change the stable version metadata to 6.0.0, build a properly signed Android APK with explicit legacy/native firmware distinctions, produce platform packages and checksums, and merge reviewed PRs into main. Do not force-push or rewrite history.
5. Publish stable release only after verifying artifacts built from the merged SHA and recovery instructions. A development prerelease v6.0.0-dev.1 may be published from main only after the native matrix, host tests, artifact audit, Android/desktop/legacy checks and pinned N++ prerelease succeed; it must retain explicit hardware and client limitations. Stable publication remains blocked.

No test is marked passed by this document. It records acceptance criteria, not evidence that the hardware or latest builds passed.
