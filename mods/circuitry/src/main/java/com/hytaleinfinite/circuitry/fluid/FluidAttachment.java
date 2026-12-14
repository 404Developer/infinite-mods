package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A water inlet. Pipes may fill it, but only the attached machine may spend a bucket. */
public final class FluidAttachment implements Component<ChunkStore>, FluidPorts, FluidPort {
    static final String ID = "CircuitryFluidAttachment";
    static ComponentType<ChunkStore, FluidAttachment> type;
    public static final BuilderCodec<FluidAttachment> CODEC = BuilderCodec.builder(FluidAttachment.class, FluidAttachment::new)
        .documentation("Water for a neighbouring centrifuge.")
        .append(new KeyedCodec<>("Water", Codec.INTEGER), (a, n) -> a.water.set("Water", n), FluidAttachment::amount)
        .documentation("Stored water in millibuckets.").add().build();

    private static final int BUCKET = 1000;
    private final FluidStore water = new FluidStore(16 * BUCKET);

    @Nullable
    public static FluidAttachment at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public boolean ready() {
        return amount() >= BUCKET;
    }

    boolean spendBucket() {
        return ready() && water.extract("Water", BUCKET, false) == BUCKET;
    }

    @Override public FluidPort fluidPort(@Nullable Direction side) { return this; }
    @Override @Nonnull public String fluid() { return water.fluid(); }
    @Override public int amount() { return water.amount(); }
    @Override public int capacity() { return water.capacity(); }
    @Override public boolean canExtract() { return false; }
    @Override public int extract(@Nonnull String id, int amount, boolean simulate) { return 0; }

    @Override
    public int insert(@Nonnull String id, int amount, boolean simulate) {
        return "Water".equals(id) ? water.insert(id, amount, simulate) : 0;
    }

    @Override
    public FluidAttachment clone() {
        FluidAttachment copy = new FluidAttachment();
        copy.water.set("Water", amount());
        return copy;
    }
}
