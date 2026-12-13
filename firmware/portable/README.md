# Pult Portable

Pult Portable is an experimental firmware and desktop companion for four ESP32 chip families. It turns a phone browser into a trackpad and slide remote. The board receives commands over its Wi-Fi hotspot and sends a small set of input events over USB serial. The companion applies those events to the local computer.

This firmware is a separate build. It uses no PULT storage and exposes no USB HID devices, BLE link or Android-app protocol. For those features on ESP32-S3 SuperMini, use the [full Pult firmware](../../README.md). Keep your existing PULT installation and files backed up before testing the Portable build. Use a spare board if possible.

## Board profiles

| Target | Arduino profile | Computer connection |
| --- | --- | --- |
| ESP32-S3 | ESP32S3 Dev Module | Native USB Serial/JTAG connector |
| ESP32-S2 | ESP32S2 Dev Module | Native USB connector with USB CDC enabled |
| ESP32-C3 | ESP32C3 Dev Module | Native USB Serial/JTAG connector |
| ESP32 | ESP32 Dev Module | USB-to-UART adapter or a board with one built in |

These profiles assume a compatible dev module with at least 4 MiB flash. Check your board schematic for its USB connector, flash size and boot procedure. [Firmware build matrix](https://github.com/fanxcz/pultesp32s3/actions/workflows/portable.yml)

## Build and flash

1. Install Arduino CLI and the Espressif Arduino core version 4.0.0.
2. Run `python3 companion/build_portable.py esp32s3` from the repository root. Replace the chip name with the profile above as needed.
3. For flashing, open `firmware/portable/portable.ino` in Arduino IDE. Select the corresponding board and serial port. For S3 select **Hardware CDC and JTAG** and enable **USB CDC On Boot**. For S2 and C3 enable **USB CDC On Boot**. Use **Upload**, then restart the board. The command-line build puts its images in `dist/portable/<chip>`.

## Use the portable remote

On the computer install the companion dependencies and select the serial port explicitly.

```bash
python3 -m pip install -r companion/requirements.txt
python3 companion/pult_portable.py /dev/ttyUSB0
```

On Windows use `py -3` and a port like `COM5`. On macOS use the matching `/dev/cu.*` port and grant the terminal accessibility permission for input control. Linux desktop control requires an X11 session. Wayland input is outside this version's scope.

The companion prints the board's hotspot credentials and an eight-digit PIN. On the phone, join that hotspot, open **http://192.168.4.1/** and enter username `pult` and the displayed PIN. Use the trackpad or switch slides in the active computer window. Leave the companion open. Press Ctrl+C in its terminal to stop control.

Keep the hotspot credentials and PIN private. They are regenerated when the board restarts. The web page uses local HTTP. The companion accepts pointer movement, scrolling, clicks and three navigation keys. It stops accepting requests when the USB heartbeat expires.

## N++ integration

The firmware calls two functions from [policy.npp](policy.npp) to validate motion magnitudes and check the companion heartbeat. [policy.c](policy.c) is generated from that file and checked in so normal Arduino builds need only the Espressif toolchain.

```bash
npp emit-embedded-c firmware/portable/policy.npp > /tmp/pult-portable-policy.c
cp /tmp/pult-portable-policy.c firmware/portable/policy.c
```

The embedded C backend is in the [N++ repository](https://github.com/fanxcz/nplusplus). The [standalone firmware demo](https://github.com/fanxcz/nplusplus/tree/main/examples/esp32) provides an ESP-IDF example for the same chip families.
