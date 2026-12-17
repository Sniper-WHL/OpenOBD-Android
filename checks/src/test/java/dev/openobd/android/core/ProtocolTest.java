package dev.openobd.android.core;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public final class ProtocolTest implements Session.Sink {
    private static int checks;
    private final Session session = new Session(this);
    private final Map<String, String> values = new HashMap<>();
    private final Demo demo = new Demo();

    @Override public void onReply(String command, String raw) {}
    @Override public void onReading(Obd.Metric m, String value) { values.put(m.request(), value); }

    private static void expect(Object expected, Object actual) {
        checks++;
        if (!Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
    private static String decode(int id, String raw) { return Obd.catalog().get(id).decode(raw); }

    private static void parsing() {
        expect("12.6", Obd.SUPPLY.decode("ATRV\r12.6V\r>"));
        expect(null, Obd.SUPPLY.decode("NO DATA\r>"));
        expect("12.345", decode(0x42, "41 42 30 39\r>"));
        expect("83", decode(5, "0105\r41 05 7B\r>"));
        expect("-40", decode(0x46, "414600"));
        expect("1726.0", decode(0x0C, "41 0c 1a f8"));
        expect("50.2", decode(0x2F, "41 2F 80"));
        expect("0", decode(0x0D, "41 0D 00"));
        expect("15.50", decode(0x5E, "41 5E 01 36"));
        expect("-1", decode(0x61, "41617C"));
        expect(null, decode(0x42, "41 42 30\r39\r>"));  // two lines must never be combined
        expect(null, decode(5, "410D30\rNO DATA"));
        expect(null, decode(5, "stale 41057B"));
        expect(null, decode(5, "7F 01 12\r>"));
        expect("30 / 31", decode(5, "410546\r410547\r410546"));
        expect(null, Obd.supported(0, "4100FFFFFFFF00"));
        expect(null, Obd.supported(0, "NO DATA"));
        BitSet mask = Obd.supported(0, "0100\rSEARCHING...41 00 80 00 00 01\r41 00 00 10 00 00\r>");
        expect("{1, 12, 32}", mask.toString());
        expect("{33, 64}", Obd.supported(32, "412080000001").toString());
    }

    private void exchange(String request, String response) {
        expect(request, session.next());
        expect(null, session.next());
        for (int i = 0; i < response.length(); i++) {
            expect(i == response.length() - 1, session.receive(response.substring(i, i + 1)));
        }
        expect(false, session.receive("\r\n>"));
    }

    private void init() {
        session.scan();
        for (String q : new String[]{"ATZ", "ATE0", "ATL0", "ATH0", "ATSP0", "ATRV"}) exchange(q, demo.answer(q));
    }

    private void capabilityGating() {
        init();
        exchange("0100", "NO DATA\r>");
        expect(false, session.busy());
        expect(false, session.hasMap());
        expect("13.8", values.get("ATRV"));
        expect(0, session.validReadings());
        init();
        exchange("0100", "410008000000\r>");
        exchange("0105", "NO DATA\r>");
        expect(true, session.mapComplete());
        expect(false, session.busy());
        expect("{5}", session.reported().toString());
        expect(null, values.get("0105"));
        init();
        exchange("0100", "41 00 00 08 00 01\r>");
        exchange("0120", "CAN ERROR\r>");
        exchange("010D", "41 0D 00\r>");
        expect(1, session.validReadings());
        expect(false, session.mapComplete());
        expect("{13}", session.reported().toString());
        expect(false, session.busy());
        init();
        exchange("0100", "410080000000\r>"); // PID 01 has no decoder
        expect(false, session.busy());
        expect("{1}", session.reported().toString());
        init();
        for (int pid = 0; pid <= 0xE0; pid += 32) {
            exchange(Obd.command(pid), String.format("41%02X00000001>", pid));
        }
        expect(false, session.busy());
        expect(0, session.reported().cardinality());
    }

    private void refresh() {
        init();
        for (String q : new String[]{"0100", "0120", "0140", "0105", "010C", "010D", "0142", "0146"}) {
            exchange(q, demo.answer(q));
        }
        expect(false, session.busy());
        expect(5, session.validReadings());
        expect("{5, 12, 13, 66, 70}", session.reported().toString());
        expect("25", values.get("0146"));
        BitSet onlySpeed = new BitSet();
        onlySpeed.set(13);
        onlySpeed.set(0x5E); // not supported by the simulated vehicle
        session.refresh(onlySpeed);
        exchange("010D", "NO DATA\r>");
        exchange("ATRV", "12.3V\r>");
        expect(null, values.get("010D"));
        expect(false, session.busy());
        expect(0, session.validReadings());
        session.refresh(new BitSet());
        expect(false, session.busy());
        session.refresh(session.reported());
        expect("0105", session.next());
        session.cancelRemaining();
        expect(true, session.busy());
        expect(true, session.receive("41054F>"));
        expect(false, session.busy());
        expect(null, session.next());
    }

    private static void export() {
        Journal journal = new Journal(true);
        journal.message("SIMULATED RAW\r\n>010D");
        journal.reading(Obd.catalog().get(13), "0");
        journal.reading(Obd.catalog().get(13), null);
        expect(1, journal.size());
        expect(true, journal.csv().contains(",模拟,010D,车速,0,km/h"));
        expect(false, journal.csv().contains("SIMULATED RAW"));
        expect(true, journal.text().contains("SIMULATED RAW"));
        for (int i = 0; i < 10000; i++) journal.reading(Obd.SUPPLY, "13.8");
        expect(true, journal.trimmed());
        expect(10000, journal.size());
        expect(false, journal.csv().contains("010D"));
    }

    public static void main(String[] args) {
        parsing();
        new ProtocolTest().capabilityGating();
        new ProtocolTest().refresh();
        export();
        System.out.println("Protocol, cancel and export tests passed (" + checks + " assertions).");
    }
}
