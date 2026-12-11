package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.world.BlockConfigSync;
import javax.annotation.Nonnull;

/** "CircuitryBattery": stores energy and lets it in and out at a limited rate. */
public final class Battery implements Component<ChunkStore>, EnergyStorage, BlockConfigSync.Configurable<Battery> {
    public static final String ID = "CircuitryBattery";

    public static final BuilderCodec<Battery> CODEC = BuilderCodec.builder(Battery.class, Battery::new)
        .documentation("Stores energy for Infinite machines.")
        .append(new KeyedCodec<>("Capacity", Codec.LONG), (b, v) -> b.capacity = v, b -> b.capacity)
        .documentation("Most energy it holds.")
        .add()
        .append(new KeyedCodec<>("MaxTransfer", Codec.LONG), (b, v) -> b.maxTransfer = v, b -> b.maxTransfer)
        .documentation("Most energy that goes in or out in one transfer.")
        .add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (b, v) -> b.energy = v, b -> b.energy)
        .documentation("Energy stored now.")
        .add()
        .build();

    private long capacity = 100_000;
    private long maxTransfer = 1_000;
    private long energy;

    /** Ticks since it loaded, and how much went in and out in the last of them. */
    private long ticks;
    private final EnergyRate in = new EnergyRate();
    private final EnergyRate out = new EnergyRate();

    public Battery() {}

    private Battery(Battery other) {
        copySettingsFrom(other);
        energy = other.energy;
    }

    @Override
    public void copySettingsFrom(@Nonnull Battery template) {
        capacity = template.capacity;
        maxTransfer = template.maxTransfer;
        energy = Math.min(energy, capacity);
    }

    /** Sets how much energy it holds, none of which counts as having gone in or out. */
    public void setEnergy(long amount) {
        energy = Math.max(0, Math.min(amount, capacity));
    }

    /** Once a tick. */
    void tick() {
        ticks++;
    }

    long maxTransfer() {
        return maxTransfer;
    }

    /** Energy going in each tick, over the last second. */
    public float inPerTick() {
        return in.perTick(ticks);
    }

    /** Energy going out each tick, over the last second. */
    public float outPerTick() {
        return out.perTick(ticks);
    }

    @Override
    public long insert(long amount, boolean simulate) {
        long accepted = Math.max(0, Math.min(amount, Math.min(maxTransfer, capacity - energy)));
        if (!simulate) {
            energy += accepted;
            in.add(ticks, accepted);
        }
        return accepted;
    }

    @Override
    public long extract(long amount, boolean simulate) {
        long given = Math.max(0, Math.min(amount, Math.min(maxTransfer, energy)));
        if (!simulate) {
            energy -= given;
            out.add(ticks, given);
        }
        return given;
    }

    @Override
    public long getAmount() {
        return energy;
    }

    @Override
    public long getCapacity() {
        return capacity;
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Battery(this);
    }
}
