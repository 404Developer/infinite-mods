package com.hytaleinfinite.api.item;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackSlotTransaction;
import com.hytaleinfinite.api.Registrations;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The containers that machines and players keep items in. Whatever is moved from one to another
 * here is all in one of the two after: none is lost, or there twice. Call on the world's thread.
 */
public final class Containers {
    private Containers() {}

    /** A machine tray can take fewer items than a normal inventory slot. */
    public interface Intake {
        int roomFor(ItemStack item);
    }

    private record Portable(String key) {}
    private record Rules(Map<String, List<Portable>> byItem, long revision) {}
    private static volatile Rules portable = new Rules(Map.of(), 0);

    /** Change hint for machines which cache equipment eligibility or storage observations. */
    public static long portableRevision() { return portable.revision; }

    private static synchronized void portableRule(String item, Portable rule, boolean add) {
        var table = new HashMap<>(portable.byItem);
        var list = new ArrayList<>(table.getOrDefault(item,List.of()));
        if (add) list.add(rule);
        else if (!list.remove(rule)) return;
        if (list.isEmpty()) table.remove(item);
        else table.put(item,List.copyOf(list));
        portable = new Rules(Map.copyOf(table), portable.revision+1);
    }

    /** Declare an existing portable item that cannot carry the Infinite:PortableStorage asset tag.
     * Register inside Registrations.record() so unloading the bridge removes its own declaration. */
    public static void registerPortable(@Nonnull String item) {
        registerPortable(item, null);
    }

    /** For dual-purpose items, require the named top-level metadata field on the stack.
     * The API checks for presence alone. It never opens the partner's container or reads its contents. */
    public static void registerPortable(@Nonnull String item, @Nullable String key) {
        if (item.isBlank() || key != null && key.isBlank()) throw new IllegalArgumentException("Empty portable storage ID or field");
        var rule = new Portable(key);
        portableRule(item,rule,true);
        Registrations.undo(() -> portableRule(item,rule,false));
    }

    /** Native bags and portable inventories whose contents use a mod's own codec. */
    @SuppressWarnings("deprecation")
    public static boolean holdsItems(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getItem() == null) return false;
        // Several filled blocks share an ID with an ordinary, empty building block.
        // Inspect envelope keys only. Never recursively decode an untrusted payload.
        var metadata = stack.getMetadata();
        if (metadata != null && (metadata.containsKey("StowageStore") || metadata.containsKey("StowagePack")
                || metadata.containsKey("StowageLiquid") || metadata.containsKey("StowageColumn")
                || metadata.containsKey("CircuitryStorage") || metadata.containsKey("KineticPackedToolbox")
                || metadata.containsKey("KineticFreightItems"))) return true;
        String id = stack.getItemId();
        var rules = portable.byItem.get(id);
        if (rules != null) for (var rule : rules) {
            if (rule.key == null || metadata != null && metadata.containsKey(rule.key)) return true;
        }
        // A Rover can carry a mounted Field Case on either side.
        if (id.equals("Stowage_Column_Case") || id.equals("Circuitry_Carry_Case")
                || id.startsWith("Glyph_") && id.endsWith("Rover")
                || id.startsWith("Kinetic_Toolbox_") || id.startsWith("Kinetic_") && id.endsWith("_Package")) return true;
        var config = stack.getItem().getItemStackContainerConfig();
        if (config != null && config.getCapacity() > 0) return true;
        var data = stack.getItem().getData();
        if (data == null || data.getExpandedTagIndexes() == null) return false;
        int tag = AssetRegistry.getTagIndex("Infinite" + AssetExtraInfo.Data.TAG_VALUE_SEPARATOR + "PortableStorage");
        return tag != AssetRegistry.TAG_NOT_FOUND && data.getExpandedTagIndexes().contains(tag);
    }

    /** The stacks in a container, in order, without its empty slots. */
    @Nonnull
    public static List<ItemStack> stacks(@Nonnull ItemContainer container) {
        List<ItemStack> stacks = new ArrayList<>();
        for (short slot = 0; slot < container.getCapacity(); slot++) {
            ItemStack stack = container.getItemStack(slot);
            if (!ItemStack.isEmpty(stack)) {
                stacks.add(stack);
            }
        }
        return stacks;
    }

    /** Reserve the complete batch against one copy of an unfiltered machine buffer. Independent
     * capacity checks can count the last empty slot more than once for different products. */
    public static boolean fits(@Nonnull ItemContainer target, @Nonnull List<ItemStack> products) {
        if (products.isEmpty()) return true;
        if (products.size() == 1) {
            var stack = products.getFirst();
            return !ItemStack.isEmpty(stack) && target.canAddItemStack(stack, false, false);
        }
        var trial = new SimpleItemContainer(target.getCapacity());
        copy(target, trial);
        var port = ContainerPort.of(trial);
        for (var item : products) {
            if (ItemStack.isEmpty(item) || port.insert(item, false) != item.getQuantity()) return false;
        }
        return true;
    }

    /** Puts one container's items in another's slots, as they are, whatever those are for: as to make a copy of it. */
    public static void copy(@Nullable ItemContainer from, @Nonnull ItemContainer to) {
        for (short slot = 0; from != null && slot < Math.min(from.getCapacity(), to.getCapacity()); slot++) {
            ItemStack stack = from.getItemStack(slot);
            if (!ItemStack.isEmpty(stack)) {
                to.setItemStackForSlot(slot, stack, false);
            }
        }
    }

    /**
     * Moves up to {@code most} of the items in one slot to another, as many as fit and as it's meant
     * for. Returns how many that was.
     */
    public static int move(@Nonnull ItemContainer from, short fromSlot, @Nonnull ItemContainer to, short toSlot, int most) {
        ItemStack stack = from.getItemStack(fromSlot);
        // Asked whether all of a stack fits in a slot, the game says no of any slot that has some already.
        if (ItemStack.isEmpty(stack) || most <= 0 || !to.canAddItemStackToSlot(toSlot, stack.withQuantity(1), false, true)) {
            return 0;
        }
        ItemStack there = to.getItemStack(toSlot);
        int room = stack.getItem().getMaxStack() - (ItemStack.isEmpty(there) ? 0 : there.getQuantity());
        if (to instanceof Intake limited) room = Math.min(room, limited.roomFor(stack));
        int moving = Math.min(Math.min(most, stack.getQuantity()), room);
        if (moving <= 0 || !from.removeItemStackFromSlot(fromSlot, moving).succeeded()) {
            return 0;
        }
        ItemStackSlotTransaction added = to.addItemStackToSlot(toSlot, stack.withQuantity(moving), false, true);
        ItemStack left = added.getRemainder();
        return moving - giveBack(from, fromSlot, stack, added.succeeded() ? left : stack.withQuantity(moving));
    }

    /**
     * Moves up to {@code most} of the items in one slot to a port, as many as it takes. Returns how
     * many that was.
     */
    public static int move(@Nonnull ItemContainer from, short fromSlot, @Nonnull ItemPort to, int most) {
        ItemStack stack = from.getItemStack(fromSlot);
        if (ItemStack.isEmpty(stack) || most <= 0) {
            return 0;
        }
        int moving = to.insert(stack.withQuantity(Math.min(most, stack.getQuantity())), true);
        if (moving <= 0 || !from.removeItemStackFromSlot(fromSlot, moving).succeeded()) {
            return 0;
        }
        int moved = to.insert(stack.withQuantity(moving), false);
        return moving - giveBack(from, fromSlot, stack, moved < moving ? stack.withQuantity(moving - moved) : null);
    }

    /** Puts back what of a slot's stack had nowhere to go after all, and returns how many that is. */
    private static int giveBack(ItemContainer container, short slot, ItemStack stack, @Nullable ItemStack left) {
        if (ItemStack.isEmpty(left)) {
            return 0;
        }
        ItemStack still = container.getItemStack(slot);
        int kept = ItemStack.isEmpty(still) ? 0 : still.getQuantity();
        container.setItemStackForSlot(slot, stack.withQuantity(kept + left.getQuantity()), false);
        return left.getQuantity();
    }

    /** Swaps what two slots hold, whatever they're meant for. Returns false if they have to keep it. */
    public static boolean swap(@Nonnull ItemContainer a, short slotA, @Nonnull ItemContainer b, short slotB) {
        ItemStack inA = a.getItemStack(slotA);
        ItemStack inB = b.getItemStack(slotB);
        if (ItemStack.isEmpty(inA) || ItemStack.isEmpty(inB) || !a.removeItemStackFromSlot(slotA).succeeded()) {
            return false;
        }
        boolean swapped = b.removeItemStackFromSlot(slotB).succeeded();
        a.setItemStackForSlot(slotA, swapped ? inB : inA, false);
        if (swapped) {
            b.setItemStackForSlot(slotB, inA, false);
        }
        return swapped;
    }
}
