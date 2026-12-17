package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import javax.annotation.Nullable;

/** A numbered preset or an ordered pair of item types. Never fold item IDs into a hash. */
public record Frequency(int number, String first, String second) {
    private static final Frequency[] PRESETS = new Frequency[Instrument.CHANNELS];
    static {
        for (int i = 0; i < PRESETS.length; i++) PRESETS[i] = new Frequency(i + 1, "", "");
    }

    public Frequency {
        if (number == 0) {
            if (first.isEmpty() && second.isEmpty() || !slot(first) || !slot(second)) throw new IllegalArgumentException("Invalid pair");
        } else if (number < 1 || number > Instrument.CHANNELS || !first.isEmpty() || !second.isEmpty()) {
            throw new IllegalArgumentException("Invalid numbered preset");
        }
    }

    private static boolean slot(String id) {
        return id.length() <= 120 && id.chars().allMatch(c -> c > 32 && c < 127 && c != '|' && c != '#');
    }

    public static Frequency numbered(int channel) {
        return PRESETS[Math.clamp(channel, 1, PRESETS.length) - 1];
    }

    public boolean paired() { return number == 0; }

    public boolean available() {
        return (first.isEmpty() || Item.getAssetMap().getAsset(first) != null)
            && (second.isEmpty() || Item.getAssetMap().getAsset(second) != null);
    }

    @Nullable
    public Frequency sample(String item, boolean secondSlot) {
        if (item.isEmpty() || !slot(item)) return null;
        return secondSlot ? new Frequency(0, first, item) : new Frequency(0, item, second);
    }

    public String code() { return paired() ? first + "|" + second : "#" + number; }

    @Nullable
    public static Frequency read(@Nullable String text) {
        if (text == null || text.isEmpty() || text.length() > 241) return null;
        if (text.startsWith("#")) {
            for (Frequency f : PRESETS) if (f.code().equals(text)) return f;
            return null;
        }
        int at = text.indexOf('|');
        if (at < 0 || text.length() == 1) return null;
        String left = text.substring(0, at), right = text.substring(at + 1);
        return slot(left) && slot(right) ? new Frequency(0, left, right) : null;
    }

    @Nullable
    public static Frequency note(@Nullable int[] data) {
        if (data == null || data.length == 0 || data.length > 241) return null;
        for (int c : data) if (c <= 32 || c >= 127) return null;
        return read(new String(data, 0, data.length));
    }

    public String label() {
        return paired() ? name(first) + " / " + name(second) : "Channel " + number;
    }

    public static String name(String type) {
        return type.isEmpty() ? "Empty" : type.replaceFirst("^(Kinetic|Ingredient)_", "").replace('_', ' ');
    }
}
