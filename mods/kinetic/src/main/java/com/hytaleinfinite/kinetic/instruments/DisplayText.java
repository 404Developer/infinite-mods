package com.hytaleinfinite.kinetic.instruments;

import com.hytaleinfinite.api.world.Blocks;

/** The physical split flaps have one fixed alphabet. No player text is used as an asset path. */
final class DisplayText {
    static final int LIMIT = 96;
    static final int LINES = 64;

    private DisplayText() {}

    static String clean(String raw) { return clean(raw, LIMIT); }

    private static String clean(String raw, int limit) {
        StringBuilder result = new StringBuilder();
        int lines = 1;
        for (int i = 0; i < Math.min(limit, raw.length()); i++) {
            char ch = raw.charAt(i);
            if (ch >= 'a' && ch <= 'z') {
                ch = Character.toUpperCase(ch);
            }
            if (ch == '|' && ++lines > LINES) {
                break;
            }
            if (letterOrDigit(ch) || " .,:-+/?!%#>=*|".indexOf(ch) >= 0) {
                result.append(ch);
            }
        }
        return result.toString().strip();
    }

    private static boolean letterOrDigit(char ch) {
        return ch >= 'A' && ch <= 'Z' || ch >= '0' && ch <= '9';
    }

    /** A single # prints the live value. Double it for a literal number sign. */
    static String render(Instrument link) {
        Reading reading = link.reading;
        if (reading != null && link.mode == Instrument.Mode.ARRIVALS) {
            // A station can supply a full name and destination on every row. The editable filter stays at LIMIT.
            return clean(reading.lines(), LIMIT * LINES);
        }
        String pattern = link.value() > 0 && !link.litCaption.isEmpty() ? link.litCaption : link.caption;
        if (reading != null && pattern.isEmpty() && !reading.lines().isEmpty()) return clean(reading.lines(), LIMIT * LINES);
        if (reading == null || pattern.indexOf('#') < 0) {
            return pattern;
        }
        String value = reading.unit().equals("time") ? reading.label() : Long.toString(reading.value());
        var result = new StringBuilder();
        for (int i = 0; i < pattern.length(); i++) {
            if (pattern.charAt(i) != '#') {
                result.append(pattern.charAt(i));
            } else if (i + 1 < pattern.length() && pattern.charAt(i + 1) == '#') {
                result.append('#');
                i++;
            } else {
                result.append(value);
            }
        }
        return result.toString();
    }

    /** Read one line without allocating an array for every board on every frame. */
    static String line(String text, int index) {
        int start = 0;
        for (int i = 1; i < index; i++) {
            int end = text.indexOf('|', start);
            if (end < 0) {
                return "";
            }
            start = end + 1;
        }
        int end = text.indexOf('|', start);
        return text.substring(start, end < 0 ? text.length() : end).strip();
    }

    /** Long messages pause at the first letter, then advance at two characters per second. */
    static char symbol(String line, int column, int width, long step) {
        int length = line.length();
        if (length > width) {
            int offset = Math.max(0, Math.floorMod(step, length + 4) - 2);
            column = (column + offset) % (length + 2);
        }
        return column >= length ? ' ' : line.charAt(column);
    }

    static String cell(String line, int column, int width, long step) {
        char ch = symbol(line, column, width, step);
        if (letterOrDigit(ch)) {
            return "Glyph" + ch;
        }
        return switch (ch) {
            case '.' -> "GlyphDot";
            case ',' -> "GlyphComma";
            case ':' -> "GlyphColon";
            case '-' -> "GlyphMinus";
            case '+' -> "GlyphPlus";
            case '/' -> "GlyphSlash";
            case '?' -> "GlyphQuestion";
            case '!' -> "GlyphBang";
            case '%' -> "GlyphPercent";
            case '#' -> "GlyphHash";
            case '>' -> "GlyphArrow";
            case '=' -> "GlyphEqual";
            case '*' -> "GlyphStar";
            default -> Blocks.DEFAULT_STATE;
        };
    }
}
