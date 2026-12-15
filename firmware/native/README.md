# Pult 6.0.0-dev — direct USB HID candidate

Independent Arduino-free target. N++ owns v6 frame parsing, validation, HID report packing and lease policy. The N++ Embedded SDK supplies TinyUSB, WPA2 AP and low-level C adapters through ESP-IDF 5.5.2. The existing serial companion and FULL/STORAGE variants remain unchanged.

Use the compiler and SDK commits in pult.toml. The compiler pin is the earlier tested aggregate backend; the SDK pin is separate because later compiler work is not verified. Set NPP_COMPILER and NPP_SDK_ROOT, activate IDF, run BUILD.bat or idf.py set-target esp32s3 / build. Do not flash an existing board without a verified complete backup. This target uses a different single-app partition layout. It is not a stable release or compatible with the legacy Android WebSocket protocol.

The USB interface is keyboard, mouse and four-axis / 16-button gamepad. Credentials are random per boot, printed on **physical UART** (3.3 V, board-specific wiring); USB-OTG uses the shared internal PHY, so USB Serial/JTAG cannot be assumed available. Connect to the private AP, open http://192.168.4.1/ and enter the UART credentials. Local HTTP only; do not expose it outside the private AP. Native clients use Basic authentication and X-Pult-Client: native-v6 without an Origin header. Browser clients require exact local Origin. No CORS. USB mounting and report behavior need hardware verification.

## Binary protocol 6

POST /input, application/octet-stream, exactly 8 bytes: version=6, opcode, six payload bytes.

| Opcode | Bytes 2..7 |
|---|---|
| 1 mouse | buttons (0..31), signed X, Y, wheel, pan, zero |
| 2 gamepad | signed X,Y,RX,RY, little-endian 16-bit buttons |
| 3 key tap | modifiers, HID usage 4..115, four zero bytes |
| 4 release | all zero |
| 5 click | button mask 1..31, five zero bytes |

Signed axes use two's complement -127..127; 0x80 rejected. Held reports expire after 700 ms and clients must renew active gamepad state. GET /status returns version, protocol, USB readiness, heap and PSRAM stats after authentication. All actions require a ready host. No OTA, mass storage, screen casting or BLE transport in this integrated target yet. Host C tests cover malformed packets, authorization, signed axes, dispatch, and expiry; CI builds the ESP32-S3 image.

## Clients

- Web: built into firmware at http://192.168.4.1/.
- Android: the existing app has a V6 development screen with trackpad, sensitivity, dual sticks, 16 buttons and presentation shortcuts. The legacy 5.x screen and version remain intact until the release gate.
- Windows / Linux / macOS: run `python companion/pult_native.py gui` (Python with Tk installed), or use `status` and `release` CLI commands. Credentials stay in process memory. The desktop tool is not packaged as an installer yet.

Java, Python and firmware C tests use the same binary vectors. The desktop GUI and Android UI still require end-to-end testing against a flashed board.
