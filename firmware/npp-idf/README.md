# Pult N++ native ESP-IDF (experimental)

An independent Arduino-free ESP32-S3 firmware. The main loop, authorization
policy, timeout, signed coordinate parsing and command dispatch are compiled
from main/controller.npp. ESP-IDF's C hardware adapter provides USB Serial/JTAG,
WPA2 Wi-Fi AP and HTTP. The existing Arduino FULL and N++ hybrid builds remain
unchanged. This variant needs the desktop Portable companion; it does not yet
implement native USB HID, BLE, Android FULL protocol or mass storage.

Build with ESP-IDF 5.5.2 and N++ supporting emit-embedded-c:

    export NPP_COMPILER=/absolute/path/to/npp
    idf.py set-target esp32s3
    idf.py build

Do not install this on a working Pult board without a complete verified backup.
The partition scheme differs from FULL/STORAGE and a full IDF flash can
overwrite the storage layout. Use a spare S3. Run companion/pult_portable.py
with the selected serial port; it prints the per-boot random private Wi-Fi
credentials and browser login. The web interface is local HTTP, not encrypted
end-to-end. Requests require authentication, exact local Origin, and a live
desktop heartbeat. No remote shell or arbitrary text execution is exposed.

The N++ request parser is tested with a native C harness in CI. Hardware
validation is required before distributing this variant as a release.

## 6.0 development milestone

Command recognition, signed axis parsing, authorization policy and dispatch are now all implemented in `controller.npp`. The C adapter only exposes request bytes and sends validated actions. The native IDF build is still a portable companion variant, not the USB HID/BLE/storage replacement. Version 5.0.0 remains the supported recovery baseline.

The serial HELLO/PING state machine and HTTP request admission now run in N++ as well. The C adapter forwards bytes and performs I/O. Tests cover malformed/overlong control lines, authorization, body size, and serial output failure. These changes do not add direct USB HID to this variant.
