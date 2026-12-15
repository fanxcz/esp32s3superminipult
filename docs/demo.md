# Pult hardware and verification

> The existing evidence below concerns legacy builds. For Native 6 use [the current audit](../ci/pult6-audit.md) and record profile-specific hardware results before making any device-performance claims.

**Author** · [fanxcz](https://github.com/fanxcz)

## Demonstration

1. Show the Android trackpad, move horizontally and vertically, and demonstrate a two-finger scroll.
2. On an idle Windows test computer open joy.cpl, select the controller and start the Android gamepad test. Check both sticks, buttons and neutral release. Record failures separately from host simulation.
3. Disconnect the phone while a control is held. Inspect the host state. The ordinary timeout is over 700 ms. A failed report now schedules a neutral retry after 50 ms, subject to loop latency.
4. Use a disposable file to demonstrate storage only after backing up the device. Do not change the layout for a live demo.

## What was tested

The host suite tests 63 command cases, BLE configuration, FAT12 file copies, Android input and settings, OTA rejection cases and screen streaming. It uses USB test doubles. tests/full_npp.cpp compares the same boundary cases in the default C++ policy and the N++-generated policy. The Android stick mapping clamps values before applying inversion or dead zones. These source changes are not in the existing prebuilt APK or recovery firmware. No physical gamepad compatibility claim is made.

## Enclosure

Run Blender 4.3 with the following command at the repository root.

```sh
blender -b --python-exit-code 1 -P hardware/case.py
```

The script generates a .blend file and two manifold STL parts in case-output/. Units are millimetres. Nominal PCB dimensions are 18 × 22.52 mm, based on a [SuperMini listing](https://www.otronic.nl/en/esp32-s3-super-mini-4mb-flash-and-2mb-psram). Measure your revision before printing. The design assumes no pin headers. Check the USB opening, rail clearance, antenna, button access and lid fit. The loose cover is removable. A physical fit test is pending.
