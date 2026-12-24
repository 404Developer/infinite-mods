package com.hytaleinfinite.api.energy;

import java.util.function.LongUnaryOperator;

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

    /**
     * One paid delivery. A forwarding port passes this down to the actual consumer.
     * The supplier checks its remaining charge at that point and pays only for what
     * the consumer takes. The deposit must finish synchronously.
     */
    @FunctionalInterface
    interface Delivery {
        long deliver(long requested, LongUnaryOperator deposit);
    }

    /** A port with a policy or another downstream receiver must authorize it before accepting payment. */
    default long receive(long amount, Delivery payment) {
        return amount <= 0 ? 0 : payment.deliver(amount, n -> insert(n, false));
    }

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
