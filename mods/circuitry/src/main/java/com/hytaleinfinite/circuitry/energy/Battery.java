package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.CarriedPower;
import com.hytaleinfinite.api.world.BlockConfigSync;
import javax.annotation.Nonnull;

/** "CircuitryBattery": stores energy and lets it in and out at a limited rate. */
public final class Battery implements Component<ChunkStore>, CarriedPower.Device, BlockConfigSync.Configurable<Battery> {
    @Override public boolean advance(float seconds, boolean powered) {
        tick();
        return false;
    }

    public static final String ID = "CircuitryBattery";
    static final int SOCKETS = 8;
    private static final long EXTRA_CAPACITY = 2_000_000;
    private static final long EXTRA_INPUT = 2_000;
    private static final int SECOND = 30;

    public static final BuilderCodec<Battery> CODEC = BuilderCodec.builder(Battery.class, Battery::new)
        .documentation("Stores energy for Infinite machines.")
        .append(new KeyedCodec<>("Capacity", Codec.LONG), (b, v) -> b.capacity = v, b -> b.capacity)
        .documentation("Most energy it holds.")
        .add()
        .append(new KeyedCodec<>("MaxTransfer", Codec.LONG), (b, v) -> b.maxTransfer = v, b -> b.maxTransfer)
        .documentation("Most energy that goes in or out in one transfer.")
        .add()
        .append(new KeyedCodec<>("Large", Codec.BOOLEAN), (b, v) -> b.large = v, b -> b.large)
        .documentation("Has eight capacitor sockets and a shared transfer budget across the whole assembly.")
        .add()
        .append(new KeyedCodec<>("OutputLimit", Codec.LONG), (b, v) -> b.output = v, b -> b.output)
        .documentation("User limit on energy supplied per tick. Negative means full output.")
        .add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (b, v) -> b.energy = v, b -> b.energy)
        .documentation("Energy stored now.")
        .add()
        .build();

    private long capacity = 100_000;
    private long maxTransfer = 1_000;
    private long energy;
    private boolean large;
    private long output = -1;
    private int sockets;
    private long received, sent, net;
    private long[] history;
    private int nextSample;

    /** Ticks since it loaded, and how much went in and out in the last of them. */
    private long ticks;
    private final EnergyRate in = new EnergyRate();
    private final EnergyRate out = new EnergyRate();

    public Battery() {}

    private Battery(Battery other) {
        copySettingsFrom(other);
        energy = other.energy;
        output = other.output;
        sockets = other.sockets;
    }

    @Override
    public void copySettingsFrom(@Nonnull Battery template) {
        capacity = template.capacity;
        maxTransfer = template.maxTransfer;
        large = template.large;
        setEnergy(energy);
    }

    /** Sets how much energy it holds, none of which counts as having gone in or out. */
    public void setEnergy(long amount) {
        energy = Math.max(0, Math.min(amount, portableCapacity()));
    }

    public long portableCapacity() {
        return large ? capacity + SOCKETS * EXTRA_CAPACITY : capacity;
    }

    boolean large() {
        return large;
    }

    boolean checkSockets() {
        return ticks % 5 == 0;
    }

    void setExpansionMask(int mask) {
        sockets = mask;
    }

    /** Four sockets on the front followed by four on the back, bottom row first. */
    public int expansionMask() {
        return sockets;
    }

    /** Physical room with the current capacitors, excluding any charge waiting to drain. */
    public long fittedCapacity() {
        return capacity + Integer.bitCount(sockets) * EXTRA_CAPACITY;
    }

    public long inputLimit() {
        return maxTransfer + Integer.bitCount(sockets) * EXTRA_INPUT;
    }

    public long outputLimit() {
        return !large || output < 0 ? maxTransfer : Math.min(output, maxTransfer);
    }

    public void setOutputLimit(long limit) {
        if (large) {
            output = Math.clamp(limit, 0L, maxTransfer);
        }
    }

    /** Close the last tick before the next push. All sockets share one budget. */
    void tick() {
        ticks++;
        if (large) {
            net += received - sent;
            received = sent = 0;
            if (ticks % SECOND == 0) {
                if (history == null) {
                    history = new long[30];
                }
                history[nextSample] = Math.round((double) net / SECOND);
                nextSample = (nextSample + 1) % history.length;
                net = 0;
            }
        }
    }

    /** One-second averages in E per tick, newest first. */
    public long netSample(int age) {
        if (history == null || age < 0 || age >= history.length) {
            return 0;
        }
        return history[Math.floorMod(nextSample - 1 - age, history.length)];
    }

    public long maxTransfer() {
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
        long accepted = Math.max(0, Math.min(amount, Math.min(inputLimit() - received, fittedCapacity() - energy)));
        if (!simulate) {
            energy += accepted;
            if (large) {
                received += accepted;
            }
            in.add(ticks, accepted);
        }
        return accepted;
    }

    @Override
    public long extract(long amount, boolean simulate) {
        long given = Math.max(0, Math.min(amount, Math.min(outputLimit() - sent, energy)));
        if (!simulate) {
            energy -= given;
            if (large) {
                sent += given;
            }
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
        // Preserve excess charge when a capacitor comes off. It can only drain.
        return Math.max(energy, fittedCapacity());
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Battery(this);
    }
}
