package com.hytaleinfinite.kinetic.freight;

import com.hytaleinfinite.kinetic.NamePattern;

/** Postal patterns stay within the address limit. Groups do not nest. */
final class AddressPattern {
    private AddressPattern() {}

    static boolean literal(String pattern) {
        return pattern.indexOf('*') < 0 && pattern.indexOf('?') < 0
            && pattern.indexOf('[') < 0 && pattern.indexOf('{') < 0;
    }

    private static boolean plain(int c) {
        return Character.isLetterOrDigit(c) || " .-_'".indexOf(c) >= 0;
    }

    static boolean valid(String value) {
        for (int i = 0; i < value.length();) {
            int c = value.codePointAt(i);
            i += Character.charCount(c);
            if (plain(c) || c == '?' || c == '*') continue;
            if (c == '[') {
                int end = value.indexOf(']', i);
                if (i < end && value.charAt(i) == '!') i++;
                if (i >= end) return false;
                while (i < end) {
                    char from = value.charAt(i++);
                    if (!plain(from)) return false;
                    if (i + 1 < end && value.charAt(i) == '-') {
                        char last = value.charAt(i + 1);
                        if (!plain(last) || Character.toUpperCase(from) > Character.toUpperCase(last)) return false;
                        i += 2;
                    }
                }
                i = end + 1;
            } else if (c == '{') {
                int end = value.indexOf('}', i);
                if (end <= i) return false;
                String[] words = value.substring(i, end).split(",", -1);
                if (words.length < 2) return false;
                for (var word : words) {
                    if (word.isBlank() || !word.codePoints().allMatch(AddressPattern::plain)) return false;
                }
                i = end + 1;
            } else return false;
        }
        return true;
    }

    private static boolean member(String pattern, int start, int end, int c) {
        boolean exclude = pattern.charAt(start) == '!';
        if (exclude) start++;
        c = Character.toUpperCase(c);
        while (start < end) {
            int first = Character.toUpperCase(pattern.charAt(start++));
            int last = first;
            if (start + 1 < end && pattern.charAt(start) == '-') {
                last = Character.toUpperCase(pattern.charAt(start + 1));
                start += 2;
            }
            if (c >= first && c <= last) return !exclude;
        }
        return exclude;
    }

    /** Each bit marks a reachable UTF-16 offset. Advance a complete code point for '?'. */
    static boolean fits(String pattern, String value) {
        if (pattern.indexOf('?') < 0 && pattern.indexOf('[') < 0 && pattern.indexOf('{') < 0)
            return NamePattern.matches(pattern, value);
        if (!valid(pattern)) return false;
        int reached = 1;
        for (int i = 0; i < pattern.length() && reached != 0;) {
            int symbol = pattern.codePointAt(i);
            i += Character.charCount(symbol);
            int end = symbol == '[' ? pattern.indexOf(']', i) : symbol == '{' ? pattern.indexOf('}', i) : i;
            String[] choices = symbol == '{' ? pattern.substring(i, end).split(",") : null;
            int next = symbol == '*' ? reached : 0;
            for (int j = 0; j < value.length();) {
                int c = value.codePointAt(j);
                int after = j + Character.charCount(c);
                if ((reached & 1 << j) != 0) {
                    if (symbol == '*') {
                        reached |= 1 << after;
                        next |= 1 << after;
                    } else if (choices != null) {
                        for (String word : choices) if (value.regionMatches(true, j, word, 0, word.length())) {
                            next |= 1 << (j + word.length());
                        }
                    } else if (symbol == '?' || (symbol == '[' ? member(pattern, i, end, c)
                        : Character.toUpperCase(symbol) == Character.toUpperCase(c))) {
                        next |= 1 << after;
                    }
                }
                j = after;
            }
            if (end != i) i = end + 1;
            reached = next;
        }
        return (reached & 1 << value.length()) != 0;
    }
}
