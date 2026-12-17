package dev.openobd.android.core;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** OBD-II service 01. Headers are disabled, so never assume two lines come from the same ECU. */
public final class Obd {
    private Obd() {}
    public static final String VOLTAGE = "ATRV";
    private static final Pattern VOLTS = Pattern.compile("(?i)^([0-9]{1,2}(?:\\.[0-9]{1,3})?)\\s*V$");
    private static final Pattern HEX = Pattern.compile("[0-9A-F]+");
    private static final Map<Integer, Metric> catalog = new LinkedHashMap<>();

    public static final class Metric {
        public final int pid;
        public final String label, unit;
        private final int width, places;
        private final double scale, offset;

        private Metric(int pid, String label, String unit, int width, double scale, double offset, int places) {
            this.pid = pid;
            this.label = label;
            this.unit = unit;
            this.width = width;
            this.scale = scale;
            this.offset = offset;
            this.places = places;
        }

        public String request() { return pid < 0 ? VOLTAGE : command(pid); }

        public String decode(String response) {
            if (pid < 0) {
                for (String line : response.split("[\\r\\n>]")) {
                    Matcher match = VOLTS.matcher(line.trim());
                    if (match.matches()) return match.group(1);
                }
                return null;
            }
            Set<String> values = new LinkedHashSet<>();
            for (long raw : payloads(pid, width, response)) {
                values.add(String.format(Locale.ROOT, "%." + places + "f", raw * scale + offset));
            }
            if (values.isEmpty()) return null;
            StringBuilder result = new StringBuilder();
            for (String value : values) {
                if (result.length() > 0) result.append(" / ");
                result.append(value);
            }
            return result.toString();
        }
    }

    public static final Metric SUPPLY = new Metric(-1, "OBD 接口电压", "V", 0, 0, 0, 1);

    private static void add(int pid, String label, String unit, int bytes, double scale, double offset, int decimals) {
        catalog.put(pid, new Metric(pid, label, unit, bytes, scale, offset, decimals));
    }

    private static void percent(int pid, String label) {
        add(pid, label, "%", 1, 100.0 / 255, 0, 1);
    }

    static {
        percent(0x04, "发动机负荷");
        add(0x05, "冷却液温度", "°C", 1, 1, -40, 0);
        add(0x0A, "燃油压力", "kPa", 1, 3, 0, 0);
        add(0x0B, "进气歧管绝对压力", "kPa", 1, 1, 0, 0);
        add(0x0C, "发动机转速", "rpm", 2, 0.25, 0, 1);
        add(0x0D, "车速", "km/h", 1, 1, 0, 0);
        add(0x0E, "点火提前角", "°", 1, 0.5, -64, 1);
        add(0x0F, "进气温度", "°C", 1, 1, -40, 0);
        add(0x10, "空气流量", "g/s", 2, 0.01, 0, 2);
        percent(0x11, "节气门位置");
        add(0x1F, "发动机运行时间", "s", 2, 1, 0, 0);
        add(0x21, "故障灯亮后行驶距离", "km", 2, 1, 0, 0);
        percent(0x2F, "燃油液位");
        add(0x33, "大气压力", "kPa", 1, 1, 0, 0);
        add(0x42, "控制模块电压", "V", 2, 0.001, 0, 3);
        percent(0x45, "相对节气门位置");
        add(0x46, "环境温度", "°C", 1, 1, -40, 0);
        percent(0x49, "加速踏板位置 D");
        percent(0x4A, "加速踏板位置 E");
        add(0x5C, "发动机油温", "°C", 1, 1, -40, 0);
        add(0x5E, "发动机燃油流量", "L/h", 2, 0.05, 0, 2);
        add(0x61, "驾驶员请求扭矩比例", "%", 1, 1, -125, 0);
        add(0x62, "发动机实际扭矩比例", "%", 1, 1, -125, 0);
        add(0x63, "发动机参考扭矩", "N·m", 2, 1, 0, 0);
    }

    public static Map<Integer, Metric> catalog() { return Collections.unmodifiableMap(catalog); }

    public static String command(int pid) {
        return String.format(Locale.ROOT, "01%02X", pid);
    }

    // Parse one complete line at a time. Discard echoes, errors, wrong PIDs and incomplete frames.
    private static List<Long> payloads(int pid, int width, String response) {
        List<Long> values = new ArrayList<>();
        String prefix = String.format(Locale.ROOT, "41%02X", pid);
        for (String line : response.toUpperCase(Locale.ROOT).split("[\\r\\n>]")) {
            String hex = line.replaceFirst("^\\s*SEARCHING\\.{1,3}", "").replaceAll("\\s+", "");
            if (hex.length() != 4 + width * 2 || !hex.startsWith(prefix) || !HEX.matcher(hex).matches()) continue;
            values.add(Long.parseLong(hex.substring(4), 16));
        }
        return values;
    }

    /** Return null when no valid response arrived. Keep page selectors separate from measurement PIDs. */
    public static BitSet supported(int page, String response) {
        List<Long> masks = payloads(page, 4, response);
        if (masks.isEmpty()) return null;
        BitSet bits = new BitSet(257);
        for (long mask : masks) {
            for (int i = 0; i < 32; i++) {
                if ((mask & (1L << (31 - i))) != 0) bits.set(page + i + 1);
            }
        }
        return bits;
    }
}
