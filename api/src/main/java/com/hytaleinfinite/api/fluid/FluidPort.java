package com.hytaleinfinite.api.fluid;

import javax.annotation.Nonnull;

/**
 * Access to one fluid on the world thread. One bucket is 1000 mB. An empty port has an empty
 * fluid id and amount zero. Fluid ids are case sensitive, for example "Water" and "Lava".
 * Transfers return the amount accepted, from zero to the amount requested. A simulation must
 * change nothing and guarantee the same transfer (or any smaller one) until the port changes.
 */
public interface FluidPort {
    /** Stable whole-bank identity for overlapping views, such as two sections of one column. */
    @Nonnull default Object storageKey(long adjacentBase) { return adjacentBase; }

    @Nonnull String fluid();
    int amount();
    int capacity();

    int insert(@Nonnull String fluid, int amount, boolean simulate);
    int extract(@Nonnull String fluid, int amount, boolean simulate);

    /** Whether this face can ever receive fluid, even when the tank is currently full. */
    default boolean canInsert() { return true; }

    /** Whether this face can ever supply fluid, even when the tank is currently empty. */
    default boolean canExtract() { return true; }
}
