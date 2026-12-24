package com.hytaleinfinite.circuitry.machine;

import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import java.util.function.ToIntFunction;
import javax.annotation.Nonnull;

/** A hand-only fill view. A negative reservation rejects the type, otherwise paid output keeps its space. */
record ProductFill(FluidStore store, ToIntFunction<String> reserved) implements FluidPort {
    @Override public @Nonnull String fluid() { return store.fluid(); }
    @Override public int amount() { return store.amount(); }
    @Override public int capacity() { return store.capacity(); }
    @Override public boolean canExtract() { return false; }
    @Override public int extract(@Nonnull String id, int amount, boolean simulate) { return 0; }

    @Override public int insert(@Nonnull String id, int amount, boolean simulate) {
        if (amount <= 0 || amount() >= capacity()) return 0;
        int held = reserved.applyAsInt(id);
        if (held < 0) return 0;
        return store.insert(id, Math.min(amount, capacity() - amount() - held), simulate);
    }
}
