package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;

/** Optional per-tray design. A sample is a filter, never a source of stock. */
final class SlotPlan {
    private static final int RESERVED = 1, FIXED = 2;
    static final BuilderCodec<SlotPlan> CODEC = BuilderCodec.builder(SlotPlan.class, SlotPlan::new)
        .append(new KeyedCodec<>("Flags", Codec.INT_ARRAY), (p, v) -> p.flags = v, p -> p.flags).add()
        .append(new KeyedCodec<>("Samples", SimpleItemContainer.CODEC), (p, v) -> p.samples = v, p -> p.samples).add()
        .append(new KeyedCodec<>("Display", Codec.INTEGER), (p, v) -> p.display = v, p -> p.display).add()
        .append(new KeyedCodec<>("Turn", Codec.INTEGER), (p, v) -> p.turn = v, p -> p.turn).add().build();

    private int[] flags;
    private SimpleItemContainer samples;
    int display = -1, turn;

    private SlotPlan() {}
    SlotPlan(int size) {
        samples = new SimpleItemContainer((short) size);
        flags = new int[size];
    }

    SlotPlan copy(int size) {
        var copy = new SlotPlan(size);
        copy.display = display;
        copy.turn = turn;
        for (int i = 0; i < Math.min(size, flags.length); i++) {
            copy.flags[i] = flags[i];
            if (sample(i) != null) copy.samples.setItemStackForSlot((short) i, sample(i), false);
        }
        return copy;
    }

    boolean valid(Cabinet tray, boolean recovering) {
        return tray.plannable() && valid(tray.items(), recovering, false);
    }

    boolean validPack(SimpleItemContainer items) {
        return display == -1 && turn == 0 && valid(items, false, true);
    }

    int size() { return flags == null ? 0 : flags.length; }

    boolean portable() {
        if (size() < 1 || size() > 132 || !valid(new SimpleItemContainer((short)size()), false, false)) return false;
        for (int i = 0; i < size(); i++) {
            var s = sample(i);
            if (s != null && (StorePreset.CARD.equals(s.getItemId()) || !Cargo.allowed(s))) return false;
        }
        return true;
    }

    /** Refuse to truncate any setting on transfer to a smaller destination. */
    SlotPlan fit(Cabinet target) {
        if (!target.available() || !target.plannable() || !portable() || display >= target.slots()) return null;
        for (int i = 0; i < size(); i++) {
            if (flags[i] == 0 && sample(i) == null && i != display) continue;
            if (i >= target.slots() || target.linked(i) != null) return null;
        }
        var result = copy(target.slots());
        return result.valid(target,false) ? result : null;
    }

    private boolean valid(SimpleItemContainer items, boolean recovering, boolean pack) {
        if (samples == null || samples.getCapacity() != items.getCapacity()
                || flags == null || flags.length != items.getCapacity() || display < -1 || display >= flags.length
                || turn < 0 || turn > 3) return false;
        for (int i = 0; i < flags.length; i++) {
            var sample = sample(i);
            if ((flags[i] & ~3) != 0 || sample != null && (!Cargo.retained(sample, recovering) || sample.getQuantity() != 1)) return false;
            if (pack && reserved(i)) return false;
            var stack = items.getItemStack((short) i);
            if (reserved(i) && !ItemStack.isEmpty(stack) && !Cargo.same(stack, sample)) return false;
        }
        return true;
    }

    boolean reserved(int i) { return (flags[i] & RESERVED) != 0; }
    boolean fixed(int i) { return (flags[i] & FIXED) != 0; }
    boolean skip(int i) { return reserved(i) || fixed(i); }
    ItemStack sample(int i) {
        var item = samples.getItemStack((short) i);
        return ItemStack.isEmpty(item) ? null : item;
    }
    boolean prefers(ItemStack item) { return Cargo.count(samples, item) != 0; }

    int insert(SimpleItemContainer into, ItemStack item, boolean simulate) {
        return insert(into, item, simulate, i -> false);
    }

    int insert(SimpleItemContainer into, ItemStack item, boolean simulate, java.util.function.IntPredicate skip) {
        int n = Cargo.insert(into, item, i -> skip.test(i) || !Cargo.same(sample(i), item), simulate);
        if (n == item.getQuantity()) return n;
        // The second pass excludes the first even during a simulation.
        return n + Cargo.insert(into, item.withQuantity(item.getQuantity() - n),
            i -> skip.test(i) || reserved(i) || Cargo.same(sample(i), item), simulate);
    }

    String change(String action, int index, ItemStack stack, ItemStack held) {
        var memory = sample(index);
        var source = !ItemStack.isEmpty(stack) ? stack : memory != null ? memory : held;
        switch (action) {
            case "Reserve" -> {
                if (!reserved(index) && !ItemStack.isEmpty(stack) && !Cargo.allowed(stack))
                    return "Remove this item before reserving the slot.";
                if (!reserved(index) && Cargo.allowed(source)) {
                    samples.setItemStackForSlot((short) index, source.withQuantity(1), false);
                }
                flags[index] ^= RESERVED;
                return !reserved(index) ? "Released. Clear the sample separately to forget it."
                    : sample(index) == null ? "Kept empty. Remember a held sample to allow that item."
                    : "Reserved for this exact item.";
            }
            case "Remember" -> {
                if (memory != null) {
                    if (reserved(index)) return "Release this slot before forgetting its sample.";
                    samples.setItemStackForSlot((short) index, ItemStack.EMPTY, false);
                    return "Sample forgotten.";
                }
                if (!Cargo.allowed(source)) return "Choose a filled slot or hold a safe sample first.";
                samples.setItemStackForSlot((short) index, source.withQuantity(1), false);
                return "Sample remembered. Matching items prefer this slot.";
            }
            case "Exclude" -> {
                flags[index] ^= FIXED;
                return fixed(index) ? "Slot excluded from sorting." : "Slot included unless reserved.";
            }
            case "Exhibit" -> {
                display = display == index ? -1 : index;
                turn = 0;
                return display < 0 ? "Display removed." : "Front shows this slot or its remembered sample.";
            }
            case "TurnIcon" -> {
                if (display != index) return "Select the displayed slot first.";
                turn = (turn + 1) % 4;
                return "Display turned to " + (turn * 90) + " degrees.";
            }
            default -> throw new IllegalArgumentException(action);
        }
    }
}
