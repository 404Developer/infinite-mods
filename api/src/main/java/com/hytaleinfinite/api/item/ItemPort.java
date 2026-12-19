package com.hytaleinfinite.api.item;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Somewhere items can be put into and taken out of: a chest, a machine, a chute. Chutes and
 * machines find the ones beside them with {@link ItemLookup}.
 *
 * <p>A port asked to simulate changes nothing, and says what it would do if it weren't. Call on
 * the world's thread.
 */
public interface ItemPort {
    /**
     * The packed base position of the inventory supplying this port. A pass-through filter
     * reports its backing store so several views of one stockpile can be counted together.
     * Ordinary ports use the neighbouring block's resolved base supplied by the caller.
     */
    default long storageBase(long adjacentBase) {
        return adjacentBase;
    }

    /**
     * Whether this sequence of stacks fits together, in order, without changing the port.
     * Simulating each insert separately could count the same free slot twice. A port with
     * multiple inputs can opt in by testing against a private copy of its actual storage.
     */
    default boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
        return stacks.size() == 1 && canInsert() && !ItemStack.isEmpty(stacks.getFirst())
            && insert(stacks.getFirst(), true) == stacks.getFirst().getQuantity();
    }

    /** Smallest batch worth simulating. Callers must still test the actual stack, filter and free space. */
    default int minimumInsert() {
        return 1;
    }

    /** Puts in as much of {@code stack} as fits, and returns how many of it went in. */
    int insert(@Nonnull ItemStack stack, boolean simulate);

    /**
     * Takes out up to {@code max} of the first kind of item that {@code filter} says yes to, and
     * returns them; null if there's none. The filter is shown each stack as it's held, whatever its
     * quantity.
     */
    @Nullable
    ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate);

    /**
     * A general pickup should leave ingredients in a processing machine. Call this before
     * preview and withdrawal when no item filter was specified. A targeted request may
     * also recover matching inputs after the matching products have been taken.
     */
    @Nonnull
    default ItemPort outputsOnly() { return this; }

    /** Whether items can ever be put in, so pushers can skip it. */
    default boolean canInsert() {
        return true;
    }

    /** Whether items can ever be taken out. */
    default boolean canExtract() {
        return true;
    }
}
