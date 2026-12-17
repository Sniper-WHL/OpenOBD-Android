package dev.openobd.android;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import dev.openobd.android.core.Obd;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.Map;

/** View bindings for a single scrollable instrument panel. */
final class Dashboard {
    private static final int INK = 0xff102642, MUTED = 0xff51667e, BLUE = 0xff1354c2,
            MINT = 0xff53e3c0, WHITE = 0xffffffff, PALE = 0xffeaf1fe, BG = 0xfff1f5fa;
    private final Activity host;
    private final LinearLayout readings;
    private final Map<Integer, TextView> values = new LinkedHashMap<>();
    final BitSet selected = new BitSet();
    final TextView status, linkName, adapterVolts, summary, note, supported, logInfo;
    final Button ble, serial, demo, disconnect, scan, live, logButton, exportLog, exportCsv;
    final LinearLayout connectActions, readActions;
    private final ScrollView viewport;

    Dashboard(Activity activity) {
        host = activity;
        viewport = new ScrollView(host);
        viewport.setFillViewport(true);
        viewport.setBackgroundColor(BG);
        LinearLayout root = column();
        root.setPadding(dp(16), dp(14), dp(16), dp(24));
        viewport.addView(root);
        host.setContentView(viewport);
        if (Build.VERSION.SDK_INT >= 35) {
            viewport.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
            viewport.requestApplyInsets();
        }
        LinearLayout head = row();
        ImageView mark = new ImageView(host);
        mark.setImageResource(R.drawable.ic_openobd);
        head.addView(mark, dp(36), dp(36));
        TextView brand = title("OpenOBD", 23, INK);
        brand.setPadding(dp(10), 0, 0, 0);
        head.addView(brand, flex());
        status = title("未连接", 13, MUTED);
        head.addView(status);
        root.addView(head, margin(0, 12));

        LinearLayout connection = card(root, INK);
        linkName = title(host.getString(R.string.connect_prompt), 20, WHITE);
        connection.addView(linkName);
        note = text("车辆停稳通电后，选择读取器的蓝牙连接方式。", 14, 0xffc5d5ea);
        connection.addView(note, margin(6, 6));
        adapterVolts = title("", 15, MINT);
        adapterVolts.setVisibility(View.GONE);
        connection.addView(adapterVolts, margin(2, 6));
        connectActions = row();
        ble = button("搜索 BLE", INK, MINT);
        serial = button("已配对设备", WHITE, 0xff2a4668);
        pair(connectActions, ble, serial);
        connection.addView(connectActions, margin(6, 0));
        demo = button("试用模拟数据", 0xffc5e0ff, 0xff193657);
        connection.addView(demo, margin(8, 0));
        disconnect = button("断开连接", WHITE, 0xff2a4668);
        connection.addView(disconnect, margin(6, 0));

        LinearLayout data = card(root, WHITE);
        data.addView(title("车辆数据", 20, INK));
        summary = text("", 14, MUTED);
        data.addView(summary, margin(6, 4));
        readActions = row();
        scan = button("读取一次", WHITE, BLUE);
        live = button("连续刷新", BLUE, PALE);
        pair(readActions, scan, live);
        data.addView(readActions, margin(8, 4));
        readings = column();
        data.addView(readings);
        supported = text("", 13, MUTED);
        supported.setTextIsSelectable(true);
        data.addView(supported, margin(8, 0));

        LinearLayout logs = card(root, WHITE);
        logs.addView(title("采集记录", 20, INK));
        logInfo = text("数据保存在本次会话中", 14, MUTED);
        logs.addView(logInfo, margin(6, 4));
        logButton = button("查看原始响应", BLUE, PALE);
        logs.addView(logButton, margin(8, 0));
        LinearLayout actions = row();
        exportLog = button("导出 TXT", BLUE, PALE);
        exportCsv = button("导出 CSV", BLUE, PALE);
        pair(actions, exportLog, exportCsv);
        logs.addView(actions, margin(8, 0));
        root.addView(text("开始读取后会发送标准诊断查询。切到后台将断开连接，更换设备前请先导出记录。", 13, MUTED), margin(2, 0));
    }

    void mode(boolean active, boolean ready, boolean busy, boolean refreshing, boolean simulated) {
        visible(connectActions, !active);
        visible(demo, !active);
        visible(disconnect, active);
        disconnect.setText(simulated ? "退出演示" : "断开连接");
        visible(readActions, ready);
        visible(supported, supported.length() > 0);
        enabled(scan, ready && !busy);
        live.setText(refreshing ? "停止刷新" : "连续刷新");
        enabled(live, ready && (refreshing || (!busy && !selected.isEmpty())));
        if (simulated) {
            status.setText("模拟数据");
            status.setTextColor(0xff9f4800);
        } else {
            status.setText(ready ? "读取器已连接" : active ? "连接中" : "未连接");
            status.setTextColor(ready ? 0xff04725d : MUTED);
        }
    }

    void clearMetrics() {
        readings.removeAllViews();
        values.clear();
        selected.clear();
        adapterVolts.setText("");
        adapterVolts.setVisibility(View.GONE);
        supported.setText("");
    }

    void showValue(Obd.Metric metric, String value, Runnable changed) {
        if (metric.pid < 0) {
            adapterVolts.setText(host.getString(R.string.supply, value == null ? "无响应" : value + " V"));
            visible(adapterVolts, true);
            return;
        }
        TextView field = values.get(metric.pid);
        if (field == null) {
            selected.set(metric.pid);
            View divider = new View(host);
            divider.setBackgroundColor(0xffe9eef5);
            readings.addView(divider, -1, dp(1));
            LinearLayout line = row();
            line.setMinimumHeight(dp(55));
            CheckBox check = new CheckBox(host);
            check.setButtonTintList(ColorStateList.valueOf(BLUE));
            check.setText(metric.label);
            check.setTextSize(14);
            check.setTextColor(INK);
            check.setMinHeight(dp(48));
            check.setChecked(true);
            check.setOnCheckedChangeListener((v, checked) -> {
                selected.set(metric.pid, checked);
                values.get(metric.pid).setAlpha(checked ? 1f : 0.45f);
                changed.run();
            });
            line.addView(check, flex());
            field = title("", 16, INK);
            field.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            field.setMaxWidth(dp(145));
            field.setPadding(dp(4), dp(8), 0, dp(8));
            line.addView(field);
            values.put(metric.pid, field);
            readings.addView(line);
        }
        field.setText(value == null ? "无响应" : value + " " + metric.unit);
        field.setTextColor(value == null ? MUTED : INK);
    }

    void logActions(int count, boolean hasText, boolean canSave, boolean simulated) {
        String prefix = simulated ? "演示数据 · " : "";
        logInfo.setText(host.getString(R.string.sample_total, prefix, count));
        enabled(logButton, hasText);
        enabled(exportLog, canSave && hasText);
        enabled(exportCsv, canSave && count > 0);
    }

    private void enabled(Button b, boolean value) {
        b.setEnabled(value);
        b.setAlpha(value ? 1f : 0.45f);
    }
    private void visible(View v, boolean show) { v.setVisibility(show ? View.VISIBLE : View.GONE); }
    private int dp(int n) { return Math.round(host.getResources().getDisplayMetrics().density * n); }
    private LinearLayout column() {
        LinearLayout v = new LinearLayout(host);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }
    private LinearLayout row() {
        LinearLayout v = new LinearLayout(host);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private LinearLayout.LayoutParams flex() { return new LinearLayout.LayoutParams(0, -2, 1f); }
    private LinearLayout.LayoutParams margin(int top, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(top), 0, dp(bottom));
        return p;
    }
    private void pair(LinearLayout row, Button left, Button right) {
        LinearLayout.LayoutParams p = flex();
        p.setMarginEnd(dp(8));
        row.addView(left, p);
        row.addView(right, flex());
    }
    private GradientDrawable bg(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }
    private LinearLayout card(LinearLayout parent, int color) {
        LinearLayout box = column();
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.setBackground(bg(color, 18));
        parent.addView(box, margin(0, 12));
        return box;
    }
    private TextView text(String label, int size, int color) {
        TextView t = new TextView(host);
        t.setText(label);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setLineSpacing(dp(2), 1);
        return t;
    }
    private TextView title(String label, int size, int color) {
        TextView v = text(label, size, color);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    private Button button(String label, int fg, int color) {
        Button b = new Button(host);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(fg);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x30006799), bg(color, 12), null));
        b.setMinHeight(dp(48));
        b.setPadding(dp(6), dp(8), dp(6), dp(8));
        return b;
    }
}
