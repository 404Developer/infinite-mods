package com.hytaleinfinite.kinetic.freight;

import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.Comparator;
import java.util.Locale;

/** The same bounded pattern language for parcel labels and timetable destinations. */
public final class AddressPattern {
    private AddressPattern() {}

    private static final Comparator<String> DISTINCT = String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder());

    public static Comparator<String> order() {
        return sensitive() ? DISTINCT : String.CASE_INSENSITIVE_ORDER;
    }

    public static String key(String name) {
        return sensitive() ? name : name.toLowerCase(Locale.ROOT);
    }

    static boolean same(String a, String b) {
        return sensitive() ? a.equals(b) : a.equalsIgnoreCase(b);
    }

    private static boolean sensitive() {
        return KineticSettings.current().caseSensitiveRoutes();
    }

    public static boolean literal(String pattern) {
        return pattern.indexOf('*') < 0 && pattern.indexOf('?') < 0
            && pattern.indexOf('[') < 0 && pattern.indexOf('{') < 0;
    }

    private static boolean plain(int c) {
        return Character.isLetterOrDigit(c) || " .-_'".indexOf(c) >= 0;
    }

    static boolean valid(String value) {
        return valid(value, 0, value.length(), false, true);
    }

    /** Station names allow literal commas. Inside a choice they separate alternatives. */
    public static boolean station(String value, int limit) {
        if (value.isEmpty() || value.codePointCount(0, value.length()) > limit) return false;
        int first = value.codePointAt(0);
        return (Character.isLetterOrDigit(first) || "*?[{".indexOf(first) >= 0)
            && valid(value, 0, value.length(), true, true);
    }

    private static boolean valid(String text, int i, int stop, boolean station, boolean groups) {
        if (i == stop) return false;
        while (i < stop) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            if (plain(c) || c == '?' || c == '*' || station && c == ',') continue;
            if (c == '[') {
                int end = text.indexOf(']', i);
                if (i < end && text.charAt(i) == '!') i++;
                if (i >= end || end >= stop) return false;
                while (i < end) {
                    int from = text.codePointAt(i);
                    i += Character.charCount(from);
                    if (!plain(from)) return false;
                    if (i + 1 < end && text.charAt(i) == '-') {
                        int last = text.codePointAt(++i);
                        i += Character.charCount(last);
                        if (!plain(last) || fold(from) > fold(last)) return false;
                    }
                }
                i = end + 1;
            } else if (c == '{' && groups) {
                int end = text.indexOf('}', i);
                int comma = text.indexOf(',', i);
                if (end <= i || end >= stop || comma < 0 || comma >= end) return false;
                while (true) {
                    int next = comma < 0 || comma > end ? end : comma;
                    if (text.substring(i, next).isBlank() || !valid(text, i, next, false, false)) return false;
                    if (next == end) break;
                    i = next + 1;
                    comma = text.indexOf(',', i);
                }
                i = end + 1;
            } else return false;
        }
        return true;
    }

    private static int fold(int c) {
        return sensitive() ? c : Character.toUpperCase(c);
    }

    private static boolean member(String pattern, int start, int end, int c) {
        boolean exclude = pattern.charAt(start) == '!';
        if (exclude) start++;
        c = fold(c);
        while (start < end) {
            int first = pattern.codePointAt(start);
            start += Character.charCount(first);
            int last = first;
            if (start + 1 < end && pattern.charAt(start) == '-') {
                last = pattern.codePointAt(++start);
                start += Character.charCount(last);
            }
            if (c >= fold(first) && c <= fold(last)) return !exclude;
        }
        return exclude;
    }

    /** A bit per UTF-16 boundary. A wildcard advances only whole characters. */
    public static boolean fits(String pattern, String value) {
        if (pattern.isEmpty() || value.isEmpty() || pattern.length() >= 64 || value.length() >= 64) return false;
        if (literal(pattern)) return same(pattern, value);
        if (!valid(pattern, 0, pattern.length(), true, true)) return false;
        return (advance(pattern, 0, pattern.length(), value, 1L) & 1L << value.length()) != 0;
    }

    /** Each choice starts from the same frontier. Merge its possible ends before continuing,
     * so several groups never need the cross product of their spellings. */
    private static long advance(String pattern, int i, int stop, String value, long reached) {
        while (i < stop && reached != 0) {
            int symbol = pattern.codePointAt(i);
            i += Character.charCount(symbol);
            if (symbol == '{') {
                int end = pattern.indexOf('}', i);
                long choices = 0;
                while (i <= end) {
                    int comma = pattern.indexOf(',', i);
                    int next = comma < 0 || comma > end ? end : comma;
                    choices |= advance(pattern, i, next, value, reached);
                    i = next + 1;
                }
                reached = choices;
                continue;
            }
            int end = symbol == '[' ? pattern.indexOf(']', i) : i;
            long next = symbol == '*' ? reached : 0;
            for (int j = 0; j < value.length();) {
                int c = value.codePointAt(j);
                int after = j + Character.charCount(c);
                if ((reached & 1L << j) != 0) {
                    if (symbol == '*') {
                        reached |= 1L << after;
                        next |= 1L << after;
                    } else if (symbol == '?' || (symbol == '[' ? member(pattern, i, end, c) : fold(symbol) == fold(c))) {
                        next |= 1L << after;
                    }
                }
                j = after;
            }
            if (end != i) i = end + 1;
            reached = next;
        }
        return reached;
    }
}
