package com.hytaleinfinite.lattice;

import java.util.HexFormat;

/** Palette entry with an explicit alpha byte, including fully transparent black. */
public record PanelColor(int argb) {
    public static PanelColor parse(String text) {
        if (text==null || !text.startsWith("#") || text.length()!=7 && text.length()!=9)
            throw new IllegalArgumentException("Expected #RRGGBB or #AARRGGBB");
        int bits=HexFormat.fromHexDigits(text,1,text.length());
        return new PanelColor(text.length()==7 ? bits|0xff000000 : bits);
    }
    public int alpha() { return argb>>>24; }
    public int red() { return argb>>>16 & 255; }
    public int green() { return argb>>>8 & 255; }
    public int blue() { return argb & 255; }
    public String rgb() { return "#"+HexFormat.of().withUpperCase().toHexDigits(argb).substring(2); }
    @Override public String toString() { return "#"+HexFormat.of().toHexDigits(argb); }
}
