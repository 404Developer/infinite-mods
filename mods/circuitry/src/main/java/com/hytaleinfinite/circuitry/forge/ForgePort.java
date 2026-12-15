package com.hytaleinfinite.circuitry.forge;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Fills one ingredient at a time. The top port cannot drain stock or insert into the output. */
record ForgePort(AtomicForge forge, @Nullable ItemPort products) implements ItemPort {
    @Override public boolean canExtract() { return products != null; }

    @Override @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        return products == null ? null : products.extract(max, filter, simulate);
    }

    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (ItemStack.isEmpty(stack)) {
            return 0;
        }
        for (short slot = 0; slot < 3; slot++) {
            if (!forge.takes(slot, stack)) {
                continue;
            }
            int free = room(slot, stack);
            // The two silicon or wafer slots must fill together, even for a stream of single items.
            if (slot == 1 && forge.takes(2, stack)) {
                int other = room((short) 2, stack);
                int accepted = Math.min(stack.getQuantity(), free + other);
                int left = split(accepted, free, other);
                return add(slot, stack, left, simulate) + add((short) 2, stack, accepted - left, simulate);
            }
            return add(slot, stack, Math.min(stack.getQuantity(), free), simulate);
        }
        return 0;
    }

    /** Keep the remaining spaces as equal as possible. Both slots have the same stack limit. */
    static int split(int accepted, int free, int other) {
        return Math.clamp((accepted + free - other + 1) / 2, 0, accepted);
    }

    private int room(short slot, ItemStack stack) {
        var there = forge.input().getItemStack(slot);
        if (ItemStack.isEmpty(there)) {
            return Math.max(0, stack.getItem().getMaxStack());
        }
        return stack.isStackableWith(there) ? Math.max(0, stack.getItem().getMaxStack() - there.getQuantity()) : 0;
    }

    private int add(short slot, ItemStack stack, int count, boolean simulate) {
        if (simulate || count == 0) {
            return count;
        }
        var added = forge.input().addItemStackToSlot(slot, stack.withQuantity(count), false, true);
        var rest = added.getRemainder();
        return added.succeeded() ? count - (ItemStack.isEmpty(rest) ? 0 : rest.getQuantity()) : 0;
    }
}
