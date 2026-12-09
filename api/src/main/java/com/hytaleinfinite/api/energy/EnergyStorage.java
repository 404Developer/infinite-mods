package com.hytaleinfinite.api.energy;

/**
 * Something that holds energy: a battery, a machine's buffer, a cable. Amounts are whole units
 * (shown to players as "E"). Implement it on a block's component and register the component with
 * {@link EnergyLookup}, and every Infinite cable, generator and machine can work with your block.
 */
public interface EnergyStorage {
    /**
     * Adds up to {@code amount} and returns how much was taken. With {@code simulate}, nothing
     * changes: it only reports what would be taken.
     */
    long insert(long amount, boolean simulate);

    /**
     * Removes up to {@code amount} and returns how much was given. With {@code simulate}, nothing
     * changes.
     */
    long extract(long amount, boolean simulate);

    long getAmount();

    long getCapacity();

    /** Whether energy can ever be put in, so pushers can skip it. */
    default boolean canInsert() {
        return true;
    }

    /** Whether energy can ever be taken out. */
    default boolean canExtract() {
        return true;
    }
}
