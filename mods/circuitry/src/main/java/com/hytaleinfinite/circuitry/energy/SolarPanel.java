package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;

/** An output-only reserve. The panel can give out stored energy after sunset. */
public final class SolarPanel implements Component<ChunkStore>, EnergyStorage, EnergyLookup.ControllerPorts {
    static final String ID = "CircuitrySolar";
    public static final long MAX_TRANSFER = 512;
    public static final long POWER = 64;
    public static final BuilderCodec<SolarPanel> CODEC = BuilderCodec.builder(SolarPanel.class, SolarPanel::new)
        .documentation("Makes energy in daylight under an open sky.")
        .append(new KeyedCodec<>("RemainderE", Codec.DOUBLE), (s, n) -> s.remainderE = PowerClock.remainder(n), s -> s.remainderE)
        .documentation("Fraction of one energy unit carried into the next working tick.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), SolarPanel::setEnergy, SolarPanel::getAmount)
        .documentation("Stored energy.").add().build();

    private long energy;
    private double remainderE;
    private long ratedPower = POWER;
    private long produced;
    private long delivered;
    private boolean day;
    boolean covered;
    long nextSkyCheck;
    long movingUntil;

    public void setEnergy(long value) {
        energy = Math.clamp(value, 0L, getCapacity());
    }

    /** World clock seconds, independent of how fast a particular world runs through its day. */
    public static boolean daylight(int secondOfDay) {
        return Math.floorMod(secondOfDay - WorldTimeResource.SUNRISE_SECONDS, WorldTimeResource.SECONDS_PER_DAY)
            < WorldTimeResource.DAYTIME_SECONDS;
    }

    public static long production(boolean daylight, boolean covered, long room) {
        return production(daylight, covered, room, POWER);
    }

    private static long production(boolean daylight, boolean covered, long room, long rate) {
        return daylight && !covered ? Math.clamp(room, 0L, rate) : 0;
    }

    public long ratedPower() { return ratedPower; }

    /** The fraction needs saving even when a cable immediately takes every whole unit. */
    boolean collect(boolean daylight, boolean deployed, float quality, int rate) {
        ratedPower = (long) (POWER * quality);
        day = daylight;
        double previous = remainderE;
        double due = remainderE + PowerClock.units(ratedPower, 1.0 / Math.max(1, rate));
        produced = production(day && deployed, covered, getCapacity() - energy, PowerClock.whole(due));
        if (produced > 0) remainderE = PowerClock.remainder(due);
        energy += produced;
        return previous != remainderE;
    }

    void sent(long amount) {
        delivered = amount;
    }

    void stop() {
        produced = delivered = movingUntil = nextSkyCheck = 0;
    }

    public boolean day() { return day; }
    public boolean covered() { return covered; }
    public long produced() { return produced; }
    public long delivered() { return delivered; }
    public boolean generating() { return produced > 0; }

    /** Fraction of the hinge travel, including when a screen opens halfway through a stroke. */
    public double extension(World world, String state) {
        if (!SolarPanels.OPENING.equals(state) && !SolarPanels.CLOSING.equals(state)) {
            return SolarPanels.OPEN.equals(state) ? 1 : 0;
        }
        double left = (movingUntil - world.getTick()) / (double) SolarPanels.travelTicks(world);
        // The hinges finish at frame 108 of 120. The last frames finish lifting the deck.
        double t = Math.clamp((SolarPanels.OPENING.equals(state) ? 1 - left : left) / 0.9, 0.0, 1.0);
        return t * t * (3 - 2 * t);
    }

    void inspect(List<String> lines, String state, int tps) {
        lines.add("Solar rating " + com.hytaleinfinite.api.Format.number(PowerClock.average(ratedPower, tps)) + " E per tick");
        if (SolarPanels.OPENING.equals(state)) {
            lines.add("Opening solar wings");
        } else if (SolarPanels.CLOSING.equals(state)) {
            lines.add("Folding solar wings");
        }
        if (covered) {
            lines.add("Sunlight blocked above the panel");
        } else if (!day) {
            lines.add("Waiting for daylight");
        } else if (energy == getCapacity()) {
            lines.add("Energy reserve full");
        } else if (produced > 0) {
            lines.add("Generating " + produced + " E per tick");
        }
        if (delivered > 0) {
            lines.add("Sending " + delivered + " E per tick");
        } else if (energy > 0) {
            lines.add("No demand. Connect to the centre block from below or through the front or rear gap.");
        }
    }

    @Override
    public boolean hasPort(World world, int x, int y, int z, Direction face) {
        if (face.dy != 0) {
            return face == Direction.DOWN;
        }
        return face.axis() == Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1)).axis();
    }

    @Override
    public long extract(long amount, boolean simulate) {
        long given = Math.clamp(amount, 0L, Math.min(MAX_TRANSFER, energy));
        if (!simulate) {
            energy -= given;
        }
        return given;
    }

    @Override public long insert(long amount, boolean simulate) { return 0; }
    @Override public boolean canInsert() { return false; }
    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return 250_000; }

    @Override
    public SolarPanel clone() {
        SolarPanel copy = new SolarPanel();
        copy.energy = energy;
        copy.remainderE = remainderE;
        return copy;
    }
}
