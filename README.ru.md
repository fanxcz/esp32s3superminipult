[English](README.md) · **Русский**

# Pult для ESP32-S3 SuperMini

**Автор** · [fanxcz](https://github.com/fanxcz) · [Hardware & verification](docs/demo.md)

**Пульт для компьютера и USB-накопитель на одной ESP32-S3.** Подключи плату к компьютеру и используй Android как трекпад, клавиатуру, пульт для слайдов или геймпад. Презентацию можно отправить с телефона по Wi-Fi и открыть на компьютере с диска PULT.

[Скачать 4.1.0](https://github.com/fanxcz/pultesp32s3/releases) · [Руководство](docs/guide.ru.md) · [Редактор панелей](site/panels.html) · [Сборки и тесты](https://github.com/fanxcz/pultesp32s3/actions/workflows/build.yml)

| Пульт на телефоне | Настраиваемые панели |
| --- | --- |
| ![Трекпад и кнопки в Android](docs/remote40.png) | ![Конструктор панели в Android](docs/panels40.png) |

Скриншоты версии 4.0 в эмуляторе Android 9. Плата на снимках отключена.

## Версии и установка

- [4.1.0](https://github.com/fanxcz/pultesp32s3/releases/tag/v4.1.0) — последний стабильный подписанный Android-релиз.
- [5.0.0-rc.1](https://github.com/fanxcz/pultesp32s3/releases/tag/v5.0.0-rc.1) — предварительная прошивка.
- 6.0.0-dev.1 Native — экспериментальные исходники main; публикация только после проверок. Пять отдельных профилей, N++ и ESP-IDF, другая разметка Flash.

[Подробная установка Pult Native 6](docs/install-native.ru.md) · [Сборки](https://github.com/fanxcz/pultesp32s3/actions) · [Релизы](https://github.com/fanxcz/pultesp32s3/releases).

Быстрый старт и снимки ниже относятся к версии 4.x.

## Что можно делать

- **Показывать презентации.** Отправь файл с телефона, открой его с диска PULT на ПК и переключай слайды из приложения.
- **Управлять компьютером по Wi-Fi или Bluetooth LE.** Пульт работает как мышь, клавиатура, медиапульт или стандартный USB HID-геймпад.
- **Собрать свою панель.** Настрой кнопки, запиши макросы и экспортируй три листа вместе с макросами. Копию можно отредактировать в браузере на ПК.

## Как это работает

```mermaid
flowchart LR
    A["Телефон Android"] -->|"Команды по Wi-Fi или Bluetooth LE"| B["ESP32-S3 SuperMini"]
    A -->|"Файлы по Wi-Fi"| B
    B -->|"USB HID и накопитель"| C["Компьютер"]
```

Компьютер видит стандартные USB-устройства. Перед загрузкой файла с телефона нужно извлечь PULT на ПК. После записи диск возвращается компьютеру кнопкой на странице загрузки. [Архитектура и проверка (EN)](docs/architecture.md)

## Быстрый старт

**Понадобятся** ESP32-S3 SuperMini с 4 МиБ флеш-памяти, USB-кабель с передачей данных и телефон с Android 8 или новее. Модуль microSD опционален.

1. Для новой платы используй [инструкцию по установке](docs/guide.ru.md#первая-установка-на-windows). Если на плате уже есть Pult, запусти `UPDATE-BLE.bat` из релиза 4.1.0 для обновления с сохранением разметки.
2. Установи [подписанный APK](https://github.com/fanxcz/pultesp32s3/releases), открой **Плата → Связь**, выбери Wi-Fi или Bluetooth LE.
3. Проверь трекпад. Для загрузки файла подключись к Wi-Fi платы, задай PIN Wi-Fi, извлеки PULT на ПК и открой [страницу загрузки платы](http://192.168.4.1/files).

| Разметка | Место для файлов на пустом диске | Обновление прошивки |
| --- | ---: | --- |
| STORAGE | Около 2 МиБ | USB |
| FULL | Около 651,5 КиБ | USB или Wi-Fi |

Смена разметки и чистая установка через браузер очищают диск. Для уже работающей платы в релизе есть отдельный обновлятор. [Файлы и инструкция к релизу](https://github.com/fanxcz/pultesp32s3/releases)

## Pult Portable

[Pult Portable](firmware/portable/README.ru.md) — отдельная экспериментальная прошивка для ESP32-S3, S2, C3 и обычной ESP32. Телефон работает через браузер, а компьютер принимает команды через USB Serial.

## Исходники и тесты

| Компонент | Исходники |
| --- | --- |
| Прошивка ESP32 (C++ / Arduino) | [firmware/esp32_hid](firmware/esp32_hid/) |
| Приложение Android (Java) | [apk](apk/) |
| Сайт проекта и редактор (HTML / JavaScript) | [site](site/) |
| Установка и обновление на Windows | [installer](installer/) · [build.ps1](build.ps1) |
| Тесты USB-отчётов, FAT12 и кода Android | [tests](tests/) |

Сборка APK и автотесты работают в GitHub Actions. Bluetooth проверен на реальной плате в версии 4.0.1. Полный цикл передачи файла и повторного появления диска в 4.1.0 ещё требует проверки на устройстве. [Как собрать проект](docs/guide.ru.md#разработка)

[История изменений](CHANGELOG.md) · [Сообщить об ошибке](https://github.com/fanxcz/pultesp32s3/issues/new?template=bug-ru.yml) · [Предложить функцию](https://github.com/fanxcz/pultesp32s3/issues/new?template=feature-ru.yml)

## Maintainer / Сопровождение

Maintained by [fanxcz](https://github.com/fanxcz). Firmware and Android release artifacts must be verified before installation. ESP-IDF in `espidf/` is experimental and currently does not enable USB HID; production users should follow the documented Arduino firmware path.

## Pult 5.0.0 — исходники кандидата

На Windows запусти `build_all.bat all` для сборки актуальной прошивки и APK, затем `Flash-ESP32.bat` для записи с резервным копированием. Не меняй FULL/STORAGE без необходимости. Старые подписанные APK и образы 4.1.0 остаются для восстановления. APK из CI не подписан; локальная подпись может не совпадать с ключом предыдущего релиза. Стабильный релиз требует проверки на плате и подписи исходным ключом.

## Прошивка N++

[Отдельная экспериментальная сборка N++](firmware/npp/README.md) использует логику из `.npp` и аппаратный слой Arduino. Полная Arduino-прошивка S3 сохранена. Portable-сборки предназначены для ESP32, S2, S3, C3 и C6.

Для полной S3-прошивки предусмотрена и отдельная сборка с политиками N++: `python3 companion/build_full.py --engine npp --npp C:\\NPP\\npp.exe`. Нативные драйверы и прикладные подсистемы остаются на C++, а проверка геймпада и таймауты ввода компилируются из `firmware/npp/full.npp`.

## Дорожная карта Pult 6

[Три этапа разработки и критерии релиза](docs/pult-6.md). Native 6 не заменяет проверенную на плате прежнюю прошивку без отдельного тестирования и полной резервной копии.
