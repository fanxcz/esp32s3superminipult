package com.esp.pult;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * BLE-клиент: ищет плату "ESP32-HID", подключается, шлёт текстовые команды
 * в characteristic RX (Nordic UART Service), читает ответы из TX.
 */
final class BleClient {

    interface Listener {
        void onState(String state, String detail);
        void onMessage(String text);
    }

    private static final String DEVICE_NAME = "ESP32-HID";
    private static final UUID SVC = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID RX  = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID TX  = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private final Context ctx;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean running = new AtomicBoolean(false);

    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic rxChar;
    private volatile boolean connected;

    BleClient(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    boolean isConnected() { return connected; }

    void start() {
        if (running.getAndSet(true)) return;
        new Thread(this::loop, "ble").start();
    }

    void stop() {
        running.set(false);
        closeGatt();
    }

    /** Отправить текстовую команду, например "press CTRL+C". */
    boolean send(String cmdline) {
        BluetoothGatt g = gatt;
        BluetoothGattCharacteristic c = rxChar;
        if (!connected || g == null || c == null) return false;
        try {
            byte[] data = (cmdline + "\n").getBytes(StandardCharsets.UTF_8);
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, data, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            } else {
                synchronized (c) {
                    c.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                    c.setValue(data);
                    g.writeCharacteristic(c);
                }
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------------------------------------------------------- цикл

    private void loop() {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            listener.onState("error", Lang.t("Bluetooth выключен","Bluetooth off"));
            running.set(false);
            return;
        }
        BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            listener.onState("error", Lang.t("BLE-сканер недоступен","BLE scanner unavailable"));
            running.set(false);
            return;
        }

        int backoff = 1000;
        while (running.get()) {
            if (connected) {
                try { Thread.sleep(500); } catch (InterruptedException ignored) { }
                continue;
            }
            listener.onState("search", Lang.t("ищу ESP32-HID по Bluetooth...","Searching for ESP32-HID via Bluetooth"));
            final Object lock = new Object();
            final BluetoothDevice[] found = new BluetoothDevice[1];
            ScanCallback cb = new ScanCallback() {
                @Override public void onScanResult(int cbType, ScanResult result) {
                    BluetoothDevice d = result.getDevice();
                    String name = d.getName();
                    if (name == null) {
                        try { name = result.getScanRecord() != null ? result.getScanRecord().getDeviceName() : null; } catch (Throwable ignored) { }
                    }
                    if (DEVICE_NAME.equals(name)) {
                        found[0] = d;
                        synchronized (lock) { lock.notifyAll(); }
                    }
                }
                @Override public void onScanFailed(int errorCode) {
                    synchronized (lock) { lock.notifyAll(); }
                }
            };
            try {
                scanner.startScan(null,
                        new ScanSettings.Builder()
                                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                                .build(), cb);
            } catch (Throwable t) {
                listener.onState("error", "scan: " + t.getMessage());
                try { Thread.sleep(backoff); } catch (InterruptedException ignored) { }
                backoff = Math.min(backoff * 2, 15000);
                continue;
            }
            // ждём плату до 10 сек
            synchronized (lock) {
                try { lock.wait(10000); } catch (InterruptedException ignored) { }
            }
            try { scanner.stopScan(cb); } catch (Throwable ignored) { }
            if (!running.get()) break;

            BluetoothDevice dev = found[0];
            if (dev == null) {
                listener.onState("search", Lang.t("плата не найдена, повтор...","Board not found"));
                try { Thread.sleep(backoff); } catch (InterruptedException ignored) { }
                backoff = Math.min(backoff * 2, 15000);
                continue;
            }
            backoff = 1000;
            listener.onState("connect", Lang.t("подключаюсь к ","Connecting to ") + dev.getAddress());
            connect(dev);
            // ждём установки соединения
            long t0 = System.currentTimeMillis();
            while (running.get() && !connected && System.currentTimeMillis() - t0 < 8000) {
                try { Thread.sleep(100); } catch (InterruptedException ignored) { }
            }
        }
        closeGatt();
    }

    @SuppressLint("MissingPermission")
    private void connect(BluetoothDevice dev) {
        closeGatt();
        gatt = dev.connectGatt(ctx, false, new BluetoothGattCallback() {
            @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    g.discoverServices();
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    connected = false;
                    rxChar = null;
                    listener.onState("disconnected", Lang.t("BLE отключён","BLE disconnected"));
                }
            }
            @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
                BluetoothGattService svc = g.getService(SVC);
                if (svc == null) {
                    listener.onState("error", Lang.t("нет сервиса NUS","NUS unavailable"));
                    g.disconnect();
                    return;
                }
                BluetoothGattCharacteristic tx = svc.getCharacteristic(TX);
                BluetoothGattCharacteristic rx = svc.getCharacteristic(RX);
                if (tx == null || rx == null) {
                    listener.onState("error", Lang.t("нет характеристик NUS","Missing BLE characteristics"));
                    g.disconnect();
                    return;
                }
                g.setCharacteristicNotification(tx, true);
                BluetoothGattDescriptor cccd = tx.getDescriptor(CCCD);
                if (cccd != null) {
                    if (Build.VERSION.SDK_INT >= 33) {
                        g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    } else {
                        synchronized (cccd) {
                            cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                            g.writeDescriptor(cccd);
                        }
                    }
                }
                rxChar = rx;
                connected = true;
                listener.onState("connected", "BLE " + g.getDevice().getAddress());
            }
            @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) { }
            @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
                byte[] v = ch.getValue();
                if (v != null && v.length > 0) {
                    listener.onMessage(new String(v, StandardCharsets.UTF_8).trim());
                }
            }
        });
    }

    private void closeGatt() {
        connected = false;
        rxChar = null;
        BluetoothGatt g = gatt;
        gatt = null;
        if (g != null) {
            try { g.disconnect(); } catch (Throwable ignored) { }
            try { g.close(); } catch (Throwable ignored) { }
        }
    }
}
