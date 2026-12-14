package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyStorage;
import java.util.List;

/** An output-only reserve. The panel can give out stored energy after sunset. */
public final class SolarPanel implements Component<ChunkStore>, EnergyStorage {
    static final String ID = "CircuitrySolar";
    static final long MAX_TRANSFER = 64;
    public static final BuilderCodec<SolarPanel> CODEC = BuilderCodec.builder(SolarPanel.class, SolarPanel::new)
        .documentation("Makes energy in daylight under an open sky.")
        .append(new KeyedCodec<>("Energy", Codec.LONG), SolarPanel::setEnergy, SolarPanel::getAmount)
        .documentation("Stored energy.").add().build();

    private long energy;
    private long produced;
    private long delivered;
    private boolean day;
    boolean covered;
    long nextSkyCheck;

    public void setEnergy(long value) {
        energy = Math.clamp(value, 0L, getCapacity());
    }

    /** World clock seconds, independent of how fast a particular world runs through its day. */
    public static boolean daylight(int secondOfDay) {
        return Math.floorMod(secondOfDay - WorldTimeResource.SUNRISE_SECONDS, WorldTimeResource.SECONDS_PER_DAY)
            < WorldTimeResource.DAYTIME_SECONDS;
    }

    public static long production(boolean daylight, boolean covered, long room) {
        return daylight && !covered ? Math.clamp(room, 0L, 8L) : 0;
    }

    void collect(boolean daylight) {
        day = daylight;
        produced = production(day, covered, getCapacity() - energy);
        energy += produced;
    }

    void sent(long amount) {
        delivered = extract(amount, false);
    }

    public boolean generating() { return produced > 0; }

    void inspect(List<String> lines) {
        if (covered) {
            lines.add("Sunlight blocked above the panel");
        } else if (!day) {
            lines.add("Waiting for daylight");
        } else if (produced == 0) {
            lines.add("Energy reserve full");
        } else {
            lines.add("Generating " + produced + " E per tick");
        }
        if (delivered > 0) {
            lines.add("Sending " + delivered + " E per tick");
        } else if (energy > 0) {
            lines.add("No demand. Connect a cable or a machine that needs energy.");
        }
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
    @Override public long getCapacity() { return 8_000; }

    @Override
    public SolarPanel clone() {
        SolarPanel copy = new SolarPanel();
        copy.energy = energy;
        return copy;
    }
}
