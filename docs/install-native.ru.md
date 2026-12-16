# Pult 6 Native — установка и проверка

> Экспериментальная версия, не прошивайте рабочую плату без полной проверенной копии. Стабильный релиз и старые разметки FULL/STORAGE остаются отдельными.

## Совместимость и восстановление
Если готовый Native 6 ещё не опубликован, можно использовать предыдущий подписанный Android APK 4.1.0 из https://github.com/fanxcz/pultesp32s3/releases/tag/v4.1.0 и используйте [руководство](guide.ru.md). Для перехода на 6.0 дождитесь опубликованного кандидата и проверьте, что выбрана именно ваша плата.

## Быстрая чистая установка Storage на Windows

После появления проверенного релиза скачайте [Flash-Pult6-Storage.bat](../Flash-Pult6-Storage.bat) из Releases или репозитория и запустите. Он проверит суммы готовой прошивки и EXE, покажет COM-порты и предложит 921600 бод (при ошибках повторите с 460800 или 115200). Введите FLASH только после проверки платы и понимания, что старые данные будут удалены. Перед полным стиранием создаются две совпадающие копии всех 4 МиБ, сохраняемые в PultBackups. Отсутствие релиза останавливает установщик до записи.

Storage выделяет 2,5 МиБ сырого FAT-раздела (реальный свободный объём виден в веб-панели) и около 2 МиБ отдельного энергозависимого RAM-диска при наличии PSRAM. OTA в этом профиле нет. В отличие от старого 5.x USB-диска, Native Storage доступен по HTTP, а не как USB-флешка.

## Сборка Native 6 из исходников на Windows
Требования: ESP32-S3 SuperMini, Flash 4 МиБ; Python 3.11+, Git, CMake, C++20, ESP-IDF 5.5.2, USB data-кабель и при необходимости отдельный USB-UART 3.3 В для консоли. Не подключайте к GPIO сигнал 5 В. Не угадывайте пины UART: сверяйтесь с документацией конкретной платы.

В Developer PowerShell (Visual Studio) скачайте проекты:

~~~powershell
git clone https://github.com/fanxcz/nplusplus.git
git clone https://github.com/fanxcz/pultesp32s3.git
cd pultesp32s3
$meta = Get-Content firmware/native/pult.toml -Raw
$pin = [regex]::Match($meta,'compiler_commit = "([0-9a-f]{40})"').Groups[1].Value
if (-not $pin) { throw 'SDK commit not found' }
cd ../nplusplus
git checkout $pin
cmake -S . -B build -G Ninja -DNPP_BUILD_TESTS=OFF -DNPP_USE_CLANG=OFF
cmake --build build --target npp --parallel 2
$env:NPP_COMPILER = (Resolve-Path build/npp.exe).Path
$env:NPP_SDK_ROOT = (Get-Location).Path
cd ../pultesp32s3/firmware/native
~~~

Активируйте ESP-IDF 5.5.2 в том же терминале согласно официальной инструкции https://docs.espressif.com/projects/esp-idf/en/v5.5.2/esp32s3/get-started/ . Проверьте NPP_COMPILER, NPP_SDK_ROOT, IDF_PATH. Запустите BUILD.bat. На Linux/macOS используйте тот же checkout по SHA и build/npp; затем idf.py set-target esp32s3, idf.py build, python native_tool.py package.

## Пять независимых профилей
USB: базовый пульт, BLE: экспериментальный mailbox, FAT: веб-хранилище, OTA: два раздела приложения, MSC: USB-диск только для чтения. Не записывайте разные профили поверх друг друга без полного бэкапа. Для остальных профилей используйте отдельные build-каталоги и конфигурации из [native README](../firmware/native/README.md).

## Подключение и проверка перед записью
Переведите плату в ROM download mode (BOOT + RESET при необходимости). Посмотрите COM в диспетчере устройств. В активированном IDF выполните:

~~~powershell
python -m esptool --port COM3 flash-id
~~~

COM3 — пример, используйте свой порт. Подтвердите ESP32-S3 и 4 MB Flash. Для базового профиля, собранного в build, команда ниже запускает SDK-прошивальщик с обязательным подтверждением и полной резервной копией:

~~~powershell
.\FLASH.bat COM3 --confirm
~~~

Прочитайте предупреждения и проверьте место сохранения бэкапа. Бэкап может содержать личные файлы и пароли — не публикуйте его. Не используйте ручное erase-flash как обычное обновление. Для других профилей уточните путь сборки по native README; FLASH.bat рассчитан на стандартный build.

После запуска платы получите временные SSID, WPA2-пароль и PIN из физической UART-консоли. USB HID использует общую PHY с USB Serial/JTAG; один USB-кабель не гарантирует доступ к логам. Подключитесь к Pult6-XXXXXX по Wi-Fi и откройте http://192.168.4.1/ . Логин pult, пароль — PIN. Пульт работает в закрытой сети, без TLS. После перезапуска платы создаются новые временные данные подключения.

## Клиенты
Web доступен в самой прошивке. Desktop: установите Python/Tk, подключитесь к AP платы и из корня проекта запустите python companion/pult_native.py gui. Для диагностики — status. Android V6 APK из CI пока unsigned: без подписи его нельзя установить. Не удаляйте старый подписанный APK без резервной копии настроек; ключи подписи должны совпадать при обновлении.

## Проверки и восстановление
Проверьте мышь, клавиатуру, нейтраль геймпада после потери связи и отдельный профиль. В FAT — загрузку/чтение файла, в MSC — запрет записи, в OTA — совпадение доверенного SHA-256 и явное подтверждение после ручной перезагрузки. При проблемах вернитесь к предыдущей прошивке с проверенной полной копией именно этой платы. Стабильный статус требует испытаний на реальном ESP32-S3.

[Релизы](https://github.com/fanxcz/pultesp32s3/releases) · [Аудит](../ci/pult6-audit.md) · [SDK N++](https://github.com/fanxcz/nplusplus).

## Установка готового native ZIP (после успешной публикации)

Pult-Flasher теперь принимает multi-image ZIP непосредственно, не нужно вручную указывать адреса. Скачайте ZIP и доверенный SHA-256, подключите плату в ROM download mode и выполните `Pult-Flasher-windows.exe --port COM3 flash-native pult-6-native-esp32s3-usb-dev.zip --sha256 TRUSTED_SHA256`. Введите FLASH только после проверки выбранного профиля и предупреждений. Два независимых чтения Flash должны совпасть. Не используйте приложение OTA BIN вместо заводского ZIP.

Файлы прошивальщика в будущем выпуске: Pult-Flasher-windows.exe, Pult-Flasher-linux, Pult-Flasher-macos. Сверьте SHA256SUMS.txt. На Linux/macOS потребуется разрешение на выполнение (chmod +x). Если бинарник несовместим с системой, используйте Python-версию из tools/flasher с requirements.txt. Самостоятельная установка APK Native 6 по-прежнему требует подписи.
