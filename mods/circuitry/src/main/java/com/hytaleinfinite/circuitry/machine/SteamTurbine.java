package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Every rotor owns its charge and fluid even when several rotors share a steam line. */
public final class SteamTurbine implements Component<ChunkStore>, EnergyStorage, FluidPorts {
    public static final String ID = "CircuitrySteamTurbine";
    public enum Status { IDLE, WORKING, PAUSED, ENERGY_FULL, WATER_FULL }
    static final int LIMIT = 20;
    static final int TANK = 8_000;
    private static final long CAPACITY = 250_000;
    private static final int FLOW = 40;
    private static final int RATED_MILLI_ENERGY = 20_000;

    public static final BuilderCodec<SteamTurbine> CODEC = BuilderCodec.builder(SteamTurbine.class, SteamTurbine::new)
        .documentation("Converts steam into electrical energy and returns condensed water.")
        .append(new KeyedCodec<>("Energy", Codec.LONG), SteamTurbine::setEnergy, SteamTurbine::getAmount)
        .documentation("Electrical energy in this rotor's reserve.").add()
        .append(new KeyedCodec<>("Steam", Codec.INTEGER), (t, n) -> t.feed = Math.clamp(n, 0, TANK), t -> t.feed)
        .documentation("Steam stored in this machine, in mB.").add()
        .append(new KeyedCodec<>("Water", Codec.INTEGER), (t, n) -> t.returned = Math.clamp(n, 0, TANK), t -> t.returned)
        .documentation("Condensate in this machine, in mB.").add()
        .append(new KeyedCodec<>("Droplets", Codec.INTEGER), (t, n) -> t.drops = Math.clamp(n, 0, 9), t -> t.drops)
        .documentation("Tenths of a mB of condensate carried to the next stroke.").add()
        .append(new KeyedCodec<>("MilliEnergy", Codec.INTEGER), (t, n) -> t.remainder = Math.clamp(n, 0, 999), t -> t.remainder)
        .documentation("Thousandths of an energy unit carried to the next stroke.").add()
        .build();

    private long energy;
    private int feed;
    private int returned;
    private int drops;
    private int remainder;

    private final Tank steam = new Tank(true);
    private final Tank water = new Tank(false);
    private final EnergyRate out = new EnergyRate();
    private final List<SteamTurbine> alone = List.of(this);
    private List<SteamTurbine> line = alone;
    private Status status = Status.IDLE;
    private int steamDraw;
    private int condensate;
    private int milliEnergyPerUnit;
    private float speed;
    private long made;
    private long sent;
    private long ticks;
    private World world;
    private long pos;

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return CAPACITY; }
    @Override public boolean canInsert() { return false; }
    @Override public long insert(long amount, boolean simulate) { return 0; }
    public void setEnergy(long amount) { energy = Math.clamp(amount, 0L, CAPACITY); }
    public long outputLimit() { return 50_000; }
    public long madePerTick() { return made; }
    public float outPerTick() { return out.perTick(ticks); }
    public FluidPort steam() { return steam; }
    public FluidPort water() { return water; }
    public int steamPerTick() { return steamDraw; }
    public int waterPerTick() { return condensate; }
    public int chainSize() { return line.size(); }
    public float speed() { return speed; }
    public float efficiency() { return (float) milliEnergyPerUnit / RATED_MILLI_ENERGY; }
    public boolean working() { return status == Status.WORKING; }
    public boolean paused() { return status == Status.PAUSED; }
    public Status status() { return status; }

    @Override @Nonnull
    public FluidPort fluidPort(@Nullable Direction side) {
        return side == Direction.DOWN ? water : steam;
    }

    long available() {
        return paused() ? 0 : Math.min(energy, outputLimit() - sent);
    }

    @Override
    public long extract(long amount, boolean simulate) {
        long moved = Math.max(0, Math.min(amount, available()));
        if (!simulate && moved > 0) {
            sent += moved;
            energy -= moved;
            out.add(ticks, moved);
        }
        return moved;
    }

    void begin(@Nullable World world, long pos, boolean paused) {
        this.world = world;
        this.pos = pos;
        ticks++;
        line = alone;
        made = sent = 0;
        steamDraw = condensate = milliEnergyPerUnit = 0;
        speed = 0;
        status = paused ? Status.PAUSED : Status.IDLE;
    }

    /** Measure pressure once for the whole shaft, before any one rotor takes its share. */
    static void spin(List<SteamTurbine> rotors) {
        int amount = 0;
        for (var rotor : rotors) {
            rotor.line = rotors;
            amount += rotor.feed;
        }
        if (amount == 0) {
            return;
        }
        int capacity = rotors.size() * TANK;
        int flow = Math.max(1, FLOW * amount / capacity);
        float pressure = (float) amount / capacity;
        int rate = outputAt(pressure);
        for (var rotor : rotors) {
            rotor.turn(flow, pressure, rate);
        }
    }

    /** Cubic interpolation through the no-load, 30%, 70% and full-pressure efficiency readings. */
    private static int outputAt(double fill) {
        double idle = (.3 - fill) * (.7 - fill) * (1 - fill) / .21;
        double low = fill * (.7 - fill) * (1 - fill) / .084;
        double high = fill * (fill - .3) * (1 - fill) / .084;
        double full = fill * (fill - .3) * (fill - .7) / .21;
        double efficiency = .9 * idle + .9325 * low + 1.4425 * high + .6 * full;
        return (int) Math.round(RATED_MILLI_ENERGY * efficiency);
    }

    private void turn(int flow, float pressure, int perUnit) {
        int available = steam.amount();
        if (available == 0) {
            return;
        }
        int space = water.capacity() - water.amount();
        if (space <= 0) {
            status = Status.WATER_FULL;
            return;
        }
        // Limit the stroke before taking any steam. Even the last mB must fit both outputs.
        long fits = ((CAPACITY - energy) * 1000 + 999 - remainder) / perUnit;
        if (fits == 0) {
            status = Status.ENERGY_FULL;
            return;
        }
        int dose = (int) Math.min(fits, Math.min(available, Math.min(flow, (space * 10 + 9 - drops) / 9)));
        int generated = dose * perUnit + remainder;
        made = generated / 1000;
        remainder = generated % 1000;
        energy += made;
        steamDraw = dose;
        condensate = (drops + dose * 9) / 10;
        drops = (drops + dose * 9) % 10;
        steam.process(dose);
        water.process(condensate);
        milliEnergyPerUnit = perUnit;
        speed = 25 * pressure;
        status = Status.WORKING;
    }

    private void dirty() {
        if (world != null) {
            BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        }
    }

    /** A pipe may run before this tick's shaft scan. Never edit a removed or sleeping neighbour. */
    private boolean live() {
        if (world == null) {
            return true;
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return SteamTurbines.direct(world, x, y, z) == this && Assemblies.isReady(world, x, y, z);
    }

    private final class Tank implements FluidPort {
        private final boolean intake;

        Tank(boolean intake) { this.intake = intake; }

        @Override @Nonnull public String fluid() { return amount() == 0 ? "" : intake ? "Steam" : "Water"; }
        @Override public int capacity() { return TANK * line.size(); }
        @Override public boolean canInsert() { return intake; }
        @Override public boolean canExtract() { return !intake; }

        @Override
        public int amount() {
            int total = 0;
            for (var rotor : line) {
                total += intake ? rotor.feed : rotor.returned;
            }
            return total;
        }

        @Override
        public int insert(@Nonnull String id, int amount, boolean simulate) {
            return intake && "Steam".equals(id) ? transfer(amount, simulate, true) : 0;
        }

        @Override
        public int extract(@Nonnull String id, int amount, boolean simulate) {
            return !intake && "Water".equals(id) ? transfer(amount, simulate, true) : 0;
        }

        /** A rotor takes from the inlet and adds to the return. A pipe works in the opposite direction. */
        private void process(int amount) {
            transfer(amount, false, false);
        }

        /** Use the local tank first. Every remote tank stays with its owner when the shaft splits. */
        private int transfer(int requested, boolean simulate, boolean pipe) {
            if (requested <= 0) {
                return 0;
            }
            boolean fill = pipe == intake;
            int left = requested;
            for (int i = -1; left > 0 && i < line.size(); i++) {
                var rotor = i < 0 ? SteamTurbine.this : line.get(i);
                if (i >= 0 && rotor == SteamTurbine.this) {
                    continue;
                }
                if (pipe && (rotor.line != line || !rotor.live())) {
                    break;
                }
                int stored = intake ? rotor.feed : rotor.returned;
                int moved = Math.min(left, fill ? TANK - stored : stored);
                if (moved > 0 && !simulate) {
                    int delta = fill ? moved : -moved;
                    if (intake) {
                        rotor.feed += delta;
                    } else {
                        rotor.returned += delta;
                    }
                    if (rotor != SteamTurbine.this || pipe) {
                        rotor.dirty();
                    }
                }
                left -= moved;
            }
            return requested - left;
        }
    }

    @Override
    public SteamTurbine clone() {
        var copy = new SteamTurbine();
        copy.feed = feed;
        copy.returned = returned;
        copy.energy = energy;
        copy.drops = drops;
        copy.remainder = remainder;
        return copy;
    }
}
