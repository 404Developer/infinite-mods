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
import java.util.UUID;
import javax.annotation.Nullable;

/** A pipe on any face can fill or drain the same reservoir, even while the motor is paused. */
public final class FluidPump implements Component<ChunkStore>, EnergyStorage, FluidPorts {
    static final String ID = "CircuitryFluidPump";
    static final int COST = 512;
    private static final int BUCKET = 1_000;
    static ComponentType<ChunkStore, FluidPump> type;
    public static final BuilderCodec<FluidPump> CODEC = BuilderCodec.builder(FluidPump.class, FluidPump::new)
        .documentation("Collects renewable water or drains connected finite sources.")
        .append(new KeyedCodec<>("Builder", Codec.UUID_STRING), (p, id) -> p.builder = id, p -> p.builder)
        .documentation("Placer for protection checks. Older pumps are unbound.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), FluidPump::setEnergy, FluidPump::getAmount)
        .documentation("Stored energy.").add()
        .append(new KeyedCodec<>("Water", Codec.INTEGER), (p, n) -> p.restore("Water", n), p -> p.amountOf("Water"))
        .documentation("Collected water in millibuckets.").add()
        .append(new KeyedCodec<>("Lava", Codec.INTEGER), (p, n) -> p.restore("Lava", n), p -> p.amountOf("Lava"))
        .documentation("Collected lava in millibuckets.").add()
        .append(new KeyedCodec<>("Contents", FluidStore.CODEC), (p, t) -> p.tank.set(t.fluid(), t.amount()), p -> p.tank)
        .documentation("Stored pump contents including finite sources.").add()
        .build();

    private final FluidStore tank = new FluidStore(16 * BUCKET);
    private long energy;
    @Nullable UUID builder;
    // Per placement only. A loaded pump must wait for its actual input, even if the first sample is zero.
    boolean signalReady;
    boolean pumping;
    boolean denied;
    /** The hose is a projection through air. It has no blocks or persistent state. */
    int extension;
    long nextSleeve;
    /** Rebuilt from loaded fluid cells after a reload. Only the collected liquid is permanent. */
    @Nullable FiniteIntake intake;
    /** End of the current animation, in world ticks. */
    long runningUntil;

    @Nullable
    public static FluidPump at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    void setEnergy(long value) {
        energy = Math.clamp(value, 0L, getCapacity());
    }

    private void restore(String fluid, int amount) {
        if (amount > 0) {
            tank.set(fluid, amount);
        }
    }

    private int amountOf(String fluid) {
        return tank.fluid().equals(fluid) ? tank.amount() : 0;
    }

    boolean hasRoom() {
        return tank.capacity() - tank.amount() >= BUCKET;
    }

    /** Number of clear cells between the bottom of the pump and the tip of its intake. */
    public int intakeLength() {
        return extension;
    }

    /** Whether the last scheduled stroke collected a bucket. The motor animation can coast longer. */
    public boolean isPumping() {
        return pumping;
    }

    boolean canCollect(String fluid) {
        return energy >= COST && tank.insert(fluid, BUCKET, true) == BUCKET;
    }

    /** Called on the world thread after reserving room and claiming a source. */
    void collect(String fluid) {
        tank.insert(fluid, BUCKET, false);
        energy -= COST;
    }

    @Override
    public FluidPort fluidPort(@Nullable Direction side) {
        return tank;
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
        copy.builder = builder;
        copy.energy = energy;
        copy.tank.set(tank.fluid(), tank.amount());
        return copy;
    }
}
