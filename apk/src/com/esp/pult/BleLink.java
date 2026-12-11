package com.esp.pult;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.UUID;

@SuppressLint("MissingPermission")
final class BleLink implements Link {
    private static final UUID SERVICE = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID RX = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID TX = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private final Context context;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Command> queue = new ArrayDeque<>();
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic rx;
    private Command pending;
    private String notification;
    private boolean writeDone;
    private boolean ready;
    private boolean closed;
    private int mtu = 23;
    private long started;
    private final Runnable timeout = () -> fail("плата не ответила вовремя");
    private final Runnable keepAlive = () -> send(new Command("ping"));

    BleLink(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    @Override public void start() {
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) {
                fail("включите Bluetooth на телефоне");
                return;
            }
            scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) {
                fail("сканирование недоступно");
                return;
            }
            listener.state("Bluetooth · ищу ESP32-HID", false, false);
            deadline(11_000);
            scanner.startScan(null, new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan);
        } catch (RuntimeException error) {
            fail("проверьте разрешение на поиск устройств");
        }
    }

    private final ScanCallback scan = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            if (result.getScanRecord() == null) return;
            var uuids = result.getScanRecord().getServiceUuids();
            if (!"ESP32-HID".equals(result.getScanRecord().getDeviceName())
                    && (uuids == null || !uuids.contains(new ParcelUuid(SERVICE)))) return;
            ui.post(() -> {
                if (closed || gatt != null) return;
                stopScan();
                listener.state("Bluetooth · настраиваю GATT", false, false);
                deadline(10_000);
                try {
                    gatt = result.getDevice().connectGatt(context, false, callbacks, BluetoothDevice.TRANSPORT_LE);
                    if (gatt == null) fail("не удалось открыть GATT");
                } catch (RuntimeException e) {
                    fail("нет доступа к Bluetooth");
                }
            });
        }

        @Override public void onScanFailed(int code) {
            ui.post(() -> fail("ошибка поиска " + code));
        }
    };

    private final BluetoothGattCallback callbacks = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt source, int status, int state) {
            ui.post(() -> {
                if (!current(source)) return;
                if (status != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) {
                    fail("связь прервана (GATT " + status + ")");
                } else if (state == BluetoothProfile.STATE_CONNECTED && !source.discoverServices()) {
                    fail("не удалось прочитать сервисы");
                }
            });
        }

        @Override public void onServicesDiscovered(BluetoothGatt source, int status) {
            ui.post(() -> {
                if (!current(source)) return;
                BluetoothGattService service = source.getService(SERVICE);
                if (status != BluetoothGatt.GATT_SUCCESS || service == null) {
                    fail("у платы нет сервиса ESP32 HID");
                } else if (!source.requestMtu(517)) {
                    subscribe();
                }
            });
        }

        @Override public void onMtuChanged(BluetoothGatt source, int size, int status) {
            ui.post(() -> {
                if (!current(source)) return;
                if (status == BluetoothGatt.GATT_SUCCESS) mtu = size;
                if (rx == null) subscribe();
            });
        }

        @Override public void onDescriptorWrite(BluetoothGatt source, BluetoothGattDescriptor descriptor, int status) {
            ui.post(() -> {
                if (!current(source) || !CCCD.equals(descriptor.getUuid())) return;
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail("плата отклонила подписку на ответы");
                    return;
                }
                ready = true;
                queue.add(new Command("ping"));
                drain();
            });
        }

        @Override public void onCharacteristicWrite(BluetoothGatt source, BluetoothGattCharacteristic ch, int status) {
            ui.post(() -> {
                if (!current(source) || pending == null || !RX.equals(ch.getUuid())) return;
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail("ошибка записи GATT " + status);
                    return;
                }
                writeDone = true;
                finish();
            });
        }

        @Override public void onCharacteristicChanged(BluetoothGatt source, BluetoothGattCharacteristic ch) {
            byte[] value = ch.getValue();
            if (Build.VERSION.SDK_INT < 33 && value != null) received(source, ch, value.clone());
        }

        @Override public void onCharacteristicChanged(BluetoothGatt source, BluetoothGattCharacteristic ch, byte[] value) {
            received(source, ch, value);
        }
    };

    private boolean verified;

    private void received(BluetoothGatt source, BluetoothGattCharacteristic ch, byte[] value) {
        if (!TX.equals(ch.getUuid())) return;
        String reply = new String(value, StandardCharsets.UTF_8);
        ui.post(() -> {
            if (!current(source) || pending == null) return;
            notification = reply;
            finish();
        });
    }

    private boolean current(BluetoothGatt source) { return !closed && gatt == source; }

    private void subscribe() {
        BluetoothGattService service = gatt.getService(SERVICE);
        rx = service.getCharacteristic(RX);
        BluetoothGattCharacteristic tx = service.getCharacteristic(TX);
        BluetoothGattDescriptor descriptor = tx == null ? null : tx.getDescriptor(CCCD);
        if (rx == null || descriptor == null || !gatt.setCharacteristicNotification(tx, true)) {
            fail("у платы нет канала уведомлений BLE");
            return;
        }
        byte[] value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
        boolean accepted;
        if (Build.VERSION.SDK_INT >= 33) {
            accepted = gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS;
        } else {
            descriptor.setValue(value);
            accepted = gatt.writeDescriptor(descriptor);
        }
        if (!accepted) fail("не удалось подписаться на ответы");
    }

    @Override public String send(Command command) {
        if (!verified || closed) return "Bluetooth: соединение ещё не готово";
        if (command.name.equals("stats") && mtu < 240) {
            return "Для статистики через этот BLE-канал используйте Wi-Fi";
        }
        if (command.bytes().length > Math.min(512, mtu - 3)) {
            return "Команда длиннее лимита BLE (" + (mtu - 3) + " байт). Используйте Wi-Fi";
        }
        if (command.name.equals("panic")) queue.clear();
        if (command.isMotion() && queue.size() >= 2) return "BLE: очередь движения заполнена";
        if (queue.size() >= 24) return "BLE: очередь заполнена";
        queue.add(command);
        drain();
        return null;
    }

    private void drain() {
        if (!ready || closed || pending != null) return;
        pending = queue.poll();
        if (pending == null) {
            ui.removeCallbacks(keepAlive);
            ui.postDelayed(keepAlive, 4_000);
            return;
        }
        ui.removeCallbacks(keepAlive);
        writeDone = false;
        notification = null;
        started = SystemClock.elapsedRealtime();
        deadline(6_000);
        byte[] bytes = pending.bytes();
        int type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
        boolean accepted;
        if (Build.VERSION.SDK_INT >= 33) {
            accepted = gatt.writeCharacteristic(rx, bytes, type) == BluetoothStatusCodes.SUCCESS;
        } else {
            rx.setWriteType(type);
            rx.setValue(bytes);
            accepted = gatt.writeCharacteristic(rx);
        }
        if (!accepted) fail("запись GATT не запущена");
    }

    private void finish() {
        if (!writeDone || notification == null) return;
        ui.removeCallbacks(timeout);
        Command command = pending;
        pending = null;
        if (!verified) {
            try {
                Command.checkPing(notification);
            } catch (java.io.IOException error) {
                fail(error.getMessage());
                return;
            }
            verified = true;
            listener.state("Bluetooth · ESP32-HID · MTU " + mtu, true, false);
        }
        listener.reply(command, notification, SystemClock.elapsedRealtime() - started);
        drain();
    }

    private void deadline(long millis) {
        ui.removeCallbacks(timeout);
        ui.postDelayed(timeout, millis);
    }

    private void fail(String message) {
        if (closed) return;
        close();
        listener.state("Bluetooth · " + message, false, true);
    }

    private void stopScan() {
        if (scanner == null) return;
        try { scanner.stopScan(scan); } catch (RuntimeException ignored) { }
        scanner = null;
    }

    @Override public void close() {
        closed = true;
        verified = false;
        ui.removeCallbacksAndMessages(null);
        queue.clear();
        stopScan();
        if (gatt != null) {
            try { gatt.close(); } catch (RuntimeException ignored) { }
            gatt = null;
        }
    }
}
