## Bluetooth fix / Исправление Bluetooth

**Для работающей платы скачайте Pult-Update-BLE-4.0.1.zip.** Сохраните важные файлы и безопасно извлеките PULT. Распакуйте ZIP, запустите UPDATE-BLE.bat, зажмите BOOT, кратко нажмите RESET и отпустите BOOT. Укажите появившийся COM-порт. Программа проверяет разметку FULL или STORAGE и обновляет прошивку без форматирования диска. Полная резервная копия не создаётся.

Переподключите USB без BOOT, выключите и включите Bluetooth на телефоне. Установите Pult-Android-4.0.1.apk. В приложении откройте «Плата → Связь → Bluetooth». При включённом PIN BLE отключён. Без PIN управление доступно находящимся рядом клиентам. Используйте в доверенном окружении.

**For existing boards use Pult-Update-BLE-4.0.1.zip.** Save important files and eject PULT. Extract and run UPDATE-BLE.bat. Hold BOOT, tap RESET and release BOOT. Choose the download port. The updater checks the partition table and preserves the FULL or STORAGE drive. It does not create a full backup.

Reconnect without BOOT, restart Bluetooth and choose Board → Connection → Bluetooth. The firmware now creates the TX notification characteristic and restarts advertising after disconnect. Android distinguishes missing RX, TX, CCCD and local subscription errors. BLE remains disabled if a PIN is set.

**Pult-Web-4.0.1.zip is for clean installs only. Flashing through the web installer erases drive files. Веб-установщик очищает диск.**
