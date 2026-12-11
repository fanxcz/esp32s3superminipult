# PULT ESP32

**Пульт управления ПК с телефона на ESP32-S3 SuperMini.**

Плата работает как USB-клавиатура + мышь (+ медиа-клавиши) для любого ПК —
на компьютере не нужно устанавливать ничего. Телефон отправляет команды
по Wi-Fi (WebSocket) или Bluetooth (BLE), либо прямо из браузера.

![platform](https://img.shields.io/badge/ESP32--S3-SuperMini-blue)
![app](https://img.shields.io/badge/Android-8.0%2B-green)
![license](https://img.shields.io/badge/license-MIT-lightgrey)

## Скриншоты

<p align="center">
  <img src="docs/app.png" width="280" alt="Приложение PULT">
  &nbsp;&nbsp;
  <img src="docs/web.png" width="640" alt="Веб-пульт">
</p>

*Приложение для Android (слева) и веб-пульт в браузере (справа) —
плату не нужно настраивать, всё работает из коробки.*

## Возможности

### Приложение (Android)

- Трекпад: ABS-режим, относительное движение, 3-пальцевые жесты
  (← ALT+TAB · → WIN+D · ↑ WIN+L · ↓ CTRL+SHIFT+ESC)
- Печать текста, включая **кириллицу** — авто-переключение раскладки RU/EN
- Макросы с именами, фразы-сниппеты, шаблоны команд
- Профили плат, экспорт/импорт настроек
- Дашборд: uptime, heap, температура, RSSI, канал, клиенты
- Автопереключение WIFI ↔ BLE при обрыве связи
- История команд, вибрация-паттерны (тик / ошибка / PANIC)
- Темы: тёмная/светлая + 4 акцентных цвета
- Языки интерфейса: RU / EN
- Плитка быстрых настроек, виджет на рабочий стол
- Кнопка «Поделиться APK» — сохраняет установщик в Загрузки

### Прошивка (ESP32-S3)

- Wi-Fi AP `ESP32-HID-AP` + BLE GATT параллельно
- WebSocket `:8765`, HTTP `:80`, UDP-маяк `:8767`
- **Веб-пульт в браузере**: `http://192.168.4.1/remote`
- HTTP API: `GET /x?c=<команда>` — любая команда из браузера/скриптов
- **AT-расписание**: до 4 команд по времени (`at 08:00 WIN+L`)
- Настройки сети через NVS: веб-форма или `setnet` — без перепрошивки
- Кириллица: `type`/`typed` понимают UTF-8, ЙЦУКЕН ↔ QWERTY
- SD-карта по SPI (CS=10 SCK=12 MOSI=11 MISO=13): `sdinfo sdls sdcat sdwrite`
- Watchdog 15 с, оптимизированный WS-парсер без динамической памяти

## Железо

| | |
|---|---|
| Плата | ESP32-S3 SuperMini, 4 МБ flash, 2 МБ PSRAM |
| Подключение | USB-C → ПК (плата = HID-устройство) |
| Опционально | microSD-модуль 3.3V SPI |

### Распиновка SD-модуля

| SD | SuperMini |
|---|---|
| VCC | 3V3 |
| GND | GND |
| CS | GP10 |
| SCK | GP12 |
| MOSI | GP11 |
| MISO | GP13 |

## Сеть

| Параметр | Значение |
|---|---|
| Wi-Fi SSID | `ESP32-HID-AP` |
| Пароль | `12345678` (меняется в NVS) |
| IP платы | `192.168.4.1` |
| WebSocket | `192.168.4.1:8765` |
| HTTP / веб-пульт | `http://192.168.4.1` · `/remote` |
| BLE имя | `ESP32-HID` |

## Установка

1. Прошейте плату (см. ниже) и подключите к ПК по USB.
2. На телефоне: Настройки → Wi-Fi → `ESP32-HID-AP` → пароль `12345678`.
3. Установите `apk/pult-esp.apk`, запустите — подключится автоматически.

Или без приложения: откройте `http://192.168.4.1/remote` в браузере телефона.

## Сборка

### Прошивка (arduino-cli)

```bat
arduino-cli compile --fqbn "esp32:esp32:esp32s3:USBMode=default,CDCOnBoot=cdc,UploadMode=cdc,PSRAM=opi,FlashSize=4M,PartitionScheme=min_spiffs" firmware/esp32_hid
arduino-cli upload -p COMx --fqbn "..." --input-dir <build-path>
```

> **Важно:** плата имеет **4 МБ flash** — используйте
> `PartitionScheme=min_spiffs`. Схемы `default_8MB`/`huge_app` приведут
> к boot-loop (таблица разделов не влезает в чип).

### APK

```powershell
powershell -File apk\build_apk.ps1
# результат: apk\pult-esp.apk (нужны JDK + Android SDK build-tools 34)
```

### Всё сразу

```bat
build_all.bat
```

## Протокол команд

Один JSON на строку (WebSocket/BLE) или текстовая строка через Serial (115200),
HTTP `GET /x?c=...` или POST body.

**Мышь:** `move dx dy` · `move_smooth dx dy` · `down|up|click|dclick l|r|m` ·
`drag l x1 y1 x2 y2` · `scroll n`

**Клавиатура:** `type <текст>` · `typed <текст> [мс]` · `press <клавиша>` ·
`keydown|keyup <клавиша>` · `release`

**Клавиши:** буквы, цифры, `enter esc tab space backspace delete insert home end
pageup pagedown up down left right f1-f24 prtsc pause menu apps`,
модификаторы `ctrl shift alt win`, медиа `playpause next prev stop
volup voldown mute brightup brightdown`.
Комбо через `+`: `ctrl+c`, `alt+f4`, `win+l`, `ctrl+shift+esc`.

**Система:** `volup voldown mute lock desktop taskmgr alt_tab paste open panic
stats restart reboot layout ru|en|toggle settime <epoch> [tz] at [HH:MM cmd|clr]`

**Примеры:**

```json
{"cmd":"click","args":["l"]}
{"cmd":"type","args":["Привет, мир!"]}
```

```
press win+r  →  type notepad  →  press enter
at 08:00 WIN+L          # блокировка по расписанию
settime 1730000000 3    # часы для расписания (UTC+3)
```

## Отладка

- Serial 115200 — те же команды текстом; `echo on` включает ответы,
  `stats` показывает uptime/heap/temp/rssi
- `http://192.168.4.1/stats` — JSON-статус
- BLE работает параллельно с Wi-Fi без сопряжения

## Ограничения

- HID не даёт доступ к экрану, файлам и буферу обмена ПК
- BLE — только команды, без pairing; дальность ~10 м
- Wi-Fi AP — один клиент за раз (4 станции максимум)

## Структура

```
firmware/esp32_hid/   прошивка (Arduino)
apk/                  Android-приложение (без Gradle, javac+aapt2)
espidf/               фундамент ESP-IDF-порта (WIP)
pio/                  PlatformIO-обёртка (Arduino)
versions/             снапшоты сборок
```

## Автор

[@fanxcz](https://github.com/fanxcz)
