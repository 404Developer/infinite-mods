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
     * Identity shared by views of the same physical inventory during a transfer.
     * Pass-through ports should delegate to their backing port. A machine with
     * independent inventories at one base can include the slot group in the key.
     * Callers compare keys by equality within the same world.
     */
    @Nonnull
    default Object storageKey(long adjacentBase) {
        return storageBase(adjacentBase);
    }

    /**
     * Optional change hint covering both item and fluid catalogues at this face.
     * A stable stamp compares equal until a relevant change. A dynamic stamp asks active
     * observers to refresh on their normal schedule without scanning stock just to compare.
     * Use immutable values that do not retain a world, inventory or caller. Null selects a
     * consumer's ordinary polling strategy. Never use this hint as authority to read or transfer.
     */
    record StockStamp(@Nonnull Object token, boolean dynamic) {}
    @Nullable default StockStamp stockStamp() { return null; }

    /**
     * Physical sources for counting and withdrawing stock through this port. An aggregate can
     * expose one live, restricted port per backing inventory, each with its own storageBase.
     * Keep the original face, filters, permissions and lifetime checks on every source. The
     * returned views are for the current operation only. Do not count the parent as well.
     */
    @Nonnull
    default List<ItemPort> stockSources() {
        return List.of(this);
    }

    /**
     * Inputs for one exact key, in the order this port would fill them. A controller may expose
     * each permitted member separately so a host can skip any already visited by another bus.
     * Unlike stockSources these are not a catalogue of readable items.
     */
    @Nonnull
    default List<ItemPort> stockInputs(@Nonnull ItemStack sample) { return List.of(this); }

    /** True when an empty slot or compartment has been deliberately reserved for this key. */
    default boolean designated(@Nonnull ItemStack sample) { return false; }

    /**
     * Enumerate extractable balances without materialising oversized stacks. A sink must add
     * repeated entries. Quantities refer to canonical units, never multiple views of one balance.
     */
    default void visitStock(@Nonnull java.util.function.BiConsumer<ItemStack, Long> sink) {
        if (!canExtract()) return;
        extract(Integer.MAX_VALUE, item -> {
            if (!ItemStack.isEmpty(item)) sink.accept(item.withQuantity(1), (long) item.getQuantity());
            return false;
        }, true);
    }

    /** Request an exact amount as a count. A basic port promises at most one native stack. */
    default int extractStock(@Nonnull ItemStack sample, int amount, boolean simulate) {
        if (amount <= 0 || ItemStack.isEmpty(sample) || !canExtract()) return 0;
        var paid = extract(Math.min(amount, sample.getItem().getMaxStack()), sample::isStackableWith, simulate);
        return ItemStack.isEmpty(paid) ? 0 : paid.getQuantity();
    }

    /** Explicit opt-in for requests larger than one native stack, passed as a separate count. */
    default boolean bulkStock() { return false; }

    /** Accept a quantity of an exact sample without storing an oversized native stack. */
    default int insertStock(@Nonnull ItemStack sample, int amount, boolean simulate) {
        return amount > 0 && !ItemStack.isEmpty(sample) && canInsert() ? insert(sample.withQuantity(amount), simulate) : 0;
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

    /**
     * Quotes an insert after withdrawing the offered stack from the given output.
     * Both inventories stay unchanged. Most ports are independent. A machine
     * whose trays constrain each other can instead check their projected state.
     * The caller still has to withdraw, insert and account for any remainder.
     */
    default int previewInsertFrom(@Nonnull ItemPort source, @Nonnull ItemStack offer) {
        return insert(offer, true);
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
