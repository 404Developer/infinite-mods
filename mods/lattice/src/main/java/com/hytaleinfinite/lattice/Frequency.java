package com.hytaleinfinite.lattice;

/** Network addresses are unsigned 16-bit values. Address digits have their own
 * palette order, independent of cable paint indices (which also support clear). */
public final class Frequency {
    private Frequency() {}
    public enum Tone {
        WHITE("#F1FAFF"), LIGHT_GRAY("#A5AFC3"), GRAY("#515B70"), BLACK("#222433"),
        LIME("#93E441"), YELLOW("#FFD847"), ORANGE("#F87528"), BROWN("#97532D"),
        RED("#DC3341"), PINK("#F793B8"), MAGENTA("#DB42CD"), PURPLE("#8A55DD"),
        BLUE("#3568E7"), LIGHT_BLUE("#67C4FF"), CYAN("#11C4C9"), GREEN("#378948");

        final String swatch;
        Tone(String swatch) { this.swatch=PanelColor.parse(swatch).rgb(); }
        public char digit() { return "0123456789ABCDEF".charAt(ordinal()); }
    }
    private static final Tone[] INKS=Tone.values();

    public static Tone tone(int address,int place) {
        if (place<0 || place>=4) throw new IndexOutOfBoundsException(place);
        return INKS[(address >>> (12-4*place)) & 15];
    }

    public static int address(Tone... code) {
        if (code.length!=4) throw new IllegalArgumentException("Four colours required");
        int value=0;
        for (Tone ink:code) value=(value<<4) | ink.ordinal();
        return value;
    }

    static int cycle(int address,int place) {
        int next=OptionCycle.next(tone(address,place)).ordinal();
        int shift=12-4*place;
        return (address & ~(15<<shift)) | (next<<shift);
    }

    public static String hex(int address) {
        var text=new StringBuilder(4);
        for (int i=0;i<4;i++) text.append(tone(address,i).digit());
        return text.toString();
    }

    public static long parse(String value) {
        if (value==null || value.length()>Quantity.LENGTH) throw new NumberFormatException();
        var text=value.strip();
        if (!text.regionMatches(true,0,"0x",0,2) && !text.startsWith("#")) return Quantity.parse(text);
        int start=text.charAt(0)=='#' ? 1 : 2;
        if (text.length()<=start || text.length()>start+4) throw new NumberFormatException();
        int number=0;
        for (int i=start;i<text.length();i++) {
            int digit=Character.digit(text.charAt(i),16);
            if (digit<0) throw new NumberFormatException();
            number=(number<<4) | digit;
        }
        return number;
    }
}
