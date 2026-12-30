package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;

/** One tank. Its fluid type is released when the last drop leaves. */
public final class FluidStore implements FluidPort {
    public static final BuilderCodec<FluidStore> CODEC = BuilderCodec.builder(FluidStore.class, () -> new FluidStore(0))
        .documentation("One fluid tank in millibuckets.")
        .append(new KeyedCodec<>("Capacity", Codec.INTEGER), (t, n) -> t.capacity = Math.max(0, n), FluidStore::capacity)
        .documentation("Maximum stored volume.").add()
        .append(new KeyedCodec<>("Fluid", Codec.STRING), (t, id) -> t.fluid = id, FluidStore::fluid)
        .documentation("Fluid id, empty when drained.").add()
        .append(new KeyedCodec<>("Amount", Codec.INTEGER), (t, n) -> t.amount = n, FluidStore::amount)
        .documentation("Stored volume.").add()
        .afterDecode(t -> t.set(t.fluid, t.amount))
        .build();

    private int capacity;
    private String fluid = "";
    private int amount;

    public FluidStore(int capacity) {
        this.capacity = Math.max(0, capacity);
    }

    /** Restores contents within this tank's own capacity. */
    public void set(@Nonnull String fluid, int amount) {
        this.amount = fluid.isBlank() ? 0 : Math.clamp(amount, 0, capacity);
        this.fluid = this.amount == 0 ? "" : fluid;
    }

    public FluidStore copy() {
        FluidStore copy = new FluidStore(capacity);
        copy.set(fluid, amount);
        return copy;
    }

    @Override public int capacity() { return capacity; }
    @Override public int amount() { return amount; }
    @Override @Nonnull public String fluid() { return fluid; }

    @Override
    public int insert(@Nonnull String id, int requested, boolean simulate) {
        if (requested <= 0 || id.isBlank() || amount > 0 && !fluid.equals(id)) {
            return 0;
        }
        int accepted = Math.min(requested, capacity - amount);
        if (!simulate && accepted > 0) {
            fluid = id;
            amount += accepted;
        }
        return accepted;
    }

    @Override
    public int extract(@Nonnull String id, int requested, boolean simulate) {
        if (requested <= 0 || !fluid.equals(id)) {
            return 0;
        }
        int taken = Math.min(requested, amount);
        if (!simulate) {
            amount -= taken;
            if (amount == 0) {
                fluid = "";
            }
        }
        return taken;
    }

    /** A face that can only fill this tank. */
    public FluidPort input() { return new Face(this, true); }

    /** A face that can only drain this tank. */
    public FluidPort output() { return new Face(this, false); }

    /** Close outstanding pipe handles when a face is reconfigured or a required fitting is removed. */
    @Nonnull
    public static FluidPort gated(@Nonnull FluidPort port, @Nonnull BooleanSupplier active) {
        return gated(port, active, true, true);
    }

    /** Further restrict a physical port without giving a relay a second tank identity. */
    @Nonnull
    public static FluidPort gated(@Nonnull FluidPort port, @Nonnull BooleanSupplier active, boolean allowIn, boolean allowOut) {
        return new Gated(port, active, allowIn, allowOut);
    }

    static FluidPort storage(FluidPort port) {
        while (port instanceof Gated view) port = view.port;
        return port instanceof Face face ? face.tank() : port;
    }

    private record Gated(FluidPort port, BooleanSupplier active, boolean allowIn, boolean allowOut) implements FluidPort {
        @Override @Nonnull public Object storageKey(long adjacentBase) { return port.storageKey(adjacentBase); }
        @Override public Balance balance(java.util.UUID actor) {
            return active.getAsBoolean() ? port.balance(actor) : null;
        }
        @Override public boolean exchange(java.util.UUID actor, Balance expected, String id, int after) {
            return expected.accepts(id, after) && (after > expected.amount() ? canInsert() : canExtract())
                && port.exchange(actor, expected, id, after);
        }
        @Override @Nonnull public String fluid() { return active.getAsBoolean() ? port.fluid() : ""; }
        @Override public int amount() { return active.getAsBoolean() ? port.amount() : 0; }
        @Override public int capacity() { return active.getAsBoolean() ? port.capacity() : 0; }
        @Override public boolean canInsert() { return allowIn && active.getAsBoolean() && port.canInsert(); }
        @Override public boolean canExtract() { return allowOut && active.getAsBoolean() && port.canExtract(); }
        @Override public int insert(@Nonnull String id, int amount, boolean simulate) {
            return canInsert() ? port.insert(id, amount, simulate) : 0;
        }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) {
            return canExtract() ? port.extract(id, amount, simulate) : 0;
        }
    }

    private record Face(FluidStore tank, boolean input) implements FluidPort {
        @Override @Nonnull public String fluid() { return tank.fluid(); }
        @Override public int amount() { return tank.amount(); }
        @Override public int capacity() { return tank.capacity(); }
        @Override public boolean canInsert() { return input; }
        @Override public boolean canExtract() { return !input; }

        @Override
        public int insert(@Nonnull String id, int amount, boolean simulate) {
            return input ? tank.insert(id, amount, simulate) : 0;
        }

        @Override
        public int extract(@Nonnull String id, int amount, boolean simulate) {
            return input ? 0 : tank.extract(id, amount, simulate);
        }
    }
}
