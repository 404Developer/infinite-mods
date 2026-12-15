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
    private boolean portActivity;
    private boolean distributing;
    boolean linked;
    boolean transferring;
    boolean paused;
    int connected;
    int stations;
    long networkEnergy;
    long networkCapacity;
    long delivered;

    public boolean terminal() { return terminal; }
    public int links() { return links.count(); }
    public int networkSize() { return stations; }
    public long networkEnergy() { return networkEnergy; }
    public long delivered() { return delivered; }
    public boolean paused() { return paused; }

    /** At least one reciprocal span is visible, even if a signal has interrupted it. */
    public boolean linked() { return linked; }

    /** Number of loaded neighbours that can currently exchange power with this socket. */
    public int connected() { return connected; }

    /** Actual port traffic, delivery or redistribution anywhere on the line this tick. */
    public boolean working() { return transferring; }

    /** A final delivery lights the line for its tick, even if it emptied every socket. */
    public boolean energized() { return working() || networkEnergy > 0; }

    public String status() {
        if (paused) {
            return "Paused";
        }
        if (working()) {
            return "Transferring";
        }
        if (energized()) {
            return "Energized";
        }
        if (linked) {
            return "Linked";
        }
        return links() == 0 ? "Unlinked" : "Waiting for peer";
    }

    String appearance(String idle) {
        if (paused) {
            return "Paused";
        }
        if (energized()) {
            if (connected == 0) {
                return "ChargedSolo";
            }
            return working() ? "Working" : "Charged";
        }
        return linked ? "Linked" : idle;
    }

    void beginTick(boolean pause) {
        paused = pause;
        linked = false;
        transferring = false;
        if (pause) {
            portActivity = false;
        }
        received = given = delivered = networkEnergy = networkCapacity = 0;
        stations = connected = 0;
    }

    void beginDistribution() {
        // A different line may have fed this one since the tick began. Sample its port
        // traffic with its energy, independently of the per-tick throughput limits.
        distributing = true;
        transferring = portActivity;
        portActivity = false;
    }

    void setEnergy(long amount) {
        energy = Math.clamp(amount, 0, getCapacity());
    }

    void finishDistribution(long amount, int size, long total, long capacity, long sent) {
        energy = amount;
        stations = size;
        networkEnergy = total;
        networkCapacity = capacity;
        delivered = sent;
        distributing = false;
    }

    @Override
    public long insert(long amount, boolean simulate) {
        // No feedback into the same line from a neighbouring cable during a delivery pass.
        if (amount <= 0 || paused || distributing) {
            return 0;
        }
        long take = Math.max(0, Math.min(amount, Math.min(getCapacity() - energy, getCapacity() - received)));
        if (!simulate && take > 0) {
            energy += take;
            received += take;
            portActivity = true;
        }
        return take;
    }

    @Override
    public long extract(long amount, boolean simulate) {
        if (amount <= 0 || paused || distributing) {
            return 0;
        }
        long give = Math.min(amount, Math.min(energy, getCapacity() - given));
        if (!simulate && give > 0) {
            energy -= give;
            given += give;
            portActivity = true;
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
