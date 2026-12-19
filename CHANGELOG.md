# Changelog

## 6.0.0-dev.4 · 2026-12-19

Include the Windows desktop executable, report free space in every application slot and package identical firmware inputs with stable ZIP metadata.

## 6.0.0-dev.3 · 2026-12-19

Reject ambiguous flash probes and malformed input earlier. Release held controls on focus loss. Compact the desktop and web controls and remove the embedded bitmap atlas.

## 6.0.0-dev.2

- Remove the simulated device server, virtual Android endpoint and browser board.
- Verify every profile with the installer before packaging and compare downloaded assets before publishing.
- Pin one N++ revision for the SDK and compiler. See [installation and limitations](ci/release-6-dev.2.md).

## 6.0.0-dev.1 — development candidate

- Performance pass: 1 ms USB polling request, non-blocking 12 ms press/release, 8 ms client scheduling, explicit busy retries and desktop keep-alive.
- 2.5 MiB raw FAT Storage partition, PSRAM-only volatile file store, serialized asynchronous files, live disk capacity and input handler timing.
- Windows clean-install BAT, checked native bundles and explicit hardware-validation gate.


- Arduino-free Native ESP32-S3 firmware with N++ packet and HID policy.
- Five independently built USB, BLE, FAT, OTA and read-only MSC profiles.
- V6 Android screen, local Web controller and cross-platform Python client.
- Native ZIP flasher, verified double-read backup, SHA-256 audit and release workflow.
- Current EN/RU setup and architecture documentation.

This section records source changes; publication and hardware qualification remain pending. See [release notes](ci/release-6-dev.1.md) and [audit](ci/pult6-audit.md).

## 5.0.0-rc.1

Published portable firmware preview. See [release notes](ci/release-5-rc.1.md). Historical 4.x entries follow.

## 4.1.0

## Файлы с телефона на диск PULT

Обновите приложение и прошивку до 4.1.0. Для существующей платы с FULL или STORAGE используйте **Pult-Update-BLE-4.1.0.zip** и запустите **UPDATE-BLE.bat**. Скопируйте важные файлы и безопасно извлеките накопитель перед обновлением. Скрипт проверяет таблицу разделов и сохраняет разметку и диск.

1. В обычном режиме USB задайте PIN Wi-Fi через **Set-PIN.bat → PIN**. Если PIN уже задан, используйте его.
2. Выберите диск. Внутренний PULT доступен по умолчанию. Для microSD установите модуль и FAT-карту и переключитесь через **Disk-Mode.bat → SD** из проекта. По завершении безопасно извлеките диск с ПК, оставив плату подключённой по USB. В Проводнике используйте «Извлечь» для тома PULT.
3. Подключите телефон к Wi-Fi платы. Откройте **Режимы → Эфир и USB-накопитель → Отправить файлы на плату** или введите **http://192.168.4.1/files** в браузере. Вход — `pult` и текущий PIN. Загрузите файл.
4. Нажмите **Вернуть диск компьютеру**. Откройте PULT в Проводнике. Если ОС не показала диск снова, переподключите USB без BOOT.

Страница показывает свободное место и до 40 файлов в корне. Файл передаётся по Wi-Fi на тот диск, который выбран для USB. Работает с FAT12, FAT16 или FAT32 в зависимости от носителя, доступного места и формата. Внутренний STORAGE даёт около 2 МиБ под файлы. Существующий файл с таким же именем сохраняется. Используйте сеть платы в доверенном окружении.

### Пульт и панели

Приложение запоминает последнюю успешно подключённую плату BLE. Для смены есть **Выбрать другую плату BLE**. Прошивка отправляет отпускание HID при разрыве BLE или WebSocket.

В **Панелях** появились **Копия всех панелей** и **Восстановить всё**. Копия содержит три листа и макросы. [Редактор на ПК](https://fanxcz.github.io/esp32s3superminipult/panels.html) открывает тот же JSON, умеет менять порядок кнопок и предлагает наборы для OBS, слайдов, PDF, музыки и монтажа. Для OBS вручную назначьте F13–F18. Копия может содержать личный текст из команд.

### English

Use the update ZIP for existing FULL or STORAGE boards. Set a Wi-Fi PIN, eject PULT in the PC file manager and leave USB connected. Join the board network and open **http://192.168.4.1/files** using username `pult` and your PIN. Upload to the selected internal drive or microSD, then choose **Return drive to PC**. Open PULT in the PC file manager. Reconnect USB if the drive does not reappear. The app can remember the last working BLE board and back up all panel pages and macros. The browser editor works with the same backup file.

**The web installation ZIP is for clean installs and erases PULT files. Веб-установщик очищает диск.**

## 4.0.2

## Bluetooth and panel sharing / Bluetooth и перенос панелей

- Android reconnects when Bluetooth returns and reports which connection stage timed out. The APK works with firmware 4.0.1 in the existing Bluetooth mode.
- Export or import one page under **Modes → Panels**. Each file contains eight buttons. Macro references use local macros. Commands and labels may contain personal text.
- Protected Bluetooth uses encrypted BLE bonding with a six-digit passkey. This mode requires firmware 4.0.2 and a Wi-Fi PIN.

### Привязка телефона

1. Скопируйте важные файлы и извлеките диск PULT. Для работающей платы распакуйте **Pult-Update-BLE-4.0.2.zip** и запустите **UPDATE-BLE.bat**. Он проверяет существующую разметку FULL или STORAGE и обновляет её без форматирования. После прошивки переподключите USB без BOOT.
2. Установите **Pult-Android-4.0.2.apk**. В том же ZIP запустите **Set-PIN.bat** в обычном режиме USB. Если PIN ещё не задан, выберите **PIN**, задайте восемь цифр и дождитесь перезапуска.
3. Снова откройте **Set-PIN.bat**, выберите **BLE PAIR** и запомните шестизначный код с ПК. Плата перезапустится как **Pult Secure**. На телефоне нажмите **Плата → Связь → Bluetooth** и введите код в системном окне.
4. Команда **BLE PAIR** выдаёт новый код и удаляет старые привязки на плате. Перед повторной привязкой удалите **Pult Secure** в настройках Bluetooth телефона. **BLE OFF** отключает защищённый режим. С сохранённым PIN Bluetooth снова недоступен.

Чтобы перенести кнопки, откройте **Режимы → Панели**, выберите лист, нажмите **Экспорт листа** и сохраните файл. На другом телефоне нажмите **Импорт листа** и подтвердите замену восьми кнопок. Настройки связи и содержимое макросов не входят в файл. Текст в названиях и командах сохраняется.

### Pair a phone

Update using **UPDATE-BLE.bat** for an existing board. Eject PULT first. After the update, reconnect without BOOT. Run **Set-PIN.bat** in normal USB mode and set an eight-digit Wi-Fi PIN if needed. Run it again, select **BLE PAIR** and use the six-digit code shown on the PC to pair **Pult Secure** from **Board → Connection → Bluetooth**. Selecting **BLE PAIR** again rotates the code and clears old bonds on the board. Forget the device on the phone before pairing again.

**Pult-Web-4.0.2.zip is for clean installs. It erases PULT files. Веб-установщик очищает диск.**

## 4.0.1

## Bluetooth fix / Исправление Bluetooth

**Для работающей платы скачайте Pult-Update-BLE-4.0.1.zip.** Сохраните важные файлы и безопасно извлеките PULT. Распакуйте ZIP, запустите UPDATE-BLE.bat, зажмите BOOT, кратко нажмите RESET и отпустите BOOT. Укажите появившийся COM-порт. Программа проверяет разметку FULL или STORAGE и обновляет прошивку без форматирования диска. Полная резервная копия не создаётся.

Переподключите USB без BOOT, выключите и включите Bluetooth на телефоне. Установите Pult-Android-4.0.1.apk. В приложении откройте «Плата → Связь → Bluetooth». При включённом PIN BLE отключён. Без PIN управление доступно находящимся рядом клиентам. Используйте в доверенном окружении.

**For existing boards use Pult-Update-BLE-4.0.1.zip.** Save important files and eject PULT. Extract and run UPDATE-BLE.bat. Hold BOOT, tap RESET and release BOOT. Choose the download port. The updater checks the partition table and preserves the FULL or STORAGE drive. It does not create a full backup.

Reconnect without BOOT, restart Bluetooth and choose Board → Connection → Bluetooth. The firmware now creates the TX notification characteristic and restarts advertising after disconnect. Android distinguishes missing RX, TX, CCCD and local subscription errors. BLE remains disabled if a PIN is set.

**Pult-Web-4.0.1.zip is for clean installs only. Flashing through the web installer erases drive files. Веб-установщик очищает диск.**

## Android 4.0

**Android 8+ · ESP32-S3 SuperMini · Firmware 3.3**

Install **Pult-ESP32-v4.0.apk** over your previous release. No reflash needed for firmware 3.3.

- Redesigned home screen, shortcuts, three-step setup and Wi-Fi beacon discovery with address confirmation.
- Custom panels with action picker and three presets. Fast trackpad interval reduced from 10 to 8 ms. Duplicate stick samples are skipped.
- Settings export and import for appearance, gestures and gamepad. Private data, addresses, macros and panel commands are excluded.
- Six interface languages. German, Spanish, French and simplified Chinese are beta translations with some English fallback.

**Pult-Web.zip** includes the setup site and factory Wi-Fi QR. Extract and run START-WEB.bat on Windows. On Linux or macOS run `python3 -m http.server 8080 --bind 127.0.0.1` in the extracted folder and open http://127.0.0.1:8080 in desktop Chrome or Edge. Internet is required for ESP Web Tools. Both web flashing and **PULT-3.3-Direct.zip** perform clean STORAGE installation and **erase PULT files without backup**. Use only a 4 MiB ESP32-S3.

**Русский**

Обновите приложение файлом **Pult-ESP32-v4.0.apk**. Прошивку 3.3 менять не нужно.

На главном экране появились быстрые переходы и обучение. Поиск платы работает в её сети Wi-Fi. Добавлены шаблоны панелей, выбор действий, экспорт и импорт настроек, четыре языка в тестовом режиме. Уменьшен интервал отправки движений и исключены повторные координаты стиков.

Чтобы открыть сайт локально, распакуйте **Pult-Web.zip** и запустите **START-WEB.bat**. Для установки через браузер нужны интернет и Chrome или Edge на компьютере. **Оба способа чистой установки STORAGE удаляют файлы PULT без резервной копии.** Используйте только ESP32-S3 с 4 МиБ Flash.

## Android 3.6

**Android 8+ · ESP32-S3 SuperMini · Firmware 3.3**

Install **Pult-ESP32-v3.6.apk** to update your phone. No firmware update is needed for boards running 3.3. The optional **PULT-3.3-Direct.zip** installer erases the PULT drive without a backup.

- English is now the default for all phone languages except Russian.
- Android 13 and later support choosing English or Russian in system settings for Pult.
- The launcher and Quick Settings tile have localized names. Trackpad sensitivity now shows the multiplier in English.
- [English setup guide](https://github.com/fanxcz/esp32s3superminipult#readme) · [Инструкция на русском](https://github.com/fanxcz/esp32s3superminipult/blob/main/README.ru.md)

**Русский**

Установите **Pult-ESP32-v3.6.apk** поверх предыдущей версии. Для платы на прошивке 3.3 обновление не требуется. **ZIP очищает диск PULT без резервной копии.**

На русскоязычных телефонах сохраняется русский интерфейс. Для остальных языков по умолчанию используется английский. Начиная с Android 13 язык Пульта можно выбрать отдельно в системных настройках приложения.


## Earlier releases · English summary

- **3.5** introduced English labels, GitHub update checks, sequential gamepad buttons, a 20% dead zone and Y inversion.
- **3.4 / firmware 3.3** added screen sharing, charts, diagnostics, USB storage layouts, microSD support and Wi-Fi firmware updates in FULL mode. It also improved Wi-Fi command handling and gamepad input buffering.

## Архив изменений на русском

## Android 3.5
Для обновления телефона установите Pult-ESP32-v3.5.apk. Прошивка 3.3 остаётся прежней. ZIP нужен только для чистой установки STORAGE и удаляет файлы диска PULT.

В разделе «Режимы → Геймпад» добавлены последовательная нумерация кнопок, мёртвая зона и инверсия Y. Для игр без поддержки USB HID попробуйте режим WASD. XInput не поддерживается.

English UI follows the phone language. Install the APK to update Android. The optional STORAGE installer erases the PULT drive.

## Android 3.4 и ESP32-S3 3.3

- Исправлено чтение аргументов команд Wi-Fi. Сохранены быстрые нажатия кнопок геймпада в очереди.
- Добавлены экранный трекпад, NumPad, режим презентаций, панели макросов, датчики и USB HID-геймпад с альтернативным управлением WASD.
- Android передаёт изображение с согласия пользователя в браузер через выбранную сеть.
- Добавлены графики, экспорт диагностики и установка прошивки с телефона в режиме FULL.
- Поддерживаются диск FAT12, внешняя microSD, разметки FULL и STORAGE. Смена разметки требует USB.
- В Windows доступны установка с проверяемой резервной копией и отдельный установщик STORAGE без копирования.

## [1.3] — 2026-12-11

### Прошивка
- Веб-пульт в браузере: `http://192.168.4.1/remote` (трекпад + кнопки, без приложения)
- HTTP API: `GET /x?c=<cmd>` и `POST /x` — выполнение команд из браузера/скриптов
- AT-расписание команд (4 слота) + `settime` для часов платы
- Кириллица в `type`/`typed`: UTF-8 → ЙЦУКЕН, авто-переключение раскладки Alt+Shift
- Команда `layout ru|en|toggle`, `echo on|off`
- Оптимизация: WS-парсер на char-буферах без аллокаций, `strcmp` вместо String,
  echo в Serial выключен по умолчанию (защита от блокировки USB-CDC)

### Приложение
- Сплэш-скрин с логотипом, adaptive icon
- Темы: светлая/тёмная + акцентные цвета
- Вибрация-паттерны: тик / двойная ошибка / длинный PANIC
- Кнопка «Поделиться APK» (сохранение в Загрузки/PULT)
- Экспорт/импорт настроек, виджет, плитка QS, EN/RU локаль
- Оптимизация WsClient: мгновенная отправка без sleep-цикла, маскировка кадров на месте

## [1.2] — 2026-12-11

- Автопереключение WIFI↔BLE при обрыве (~24 с / ~45 с)
- Фразы озвучки (TTS через ПК), история команд (40)
- Веб-настройки сети на `192.168.4.1` + `setnet` (NVS)
- RSSI в STATS, SD-команды (sdinfo/sdls/sdcat/sdwrite)
- Фикс Wi-Fi: country RU, TX 19.5 dBm, редкий BLE- advertising
- Фикс boot-loop: partition scheme под 4 МБ flash (min_spiffs)

## [1.1] — 2026-12-11

- Макросы с именами, фразы-сниппеты, IP-профили
- Жесты 3 пальцами, landscape-фикс, плитка быстрых настроек
- TTS-озвучка WIN RU/EN, MAC `say`, Linux `spd-say`/`espeak`

## [1.0] — 2026-12-10

- Первый релиз: USB-HID клавиатура/мышь, Wi-Fi WS + BLE, трекпад, макросы
