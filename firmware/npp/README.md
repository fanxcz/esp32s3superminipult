# Pult N++ firmware (experimental)

The N++ application in pult.npp controls the polling sequence, motion bounds and companion authorization timeout. The Arduino hardware adapter supplies Wi-Fi, HTTP, USB/UART serial and timing. This is a separate build, not a fully native ESP-IDF port or a replacement for the full S3 HID/storage firmware.

Build with Arduino CLI, Espressif core 4.0.0 and a host N++ compiler supporting emit-embedded-c:

```sh
python3 companion/build_portable.py esp32s3 --engine npp --npp /path/to/npp
```

The generated firmware goes to dist/npp/esp32s3. For the existing Arduino Portable version omit --engine npp. The full Arduino firmware remains under firmware/esp32_hid.

The build matrix covers five chip targets; physical USB, network and input behavior remain unverified. Use a spare board and back up the full flash before switching firmware families.
