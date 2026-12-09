package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.world.BlockConfigSync;
import javax.annotation.Nonnull;

/**
 * "CircuitryDynamo": turns rotation into energy, in proportion to its speed, and offers it to the
 * blocks around it.
 */
public final class Dynamo implements Component<ChunkStore>, EnergyStorage, BlockConfigSync.Configurable<Dynamo> {
    public static final String ID = "CircuitryDynamo";

    public static final BuilderCodec<Dynamo> CODEC = BuilderCodec.builder(Dynamo.class, Dynamo::new)
        .documentation("Generates energy from rotation.")
        .append(new KeyedCodec<>("EnergyPerRpm", Codec.FLOAT), (d, v) -> d.energyPerRpm = v, d -> d.energyPerRpm)
        .documentation("Energy made each tick for every RPM it turns at.")
        .add()
        .append(new KeyedCodec<>("Buffer", Codec.LONG), (d, v) -> d.buffer = v, d -> d.buffer)
        .documentation("Energy it holds while nothing takes it.")
        .add()
        .append(new KeyedCodec<>("MaxOutput", Codec.LONG), (d, v) -> d.maxOutput = v, d -> d.maxOutput)
        .documentation("Most energy it offers its neighbours each tick.")
        .add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (d, v) -> d.energy = v, d -> d.energy)
        .documentation("Energy held now.")
        .add()
        .build();

    private float energyPerRpm = 0.5f;
    private long buffer = 2_000;
    private long maxOutput = 256;
    private long energy;
    private float remainder;

    public Dynamo() {}

    private Dynamo(Dynamo other) {
        copySettingsFrom(other);
        energy = other.energy;
    }

    @Override
    public void copySettingsFrom(@Nonnull Dynamo template) {
        energyPerRpm = template.energyPerRpm;
        buffer = template.buffer;
        maxOutput = template.maxOutput;
        energy = Math.min(energy, buffer);
    }

    /** Adds what one tick at this speed makes; returns whether the stored amount changed. */
    boolean generate(float rpm) {
        if (rpm <= 0 || energy >= buffer) {
            remainder = 0;
            return false;
        }
        remainder += rpm * energyPerRpm;
        long whole = (long) remainder;
        if (whole <= 0) {
            return false;
        }
        remainder -= whole;
        long before = energy;
        energy = Math.min(buffer, energy + whole);
        return energy != before;
    }

    long maxOutput() {
        return maxOutput;
    }

    @Override
    public long insert(long amount, boolean simulate) {
        return 0;
    }

    @Override
    public long extract(long amount, boolean simulate) {
        long given = Math.max(0, Math.min(amount, energy));
        if (!simulate) {
            energy -= given;
        }
        return given;
    }

    @Override
    public long getAmount() {
        return energy;
    }

    @Override
    public long getCapacity() {
        return buffer;
    }

    @Override
    public boolean canInsert() {
        return false;
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Dynamo(this);
    }
}
