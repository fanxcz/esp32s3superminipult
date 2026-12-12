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
