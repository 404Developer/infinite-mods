package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import java.util.LinkedHashMap;
import java.util.Map;

/** Each socket holds a real fitting. Basic and advanced versions occupy the same role. */
enum Fitting {
    PICKUP("Pickup", true, true, true),
    DEPOSIT("Deposit", false, true, true),
    RESTOCK("Restock", false, true, true),
    REFILL("Refill", false, true, true),
    INPUT("Input_Filter", true, true, true),
    OUTPUT("Output_Filter", true, true, true),
    MAGNET("Magnet", true, true, true),
    NEST("Nesting", false, true, false),
    GUARD("Protection", false, true, false),
    TOOL("Tool_Selector", false, true, true),
    TANK("Reservoir", false, true, false, true),
    CELL("Energy_Cell", false, true, false, true),
    COMPRESSION("Compression", true, false, false),
    SUPPLY("Infinite_Supply", true, true, false),
    PLAYER("Reel_Player", true, true, false, true),
    GRID("Crafting_Grid", true, true, false),
    CUTTER("Stonecutter", true, true, false),
    FURNACE("Furnace", "Automatic_Furnace"),
    SMOKER("Smoker", "Automatic_Smoker"),
    BLAST("Blast_Furnace", "Automatic_Blast_Furnace"),
    STACK("Stack_2", true, true, false),
    COMPACTOR("Compactor", true, true, true),
    DISPOSAL("Disposal", true, true, true),
    HOPPER("Hopper", true, false, true),
    PUMP("Pump", true, true, true),
    BEDROLL("Bedroll", false, true, false),
    CARRIER("Creature_Carrier", false, true, false, true),
    FEEDING("Feeding", true, true, true),
    CONSUMABLE("Consumable", true, true, true),
    ANVIL("Portable_Anvil", false, true, false),
    SMITHY("Portable_Smithy", false, true, false),
    EXPERIENCE("Experience_Pump", true, true, true, false);

    static final String BLANK = "Stowage_Blank_Fitting";
    final String id, upgrade;
    final boolean store, portable, filter;
    static final Map<String, Fitting> ITEMS = new LinkedHashMap<>();
    static {
        for (var kind : values()) {
            ITEMS.put(kind.id, kind);
            if (kind.upgrade != null) ITEMS.put(kind.upgrade, kind);
        }
        ITEMS.put(Supply.CREATIVE, SUPPLY);
        for (var scale : StackScale.values()) ITEMS.put(scale.id, STACK);
    }

    Fitting(String suffix, boolean store, boolean portable, boolean filter) {
        this(suffix, store, portable, filter, filter);
    }

    Fitting(String suffix, String automatic) {
        id = "Stowage_" + suffix;
        upgrade = "Stowage_" + automatic;
        store = portable = filter = true;
    }

    Fitting(String suffix, boolean store, boolean portable, boolean filter, boolean upgradeable) {
        this.id = "Stowage_" + suffix;
        this.upgrade = upgradeable ? "Stowage_Advanced_" + suffix : null;
        this.store = store;
        this.portable = portable;
        this.filter = filter;
    }

    static Fitting lookup(String id) {
        var builtin = ITEMS.get(id);
        if (builtin!=null) return builtin;
        var extra = FittingProviders.definition(id);
        return extra==null ? null : valueOf(extra.role().name());
    }

    static boolean known(String id) { return ITEMS.containsKey(id) || FittingProviders.definition(id)!=null; }

    // Partner IDs have no fixed prefix or minimum length. Prefer the name shown in the reader's inventory.
    static String label(ItemStack module, String language) {
        String id = module.getItemId();
        if (Cargo.resolved(module)) {
            String name = TraySearch.name(module, language);
            if (!name.equals(id)) return name;
        }
        return (id.startsWith("Stowage_") ? id.substring("Stowage_".length()) : id).replace('_', ' ');
    }

    static Fitting type(ItemStack item) {
        return ItemStack.isEmpty(item) || item.getQuantity() != 1 ? null : lookup(item.getItemId());
    }

    boolean advanced(ItemStack item) {
        if (upgrade!=null && upgrade.equals(item.getItemId())) return true;
        var definition = FittingProviders.definition(item.getItemId());
        return definition!=null && definition.advanced() && definition.role().name().equals(name());
    }

    short index(SimpleItemContainer tray) {
        for (short i = 0; i < tray.getCapacity(); i++) if (type(tray.getItemStack(i)) == this) return i;
        return -1;
    }

    FittingRule active(SimpleItemContainer tray) {
        short index = index(tray);
        if (index < 0) return null;
        var rule = FittingRule.read(tray.getItemStack(index));
        return rule == null || rule.paused ? null : rule;
    }

    boolean allows(SimpleItemContainer tray, ItemStack sample, SimpleItemContainer stock) {
        var rule = active(tray);
        return rule == null || rule.matches(sample, stock);
    }

    static boolean swap(SimpleItemContainer tray, short a, short b) {
        if (a == b || a < 0 || b < 0 || a >= tray.getCapacity() || b >= tray.getCapacity()) return false;
        var item = tray.getItemStack(a);
        if (ItemStack.isEmpty(item)) return false;
        tray.setItemStackForSlot(a, tray.getItemStack(b), false);
        tray.setItemStackForSlot(b, item, false);
        return true;
    }
}
