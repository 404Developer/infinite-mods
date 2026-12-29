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
        .append(new KeyedCodec<>("Utility", DrawerUtility.CODEC), (f, v) -> f.tool = v, f -> f.tool).add()
        .build();

    private DrawerUtility tool;
    DrawerUtility tool() { return tool; }
    boolean vacant() { return sizes.length == 0 && tool == null; }
    DrawerFittings with(DrawerUtility utility) {
        var copy = copy();
        copy.tool = utility;
        return copy;
    }
    boolean supports(int cells, boolean liquid, boolean compact) {
        return tool == null || tool.valid(cells, liquid, compact);
    }

    private String[] sizes = new String[0];

    static DrawerFittings empty() { return new DrawerFittings(); }
    DrawerFittings copy() {
        var copy = empty();
        copy.tool = tool;
        copy.sizes = sizes.clone();
        return copy;
    }
    int count() { return sizes.length; }
    String id(int i) { return sizes[i]; }

    boolean valid(int slots) {
        if (sizes == null || sizes.length > slots || slots == 0 && tool != null) return false;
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
        long total = base;
        for (String id : sizes) {
            if (id.endsWith("_Max")) return Integer.MAX_VALUE;
            if (id.endsWith("_Single")) return single;
            total = Math.min(Integer.MAX_VALUE, total * Integer.parseInt(id.substring(PREFIX.length())));
        }
        return (int) total;
    }
}
