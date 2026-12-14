package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** Energy goes in on any face. Pipes can draw the collected water even when pumping is paused. */
public final class FluidPump implements Component<ChunkStore>, EnergyStorage, FluidPorts {
    static final String ID = "CircuitryFluidPump";
    static final int COST = 512;
    private static final int BUCKET = 1_000;
    static ComponentType<ChunkStore, FluidPump> type;
    public static final BuilderCodec<FluidPump> CODEC = BuilderCodec.builder(FluidPump.class, FluidPump::new)
        .documentation("Collects water from the source immediately below.")
        .append(new KeyedCodec<>("Energy", Codec.LONG), FluidPump::setEnergy, FluidPump::getAmount)
        .documentation("Stored energy.").add()
        .append(new KeyedCodec<>("Water", Codec.INTEGER), (p, n) -> p.tank.set("Water", n), p -> p.tank.amount())
        .documentation("Collected water in millibuckets.").add()
        .build();

    private final FluidStore tank = new FluidStore(16 * BUCKET);
    private long energy;
    boolean pumping;
    /** End of the current animation, in world ticks. */
    long runningUntil;

    @Nullable
    public static FluidPump at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    void setEnergy(long value) {
        energy = Math.clamp(value, 0L, getCapacity());
    }

    boolean hasRoom() {
        return tank.capacity() - tank.amount() >= BUCKET;
    }

    /** Whether the last scheduled stroke collected water. The motor animation can coast longer. */
    public boolean isPumping() {
        return pumping;
    }

    /** A stroke always collects a whole bucket and spends energy exactly once. */
    boolean collect(int strokes) {
        int count = Math.min(strokes, Math.min((int) (energy / COST), (tank.capacity() - tank.amount()) / BUCKET));
        if (count <= 0) {
            return false;
        }
        tank.insert("Water", count * BUCKET, false);
        energy -= (long) count * COST;
        return true;
    }

    @Override
    public FluidPort fluidPort(@Nullable Direction side) {
        return tank.output();
    }

    @Override
    public long insert(long amount, boolean simulate) {
        long accepted = Math.clamp(amount, 0L, Math.min(1_000L, getCapacity() - energy));
        if (!simulate) {
            energy += accepted;
        }
        return accepted;
    }

    @Override public long extract(long amount, boolean simulate) { return 0; }
    @Override public boolean canExtract() { return false; }
    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return 20_000; }

    @Override
    public FluidPump clone() {
        FluidPump copy = new FluidPump();
        copy.energy = energy;
        copy.tank.set(tank.fluid(), tank.amount());
        return copy;
    }
}
