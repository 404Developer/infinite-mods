package com.hytaleinfinite.circuitry.ui;

import com.hytaleinfinite.circuitry.energy.Battery;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeSet;

/** Retain the short presets on the arrows. Fine steps are a viewer choice, never a machine setting. */
final class ExportSteps {
    private static final NavigableSet<Long> PORTABLE = new TreeSet<>(
        List.of(100L, 500L, 1_000L, 5_000L, 10_000L, 25_000L, 50_000L, 100_000L));
    private static final NavigableSet<Long> LARGE = new TreeSet<>(
        List.of(100L, 1_000L, 5_000L, 10_000L, 25_000L, 50_000L, 100_000L, 200_000L));
    private static final NavigableSet<Long> FINE = new TreeSet<>();

    static {
        FINE.addAll(PORTABLE);
        FINE.addAll(LARGE);
        FINE.add((long) Integer.MAX_VALUE);
        for (long power = 1; power > 0; power <<= 1) FINE.add(power);
        for (long scale = 1; ; scale *= 10) {
            FINE.add(scale);
            if (scale <= Long.MAX_VALUE / 2) FINE.add(2 * scale);
            if (scale <= Long.MAX_VALUE / 5) FINE.add(5 * scale);
            if (scale > Long.MAX_VALUE / 10) break;
        }
    }

    private ExportSteps() {}

    static boolean adjust(Battery battery, boolean fine, boolean up) {
        long current = battery.outputLimit();
        long next = next(current, battery.maxTransfer(), battery.large(), fine, up);
        if (next == current) return false;
        battery.setOutputLimit(next);
        return true;
    }

    static long next(long current, long maximum, boolean large, boolean fine, boolean up) {
        var steps = fine ? FINE : large ? LARGE : PORTABLE;
        Long setting = up ? steps.higher(current) : steps.lower(current);
        return setting == null ? (up ? maximum : 0L) : Math.min(setting, maximum);
    }
}
