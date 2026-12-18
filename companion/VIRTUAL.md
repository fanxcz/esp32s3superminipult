# Virtual S3 · Android → PC → CoreForge

Use the updated NativeV6Activity build. Existing public APK versions may predate the Virtual board button. The server requires Python 3.10+ and the adjacent pult_native.py.

1. Use a private, trusted Wi-Fi network. In the companion folder run `python virtual_board.py --bind 192.168.1.20` with the PC's own IPv4 address or start Start-Virtual-Board.cmd. Without --bind only local traffic is accepted.
2. On Android select **Virtual board · PC**. Enter the PC address and generated 16-character simulation code. The physical board PIN is separate. The simulator accepts HTTP on port 8765. Session codes and input travel without TLS. Use synthetic input only. Never expose the port to the internet.
3. Try the mouse, arrow keys and gamepad. RX and coordinates update on status polls. The server records only. It never injects keyboard, mouse or gamepad input. Hold state expires after 700 ms.
4. Press Ctrl+C in the terminal. The last 64 accepted packets are saved in a timestamped JSON file. In [CoreForge](https://fanxcz.github.io/npp/coreforge/) choose **Демо HID**, **Pult JSON**, then **Пуск**. Alternatively load the JSON in [Scope 02](https://fanxcz.github.io/npp/scope/).

The model implements /status, /input and /trace. There is no OTA, file server or BLE on this transport. Traces can contain sensitive keystrokes, so keep recordings private. The simulator does not flash or modify your board.

## По-русски

Запустите Start-Virtual-Board.cmd. Введите локальный IPv4 компьютера, подключённого к доверенной сети Wi-Fi. В обновлённом Android-клиенте выберите «Виртуальная плата · ПК», введите адрес и код из консоли. Данные не шифруются. Используйте тестовые нажатия. Ctrl+C завершает сеанс и сохраняет до 64 пакетов в JSON. В CoreForge выберите «Демо HID», затем «Pult JSON» и «Пуск». Для работы с реальной платой вернитесь к обычной кнопке подключения.
