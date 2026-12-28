package com.hytaleinfinite.glyph;

/** Shared cursor for command arguments and bracketed selectors. */
class SelectorReader {
    final String source;
    int pos;
    SelectorReader(String source) { this.source=source; }

    boolean more() {
        while (pos<source.length() && Character.isWhitespace(source.charAt(pos))) pos++;
        return pos<source.length();
    }
    boolean take(char c) {
        if (pos>=source.length() || source.charAt(pos)!=c) return false;
        pos++;
        return true;
    }
    void require(char c) {
        if (!more() || !take(c)) throw new IllegalArgumentException("Expected "+c+" at "+pos);
    }
    String word() { return token(""); }
    String token(String end) {
        if (!more()) throw new IllegalArgumentException("Missing command argument");
        char first=source.charAt(pos);
        if (first=='"' || first=='\'') {
            pos++;
            var result=new StringBuilder();
            while (pos<source.length()) {
                char c=source.charAt(pos++);
                if (c==first) return result.toString();
                if (c=='\\' && pos<source.length()) c=source.charAt(pos++);
                result.append(c);
            }
            throw new IllegalArgumentException("Unclosed quotation mark");
        }
        int start=pos;
        while (pos<source.length() && !Character.isWhitespace(source.charAt(pos)) && end.indexOf(source.charAt(pos))<0) pos++;
        if (pos==start) throw new IllegalArgumentException("Missing value at "+pos);
        return source.substring(start,pos);
    }
}
