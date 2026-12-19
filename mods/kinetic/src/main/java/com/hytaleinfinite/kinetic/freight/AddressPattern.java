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
                if (end <= i || end >= stop) return false;
                boolean exclude = text.charAt(i) == '!';
                if (exclude) i++;
                int comma = text.indexOf(',', i);
                if (!exclude && (comma < 0 || comma >= end)) return false;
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

    /** A star can end at any character boundary from the earliest start onwards. */
    private static long wildcard(String value, long starts) {
        long ends = starts;
        for (int j = Long.numberOfTrailingZeros(starts); j < value.length();) {
            j += Character.charCount(value.codePointAt(j));
            ends |= 1L << j;
        }
        return ends;
    }

    /** Flat alternatives share their starting positions. Merge all ends before continuing. */
    private static long choices(String pattern, int i, int end, String value, long starts) {
        long ends = 0;
        while (i < end) {
            int comma = pattern.indexOf(',', i);
            int next = comma < 0 || comma > end ? end : comma;
            ends |= advance(pattern, i, next, value, starts);
            i = next + 1;
        }
        return ends;
    }

    /** Match Java lookbehind's signed 32-bit width for stars inside suffixes, without running
     * a regular expression on a player-supplied pattern. In a list, the largest nonnegative
     * width wins, so *{!A*,B?} only inspects the last two characters. */
    private static int suffixWindow(String pattern, int i, int end, int length) {
        int star = pattern.indexOf('*', i);
        if (star < 0 || star >= end) return length;
        int longest = -1;
        long width = 0;
        while (i < end) {
            int c = pattern.codePointAt(i);
            i += Character.charCount(c);
            if (c == ',') {
                longest = Math.max(0, Math.max(longest, (int) width));
                width = 0;
            } else {
                if (c == '[') i = pattern.indexOf(']', i) + 1;
                width += c == '*' ? Integer.MAX_VALUE : 1;
            }
        }
        if (longest >= 0) return Math.min(length, Math.max(longest, (int) width));
        // A single option uses a signed offset. Return -1 for an empty window and never
        // pass a wrapped offset to a string or bit operation.
        int first = (int) (length - width);
        return first <= 0 ? length : first > length ? -1 : length - first;
    }

    private static long excludeSuffix(String pattern, int i, int end, String value, long starts) {
        // An ending may overlap text before the star, as in "Dock *{! 1}" and "Dock 1".
        int width = suffixWindow(pattern, i, end, value.length());
        if (width < 0) return starts;
        long boundaries = wildcard(value, 1L);
        if (width == value.length()) return starts & ~choices(pattern, i, end, value, boundaries);
        long allowed = starts;
        while (starts != 0) {
            long at = Long.lowestOneBit(starts);
            int from = Long.numberOfTrailingZeros(at);
            for (int j = 0; j < width && from > 0; j++) from = value.offsetByCodePoints(from, -1);
            if ((choices(pattern, i, end, value, boundaries & (-1L << from)) & at) != 0) allowed ^= at;
            starts ^= at;
        }
        return allowed;
    }

    private static long excludePrefix(String pattern, int i, int end, String value, long starts) {
        // A prefix exclusion also matches the remaining text. The first allowed start covers all later ends.
        while (starts != 0) {
            long start = Long.lowestOneBit(starts);
            if (choices(pattern, i, end, value, start) == 0) return wildcard(value, start);
            starts ^= start;
        }
        return 0;
    }

    private static long advance(String pattern, int i, int stop, String value, long reached) {
        boolean afterWildcard = false;
        while (i < stop && reached != 0) {
            int symbol = pattern.codePointAt(i);
            i += Character.charCount(symbol);
            if (symbol == '{') {
                int end = pattern.indexOf('}', i);
                if (pattern.charAt(i) == '!') {
                    reached = afterWildcard ? excludeSuffix(pattern, i + 1, end, value, reached)
                        : excludePrefix(pattern, i + 1, end, value, reached);
                    afterWildcard = true;
                } else reached = choices(pattern, i, end, value, reached);
                i = end + 1;
                continue;
            }
            afterWildcard = symbol == '*';
            if (afterWildcard) {
                reached = wildcard(value, reached);
                continue;
            }
            int end = symbol == '[' ? pattern.indexOf(']', i) : i;
            long next = 0;
            for (int j = 0; j < value.length();) {
                int c = value.codePointAt(j);
                int after = j + Character.charCount(c);
                if ((reached & 1L << j) != 0) {
                    boolean match = symbol == '[' ? member(pattern, i, end, c) : symbol == '?' || fold(symbol) == fold(c);
                    if (match) next |= 1L << after;
                }
                j = after;
            }
            if (end != i) i = end + 1;
            reached = next;
        }
        return reached;
    }
}
