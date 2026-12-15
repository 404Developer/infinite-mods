package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.world.BlockConfigSync;
import javax.annotation.Nonnull;

/** A pole stores its own share of the power, even when the rest of its line goes to sleep. */
public final class TransmissionPole implements BlockConfigSync.Configurable<TransmissionPole>, EnergyStorage {
    public static final String ID = "CircuitryTransmission";
    public static final BuilderCodec<TransmissionPole> CODEC = BuilderCodec
        .builder(TransmissionPole.class, TransmissionPole::new)
        .documentation("An overhead line junction or a compact receiving terminal.")
        .append(new KeyedCodec<>("Terminal", Codec.BOOLEAN), (p, v) -> p.terminal = v, TransmissionPole::terminal)
        .documentation("A single socket instead of a four-way junction.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), TransmissionPole::setEnergy, TransmissionPole::getAmount)
        .documentation("Energy in this section of the line.").add()
        .append(new KeyedCodec<>("Connections", Codec.LONG_ARRAY), (p, v) -> p.links.restore(v), p -> p.links.save())
        .documentation("Pairs of destination and link identity.").add()
        .build();

    final Links links = new Links(4);
    private boolean terminal;
    private long energy;
    private long received;
    private long given;
    private int lit;
    boolean paused;
    boolean distributing;
    int connected;
    int stations;
    long networkEnergy;
    long networkCapacity;
    long delivered;

    public boolean terminal() { return terminal; }
    public int links() { return links.count(); }
    public int connected() { return connected; }
    public int networkSize() { return stations; }
    public boolean working() { return lit > 0 && !paused; }

    void beginTick(boolean pause) {
        paused = pause;
        if (received > 0 || given > 0) {
            lit = 15;
        } else if (lit > 0) {
            lit--;
        }
        received = given = delivered = networkEnergy = networkCapacity = 0;
        stations = connected = 0;
    }

    void setEnergy(long amount) {
        energy = Math.clamp(amount, 0, getCapacity());
    }

    void share(long amount, int size, long total, long capacity, long sent) {
        if (amount != energy || sent > 0) {
            lit = 15;
        }
        energy = amount;
        stations = size;
        networkEnergy = total;
        networkCapacity = capacity;
        delivered = sent;
    }

    @Override
    public long insert(long amount, boolean simulate) {
        // No feedback into the same line from a neighbouring cable during a delivery pass.
        if (amount <= 0 || paused || distributing) {
            return 0;
        }
        long take = Math.max(0, Math.min(amount, Math.min(getCapacity() - energy, getCapacity() - received)));
        if (!simulate) {
            energy += take;
            received += take;
        }
        return take;
    }

    @Override
    public long extract(long amount, boolean simulate) {
        if (amount <= 0 || paused || distributing) {
            return 0;
        }
        long give = Math.min(amount, Math.min(energy, getCapacity() - given));
        if (!simulate) {
            energy -= give;
            given += give;
        }
        return give;
    }

    @Override
    public long getAmount() { return energy; }

    @Override
    public long getCapacity() { return terminal ? 25_000 : 5_000_000; }

    @Override
    public void copySettingsFrom(@Nonnull TransmissionPole template) {
        terminal = template.terminal;
    }

    @Nonnull
    @Override
    public TransmissionPole clone() {
        var copy = new TransmissionPole();
        copy.copySettingsFrom(this);
        copy.energy = energy;
        copy.links.restore(links.save());
        return copy;
    }
}
