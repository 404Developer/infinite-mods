package com.hytaleinfinite.stowage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The asset ID selects every size. A save or item cannot choose its own capacity. */
public record StoreKind(String id, String tier, Family family, int compartments, int stacks, int sockets) {
    public static final String ECHO = "Stowage_Echo_Drawer";
    private static final StoreKind ECHO_KIND = new StoreKind(ECHO, "Field", Family.DRAWER, 1, 32, 0);
    static final StoreKind ECHO_BALANCE = new StoreKind("Stowage_SharedEcho128", "Field", Family.DRAWER, 1, 128, 0);
    // A private inventory schema. The highest pack tier is smaller than a chest of that tier.
    static final StoreKind PACK_120 = new StoreKind("Stowage_SharedPack120", "Adamantite", Family.CHEST, 1, 120, 0);
    public enum Family { CHEST, BARREL, TRUNK, LIMITED, DRAWER, CONTROLLER, COMPACT, ARMOURY }
    public static final String ARMOURY = "Stowage_Armoury", COMPACT = "Stowage_Compacting_Drawer_";
    public static final List<String> TIERS = List.of("Field", "Copper", "Iron", "Gold", "Cobalt", "Adamantite");
    private static final int[] SLOTS = {27, 45, 54, 81, 108, 132};
    private static final int[] SOCKETS = {1, 1, 2, 3, 4, 5};
    private static final int[][] LIMITS = {
        {32, 53, 64, 96, 128, 160}, {16, 27, 32, 48, 64, 80},
        {10, 17, 20, 30, 40, 50}, {8, 13, 16, 24, 32, 40}
    };
    private static final Map<String, StoreKind> ALL = new LinkedHashMap<>();
    static {
        for (int i = 0; i < TIERS.size(); i++) {
            String tier = TIERS.get(i);
            String prefix = "Stowage_" + tier + "_";
            add(new StoreKind(prefix + "Chest", tier, Family.CHEST, 1, SLOTS[i], SOCKETS[i]));
            add(new StoreKind(prefix + "Barrel", tier, Family.BARREL, 1, SLOTS[i], SOCKETS[i]));
            add(new StoreKind(prefix + "Travel_Trunk", tier, Family.TRUNK, 1, SLOTS[i], SOCKETS[i]));
            for (int n = 1; n <= 4; n++) add(new StoreKind(prefix + "Limited_Barrel_" + n,
                tier, Family.LIMITED, n, LIMITS[n - 1][i], SOCKETS[i]));
        }
        for (int n = 1; n <= 4; n++) add(new StoreKind(Cabinet.DRAWER + (n == 1 ? "" : "_" + n),
            "Field", Family.DRAWER, n, LIMITS[n - 1][0], 4));
        add(new StoreKind(Cabinet.CONTROLLER, "Field", Family.CONTROLLER, 0, 0, 0));
        for (int n = 2; n <= 3; n++) add(new StoreKind(COMPACT + n, "Field", Family.COMPACT, n, 1, 3));
        add(new StoreKind(ARMOURY, "Field", Family.ARMOURY, 1, 4096, 0));
    }

    private static void add(StoreKind kind) { ALL.put(kind.id, kind); }
    public static StoreKind of(String id) {
        if (ECHO.equals(id)) return ECHO_KIND;
        if (ECHO_BALANCE.id.equals(id)) return ECHO_BALANCE;
        if (PACK_120.id.equals(id)) return PACK_120;
        var store = ALL.get(id);
        return store == null ? NetworkNode.kind(id) : store;
    }
    public static List<String> blocks() { return List.copyOf(ALL.keySet()); }
    static List<String> registered() {
        return java.util.stream.Stream.of(ALL.keySet(), NetworkNode.ids(), List.of(ECHO)).flatMap(java.util.Collection::stream).toList();
    }
    public int capacity() { return compartments * stacks; }
    public boolean divided() { return family == Family.DRAWER || family == Family.LIMITED || family == Family.COMPACT; }
    public boolean compact() { return family == Family.COMPACT; }
    public boolean armoury() { return family == Family.ARMOURY; }
    public boolean echo() { return ECHO.equals(id); }
    public boolean rack() { return family == Family.DRAWER && !echo() || compact(); }
    public String title() { return id.substring("Stowage_".length()).replace('_', ' '); }
    public static String kit(String tier) { return "Stowage_" + tier + "_Kit"; }

    public static int grade(String kit) {
        for (int i = 0; i < TIERS.size(); i++) if (kit(TIERS.get(i)).equals(kit)) return i;
        return -1;
    }

    public StoreKind upgrade(String kit) {
        int target = grade(kit);
        if (target <= TIERS.indexOf(tier) || echo() || rack() || armoury() || family == Family.CONTROLLER) return null;
        return of(id.replace("Stowage_" + tier + "_", "Stowage_" + TIERS.get(target) + "_"));
    }
}
