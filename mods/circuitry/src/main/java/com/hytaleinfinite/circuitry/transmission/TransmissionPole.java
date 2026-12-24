package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.circuitry.energy.EnergyHistory;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A pole stores its own share of the power, even when the rest of its line goes to sleep. */
public final class TransmissionPole implements BlockConfigSync.Configurable<TransmissionPole>, EnergyStorage, EnergyLookup.SharedOutput {
    public static final String ID = "CircuitryTransmission";
    public static final BuilderCodec<TransmissionPole> CODEC = BuilderCodec
        .builder(TransmissionPole.class, TransmissionPole::new)
        .documentation("An overhead line junction or a compact receiving terminal.")
        .append(new KeyedCodec<>("Terminal", Codec.BOOLEAN), (p, v) -> p.terminal = v, TransmissionPole::terminal)
        .documentation("A single socket instead of a branching junction.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), TransmissionPole::setEnergy, TransmissionPole::getAmount)
        .documentation("Energy in this section of the line.").add()
        .append(new KeyedCodec<>("Waypoint", Codec.UUID_STRING), (p, v) -> p.waypoint = v, p -> p.waypoint)
        .documentation("Installation identity assigned the first time a player marks this socket.").add()
        .append(new KeyedCodec<>("Connections", Codec.LONG_ARRAY), (p, v) -> p.links.restore(v), p -> p.links.save())
        .documentation("Pairs of destination and link identity.").add()
        .build();

    final Links links = new Links();
    @Nullable UUID waypoint;
    private boolean terminal;
    private long energy;
    private long received;
    private long given;
    // Measured between distribution passes, independently of the tick limit counters. A neighbouring
    // line can push into us either before or after this line distributes, depending on traversal order.
    long portIn, portOut;
    int deposits;
    static final class Meter {
        private final int size;
        private final EnergyHistory history = new EnergyHistory();
        boolean preview;

        Meter(int size) { this.size = size; }
        int size() { return size; }
        EnergyHistory history() { return history; }
    }
    Meter meter = new Meter(1);

    public EnergyHistory history() { return meter.history(); }
    private boolean distributing;
    @Nullable private PowerLines.Access access;
    private long position;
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
    public long networkCapacity() { return networkCapacity; }
    public long peer(int index) { return links.position(index); }
    public long delivered() { return delivered; }
    public boolean paused() { return paused; }

    /** At least one reciprocal span is visible, even if a signal has interrupted it. */
    public boolean linked() { return linked; }

    /** Number of conducting spans, including those that continue through a sleeping relay. */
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

    void beginTick(PowerLines.Access grid, long pos, boolean pause, int tps) {
        access = grid;
        position = pos;
        paused = pause;
        linked = false;
        transferring = false;
        if (pause) {
            given = 0;
            if (meter.size() != 1) meter = new Meter(1);
            history().tick(tps, energy, portIn, portOut, deposits);
            deposits = 0;
            portIn = portOut = 0;
        }
        received = delivered = networkEnergy = networkCapacity = 0;
        stations = connected = 0;
    }

    void beginDistribution() {
        // A different line may have fed this one since the tick began. Sample its port
        // traffic with its energy, independently of the per-tick throughput limits.
        distributing = true;
        transferring = portIn > 0 || portOut > 0;
        deposits = 0;
        portIn = portOut = 0;
    }

    void setEnergy(long amount) {
        energy = Math.clamp(amount, 0, getCapacity());
    }

    void finishDistribution(long amount, int size, long total, long capacity, long sent) {
        // Close the outlet's budget only after both cable requests and direct pushes.
        given = 0;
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
        if (amount <= 0 || !available()) {
            return 0;
        }
        long take = Math.max(0, Math.min(amount, Math.min(getCapacity() - energy, getCapacity() - received)));
        if (!simulate && take > 0) {
            energy += take;
            received += take;
            portIn += take;
            deposits++;
        }
        return take;
    }

    boolean available() { return !paused && !distributing && !meter.preview; }

    long remaining() { return getCapacity() - given; }

    @Override
    public long sharingLimit() {
        if (!available()) return 0;
        long room = remaining();
        return access == null ? room : access.sharingLimit(this, position, room);
    }

    /** Debit the actual saved share. Only the requesting outlet records port traffic. */
    long takeShare(long amount, boolean simulate, @Nullable EnergyLookup.OutputBudget budget) {
        if (budget != null) return budget.reserve(this, amount);
        long debit = Math.min(amount, energy);
        if (!simulate) energy -= debit;
        return debit;
    }

    @Override
    public long offer(long limit, @Nonnull EnergyLookup.OutputBudget budget) {
        return draw(limit, true, budget);
    }

    @Override
    public long extract(long amount, boolean simulate) {
        return draw(amount, simulate, null);
    }

    private long draw(long amount, boolean simulate, @Nullable EnergyLookup.OutputBudget budget) {
        if (amount <= 0 || !available()) return 0;
        long limit = Math.min(amount, remaining());
        long give = access == null ? takeShare(limit, simulate, budget)
            : access.draw(this, position, limit, simulate, budget);
        if (!simulate && give > 0) {
            given += give;
            portOut += give;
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
        copy.waypoint = waypoint;
        copy.energy = energy;
        copy.links.restore(links.save());
        return copy;
    }
}
