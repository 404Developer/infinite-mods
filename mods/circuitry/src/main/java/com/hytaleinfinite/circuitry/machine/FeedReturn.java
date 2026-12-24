package com.hytaleinfinite.circuitry.machine;

import com.hytaleinfinite.api.fluid.FluidPort;
import java.util.function.IntSupplier;
import javax.annotation.Nonnull;

/** A retained gauge must follow the current pass, even between a simulated and a committed draw. */
record FeedReturn(FluidPort supply, IntSupplier reserved) implements FluidPort {
    @Override @Nonnull public String fluid() { return amount() == 0 ? "" : supply.fluid(); }
    @Override public int amount() { return Math.max(0, supply.amount() - reserved.getAsInt()); }
    @Override public int capacity() { return supply.capacity(); }
    @Override public boolean canInsert() { return false; }
    @Override public int insert(@Nonnull String id, int amount, boolean simulate) { return 0; }
    @Override public int extract(@Nonnull String id, int amount, boolean simulate) {
        return supply.extract(id, Math.min(amount, amount()), simulate);
    }
}
