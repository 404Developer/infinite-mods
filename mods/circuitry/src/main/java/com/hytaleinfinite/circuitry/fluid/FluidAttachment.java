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

/** Single-fluid inlet shared by manual filling, pumps and the separate attachment. */
public final class FluidAttachment implements Component<ChunkStore>, FluidPorts, FluidPort {
    static final String ID = "CircuitryFluidAttachment";
    static ComponentType<ChunkStore, FluidAttachment> type;
    public static final BuilderCodec<FluidAttachment> CODEC = BuilderCodec.builder(FluidAttachment.class, FluidAttachment::new)
        .documentation("Processing liquid for a neighbouring centrifuge.")
        .append(new KeyedCodec<>("Water", Codec.INTEGER), (a, n) -> a.water.set("Water", n), a -> "Water".equals(a.fluid()) ? a.amount() : 0)
        .documentation("Legacy stored water in millibuckets.").add()
        .append(new KeyedCodec<>("Reagent", FluidStore.CODEC), (a, v) -> a.restore(v), a -> a.water)
        .documentation("Measured processing liquid.").add().build();

    private static final int BUCKET = 1000;
    private final FluidStore water = new FluidStore(16 * BUCKET);

    @Nullable
    public static FluidAttachment at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public static boolean accepts(String fluid) {
        return switch (fluid) {
            case "Water", "Diesel", "Naphtha", "SulfuricAcid", "MineralSlurry", "StrangeMatter", "SiliconWash", "Biofuel" -> true;
            default -> false;
        };
    }

    private void restore(FluidStore contents) {
        if (accepts(contents.fluid())) water.set(contents.fluid(), contents.amount());
    }

    public FluidPort returnPort() { return water.output(); }

    public boolean ready() {
        return fluid().equals("Water") && amount() >= BUCKET;
    }

    boolean spend(String fluid, int amount) {
        return amount > 0 && water.extract(fluid, amount, true) == amount && water.extract(fluid, amount, false) == amount;
    }

    @Override public FluidPort fluidPort(@Nullable Direction side) { return this; }
    @Override @Nonnull public String fluid() { return water.fluid(); }
    @Override public int amount() { return water.amount(); }
    @Override public int capacity() { return water.capacity(); }
    @Override public boolean canExtract() { return false; }
    @Override public int extract(@Nonnull String id, int amount, boolean simulate) { return 0; }

    @Override
    public int insert(@Nonnull String id, int amount, boolean simulate) {
        return accepts(id) ? water.insert(id, amount, simulate) : 0;
    }

    @Override
    public FluidAttachment clone() {
        FluidAttachment copy = new FluidAttachment();
        copy.water.set(fluid(), amount());
        return copy;
    }
}
