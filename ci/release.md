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
