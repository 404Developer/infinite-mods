package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

/** Slot arithmetic shared by live stores, carried packs and private transfer previews. */
final class Cargo {
    private Cargo() {}

    static boolean same(ItemStack a, ItemStack b) {
        return !ItemStack.isEmpty(a) && !ItemStack.isEmpty(b)
            && a.getItemId().equals(b.getItemId()) && a.equals(b.withQuantity(a.getQuantity()));
    }

    // ItemStack.isValid() also accepts the native Item.UNKNOWN fallback. Never use its
    // stack size, tags or recipes to rewrite data belonging to an absent provider.
    static boolean resolved(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        var item = stack.getItem();
        return item != null && item != Item.UNKNOWN && stack.getItemId().equals(item.getId());
    }

    static boolean allowed(ItemStack item) {
        return ordinary(item) && !carriesStock(item);
    }

    private static boolean ordinary(ItemStack item) {
        return basic(item) && !Containers.holdsItems(item);
    }

    @SuppressWarnings("deprecation")
    private static boolean basic(ItemStack item) {
        if (!resolved(item) || item.getQuantity() > item.getItem().getMaxStack()) return false;
        String id = item.getItemId();
        if (ColumnCase.ID.equals(id) || id.startsWith("Stowage_") && id.endsWith("_Travel_Trunk") || Pack.isPack(item) || id.equals("Circuitry_Carry_Case") || id.startsWith("Kinetic_Toolbox_")
                || id.startsWith("Glyph_") && id.endsWith("Rover")
                || id.startsWith("Kinetic_") && id.endsWith("_Package")) return false;
        var data = item.getMetadata();
        return data == null || !(data.containsKey("CircuitryStorage") || data.containsKey("KineticFreightItems")
            || data.containsKey("KineticPackedToolbox") || data.containsKey("StowagePack")
            || data.containsKey("StowageStore") || data.containsKey("StowageLiquid") || data.containsKey("StowageColumn"));
    }

    // A Lattice cartridge can retain its label, partition and charge when empty. Check the
    // envelope only, without opening nested stacks or linking to the optional provider.
    @SuppressWarnings("deprecation")
    private static boolean carriesStock(ItemStack item) {
        var data = item.getMetadata();
        if (data == null) return false;
        if (data.containsKey("LatticeSpace") || data.containsKey("LatticePocket")) return true;
        if (data.containsKey("LatticeTray")) {
            if (!data.isDocument("LatticeTray")) return true;
            var tray = data.getDocument("LatticeTray");
            if (!tray.isDocument("Items") || !tray.getDocument("Items").isEmpty()) return true;
        }
        if (!data.containsKey("LatticeCell")) return false;
        if (!data.isDocument("LatticeCell")) return true;
        var cell = data.getDocument("LatticeCell");
        return !emptyArray(cell, "Counts") || !emptyArray(cell, "Items") || !emptyArray(cell, "Fluids");
    }

    private static boolean emptyArray(org.bson.BsonDocument data, String key) {
        return data.isArray(key) && data.getArray(key).isEmpty();
    }

    // Older saves may already contain a paid cartridge or a sealed cistern. Keep the original
    // payload removable. Pack.write compares each retained item to the saved copy.
    static boolean retained(ItemStack item) {
        return ordinary(item) || legacyLiquid(item);
    }

    static boolean retained(ItemStack item, boolean recovering) {
        return retained(item) || recovering && recoverable(item);
    }

    static boolean withdrawalOnly(ItemStack item) {
        return legacyLiquid(item) || ordinary(item) && carriesStock(item);
    }

    // A late bridge, a native inventory attached after creation or an older packed cart
    // can turn ordinary paid cargo into storage. Only its owner can remove the whole
    // original stack. It is never a valid template, fitting, machine input or new offer.
    static boolean recoverable(ItemStack item) {
        return basic(item) && (Containers.hasAttachedInventory(item) || "Kinetic_Packed_Cart".equals(item.getItemId()));
    }

    @SuppressWarnings("deprecation")
    private static boolean legacyLiquid(ItemStack item) {
        return Cistern.sealed(item) && item.getMetadata().size() == 1 && Cistern.read(item) != null;
    }

    static boolean automatic(ItemStack item) {
        return stackCandidate(item) && !DrawerFittings.isFitting(item.getItemId());
    }

    // Manual stacks and saved samples may contain paid drawer hardware.
    // Keep these readable without letting a collector or Return Tag move them.
    static boolean stackCandidate(ItemStack item) {
        return allowed(item) && item.getMaxDurability() <= 0 && item.getItem().getArmor() == null
            && item.getItem().getWeapon() == null && item.getItem().getTool() == null
            && !Packed.tape(item) && !item.getItemId().equals(Pack.TAG) && !Pack.isKit(item.getItemId())
            && !StorePreset.CARD.equals(item.getItemId()) && !Finish.BRUSH.equals(item.getItemId())
            && !NetworkTool.isTool(item.getItemId()) && !Fitting.known(item.getItemId());
    }

    static List<ItemStack> grid(ItemContainer items, int start, int length) {
        var result = new ArrayList<ItemStack>(length);
        for (int i = start; i < start + length; i++) {
            var stack = i >= items.getCapacity() ? null : items.getItemStack((short) i);
            result.add(ItemStack.isEmpty(stack) ? ItemStack.EMPTY : stack);
        }
        return result;
    }

    static int count(ItemContainer items, ItemStack example) {
        int total = 0;
        for (short i = 0; i < items.getCapacity(); i++) {
            var item = items.getItemStack(i);
            if (same(item, example)) total += item.getQuantity();
        }
        return total;
    }

    static int insert(SimpleItemContainer items, ItemStack offer, long protectedSlots, boolean simulate) {
        return insert(items, offer, i -> i < Long.SIZE && (protectedSlots & (1L << i)) != 0, simulate);
    }

    /** Fill like stacks before opening a slot. Pack protection also applies to empty slots. */
    static int insert(SimpleItemContainer items, ItemStack offer, IntPredicate reserved, boolean simulate) {
        if (!allowed(offer)) return 0;
        int left = offer.getQuantity();
        for (int pass = 0; pass < 2; pass++) {
            for (short i = 0; i < items.getCapacity(); i++) {
                if (reserved.test(i)) continue;
                var here = items.getItemStack(i);
                boolean empty = ItemStack.isEmpty(here);
                if (pass == 0 ? !same(here, offer) : !empty) continue;
                int before = empty ? 0 : here.getQuantity();
                int add = Math.min(left, offer.getItem().getMaxStack() - before);
                if (add <= 0) continue;
                if (!simulate) items.setItemStackForSlot(i, offer.withQuantity(before + add), false);
                left -= add;
                if (left == 0) return offer.getQuantity();
            }
        }
        return offer.getQuantity() - left;
    }

    static void remove(SimpleItemContainer items, short slot, int count) {
        var held = items.getItemStack(slot);
        int left = held.getQuantity() - count;
        if (left < 0 || count <= 0) throw new IllegalArgumentException("Invalid withdrawal");
        items.setItemStackForSlot(slot, left == 0 ? ItemStack.EMPTY : held.withQuantity(left), false);
    }
}
