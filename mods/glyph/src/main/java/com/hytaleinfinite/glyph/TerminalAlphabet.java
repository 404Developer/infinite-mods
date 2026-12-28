package com.hytaleinfinite.glyph;

/** The Lua terminal stores bytes. Native Hytale input and UI labels use Unicode. */
final class TerminalAlphabet {
    private TerminalAlphabet() {}
    private static final String SYMBOLS=" ☺☻♥♦♣♠•◘○◙♂♀↵♪♫►◄↕‼¶§▬↨↑↓→←∟↔▲▼";
    private static final int PASTE_LIMIT=512;

    static int value(int code) {
        if (code==0 || code==9 || code==10 || code==13 || (code>=32 && code<=126) ||
            (code>=160 && code<=255)) return code;
        if (code==0x1fb99) return 127;
        if (code==0x258c) return 149;
        if (code>=0x1fb00 && code<=0x1fb1d) return code-0x1fb00+(code<0x1fb14?129:130);
        int symbol=SYMBOLS.indexOf(code);
        return switch (symbol) {
            case 9,10,13 -> -1;
            default -> symbol;
        };
    }

    static String letter(char c) {
        if (c==0 || c==' ' || c==128) return "";
        if (c<32) return SYMBOLS.substring(c,c+1);
        if (c==127) return Character.toString(0x1fb99);
        if (c==149) return "▌";
        if (c>128 && c<160) return Character.toString(0x1fb00+c-(c<149?129:130));
        return Character.toString(c);
    }

    static String paste(String source) {
        var bytes=new StringBuilder();
        for (int i=0;i<source.length() && bytes.length()<PASTE_LIMIT;) {
            int point=source.codePointAt(i);
            i+=Character.charCount(point);
            int c=value(point);
            if (c==0 || c=='\r' || c=='\n') break;
            if (c>0) bytes.append((char)c);
        }
        return bytes.toString();
    }

    static String label(String raw) {
        var text=new StringBuilder();
        for (int i=0;i<raw.length() && i<32;i++) {
            char c=raw.charAt(i);
            text.append((c>=32 && c<=126) || (c>=161 && c<=255 && c!=167)?c:'?');
        }
        return text.toString();
    }
}
