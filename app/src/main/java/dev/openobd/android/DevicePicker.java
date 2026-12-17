package dev.openobd.android;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import java.util.ArrayList;
import java.util.List;

/** One picker per scan. Neither Bluetooth addresses nor device names are persisted. */
@SuppressLint("MissingPermission")
final class DevicePicker {
    interface Selected { void choose(BluetoothDevice device, String name, boolean classic); }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<BluetoothDevice> devices = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();
    private final ArrayAdapter<String> rows;
    private final AlertDialog dialog;
    private BluetoothLeScanner scanner;
    private final boolean classic;

    DevicePicker(Activity host, boolean serial, Selected selected) {
        classic = serial;
        ListView list = new ListView(host);
        rows = new ArrayAdapter<>(host, android.R.layout.simple_list_item_1, labels);
        list.setAdapter(rows);
        AlertDialog.Builder builder = new AlertDialog.Builder(host)
                .setTitle(serial ? "已配对的经典蓝牙设备" : "搜索 BLE 读取器…")
                .setView(list).setNegativeButton("取消", null);
        if (serial) builder.setNeutralButton("系统配对", (d, which) -> {
            try { host.startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
            catch (RuntimeException ignored) {}
        });
        dialog = builder.create();
        dialog.setOnDismissListener(d -> stop());
        list.setOnItemClickListener((parent, v, index, id) -> {
            BluetoothDevice device = devices.get(index);
            String name = names.get(index);
            dismiss();
            selected.choose(device, name, classic);
        });
    }

    void show(BluetoothAdapter adapter) {
        dialog.show();
        try {
            if (classic) {
                for (BluetoothDevice device : adapter.getBondedDevices()) {
                    if (device.getType() != BluetoothDevice.DEVICE_TYPE_LE) add(device, device.getName());
                }
                if (devices.isEmpty()) dialog.setTitle("请先在系统中配对读取器");
                return;
            }
            scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) { dialog.setTitle("BLE 不可用，请尝试经典蓝牙"); return; }
            scanner.startScan(callback);
            main.postDelayed(() -> {
                stop();
                dialog.setTitle(devices.isEmpty() ? "未发现设备，请检查供电和定位开关" : "请选择 BLE 读取器");
            }, 12000);
        } catch (RuntimeException ex) {
            stop();
            dialog.setTitle("无法获取设备，请检查蓝牙权限");
        }
    }

    private void add(BluetoothDevice device, String advertised) {
        String name = advertised == null ? "" : advertised.trim();
        int index = devices.indexOf(device);
        if (index < 0) {
            if (name.isEmpty()) name = "未命名设备";
            index = devices.size();
            devices.add(device);
            names.add(name);
            labels.add("");
        } else if (name.isEmpty() || name.equals(names.get(index))) {
            return;
        }
        String address = device.getAddress();
        names.set(index, name);
        labels.set(index, name + "  ·  " + address.substring(Math.max(0, address.length() - 5)));
        rows.notifyDataSetChanged();
    }

    private final ScanCallback callback = new ScanCallback() {
        @Override public void onScanResult(int kind, ScanResult result) {
            main.post(() -> {
                if (scanner == null || result == null || result.getDevice() == null) return;
                try {
                    String name = result.getScanRecord() == null ? null : result.getScanRecord().getDeviceName();
                    if (name == null || name.trim().isEmpty()) name = result.getDevice().getName();
                    add(result.getDevice(), name);
                } catch (SecurityException ex) { stop(); dialog.setTitle("请重新授权附近设备权限"); }
            });
        }
        @Override public void onScanFailed(int code) {
            main.post(() -> {
                if (scanner == null) return;
                stop();
                dialog.setTitle("扫描失败（" + code + "），请稍后重试");
            });
        }
    };

    private void stop() {
        main.removeCallbacksAndMessages(null);
        if (scanner != null) {
            try { scanner.stopScan(callback); } catch (RuntimeException ignored) {}
            scanner = null;
        }
    }

    void dismiss() {
        stop();
        dialog.dismiss();
    }
}
