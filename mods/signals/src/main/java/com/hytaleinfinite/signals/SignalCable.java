package com.hytaleinfinite.signals;

import com.hytaleinfinite.api.world.Blocks;
import java.util.Arrays;
import java.util.List;
import java.util.StringJoiner;
import javax.annotation.Nullable;

/** The colour of one wire, or the independent signal levels at a bundled connection. */
final class SignalCable {
    enum Kind { INSULATED, BUNDLE, TAP, DISPLAY }

    // Stored selections are one-based. Keep this order stable in existing worlds.
    private static final String[] NAMES = {
        "White", "Orange", "Magenta", "Light blue", "Yellow", "Lime", "Pink", "Gray",
        "Light gray", "Cyan", "Purple", "Blue", "Brown", "Green", "Red", "Black"
    };

    final Kind kind;
    final int channel;
    private final byte[] levels;
    boolean queued;

    SignalCable(SignalPart template, @Nullable SignalPart saved) {
        int choice = saved == null ? template.channel : saved.channel;
        if (template.bundled) {
            kind = Kind.BUNDLE;
            channel = 0;
        } else if (template.ribbon) {
            kind = Kind.DISPLAY;
            channel = Math.clamp(choice, 1, 4);
        } else if (template.tap) {
            kind = Kind.TAP;
            channel = Math.clamp(choice, 1, NAMES.length);
        } else {
            kind = Kind.INSULATED;
            channel = template.channel;
        }
        levels = kind == Kind.BUNDLE || kind == Kind.DISPLAY ? new byte[NAMES.length] : null;
    }

    static boolean same(@Nullable SignalCable a, @Nullable SignalCable b) {
        return a == b || a != null && b != null && a.channel == b.channel && a.kind == b.kind;
    }

    boolean selector() { return kind == Kind.TAP || kind == Kind.DISPLAY; }
    boolean multi() { return levels != null; }

    void clear() {
        queued = false;
        if (multi()) {
            Arrays.fill(levels, (byte) 0);
        }
    }

    /** A display shows four at once. The Probe can still read all sixteen. */
    int read(int number, int single) {
        if (number < 1 || number > NAMES.length) {
            return 0;
        }
        return multi() ? levels[number - 1] : number == channel ? single : 0;
    }

    int mask() {
        int active = 0;
        for (int i = 0; i < levels.length; i++) {
            if (levels[i] > 0) {
                active |= 1 << i;
            }
        }
        return active;
    }

    static String active(int mask) {
        if (mask == 0) {
            return "None";
        }
        if (mask == 0xffff) {
            return "All";
        }
        boolean most = Integer.bitCount(mask) > 8;
        StringJoiner names = new StringJoiner(", ", most ? "All except " : "", "");
        for (int i = 0; i < NAMES.length; i++) {
            if (((mask & 1 << i) != 0) != most) {
                names.add(NAMES[i]);
            }
        }
        return names.toString();
    }

    void drive(int bits) {
        for (int i = 0; i < levels.length; i++) {
            if ((bits & 1 << i) != 0) {
                levels[i] = 15;
            }
        }
    }

    /** Merge matching colours. Return the highest new level, or zero for an unchanged cable. */
    int receive(SignalCable from, int strength) {
        if (from.kind == Kind.INSULATED) {
            int index = from.channel - 1;
            if (strength > levels[index]) {
                levels[index] = (byte) strength;
                return strength;
            }
            return 0;
        }
        int highest = 0;
        for (int i = 0; i < levels.length; i++) {
            if (from.levels[i] > levels[i]) {
                levels[i] = from.levels[i];
                highest = Math.max(highest, levels[i]);
            }
        }
        return highest;
    }

    String state(int drawn, int rise, int level) {
        if (kind == Kind.TAP) {
            return channel == 1 && level == 0 ? Blocks.DEFAULT_STATE : (level == 0 ? "Off" : "On") + channel;
        }
        if (kind == Kind.DISPLAY) {
            int mask = 0;
            for (int i = 0; i < 4; i++) {
                if (levels[(channel - 1) * 4 + i] != 0) {
                    mask |= 1 << i;
                }
            }
            return channel == 1 && mask == 0 ? Blocks.DEFAULT_STATE : "Bank" + channel + "_" + mask;
        }
        return drawn == 0 && level == 0 ? Blocks.DEFAULT_STATE
            : (level == 0 ? "Dark" : "Live") + drawn + (rise == 0 ? "" : "Up" + rise);
    }

    void inspect(List<String> lines, int level) {
        if (!multi()) {
            lines.add(NAMES[channel - 1] + " · " + level + " / 15");
            if (kind == Kind.TAP) {
                lines.add("Bundle at the back · F selects " + NAMES[channel % NAMES.length]);
            }
            return;
        }
        if (kind == Kind.DISPLAY) {
            lines.add("Bank " + channel + " / 4 · F changes bank");
        }
        for (int i = 0; i < NAMES.length; i += 4) {
            StringBuilder row = new StringBuilder();
            for (int j = i; j < i + 4; j++) {
                if (j > i) {
                    row.append(" · ");
                }
                row.append(NAMES[j]).append(' ').append(levels[j]);
            }
            lines.add(row.toString());
        }
    }
}
