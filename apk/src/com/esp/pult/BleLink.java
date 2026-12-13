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
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@SuppressLint("MissingPermission")
final class BleLink implements Link {
    private static final UUID SERVICE = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID SECURE = UUID.fromString("6e400011-b5a3-f393-e0a9-e50e24dcca9e");
    private UUID serviceId = SERVICE;
    private static final UUID RX = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID TX = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private final Context context;
    private final android.content.SharedPreferences prefs;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final CommandQueue queue = new CommandQueue(24);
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
    private String timeoutMessage;
    private final Runnable timeout = () -> fail(timeoutMessage);
    private boolean waitingForBond;
    private boolean bondReceiverRegistered;
    private final BroadcastReceiver bondReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ignored, Intent intent) {
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (!waitingForBond || gatt == null || !gatt.getDevice().equals(device)) return;
            if (device.getBondState() == BluetoothDevice.BOND_BONDED) {
                waitingForBond = false;
                negotiateMtu();
            } else if (device.getBondState() == BluetoothDevice.BOND_NONE) {
                fail(Lang.t("Привязка отклонена. Проверьте код Bluetooth","Pairing failed. Check the Bluetooth code"));
            }
        }
    };
    private final Runnable keepAlive = () -> send(new Command("ping"));

    BleLink(Context context, android.content.SharedPreferences prefs, Listener listener) {
        this.context = context;
        this.prefs = prefs;
        this.listener = listener;
    }

    @Override public void start() {
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) {
                fail(Lang.t("включите Bluetooth на телефоне","Enable Bluetooth"));
                return;
            }
            scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) {
                fail(Lang.t("сканирование недоступно","Scan failed"));
                return;
            }
            listener.state(Lang.t("Bluetooth · ищу ESP32-HID","Bluetooth · searching for ESP32-HID"), false, false);
            deadline(11_000, Lang.t("Не найден сигнал платы","Board advertisement not found"));
            scanner.startScan(null, new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan);
        } catch (RuntimeException error) {
            fail(Lang.t("проверьте разрешение на поиск устройств","Check permissions"));
        }
    }

    private final ScanCallback scan = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            if (result.getScanRecord() == null) return;
            String saved = prefs.getString("bleBoard", "");
            if (!saved.isEmpty() && !saved.equals(result.getDevice().getAddress())) return;
            var uuids = result.getScanRecord().getServiceUuids();
            String deviceName = result.getScanRecord().getDeviceName();
            boolean secured = "Pult Secure".equals(deviceName) || (uuids != null && uuids.contains(new ParcelUuid(SECURE)));
            if (!secured && !"ESP32-HID".equals(deviceName)
                    && (uuids == null || !uuids.contains(new ParcelUuid(SERVICE)))) return;
            ui.post(() -> {
                if (closed || gatt != null) return;
                stopScan();
                listener.state(Lang.t("Bluetooth · настраиваю GATT","Bluetooth · configuring"), false, false);
                serviceId = secured ? SECURE : SERVICE;
                deadline(10_000, Lang.t("Нет ответа при подключении GATT","GATT connection timed out"));
                try {
                    gatt = result.getDevice().connectGatt(context, false, callbacks, BluetoothDevice.TRANSPORT_LE);
                    if (gatt == null) fail(Lang.t("не удалось открыть GATT","Could not open Bluetooth"));
                } catch (RuntimeException e) {
                    fail(Lang.t("нет доступа к Bluetooth","Bluetooth unavailable"));
                }
            });
        }

        @Override public void onScanFailed(int code) {
            ui.post(() -> fail(Lang.t("ошибка поиска ","Scan error ") + code));
        }
    };

    private final BluetoothGattCallback callbacks = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt source, int status, int state) {
            ui.post(() -> {
                if (!current(source)) return;
                if (status != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) {
                    fail(Lang.t("связь прервана (GATT ","Disconnected ( ") + status + ")");
                } else if (state == BluetoothProfile.STATE_CONNECTED && !source.discoverServices()) {
                    fail(Lang.t("не удалось прочитать сервисы","Read failed"));
                }
            });
        }

        @Override public void onServicesDiscovered(BluetoothGatt source, int status) {
            ui.post(() -> {
                if (!current(source)) return;
                BluetoothGattService service = source.getService(serviceId);
                if (status != BluetoothGatt.GATT_SUCCESS || service == null) {
                    fail(Lang.t("у платы нет сервиса ESP32 HID","Service missing"));
                } else if (serviceId.equals(SECURE) && source.getDevice().getBondState() != BluetoothDevice.BOND_BONDED) {
                    pair(source.getDevice());
                } else {
                    negotiateMtu();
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
                    fail(Lang.t("плата отклонила подписку на ответы","Request rejected"));
                    return;
                }
                ready = true;
                queue.offer(new Command("ping"));
                drain();
            });
        }

        @Override public void onCharacteristicWrite(BluetoothGatt source, BluetoothGattCharacteristic ch, int status) {
            ui.post(() -> {
                if (!current(source) || pending == null || !RX.equals(ch.getUuid())) return;
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail(Lang.t("ошибка записи GATT ","GATT write error ") + status);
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

    private void pair(BluetoothDevice device) {
        try {
            IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(bondReceiver, filter, Context.RECEIVER_EXPORTED);
            else context.registerReceiver(bondReceiver, filter);
            bondReceiverRegistered = true;
            waitingForBond = true;
            listener.state(Lang.t("Bluetooth · введите код привязки","Bluetooth · enter pairing code"), false, false);
            deadline(60_000, Lang.t("Истекло время привязки","Pairing timed out"));
            int state = device.getBondState();
            if (state == BluetoothDevice.BOND_BONDED) {
                waitingForBond = false;
                negotiateMtu();
            } else if (state != BluetoothDevice.BOND_BONDING && !device.createBond()) {
                fail(Lang.t("Не удалось начать привязку Bluetooth","Could not start Bluetooth pairing"));
            }
        } catch (RuntimeException error) {
            fail(Lang.t("Ошибка доступа при привязке Bluetooth","Bluetooth pairing unavailable"));
        }
    }

    private void negotiateMtu() {
        deadline(7_000, Lang.t("Нет ответа на настройку MTU","MTU negotiation timed out"));
        if (!gatt.requestMtu(517)) subscribe();
    }

    private void subscribe() {
        BluetoothGattService service = gatt.getService(serviceId);
        if(service==null){fail(Lang.t("Сервис BLE исчез. Переподключите плату","BLE service disappeared. Reconnect."));return;}
        rx = service.getCharacteristic(RX);
        BluetoothGattCharacteristic tx = service.getCharacteristic(TX);
        if(rx==null || (rx.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE)==0){
            fail(Lang.t("Нет записи RX 0002. Проверьте устройство","Missing RX 0002 write channel. Check device."));return;
        }
        if(tx==null || (tx.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY)==0){
            fail(Lang.t("Нет TX 0003. Обновите прошивку до 4.0.1 через UPDATE-BLE.bat","Missing TX 0003. Install firmware 4.0.1 with UPDATE-BLE.bat."));return;
        }
        BluetoothGattDescriptor descriptor=tx.getDescriptor(CCCD);
        if(descriptor==null){
            fail(Lang.t("Нет CCCD 2902. Перевключите Bluetooth и проверьте прошивку","No CCCD 2902. Restart Bluetooth and check firmware."));return;
        }
        if(!gatt.setCharacteristicNotification(tx,true)){
            fail(Lang.t("Android не включил уведомления TX. Перевключите Bluetooth","Android could not enable TX notifications. Restart Bluetooth."));return;
        }
        deadline(7_000, Lang.t("Нет ответа на подписку BLE","BLE subscription timed out"));
        byte[] value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
        boolean accepted;
        if (Build.VERSION.SDK_INT >= 33) {
            accepted = gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS;
        } else {
            descriptor.setValue(value);
            accepted = gatt.writeDescriptor(descriptor);
        }
        if (!accepted) fail(Lang.t("не удалось подписаться на ответы","Subscription failed"));
    }

    @Override public String send(Command command) {
        if (!verified || closed) return Lang.t("Bluetooth: соединение ещё не готово","Bluetooth not ready");
        if (command.name.equals("stats") && mtu < 240) {
            return Lang.t("Для статистики через этот BLE-канал используйте Wi-Fi","Statistics require Wi-Fi");
        }
        if (command.bytes().length > Math.min(512, mtu - 3)) {
            return Lang.t("Команда длиннее лимита BLE (","Command exceeds BLE limit (") + (mtu - 3) + Lang.t(" байт). Используйте Wi-Fi"," bytes). Use Wi-Fi");
        }
        if (!queue.offer(command)) return Lang.t("BLE: очередь заполнена","BLE queue full");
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
        deadline(9_000, Lang.t("Нет ответа на команду BLE","No response to BLE command") + " · " + pending.name);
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
        if (!accepted) fail(Lang.t("запись GATT не запущена","GATT write failed"));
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
            prefs.edit().putString("bleBoard",gatt.getDevice().getAddress()).apply();
            listener.state("Bluetooth · " + (serviceId.equals(SECURE) ? "Pult Secure" : "ESP32-HID") + " · MTU " + mtu, true, false);
        }
        listener.reply(command, notification, SystemClock.elapsedRealtime() - started);
        drain();
    }

    private void deadline(long millis, String message) {
        timeoutMessage = message;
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
        waitingForBond = false;
        if (bondReceiverRegistered) {
            context.unregisterReceiver(bondReceiver);
            bondReceiverRegistered = false;
        }
        ui.removeCallbacksAndMessages(null);
        queue.clear();
        stopScan();
        if (gatt != null) {
            try { gatt.close(); } catch (RuntimeException ignored) { }
            gatt = null;
        }
    }
}
