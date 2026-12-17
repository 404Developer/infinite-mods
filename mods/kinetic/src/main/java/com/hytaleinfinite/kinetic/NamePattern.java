package com.hytaleinfinite.kinetic;

/** Case-insensitive names with a literal alphabet and '*' as the only operator. No regex backtracking. */
public final class NamePattern {
    private NamePattern() {}

    public static boolean matches(String filter, String name) {
        if (name.isEmpty() || filter.isEmpty()) return false;
        if (filter.indexOf('*') < 0) return filter.equalsIgnoreCase(name);
        int i = 0, j = 0, star = -1, retry = 0;
        while (j < name.length()) {
            if (i < filter.length() && filter.charAt(i) == '*') {
                star = i++;
                retry = j;
            } else if (i < filter.length() && filter.regionMatches(true, i, name, j, 1)) {
                i++;
                j++;
            } else if (star >= 0) {
                i = star + 1;
                j = ++retry;
            } else return false;
        }
        while (i < filter.length() && filter.charAt(i) == '*') i++;
        return i == filter.length();
    }
}
