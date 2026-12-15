[English](README.md) · **Русский**

# Pult 6 — Native Edition

Пульт для компьютера на ESP32-S3 SuperMini. Логика протокола и формирования HID-отчётов написана на N++, аппаратный слой использует ESP-IDF. Сопровождение: [fanxcz](https://github.com/fanxcz).

[![Прошивка Native](https://github.com/fanxcz/pultesp32s3/actions/workflows/native-v6.yml/badge.svg?branch=main)](https://github.com/fanxcz/pultesp32s3/actions/workflows/native-v6.yml)
[![Android](https://github.com/fanxcz/pultesp32s3/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/fanxcz/pultesp32s3/actions/workflows/build.yml)

[Релизы](https://github.com/fanxcz/pultesp32s3/releases) · [Установка и прошивка](docs/install-native.ru.md) · [Архитектура](docs/architecture.md) · [N++ и SDK](https://github.com/fanxcz/nplusplus)

**Текущая версия исходников — 6.0.0-dev.1.** Кандидат находится в main; публикация зависит от успешного прохождения CI. Испытания на физической плате и подписание нового APK не завершены. Подписанный выпуск 4.1.0 сохранён для совместимости и восстановления.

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
| Storage | HTTP FAT, 1,75 МиБ |
| OTA | Два слота по 1,875 МиБ |
| MSC | USB-диск только для чтения, 1,75 МиБ |

Профили — отдельные образы. Плата ESP32-S3 с 4 МиБ Flash и ожидаемыми 2 МиБ PSRAM. Не меняйте разметку без полной проверенной резервной копии.

## Установка

1. Откройте [Releases](https://github.com/fanxcz/pultesp32s3/releases) и проверьте наличие опубликованного кандидата и SHA256SUMS.txt. Если его нет, используйте [сборку из исходников](docs/install-native.ru.md).
2. Подключите плату в ROM download mode и запустите [Pult Flasher](tools/flasher/README.md). Укажите настоящий COM-порт, ZIP нужного профиля и доверенный SHA-256. Запись требует подтверждения.
3. После запуска получите временные имя Wi-Fi, пароль и PIN в физической UART-консоли 3,3 В. USB Serial/JTAG может быть недоступен одновременно с HID.
4. Подключитесь к закрытой сети платы, откройте http://192.168.4.1/ и войдите как pult с полученным PIN. Не открывайте локальный HTTP в интернет.
5. Desktop: `python companion/pult_native.py gui` из корня проекта с Python/Tk. APK Native 6 пока без подписи; его нельзя выдавать за готовое обновление подписанного приложения.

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

[Actions](https://github.com/fanxcz/pultesp32s3/actions) показывает фактические сборки. [Аудит](ci/pult6-audit.md) · [История изменений](CHANGELOG.md) · [Описание выпуска](ci/release-6-dev.1.md) · [Дорожная карта](docs/pult-6.md).

## Старые версии и восстановление

[4.1.0](https://github.com/fanxcz/pultesp32s3/releases/tag/v4.1.0) — подписанный предыдущий выпуск; [5.0.0-rc.1](https://github.com/fanxcz/pultesp32s3/releases/tag/v5.0.0-rc.1) — ранний кандидат. [Старое руководство](docs/guide.ru.md), [Portable](firmware/portable/README.ru.md), [редактор панелей прежней версии](site/panels.html). Старые снимки интерфейса не относятся к Native 6. Сохранены исходники и артефакты для восстановления.

[Сообщить об ошибке](https://github.com/fanxcz/pultesp32s3/issues). Укажите плату, профиль и точную ревизию. Не прикладывайте приватный бэкап Flash и пароли.
