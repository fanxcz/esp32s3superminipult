# Pult 5.0.0 RC 1

Maintainer [fanxcz](https://github.com/fanxcz).

This prerelease contains firmware candidates built for hardware validation.
It is not a production firmware update.

- Full ESP32-S3 builds with Arduino and with N++ input policies.
- Portable builds for ESP32, S2, S3, C3 and C6 in both policy modes.
- Stick bounds and neutral HID report retries.
- Device-specific firmware manifests and SHA-256 checksums.

- **CI:** [firmware builds and policy tests](https://github.com/fanxcz/pultesp32s3/actions/runs/49299734344).
- **Host simulation:** keyboard press/release, mouse motion, four independent
  gamepad axes, diagonal and neutral-report retry.
- **Physical checks:** pending on candidate firmware. See the [hardware test guide](https://github.com/fanxcz/pultesp32s3/blob/main/docs/pult-5.md).

Check ZIPs with [SHA256SUMS.txt](https://github.com/fanxcz/pultesp32s3/releases/download/v5.0.0-rc.1/SHA256SUMS.txt).
Recovery assets stay on their original releases: [Arduino firmware](https://github.com/fanxcz/pultesp32s3/releases/download/v4.0/Pult-Firmware-4.0-Direct.zip)
and [signed Android 4.1.0 APK](https://github.com/fanxcz/pultesp32s3/releases/download/v4.1.0/Pult-Android-4.1.0.apk).
No new signed APK is included.
