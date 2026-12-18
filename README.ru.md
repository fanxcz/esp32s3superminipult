[English](README.md) · **Русский**

# Pult 6 — Native Edition



[Скачать Panels Preview](https://github.com/fanxcz/pultesp32s3/releases/tag/pult-panels-1) · Проверьте кнопки без платы: в Android или на вкладке «Панели» на ПК нажмите **Studio + Media**. Просмотр включён по умолчанию и относится только к кнопкам панели. Для настоящего ввода сначала подключите устройство, затем снимите флажок.

Пульт для компьютера на ESP32-S3 SuperMini. Логика протокола и формирования HID-отчётов написана на N++, аппаратный слой использует ESP-IDF. Сопровождение: [fanxcz](https://github.com/fanxcz).

[![Прошивка Native](https://github.com/fanxcz/pultesp32s3/actions/workflows/native-v6.yml/badge.svg?branch=main)](https://github.com/fanxcz/pultesp32s3/actions/workflows/native-v6.yml)
[![Android](https://github.com/fanxcz/pultesp32s3/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/fanxcz/pultesp32s3/actions/workflows/build.yml)

[Релизы](https://github.com/fanxcz/pultesp32s3/releases) · [Установка и прошивка](docs/install-native.ru.md) · [Архитектура](docs/architecture.md) · [N++ и SDK](https://github.com/fanxcz/npp)

**[Скачать пульты Native 6](https://github.com/fanxcz/pultesp32s3/releases/tag/pult-6-controllers)** · [Android APK](https://github.com/fanxcz/pultesp32s3/releases/download/pult-6-controllers/Pult-Android.apk) · [Windows x64](https://github.com/fanxcz/pultesp32s3/releases/download/pult-6-controllers/Pult-PC.exe) · [Linux / macOS](https://github.com/fanxcz/pultesp32s3/releases/download/pult-6-controllers/Pult-Desktop.zip) · [Инструкция](companion/START.ru.md)

Для iPhone и iPad откройте http://192.168.4.1/ в сети платы. Версия 6.0.0-dev.2 — предварительная.

[Конструктор V2, импорт в Android и Desktop, тест в N++ Studio](panels/README.md) · [Пример панели](panels/studio.json)

[Scope 02](https://fanxcz.github.io/npp/scope/) — Откройте запись GPIO в формате NDJSON или JSON из Pult. Для пакетов HID используется порядковый номер, поскольку меток времени в записи нет.

[Виртуальная плата для Android](companion/VIRTUAL.md) · [CoreForge](https://fanxcz.github.io/npp/coreforge/) — запись и воспроизведение HID без подключения платы.

## Виртуальный пульт

Откройте [виртуальный пульт](https://fanxcz.github.io/pultesp32s3/simulator.html), нажмите ← и найдите в журнале `06 03 00 50 00 00 00 00`. Кнопка «Скачать JSON» сохраняет до 64 последних принятых пакетов в порядке отправки. Перед записью нового сценария очистите журнал.

[Автономная версия](site/simulator.html) работает после скачивания. RESET очищает RAM, обновление страницы очищает оба диска. В профиле OTA проверяется SHA-256. После активации нажмите RESET и подтвердите загрузку. Повторный RESET без подтверждения моделирует откат. Процессор, радио и USB не эмулируются. BIN не запускается.

[Signal Lab · controller.npp](https://github.com/fanxcz/npp#pult-traces) · `python ci/build_sim.py` · `node tests/sim_model.js`

## Демо без платы

Откройте скачанный `firmware/native/main/page.html` с диска в браузере.
Выберите «Панели приложений» → YouTube → «Пауза». Вверху появится пакет
`06 03 00 0e 00 00 00 00`. Это просмотр команд, не эмуляция USB.
В редакторе можно изменить подпись, код HID, модификаторы и порядок кнопок.
Нажмите «Сохранить», чтобы применить изменения, или «Экспорт» для переноса
JSON на панель устройства. На плате вставьте JSON в редактор и сохраните.


Для [пульта на ПК через USB](firmware/native/README.md#windows-remote-over-usb)
используйте сборку Storage. В [индивидуальной сборке](firmware/native/README.md#personal-storage-build)
можно задать свой пароль Wi-Fi и включить вход без дополнительного PIN.

Из корня репозитория запустите `node tests/test_panel_model.js` (Node 22+)
и `python tests/test_native_v6.py` (Python 3.12). Первый тест проверяет
переназначение кнопок и осей в браузере, второй — протокол настольного клиента.
[Путь одной команды от интерфейса до прошивки](docs/architecture.md#one-input-from-browser-to-firmware).

## Возможности Native 6

| Подсистема | Что есть в исходниках |
|---|---|
| USB HID | Мышь, клавиатура, геймпад с 4 осями и 16 кнопками; сброс удержания через 700 мс |
| Прошивка | N++ для обработки команд, C-адаптеры ESP-IDF 5.5.2; без Arduino в Native |
| Связь | Закрытая точка WPA2, локальный HTTP с авторизацией, экспериментальный BLE |
| Клиенты | Web-интерфейс в прошивке, Android V6 через Wi-Fi, desktop на Python/Tk |
| Хранение | Отдельный профиль HTTP FAT либо USB MSC только для чтения |
| Обновление | Два OTA-слота, проверка SHA-256, активация и подтверждение |
| Диагностика | Flash, PSRAM, свободная память, чип, время работы, внутренний термодатчик |
| Установка | Проверка ZIP, два чтения для бэкапа, проверка платы и прошивальщики для трёх ОС |

BLE Native пока не подключён к Android V6. Трансляция экрана — отдельный сервер на ПК с явным запуском пользователем. Записываемый USB MSC, собственный аппаратный SDK без ESP-IDF и полностью нативная Android OTA остаются незавершёнными.

## Пять профилей

| Профиль | Назначение |
|---|---|
| USB | Базовый HID и Web |
| BLE | HID и экспериментальный BLE mailbox |
| Storage | HTTP FAT, раздел 2,5 МиБ (за вычетом служебных данных) |
| OTA | Два слота по 1,875 МиБ |
| MSC | USB-диск только для чтения, 1,75 МиБ |

Профили — отдельные образы. Плата ESP32-S3 с 4 МиБ Flash и ожидаемыми 2 МиБ PSRAM. Не меняйте разметку без полной проверенной резервной копии.

## Оптимизация Native 6

- USB HID: интервал опроса 1 мс вместо 5 мс; планировщик Web, Android и Desktop 8 мс вместо 35 мс.
- Нажатие и отпускание разделены; длительность импульса 12 мс, защита от залипания 700 мс сохранена.
- 2,5 МиБ сырого постоянного FAT-раздела в Storage; отдельный временный RAM-диск в PSRAM, фактическая ёмкость определяется платой.
- Передача файлов вынесена в отдельный ограниченный обработчик. Панель показывает реальную доступную память и время обработки команд.
- [BAT для Windows](Flash-Pult6-Storage.bat) скачивает опубликованный кандидат и проверяет его до двойного бэкапа и полного стирания.
- [Методика измерений](docs/performance.md). Интервалы в коде не являются измеренной сквозной задержкой.

## Установка

1. Откройте [Releases](https://github.com/fanxcz/pultesp32s3/releases) и проверьте наличие опубликованного кандидата и SHA256SUMS.txt. Если его нет, используйте [сборку из исходников](docs/install-native.ru.md).
2. Подключите плату в ROM download mode и запустите [Pult Flasher](tools/flasher/README.md). Укажите настоящий COM-порт, ZIP нужного профиля и доверенный SHA-256. Запись требует подтверждения.
3. После запуска получите временные имя Wi-Fi, пароль и PIN в физической UART-консоли 3,3 В. USB Serial/JTAG может быть недоступен одновременно с HID.
4. Подключитесь к закрытой сети платы, откройте http://192.168.4.1/ и войдите как pult с полученным PIN. Не открывайте локальный HTTP в интернет.
5. Desktop: `python companion/pult_native.py gui` из корня проекта с Python/Tk. Для установки используйте подписанный `Pult-Android.apk` из комплекта пультов. Сборка CI без подписи.

## Исходники и тесты

| Путь | Содержание |
|---|---|
| [firmware/native](firmware/native) | Новая прошивка, N++ контроллер, C-адаптеры, Web |
| [pult.toml](firmware/native/pult.toml) | Версия, параметры платы, точный SHA компилятора/SDK |
| [apk](apk) | Android V6 и экран совместимости |
| [companion](companion) | Desktop, протокол и отдельный сервер экрана |
| [tools/flasher](tools/flasher) | Запись и восстановление прошивки |
| [tests](tests) | Регрессионные тесты |
| [ci](ci) | Проверки артефактов и публикация |

[Actions](https://github.com/fanxcz/pultesp32s3/actions) показывает фактические сборки. [Аудит](ci/pult6-audit.md) · [История изменений](CHANGELOG.md) · [Описание выпуска](ci/release-6-dev.2.md) · [Дорожная карта](docs/pult-6.md).

## Старые версии и восстановление

[4.1.0](https://github.com/fanxcz/pultesp32s3/releases/tag/v4.1.0) — подписанный предыдущий выпуск; [5.0.0-rc.1](https://github.com/fanxcz/pultesp32s3/releases/tag/v5.0.0-rc.1) — ранний кандидат. [Старое руководство](docs/guide.ru.md), [Portable](firmware/portable/README.ru.md), [редактор панелей прежней версии](site/panels.html). Старые снимки интерфейса не относятся к Native 6. Сохранены исходники и артефакты для восстановления.

[Сообщить об ошибке](https://github.com/fanxcz/pultesp32s3/issues). Укажите плату, профиль и точную ревизию. Не прикладывайте приватный бэкап Flash и пароли.

### Диагностика задержки Native 6

Запустите `Measure-Pult-Latency.bat` в корне репозитория Windows (или `python companion/pult_latency.py`). Подключите этот компьютер к Wi-Fi платы и USB HID, введите UART PIN и выполните одиночный тест F8 в активном окне. Подробности и ограничения: [производительность и измерения](docs/performance.md).
