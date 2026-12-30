package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import java.util.Arrays;
import java.util.List;

/** Drawer hardware has its own sockets and never competes with a pack fitting. */
public final class DrawerFittings {
    private DrawerFittings() {}
    public static final String PREFIX = "Stowage_Capacity_";
    public static final List<String> SIZES = List.of("8", "16", "24", "32", "Max", "Single");
    public static boolean isFitting(String id) {
        return isCapacity(id) || DrawerUtility.Type.of(id) != null;
    }
    static boolean isCapacity(String id) {
        return id != null && id.startsWith(PREFIX) && SIZES.contains(id.substring(PREFIX.length()));
    }

    static final BuilderCodec<DrawerFittings> CODEC = BuilderCodec.builder(DrawerFittings.class, DrawerFittings::new)
        .append(new KeyedCodec<>("Capacity", Codec.STRING_ARRAY), (f, v) -> f.sizes = v, f -> f.sizes).add()
        .append(new KeyedCodec<>("Utility", DrawerUtility.CODEC), (f, v) -> f.utilities[0] = v, f -> f.utilities[0]).add()
        .append(new KeyedCodec<>("Utility2", DrawerUtility.CODEC), (f, v) -> f.utilities[1] = v, f -> f.utilities[1]).add()
        .append(new KeyedCodec<>("Utility3", DrawerUtility.CODEC), (f, v) -> f.utilities[2] = v, f -> f.utilities[2]).add()
        .build();

    static final int UTILITY_SLOTS = 3;
    private final DrawerUtility[] utilities = new DrawerUtility[UTILITY_SLOTS];
    DrawerUtility tool() { return tool(0); }
    DrawerUtility tool(int slot) { return utilities[slot]; }
    boolean discards(int part, String id) {
        for (var tool : utilities) if (tool != null && tool.discards(part, id)) return true;
        return false;
    }
    DrawerUtility provider(int part) {
        for (var tool : utilities) if (tool != null && tool.vending() && (part < 0 || tool.cell() == part)) return tool;
        return null;
    }
    DrawerFittings disarm(int part) {
        var next = this;
        for (int i = 0; i < UTILITY_SLOTS; i++) {
            var tool = utilities[i];
            if (tool == null || !tool.enabled() || part >= 0 && tool.cell() != part) continue;
            if (tool.type() == DrawerUtility.Type.Overflow) next = next.with(i, tool.overflow(null));
            if (tool.vending()) next = next.with(i, tool.vend(null, null));
        }
        return next;
    }
    boolean sameCapacity(DrawerFittings other) { return java.util.Arrays.equals(sizes, other.sizes); }
    boolean contains(DrawerUtility tool) {
        if (tool != null) for (var installed : utilities) if (tool == installed) return true;
        return false;
    }
    int utilityCount() {
        int count = 0;
        for (var installed : utilities) if (installed != null) count++;
        return count;
    }
    String description() {
        var list = new java.util.StringJoiner(", ");
        for (var installed : utilities) if (installed != null) list.add(installed.type().name());
        return list.length() == 0 ? "No utility" : list.toString();
    }
    boolean vacant() { return sizes.length == 0 && utilityCount() == 0; }
    DrawerFittings with(DrawerUtility utility) { return with(0, utility); }
    DrawerFittings with(int slot, DrawerUtility utility) {
        if (slot < 0 || slot >= UTILITY_SLOTS) return null;
        var copy = copy();
        copy.utilities[slot] = utility;
        return copy;
    }
    boolean supports(int cells, boolean liquid, boolean compact) {
        int overflow = 0, vending = 0;
        for (var tool : utilities) if (tool != null) {
            if (!tool.valid(cells, liquid, compact)) return false;
            if (tool.vending()) {
                int bit = 1 << tool.cell();
                if ((vending & bit) != 0) return false;
                vending |= bit;
            }
            if (tool.type() == DrawerUtility.Type.Overflow && ++overflow > 1) return false;
        }
        return true;
    }

    private String[] sizes = new String[0];

    static DrawerFittings empty() { return new DrawerFittings(); }
    DrawerFittings copy() {
        var copy = empty();
        System.arraycopy(utilities, 0, copy.utilities, 0, UTILITY_SLOTS);
        copy.sizes = sizes.clone();
        return copy;
    }
    int count() { return sizes.length; }
    String id(int i) { return sizes[i]; }

    boolean valid(int slots) {
        if (sizes == null || sizes.length > slots || slots == 0 && utilityCount() != 0) return false;
        for (var id : sizes) {
            if (!isCapacity(id) || sizes.length > 1 && (id.endsWith("_Max") || id.endsWith("_Single"))) return false;
        }
        return true;
    }

    DrawerFittings install(String id, int slots) {
        var next = copy();
        next.sizes = Arrays.copyOf(sizes, sizes.length + 1);
        next.sizes[sizes.length] = id;
        return next.valid(slots) ? next : null;
    }
    DrawerFittings remove(int i) {
        if (i < 0 || i >= sizes.length) return null;
        var next = copy();
        next.sizes = Arrays.copyOf(sizes, sizes.length - 1);
        System.arraycopy(sizes, i + 1, next.sizes, i, sizes.length - i - 1);
        return next;
    }

    int capacity(int base, int single) {
        return capacity(base, single, false, false);
    }

    int fluidCapacity(int base) { return capacity(base, 1000, true, false); }
    int savedFluidBound(int base) { return capacity(base, 1000, true, true); }

    private int capacity(int base, int single, boolean liquid, boolean historic) {
        long total = base;
        for (String id : sizes) {
            if (id.endsWith("_Max")) return Integer.MAX_VALUE;
            if (id.endsWith("_Single")) return single;
            int grade = SIZES.indexOf(id.substring(PREFIX.length()));
            int multiplier = historic ? (grade + 1) * 8 : StowageSettings.current().multiplier(grade, liquid);
            total = Math.min(Integer.MAX_VALUE, total * multiplier);
        }
        return (int) total;
    }
}
