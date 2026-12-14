package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;

/** The energy is charged once per successful pull, independent of the number of destinations. */
public final class PipeBooster implements Component<ChunkStore>, EnergyStorage {
    static final String ID = "CircuitryPipeBooster";
    static final int COST = 32;
    static ComponentType<ChunkStore, PipeBooster> type;
    public static final BuilderCodec<PipeBooster> CODEC = BuilderCodec.builder(PipeBooster.class, PipeBooster::new)
        .documentation("Accelerates the extracting pipe it faces.")
        .append(new KeyedCodec<>("Energy", Codec.LONG), PipeBooster::setEnergy, PipeBooster::getAmount)
        .documentation("Stored energy.").add().build();

    private long energy;
    private long runningUntil;
    private long slidingUntil;
    private boolean attached;

    public static PipeBooster at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    void setEnergy(long value) {
        energy = Math.clamp(value, 0L, getCapacity());
    }

    boolean ready() {
        return energy >= COST;
    }

    void run(long now) {
        energy -= COST;
        runningUntil = now + 8;
    }

    void attach(boolean connected, long now) {
        if (attached != connected) {
            attached = connected;
            slidingUntil = now + 4; // Six frames at 30 fps.
            runningUntil = 0;
        }
    }

    boolean attached() { return attached; }

    String state(long now) {
        if (now < slidingUntil) {
            return attached ? "Extending" : "Retracting";
        }
        return attached ? (runningUntil > now ? "Working" : "Ready") : Blocks.DEFAULT_STATE;
    }

    @Override
    public long insert(long amount, boolean simulate) {
        long accepted = Math.clamp(amount, 0L, Math.min(4000L, getCapacity() - energy));
        if (!simulate) {
            energy += accepted;
        }
        return accepted;
    }

    @Override public long extract(long amount, boolean simulate) { return 0; }
    @Override public boolean canExtract() { return false; }
    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return 50_000; }

    @Override
    public PipeBooster clone() {
        PipeBooster copy = new PipeBooster();
        copy.energy = energy;
        return copy;
    }
}
