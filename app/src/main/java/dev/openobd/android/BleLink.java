package dev.openobd.android;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.content.Context;
import android.os.Build;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static android.bluetooth.BluetoothGattCharacteristic.*;

/** Subscribe before signalling readiness. Only use known serial layouts with matching properties. */
@SuppressLint("MissingPermission")
final class BleLink extends Link {
    private static UUID uuid(String s) {
        return UUID.fromString(s.length() == 4 ? "0000" + s + "-0000-1000-8000-00805f9b34fb" : s);
    }
    private static final UUID CCC = uuid("2902");
    // Service, notification, write. Some adapters reverse the two vendor characteristics.
    private static final String[][] LAYOUTS = {
        {"18f0", "2af0", "2af1"},
        {"fff0", "fff1", "fff2"},
        {"fff0", "fff2", "fff1"},
        {"ffe0", "ffe1", "ffe1"},
        {"ffe0", "ffe1", "ffe2"},
        {"6e400001-b5a3-f393-e0a9-e50e24dcca9e", "6e400003-b5a3-f393-e0a9-e50e24dcca9e",
                "6e400002-b5a3-f393-e0a9-e50e24dcca9e"}
    };

    private final Context context;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic rx, tx;
    private BluetoothGattDescriptor subscription;

    BleLink(Context context, Listener listener) {
        super(listener);
        this.context = context.getApplicationContext();
    }

    @Override void open(BluetoothDevice device) {
        try {
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE);
            if (gatt == null) fail("无法建立 BLE 连接");
        } catch (RuntimeException e) {
            fail("请检查蓝牙权限和读取器状态");
        }
    }

    @Override void release() {
        if (gatt != null) {
            try { gatt.disconnect(); } catch (RuntimeException ignored) {}
            try { gatt.close(); } catch (RuntimeException ignored) {}
            gatt = null;
        }
    }

    @SuppressWarnings("deprecation")
    @Override void write(byte[] bytes) {
        int type = (tx.getProperties() & PROPERTY_WRITE) != 0 ? WRITE_TYPE_DEFAULT : WRITE_TYPE_NO_RESPONSE;
        boolean accepted;
        if (Build.VERSION.SDK_INT >= 33) {
            accepted = gatt.writeCharacteristic(tx, bytes, type) == BluetoothStatusCodes.SUCCESS;
        } else {
            tx.setWriteType(type);
            accepted = tx.setValue(bytes) && gatt.writeCharacteristic(tx);
        }
        if (!accepted) fail("蓝牙未能发送命令，请重新连接");
    }

    private boolean match(String[] layout) {
        BluetoothGattService s = gatt.getService(uuid(layout[0]));
        if (s == null) return false;
        BluetoothGattCharacteristic n = s.getCharacteristic(uuid(layout[1]));
        BluetoothGattCharacteristic w = s.getCharacteristic(uuid(layout[2]));
        if (n == null || w == null || (n.getProperties() & (PROPERTY_NOTIFY | PROPERTY_INDICATE)) == 0 ||
                (w.getProperties() & (PROPERTY_WRITE | PROPERTY_WRITE_NO_RESPONSE)) == 0) return false;
        subscription = n.getDescriptor(CCC);
        if (subscription == null) return false;
        rx = n;
        tx = w;
        return true;
    }

    @SuppressWarnings("deprecation")
    private void subscribe() {
        for (BluetoothGattService s : gatt.getServices()) {
            StringBuilder description = new StringBuilder("BLE ").append(s.getUuid());
            for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                description.append(" / ").append(c.getUuid()).append(" (").append(c.getProperties()).append(')');
            }
            listener.onDetail(description.toString());
        }
        for (String[] layout : LAYOUTS) {
            if (!match(layout)) continue;
            listener.onDetail("RX " + rx.getUuid() + "  TX " + tx.getUuid());
            if (!gatt.setCharacteristicNotification(rx, true)) {
                fail("无法开启蓝牙通知");
                return;
            }
            byte[] value = (rx.getProperties() & PROPERTY_NOTIFY) != 0 ?
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE : BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
            boolean accepted;
            if (Build.VERSION.SDK_INT >= 33) {
                accepted = gatt.writeDescriptor(subscription, value) == BluetoothStatusCodes.SUCCESS;
            } else {
                accepted = subscription.setValue(value) && gatt.writeDescriptor(subscription);
            }
            if (!accepted) fail("订阅蓝牙通知失败");
            return;
        }
        fail("未找到兼容的 BLE 串口，可尝试已配对的经典蓝牙");
    }

    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int code, int state) {
            post(() -> {
                if (code != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) {
                    fail("BLE 连接已结束（" + code + "）");
                } else if (state == BluetoothProfile.STATE_CONNECTED) {
                    listener.onStatus("正在识别 BLE 数据通道…");
                    try {
                        if (!g.discoverServices()) fail("读取蓝牙服务失败");
                    } catch (RuntimeException e) { fail("蓝牙服务不可用"); }
                }
            });
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int code) {
            post(() -> {
                if (code != BluetoothGatt.GATT_SUCCESS) { fail("服务发现失败（" + code + "）"); return; }
                try { subscribe(); } catch (RuntimeException e) { fail("无法订阅数据通道"); }
            });
        }

        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int code) {
            post(() -> {
                if (d != subscription) return;
                if (code == BluetoothGatt.GATT_SUCCESS) listener.onReady();
                else fail("订阅失败（" + code + "）");
            });
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int code) {
            post(() -> {
                if (tx != c) return;
                if (code == BluetoothGatt.GATT_SUCCESS) listener.onWritten();
                else fail("发送失败（" + code + "）");
            });
        }

        @Override @SuppressWarnings("deprecation")
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            receive(c, c.getValue());
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] bytes) {
            receive(c, bytes);
        }

        private void receive(BluetoothGattCharacteristic c, byte[] bytes) {
            if (bytes == null) return;
            String packet = new String(bytes, StandardCharsets.US_ASCII);
            post(() -> { if (rx == c) listener.onBytes(packet); });
        }
    };
}
