package dev.openobd.android.core;

import java.util.Locale;

/** Offline, synthetic data. No Bluetooth calls. Uses the regular protocol state machine. */
public final class Demo {
    private int tick;
    public String answer(String command) {
        switch (command) {
            case "ATZ": return "ELM327 DEMO\r>";
            case "ATRV": return "13.8V\r>";
            case "0100": return "SEARCHING...\r41 00 08 18 00 01\r>";
            case "0120": return "41 20 00 00 00 01\r>";
            case "0140": return "41 40 44 00 00 00\r>";
            case "0105": return String.format(Locale.ROOT, "41 05 %02X\r>", 116 + (tick++ % 7));
            case "010C": return String.format(Locale.ROOT, "41 0C %04X\r>", 3100 + (tick * 47) % 360);
            case "010D": return "41 0D 00\r>";
            case "0142": return String.format(Locale.ROOT, "41 42 %04X\r>", 13700 + (tick * 18) % 120);
            case "0146": return "41 46 41\r>";
            default: return command.startsWith("AT") ? "OK\r>" : "NO DATA\r>";
        }
    }
}
