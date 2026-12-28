package com.hytaleinfinite.glyph;

final class GlyphPalette {
    static final String NATIVE="e6f7edffac4cef84df86caffffdf6895de55ffa2b0758487beccca26ddd5be8dfa6888edb9826550b968fe756a0b1216";
    private GlyphPalette() {}

    static boolean valid(String palette) {
        return palette!=null && palette.length()==96 && palette.chars().allMatch(c->Character.digit(c,16)>=0);
    }

    static int index(String row, int cell, int fallback) {
        if (cell<row.length()) {
            int i=Character.digit(row.charAt(cell),16);
            if (i>=0) return i;
        }
        return fallback;
    }

    static String[] colours(GlyphNode node) { return colours(node,node.palette); }
    static String[] colours(GlyphNode node,String palette) {
        String[] colours=new String[16];
        for (int i=0;i<16;i++) {
            String hex=palette.substring(i*6,i*6+6);
            if (!node.gilded()) {
                int rgb=Integer.parseInt(hex,16);
                int v=((rgb>>16)*54+((rgb>>8)&255)*183+(rgb&255)*19)>>8;
                hex=String.format("%06x",v*0x010101);
            }
            colours[i]="#"+hex;
        }
        return colours;
    }
}
