**English** · [Русский](README.ru.md) · [Report a bug](https://github.com/fanxcz/esp32s3superminipult/issues/new?template=bug-en.yml) · [Suggest a feature](https://github.com/fanxcz/esp32s3superminipult/issues/new?template=feature-en.yml)

# Pult 4.0 for ESP32-S3 SuperMini

**4.1.0** · [Phone to PULT file transfer, downloads and panel backup](https://github.com/fanxcz/esp32s3superminipult/releases/tag/v4.1.0) · [Panel editor](https://fanxcz.github.io/esp32s3superminipult/panels.html)

**[Setup website · QR codes and USB installer](https://fanxcz.github.io/esp32s3superminipult/)**

Use your Android phone as a wireless trackpad, keyboard, slide remote or gamepad. Plug the ESP32-S3 into your computer over USB. Your phone talks to the board over Wi-Fi or Bluetooth LE. The computer sees USB input devices and a small drive called **PULT**.

**[Download the Android 4.0.2 APK](https://github.com/fanxcz/esp32s3superminipult/releases/download/v4.0.2/Pult-Android-4.0.2.apk)** · [Release notes](https://github.com/fanxcz/esp32s3superminipult/releases/tag/v4.0.2) · [SHA-256 checksums](SHA256SUMS) · [Builds and tests](https://github.com/fanxcz/esp32s3superminipult/actions/workflows/build.yml)

**Missing BLE notification channel?** [Update existing boards to 4.0.2 without formatting](https://github.com/fanxcz/esp32s3superminipult/releases/download/v4.0.2/Pult-Update-BLE-4.0.2.zip). Save important files, eject PULT and run UPDATE-BLE.bat. Reconnect USB and toggle phone Bluetooth after flashing. An APK update alone cannot fix missing TX.

### Bluetooth and panels in 4.0.2

Use the Android update for reconnects and panel sharing. A page file contains eight buttons, with macro references resolved locally. Upgrade the board for protected pairing and set a Wi-Fi PIN before choosing BLE PAIR. [Setup steps](https://github.com/fanxcz/esp32s3superminipult/releases/tag/v4.0.2)

## EN / RU typing and seven shortcut panels

If Hello appears as Руддщ, use **Input → Fix swapped EN / RU once**. This sends Alt+Shift to the host without changing the board state. Delete the incorrect text and retry.

For automatic switching, extract [Pult-Input-4.0.zip](https://github.com/fanxcz/esp32s3superminipult/releases/download/v4.0/Pult-Input-4.0.zip), run Input-4.0.bat, leave it open and enable Windows sync under Input. Focus the PC editor and send Hello Мир 123. Use standard US and Russian keyboards with Caps Lock off. F23 and F24 are reserved until you close the helper. Supports single lines up to 512 characters via Send. Games and elevated windows may block switching.

[Browse 42 actions](https://fanxcz.github.io/esp32s3superminipult/Pult-Deck-4.0.html) · [Download HTML remote](https://github.com/fanxcz/esp32s3superminipult/releases/download/v4.0/Pult-Deck-4.0.html)

Open the downloaded file locally on the board network and enter the PIN if configured. If the browser blocks local connections, copy an action into Panels in the app. Shortcuts affect the active window. Assign F13–F18 in OBS hotkey settings first.

| First run | Home | Panel builder |
| --- | --- | --- |
| ![Setup](docs/intro40.png) | ![Shortcuts and trackpad](docs/remote40.png) | ![Custom buttons](docs/panels40.png) |

Android 9 emulator, board offline. Pult follows the phone language, with English fallback. Android 13+ lets you choose the app language. German, Spanish, French and simplified Chinese are beta translations. Some technical messages remain in English.

### What's new in 4.0

- Tap **?** for setup. Join the board network and use **Board → Find board** to listen for a UDP beacon for five seconds. Verify the address before connecting. Enter your PIN again after discovery.
- Open **Panels** and select a template for slides, browsing or editing. Confirm before replacing a page. Hold a tile to change its action, size or position.
- **Board → Settings backup** exports appearance, input and gamepad preferences. Import replaces these settings after confirmation. It excludes PINs, macros, custom buttons and network profiles.
- [Open the factory Wi-Fi QR](site/wifi.png) on another screen and scan it with your phone. If the password changed, connect manually.
- [Download Pult-Web-4.0.2.zip](https://github.com/fanxcz/esp32s3superminipult/releases/download/v4.0.2/Pult-Web-4.0.2.zip) and extract it. Run **START-WEB.bat** on Windows. On Linux or macOS run `python3 -m http.server 8080 --bind 127.0.0.1` inside the extracted folder and open http://127.0.0.1:8080 in desktop Chrome or Edge. The installer loads ESP Web Tools over the internet. **Flashing installs STORAGE and erases PULT files without backup.**

## Set up a new board

You need an ESP32-S3 SuperMini with **4 MiB flash**, a USB data cable connected to the native USB port, and a Windows PC for the included installers. Once set up, the board uses standard USB HID. The computer does not need a Pult desktop app.

[Download the project ZIP with both Windows installers](https://github.com/fanxcz/esp32s3superminipult/archive/refs/heads/main.zip) and extract it. Choose a layout before you flash.

| Layout | Space for files on an empty drive | Firmware updates | Run this file |
| --- | ---: | --- | --- |
| FULL | 651.5 KiB | USB or Wi-Fi, up to 1,600 KiB per app image | `Flash-FULL.bat` |
| STORAGE | 2 MiB | USB only | `Flash-STORAGE.bat` |

**Changing layouts erases the drive.** Copy your files to the PC and safely eject PULT first. Both scripts above save a backup. Keep the `backups` folder private because it may contain passwords and personal files.

1. Run the selected script. The first run downloads esptool.
2. Hold **BOOT**, tap **RESET**, then release **BOOT**. If there is no RESET button, reconnect USB while holding BOOT, then release it.
3. Select the COM port that appeared in download mode. Wait for all 16 backup blocks to pass verification. If prompted, repeat the button sequence on the same board. Type `ERASE` only when ready to change layouts.
4. After the write completes, reconnect USB without holding BOOT. If Windows offers to format PULT, cancel and check the drive status in the app.

**Optional clean install:** The separate [STORAGE installer](https://github.com/fanxcz/esp32s3superminipult/raw/refs/heads/main/artifacts/Pult-Firmware-4.0-Direct.zip) skips the backup and **erases all PULT files**. Extract it and run `START.bat`. Entering the COM port starts writing immediately.

## Connect your phone

1. With the board in normal USB mode, run `Set-PIN.bat` from the project ZIP. Select the port and `PIN`, then set eight digits. A PIN disables open Bluetooth. Use BLE PAIR on firmware 4.0.2 for protected Bluetooth. Without a PIN, nearby BLE clients or devices on the network may control your computer.
2. Join **ESP32-HID-AP** on the phone. The factory password is `12345678`. Stay connected when Android reports no internet. Existing boards may retain earlier settings.
3. Open [board settings](http://192.168.4.1/) and change the default Wi-Fi password. If prompted, sign in as `pult` with your PIN. Reconnect after changing the password.
4. In Pult, open **Board → Connection**. Use `192.168.4.1`, port `8765`, and your PIN. Open **Remote** and move one finger across the trackpad. You can also use the [browser remote](http://192.168.4.1/remote) on the board network.

Use a trusted local network. HTTP and WebSocket traffic is unencrypted. The PIN does not protect drive contents. Keep the board ports off the public internet.

## Everyday controls

- **Presentations.** Drag a file onto `Check-Presentation.bat` to check its size. System files can reduce free space. Copy the presentation to the host before editing. Use **Modes → Slides** to present.
- **Gamepad.** Open `joy.cpl` on Windows and select the controller properties. Close the game, then run **Modes → Gamepad → Test sticks and buttons**. Try **Sequential buttons 1–12** if the game maps buttons incorrectly. Enable the 20% dead zone for drift. The controller uses USB HID. Games requiring XInput may need the WASD keyboard mode, which sends repeated taps.
- **Screen sharing.** Under **Modes → Live and USB drive**, select a network and approve Android screen capture. Open the link in a browser on a device that can reach the phone. This shares the phone screen without audio. No ESP32 is required. Anyone with the link and network access can watch until you stop.
- **Diagnostics.** Open **Board → Charts** or **Debug** for latency, USB errors and CSV export. On Windows, center the pointer and run `Test-Mouse.bat` to check all four directions.
- **Optional microSD.** Disconnect power before wiring a 3.3 V SPI module. Use CS 10, MOSI 11, SCK 12 and MISO 13. Select `SD` in `Disk-Mode.bat`, eject the drive and reconnect the board. Select `INTERNAL` to switch back.

## Troubleshooting

| Symptom | Try this |
| --- | --- |
| No serial data | Repeat the BOOT sequence, recheck the COM port and use a data cable. The port can change in download mode. |
| Backup stops midway | Follow the retry prompt on the same board. ROM mode can take several minutes per block. |
| No Wi-Fi after flashing | Unplug and reconnect without BOOT. Check for a previously configured network name. |
| Viewer cannot connect | Use the same reachable network or private VPN. Guest networks may isolate clients. Select the network again after switching Wi-Fi. |
| App cannot check for updates | The board hotspot may have no internet. Try **Board → Connection → Check for updates** on an internet connection. |

## Updates and development

The app can check GitHub for [version information](updates.json) once a day when opened with internet access. Turn this off under **Board → Connection**. The check sends no PIN, board address or commands. You decide when to install an APK.

For **FULL** firmware updates, safely eject PULT, connect over Wi-Fi with a PIN and open **Board → Firmware**. Choose a trusted ESP32-S3 application image. Hold BOOT before sending and release it when progress starts. Keep power connected. STORAGE requires USB.

- Windows x64 builds require internet access and SDK license acceptance. Run `build_all.bat apk`, `build_all.bat firmware` or `build_all.bat all`. Output goes to `dist`. Local signing keys differ from the published APK key.
- Android sources live in [apk](apk/). The current Arduino firmware lives in [firmware/esp32_hid](firmware/esp32_hid/). The espidf and pio folders contain legacy implementations. Run `python installer/pack.py` to rebuild the clean installer.
- On Linux, install Python 3, g++, glibc 2.38+, mtools, JDK 17 and Android SDK 34. Set `ANDROID_HOME`, then run `bash tests/run.sh` and `bash ci/android.sh` with build tools 34.0.0. The CI APK is unsigned. Use the signed release APK on your phone.
- Automated tests model USB, storage and HTTP. Verify physical USB enumeration, game compatibility and firmware updates on real hardware.

[Changelog](CHANGELOG.md)
