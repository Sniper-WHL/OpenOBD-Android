package dev.openobd.android.core;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** In-memory, bounded capture. Only known metric fields go into a spreadsheet. */
public final class Journal {
    private final SimpleDateFormat clock = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT);
    private final ArrayDeque<String> raw = new ArrayDeque<>();
    private final ArrayDeque<String> samples = new ArrayDeque<>();
    private int characters;
    private boolean trimmed;
    private final boolean demo;

    public Journal(boolean demo) { this.demo = demo; }

    public void message(String what) {
        String line = "[" + clock.format(new Date()) + "] " + what.replace("\r\n", "\n").replace('\r', '\n') + "\n";
        raw.addLast(line);
        characters += line.length();
        while (characters > 240000) {
            characters -= raw.removeFirst().length();
            trimmed = true;
        }
    }

    public void reading(Obd.Metric metric, String value) {
        if (value == null) return;
        if (samples.size() >= 10000) {
            samples.removeFirst();
            trimmed = true;
        }
        samples.addLast(clock.format(new Date()) + "," + (demo ? "模拟" : "蓝牙") + "," +
                metric.request() + "," + metric.label + "," + value + "," + metric.unit + "\r\n");
    }

    public int size() { return samples.size(); }
    public boolean hasRaw() { return !raw.isEmpty(); }
    public boolean trimmed() { return trimmed; }

    public String csv() {
        StringBuilder result = new StringBuilder("\uFEFF本地时间,来源,查询,参数,读数,单位\r\n");
        for (String row : samples) result.append(row);
        return result.toString();
    }

    public String text() {
        StringBuilder result = new StringBuilder(demo ? "OpenOBD · 模拟数据\n" : "OpenOBD · 蓝牙采集\n");
        if (trimmed) result.append("部分早期记录已滚动移除\n");
        for (String line : raw) result.append(line);
        return result.toString();
    }
}
