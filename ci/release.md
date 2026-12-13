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
