package dev.openobd.android.core;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.Map;

/** One command at a time. A scan and a live refresh use the same prompt-framed data path. */
public final class Session {
    public interface Sink {
        void onReply(String command, String raw);
        void onReading(Obd.Metric metric, String value);
    }

    private final Sink sink;
    private final ArrayDeque<String> pending = new ArrayDeque<>();
    private final StringBuilder buffer = new StringBuilder();
    private final BitSet reported = new BitSet();
    private String inFlight;
    private boolean completeMap;
    private boolean receivedMap;
    private boolean hasVoltage;
    private int successes;

    public Session(Sink sink) { this.sink = sink; }

    public void scan() {
        if (busy()) throw new IllegalStateException("A command is pending");
        reported.clear();
        completeMap = receivedMap = hasVoltage = false;
        successes = 0;
        // AT commands configure or read the adapter. 0100 is the first vehicle query.
        for (String s : new String[]{"ATZ", "ATE0", "ATL0", "ATH0", "ATSP0", Obd.VOLTAGE, "0100"}) pending.add(s);
    }

    public void refresh(BitSet selected) {
        if (busy()) throw new IllegalStateException("A command is pending");
        successes = 0;
        // Do not keep a session alive by polling the adapter's supply alone.
        for (Map.Entry<Integer, Obd.Metric> entry : Obd.catalog().entrySet()) {
            int pid = entry.getKey();
            if (reported.get(pid) && selected.get(pid)) pending.add(entry.getValue().request());
        }
        if (!pending.isEmpty() && hasVoltage) pending.add(Obd.VOLTAGE);
    }

    public boolean busy() { return inFlight != null || !pending.isEmpty(); }
    public void cancelRemaining() { pending.clear(); }
    public boolean hasMap() { return receivedMap; }
    public boolean mapComplete() { return completeMap; }
    public int validReadings() { return successes; }
    public BitSet reported() { return (BitSet) reported.clone(); }
    public String inFlight() { return inFlight; }

    public String next() {
        if (inFlight != null || pending.isEmpty()) return null;
        buffer.setLength(0);
        inFlight = pending.removeFirst();
        return inFlight;
    }

    /** Return true only after the current command has a prompt. */
    public boolean receive(String part) {
        if (inFlight == null) return false;
        int at = part.indexOf('>');
        buffer.append(part, 0, at < 0 ? part.length() : at);
        if (buffer.length() > 16384) throw new IllegalStateException("读取器响应过长");
        if (at < 0) return false;
        String cmd = inFlight;
        inFlight = null;
        String raw = buffer.toString().trim();
        sink.onReply(cmd, raw);
        if (cmd.equals(Obd.VOLTAGE)) {
            String v = Obd.SUPPLY.decode(raw);
            if (v != null) hasVoltage = true;
            sink.onReading(Obd.SUPPLY, v);
        } else if (cmd.startsWith("01")) {
            int pid = Integer.parseInt(cmd.substring(2), 16);
            if (pid % 32 == 0) {
                addPage(pid, raw);
            } else {
                Obd.Metric metric = Obd.catalog().get(pid);
                String value = metric.decode(raw);
                if (value != null) successes++;
                sink.onReading(metric, value);
            }
        }
        return true;
    }

    private void addPage(int page, String raw) {
        BitSet bits = Obd.supported(page, raw);
        if (bits != null) {
            receivedMap = true;
            boolean more = page < 0xE0 && bits.get(page + 32);
            bits.clear(page + 32);
            reported.or(bits);
            if (more) {
                pending.add(Obd.command(page + 32));
                return;
            }
            completeMap = true;
        }
        // A missing page does not invalidate earlier, successfully read pages.
        for (Obd.Metric metric : Obd.catalog().values()) {
            if (reported.get(metric.pid)) pending.add(metric.request());
        }
    }
}
