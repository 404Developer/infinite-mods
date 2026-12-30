package com.hytaleinfinite.api.fluid;

import java.util.UUID;
import java.util.function.IntUnaryOperator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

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

    /**
     * Optional source reservation for {@link FluidLookup#move}. Recheck the output face
     * and reserve at most {@code max} mB of this exact liquid. While reserved, call
     * {@code receive} synchronously at most once with the available volume and debit
     * only the returned receipt. A refusal leaves the stock unchanged. Release the
     * reservation in a finally block, even when the receiver throws.
     *
     * Return the delivered volume, zero if refused, or -1 only when this operation is
     * unsupported and neither the receiver nor the source has been touched. Older ports
     * continue to use extraction and an ordinary refund. In particular, output-only
     * providers should implement this hook as they cannot accept an ordinary refund.
     */
    default int sendFluid(@Nonnull String fluid, int max, @Nonnull IntUnaryOperator receive) {
        return -1;
    }

    /**
     * Optional exact transfers for a caller paying from another resource. The identity belongs to
     * this physical reservoir, survives reload, and changes on replacement or a change of members.
     * The amount and capacity are absolute mB. Never substitute a coordinate for the identity.
     */
    record Balance(String identity, String liquid, int amount, int capacity) {
        public Balance {
            if (identity == null || identity.isBlank() || identity.length() > 4096 || liquid == null
                    || amount < 0 || capacity <= 0 || amount > capacity
                    || (amount == 0 ? !liquid.isEmpty() : liquid.isBlank())) throw new IllegalArgumentException();
        }

        public boolean accepts(String id, int after) {
            return id != null && !id.isBlank() && (amount == 0 || id.equals(liquid))
                && after >= 0 && after <= capacity && after != amount;
        }
    }

    /** Return null if exact compare-and-set, live access checks or persistent identity are unavailable. */
    @Nullable default Balance balance(@Nonnull UUID actor) { return null; }

    /**
     * Change exactly one liquid to the requested absolute volume on the world thread. Verify
     * identity, contents, permissions and direction again. On rejection or exception change
     * nothing. Never implement by accepting a partial transfer or converting another liquid.
     */
    default boolean exchange(@Nonnull UUID actor, @Nonnull Balance expected, @Nonnull String id, int after) {
        return false;
    }

    /** Whether this face can ever receive fluid, even when the tank is currently full. */
    default boolean canInsert() { return true; }

    /** Whether this face can ever supply fluid, even when the tank is currently empty. */
    default boolean canExtract() { return true; }
}
