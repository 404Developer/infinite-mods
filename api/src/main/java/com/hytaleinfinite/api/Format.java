package com.hytaleinfinite.api;

import java.util.Locale;

/** Numbers as players read them. */
public final class Format {
    private Format() {}

    /** 1234567 as "1,234,567". */
    public static String number(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    /** A float with at most one decimal: 16 as "16", 2.5 as "2.5". */
    public static String number(float value) {
        if (value == Math.rint(value) && Math.abs(value) < 1.0e15f) {
            return number((long) value);
        }
        return String.format(Locale.ROOT, "%,.1f", value);
    }
}
