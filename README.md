# Pult Native 6.0.0-dev.3

[Русский](README.ru.md) · [Releases](https://github.com/fanxcz/pultesp32s3/releases) · [Setup and recovery](firmware/native/README.md) · [Architecture](docs/architecture.md)

Use a phone or desktop to control a computer through an ESP32-S3 SuperMini. The board receives commands over a private wireless network and presents a USB keyboard, mouse, media controller and gamepad to the host. [N++](https://github.com/fanxcz/npp) handles packet validation, report construction and input timeouts.

**Development firmware for ESP32-S3 with 4 MiB flash.** Hardware validation is pending. Keep a verified full backup. Legacy FULL and STORAGE images use different partition tables and protocols.

## Try a command offline

Open [page.html](firmware/native/main/page.html) **from disk** or download Pult-Web.html from the release. Under Panels, select YouTube and press the first button. The packet preview should read `06 03 00 0e 00 00 00 00`. File mode sends no commands.

![Browser controls in offline mode](docs/web.png)

## Connect a board

1. Verify the SHA-256 digest of your chosen package. Use Pult Flasher to check the chip, flash size and MAC. Keep the two-read backup off the board.
2. Follow the [firmware guide](firmware/native/README.md) for one profile. Storage and MSC factory images replace the file volume. Only the OTA profile has two application slots.
3. Read the per-boot credentials over physical 3.3 V UART. Join the board's WPA2 network and open [192.168.4.1](http://192.168.4.1/). HTTP is unencrypted. Keep the network isolated.
4. For Android, sign the development APK locally. For desktop, install Python 3.10+ and Tk, then run `python companion/pult_native.py gui`. The [previous signed controllers](https://github.com/fanxcz/pultesp32s3/releases/tag/pult-6-controllers) remain available.

![Desktop client with input preview enabled](docs/desktop.png)

## Build and check

The [controller](firmware/native/main/controller.npp) is the source of the protocol logic. ESP-IDF 5.5.2 compiles the generated C with the hardware adapters. Use the same [pinned revision](firmware/native/pult.toml) of the compiler and SDK. With an N++ build in the adjacent checkout, run these checks from the repository root.

```sh
sh ci/check-controller.sh ../npp/build/npp ../npp
python3 firmware/native/test_native_bundle.py
python3 tests/test_native_v6.py
```

[Protocol and browser tests](docs/architecture.md) · [Panel format](panels/README.md) · [Changes](CHANGELOG.md)

Maintained by [fanxcz](https://github.com/fanxcz).
