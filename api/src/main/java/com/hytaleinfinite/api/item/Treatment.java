package com.hytaleinfinite.api.item;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import javax.annotation.Nonnull;

/**
 * A way of working on things where they lie, a little each tick: as air blown through water washes
 * what it blows over. It works on a stack at a time; how long that takes, and what the stack
 * becomes, is up to it. {@link Treated} keeps how far each stack has got.
 */
public interface Treatment {
    /** Its name. A stack that comes under another treatment starts again. */
    @Nonnull
    String id();

    /** Whether it does anything to a stack. */
    boolean treats(@Nonnull ItemStack stack);

    /** What a stack becomes once it's been treated: nothing at all if it's used up, as fire burns things away. */
    @Nonnull
    List<ItemStack> result(@Nonnull ItemStack stack);

    /** How many ticks it takes to treat a stack. */
    int ticks(@Nonnull ItemStack stack);
}
