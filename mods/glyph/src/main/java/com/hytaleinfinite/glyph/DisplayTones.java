package com.hytaleinfinite.glyph;

/** Program-visible RGB triples for swatches set with fractional components.
 * The compact 24-bit palette still drives both native UI and world rendering. */
record DisplayTones(String encoded) {
    static final DisplayTones EMPTY=new DisplayTones("");
    private static final int SIZE=16;

    private static boolean valid(String rgb) {
        if (rgb.isEmpty()) return true;
        if (rgb.length()>96) return false;
        var parts=rgb.split(",",-1);
        if (parts.length!=3) return false;
        try {
            for (var part:parts) if (!Double.isFinite(Double.parseDouble(part))) return false;
        } catch (NumberFormatException bad) { return false; }
        return true;
    }

    static DisplayTones load(String saved) {
        if (saved.isEmpty() || saved.length()>SIZE*97) return EMPTY;
        var entries=saved.split(";",-1);
        if (entries.length!=SIZE) return EMPTY;
        for (var entry:entries) if (!valid(entry)) return EMPTY;
        return new DisplayTones(saved);
    }

    DisplayTones with(int slot,String triple) {
        if (triple.isEmpty() && encoded.isEmpty()) return this;
        if (!valid(triple)) throw new IllegalArgumentException("Invalid colour");
        var entries=(encoded.isEmpty()?";".repeat(SIZE-1):encoded).split(";",-1);
        if (triple.equals(entries[slot])) return this;
        entries[slot]=triple;
        for (var value:entries) if (!value.isEmpty()) return new DisplayTones(String.join(";",entries));
        return EMPTY;
    }
}
