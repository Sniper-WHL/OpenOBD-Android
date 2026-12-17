package dev.openobd.android;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import dev.openobd.android.core.Demo;
import dev.openobd.android.core.Journal;
import dev.openobd.android.core.Obd;
import dev.openobd.android.core.Session;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.BitSet;
import java.util.Date;
import java.util.Locale;

public final class MainActivity extends Activity implements Link.Listener, Session.Sink {
    private static final int PERMISSIONS = 1, ENABLE_BT = 2, SAVE = 3;
    private static final String IDLE = "停稳车辆并通电，选择读取器的蓝牙连接方式。";
    private final Handler io = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> end("等待响应超时，请检查读取器后重连");
    private Dashboard ui;
    private DevicePicker picker;
    private Link link;
    private Demo demo;
    private Journal journal = new Journal(false);
    private Session session = new Session(this);
    private boolean classic, ready, active, live, draining, busy, wrote, prompted;
    private int emptyCycles;
    private String saving;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Dashboard(this);
        ui.ble.setOnClickListener(v -> chooseMode(false));
        ui.serial.setOnClickListener(v -> chooseMode(true));
        ui.demo.setOnClickListener(v -> beginDemo());
        ui.disconnect.setOnClickListener(v -> end(demo == null ? "连接已断开" : "已退出演示"));
        ui.scan.setOnClickListener(v -> scan());
        ui.live.setOnClickListener(v -> toggleLive());
        ui.logButton.setOnClickListener(v -> preview());
        ui.exportLog.setOnClickListener(v -> save(false));
        ui.exportCsv.setOnClickListener(v -> save(true));
        ui.summary.setText("连接后点“读取一次”，根据车辆支持的参数生成列表。");
        controls();
    }

    private void controls() {
        ui.mode(active, ready, busy, live, demo != null);
        ui.logActions(journal.size(), journal.hasRaw(), !busy && saving == null, demo != null);
        if (journal.trimmed()) ui.logInfo.append("  ·  保留最近记录");
    }

    private void chooseMode(boolean serial) {
        classic = serial;
        String[] grants;
        if (Build.VERSION.SDK_INT >= 31) {
            grants = serial ? new String[]{ Manifest.permission.BLUETOOTH_CONNECT } :
                    new String[]{ Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN };
        } else {
            grants = serial ? new String[0] : new String[]{ Manifest.permission.ACCESS_FINE_LOCATION };
        }
        for (String permission : grants) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(grants, PERMISSIONS);
                return;
            }
        }
        showPicker();
    }

    @SuppressLint("MissingPermission")
    private void showPicker() {
        try {
            BluetoothManager manager = getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null) { ui.note.setText("设备不支持蓝牙，可以试用模拟数据。"); return; }
            if (!adapter.isEnabled()) {
                startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), ENABLE_BT);
                return;
            }
            if (picker != null) picker.dismiss();
            picker = new DevicePicker(this, classic, this::connect);
            picker.show(adapter);
        } catch (RuntimeException e) {
            ui.note.setText("请在系统中检查蓝牙和附近设备权限。");
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != PERMISSIONS) return;
        boolean granted = results.length > 0;
        for (int result : results) granted &= result == PackageManager.PERMISSION_GRANTED;
        if (granted) showPicker();
        else ui.note.setText(Build.VERSION.SDK_INT >= 31 ? "请允许使用附近设备，再试一次。" :
                "此安卓版本扫描 BLE 需要定位权限和定位开关。也可使用已配对设备。");
    }

    private void reset(boolean simulated) {
        io.removeCallbacksAndMessages(null);
        journal = new Journal(simulated);
        session = new Session(this);
        ui.clearMetrics();
        ui.summary.setText("等待读取器就绪");
        active = true;
        ready = busy = live = draining = false;
        emptyCycles = 0;
    }

    private void beginDemo() {
        if (active) return;
        reset(true);
        demo = new Demo();
        ui.linkName.setText("演示模式");
        ui.note.setText("离线模拟，不连接车辆。可勾选指标并尝试连续刷新。");
        ready = true;
        scan();
    }

    private void connect(BluetoothDevice device, String name, boolean serial) {
        if (active) return;
        reset(false);
        String type = serial ? "经典蓝牙" : "BLE";
        ui.linkName.setText(name);
        onStatus("正在连接" + type + "…");
        controls();
        link = serial ? new SerialLink(this) : new BleLink(this, this);
        io.postDelayed(timeout, 20000);
        link.open(device);
    }

    @Override public void onStatus(String message) {
        ui.note.setText(message);
        onDetail(message);
    }

    @Override public void onDetail(String message) { journal.message(message); }

    @Override public void onReady() {
        io.removeCallbacks(timeout);
        ready = true;
        onStatus("数据通道已就绪，点击下方按钮查询车辆。");
        ui.summary.setText("等待读取车辆支持的项目");
        controls();
    }

    @Override public void onLost(String reason) { end(reason); }

    private void end(String reason) {
        io.removeCallbacksAndMessages(null);
        if (link != null) link.close();
        link = null;
        active = ready = busy = live = draining = false;
        ui.linkName.setText(R.string.connect_prompt);
        if (demo != null) {
            demo = null;
            journal = new Journal(false);
            ui.clearMetrics();
            ui.summary.setText("已退出模拟数据，连接读取器开始采集。");
            ui.note.setText(IDLE);
        } else {
            onStatus(reason);
            ui.summary.setText(ui.selected.isEmpty() && journal.size() == 0 ?
                    "未连接，可查看记录后重试。" : "已停止采集，以下为断开前的读数。");
            if (ui.adapterVolts.length() > 0) ui.adapterVolts.append("（上次）");
        }
        controls();
    }

    @Override protected void onStop() {
        if (picker != null) picker.dismiss();
        if (active && demo == null) end("已切到后台，连接已关闭。");
        if (demo != null && live) toggleLive();
        super.onStop();
    }

    @Override protected void onDestroy() {
        io.removeCallbacksAndMessages(null);
        if (link != null) link.close();
        super.onDestroy();
    }

    private void scan() {
        if (!ready || busy) return;
        ui.clearMetrics();
        journal.message("开始识别标准参数");
        ui.summary.setText("正在初始化读取器…");
        session.scan();
        busy = true;
        controls();
        next();
    }

    private void toggleLive() {
        if (live) {
            live = false;
            draining = true;
            session.cancelRemaining();
            ui.summary.setText("正在停止刷新…");
            controls();
            return;
        }
        if (!ready || busy || ui.selected.isEmpty()) return;
        busy = live = true;
        emptyCycles = 0;
        journal.message("开始连续刷新");
        controls();
        refresh();
    }

    private void refresh() {
        if (!live || ui.selected.isEmpty()) {
            finish("已停止刷新");
            return;
        }
        session.refresh(ui.selected);
        ui.summary.setText(getString(R.string.live_count, ui.selected.cardinality()));
        next();
    }

    private void next() {
        if (!busy || !ready) return;
        String request = session.next();
        if (request == null) {
            if (draining) {
                finish("已停止刷新");
            } else if (live) {
                emptyCycles = session.validReadings() == 0 ? emptyCycles + 1 : 0;
                if (emptyCycles >= 3) {
                    finish("连续三轮未读到车辆数据，已暂停刷新");
                    return;
                }
                io.postDelayed(this::refresh, 950);
            } else {
                showMap();
            }
            return;
        }
        if (!live && request.startsWith("01")) {
            ui.summary.setText(request.equals("0100") ? "正在识别车辆协议和支持的参数…" : "正在读取 " + request + "…");
        }
        wrote = prompted = false;
        io.postDelayed(timeout, request.equals("0100") ? 30000 : 12000);
        if (demo != null) {
            String reply = demo.answer(request);
            io.postDelayed(() -> {
                onWritten();
                onBytes(reply);
            }, 45);
        } else if (link != null) {
            link.send(request);
        }
    }

    @Override public void onBytes(String bytes) {
        if (!busy || session.inFlight() == null) return;
        try {
            if (session.receive(bytes)) {
                prompted = true;
                advanceIfReady();
            }
        } catch (IllegalStateException e) {
            end("响应过长，请检查读取器类型");
        }
    }

    @Override public void onWritten() {
        if (!busy || wrote) return;
        wrote = true;
        advanceIfReady();
    }

    // An adapter can emit the prompt before Android acknowledges the GATT write.
    private void advanceIfReady() {
        if (!wrote || !prompted) return;
        io.removeCallbacks(timeout);
        io.postDelayed(this::next, demo == null ? 100 : 12);
    }

    @Override public void onReply(String command, String raw) {
        journal.message("> " + command + "\n" + (raw.isEmpty() ? "（空响应）" : raw));
    }

    @Override public void onReading(Obd.Metric metric, String value) {
        journal.reading(metric, value);
        ui.showValue(metric, value, this::controls);
        controls();
    }

    private void showMap() {
        BitSet reported = session.reported();
        if (!session.hasMap()) {
            finish("未收到标准参数列表。请检查车辆是否通电或查看原始响应，部分车辆只提供厂商专用数据。");
            return;
        }
        StringBuilder pids = new StringBuilder();
        for (int pid = reported.nextSetBit(1); pid >= 0; pid = reported.nextSetBit(pid + 1)) {
            if (pids.length() > 0) pids.append(' ');
            pids.append(String.format(Locale.ROOT, "%02X", pid));
        }
        if (pids.length() > 0) ui.supported.setText(getString(R.string.supported_pids, pids));
        String prefix = session.mapComplete() ? "" : "参数列表不完整。";
        int count = ui.selected.cardinality();
        int decoded = 0;
        for (int pid : Obd.catalog().keySet()) if (reported.get(pid)) decoded++;
        String message = getString(R.string.reading_summary, prefix, reported.cardinality(), decoded, session.validReadings());
        if (decoded > 0) message += count > 0 ? "勾选需要连续刷新的项目。" : "勾选后可连续刷新。";
        finish(message);
    }

    private void finish(String message) {
        busy = live = draining = false;
        ui.summary.setText(message);
        journal.message(message);
        controls();
    }

    private void preview() {
        String raw = journal.text();
        if (raw.length() > 9000) raw = "仅预览最近记录，导出 TXT 可查看更多。\n" + raw.substring(raw.length() - 9000);
        TextView text = new TextView(this);
        text.setText(raw);
        text.setTextIsSelectable(true);
        text.setTextSize(13);
        text.setTypeface(Typeface.MONOSPACE);
        int padding = Math.round(18 * getResources().getDisplayMetrics().density);
        text.setPadding(padding, padding, padding, padding);
        ScrollView content = new ScrollView(this);
        content.addView(text);
        new AlertDialog.Builder(this).setTitle("原始响应快照").setView(content)
                .setPositiveButton("关闭", null).show();
        content.post(() -> content.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void save(boolean csv) {
        if (busy || saving != null) return;
        saving = csv ? journal.csv() : journal.text();
        String time = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
        String file = "OpenOBD_" + (demo == null ? "" : "Demo_") + time + (csv ? ".csv" : ".txt");
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(csv ? "text/csv" : "text/plain").putExtra(Intent.EXTRA_TITLE, file);
        try {
            startActivityForResult(create, SAVE);
        } catch (RuntimeException e) {
            saving = null;
            toast("未找到系统文件选择器");
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == ENABLE_BT) {
            if (result == RESULT_OK) chooseMode(classic);
            else ui.note.setText("蓝牙未开启，可在开启后重试。");
        } else if (code == SAVE) {
            final String snapshot = saving;
            saving = null;
            controls();
            if (result != RESULT_OK || data == null || data.getData() == null) return;
            if (snapshot == null) { toast("保存中断，请重新导出"); return; }
            Uri target = data.getData();
            new Thread(() -> {
                try {
                    try (OutputStream out = getContentResolver().openOutputStream(target, "wt")) {
                        if (out == null) throw new IOException();
                        out.write(snapshot.getBytes(StandardCharsets.UTF_8));
                    }
                    runOnUiThread(() -> toast("记录已保存"));
                } catch (IOException | RuntimeException e) {
                    runOnUiThread(() -> toast("保存失败，请选择其他位置"));
                }
            }, "openobd-export").start();
        }
    }

    private void toast(String text) { Toast.makeText(getApplicationContext(), text, Toast.LENGTH_SHORT).show(); }
}
