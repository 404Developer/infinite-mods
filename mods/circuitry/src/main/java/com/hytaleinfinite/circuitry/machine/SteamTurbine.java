package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Every rotor owns its charge and fluid even when several rotors share a steam line. */
public final class SteamTurbine implements Component<ChunkStore>, EnergyStorage, FluidPorts {
    public static final String ID = "CircuitrySteamTurbine";
    public enum Status { IDLE, WORKING, PAUSED, ENERGY_FULL, WATER_FULL }
    /** One central rotor with up to twenty more on either side. Any rotor can feed the bank. */
    static final int LIMIT = 2 * 20 + 1;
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
        .append(new KeyedCodec<>("Condense", Codec.BOOLEAN), (t, enabled) -> t.condense = enabled, t -> t.condense)
        .documentation("Keep returning water and discard surplus power when this rotor fills.").add()
        .append(new KeyedCodec<>("VentWater", Codec.BOOLEAN), (t, enabled) -> t.ventWater = enabled, t -> t.ventWater)
        .documentation("Discard this rotor's new condensate only when there is no room for it.").add()
        .append(new KeyedCodec<>("SingleTank", Codec.BOOLEAN), (t, enabled) -> t.singleTank = enabled, t -> t.singleTank)
        .documentation("Use one 8,000 mB pressure chamber and return for the linked shaft.").add()
        .append(new KeyedCodec<>("StrokeDelay", Codec.DOUBLE), (t, n) -> t.delay = Double.isFinite(n)
            ? Math.clamp(n, 0, 1) : 0, t -> t.delay)
        .documentation("Fraction of one twentieth of a second left until the next stroke.").add()
        .build();

    private long energy;
    private int feed;
    private int returned;
    private int drops;
    private int remainder;
    private boolean condense;
    private boolean ventWater;
    private boolean singleTank;
    private double delay;

    private final Tank steam = new Tank(true);
    private final Tank recovery = new Tank(true);
    private final Tank water = new Tank(false);
    private final Tank makeup = new Tank(false);
    private final EnergyRate out = new EnergyRate();
    private final List<SteamTurbine> alone = List.of(this);
    private List<SteamTurbine> line = alone;
    private SteamTurbine chamber;
    private int turns, tps = 20;
    private int lastSteam, lastWater;
    private long lastMade;
    private Status status = Status.IDLE;
    private int steamDraw;
    private int condensate;
    private int milliEnergyPerUnit;
    private float speed;
    private long made;
    private long sent;
    private long drawn;
    private boolean spilling;
    private long ticks;
    private World world;
    private long pos;

    // Component saves and KeepEnergy must only see the reserve owned by this rotor.
    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return CAPACITY; }
    @Override public boolean canInsert() { return false; }
    @Override public long insert(long amount, boolean simulate) { return 0; }
    public void setEnergy(long amount) { energy = Math.clamp(amount, 0L, CAPACITY); }
    public long outputLimit() { return 50_000; }
    public long madePerTick() { return made; }
    public float outPerTick() { return out.perTick(ticks); }
    public FluidPort steam() { return steam; }
    /** A deposit can reach any attached rotor. Authorize those receivers before touching the hand. */
    @Nullable public FluidPort handFeed(UUID player, boolean condensate) {
        var shaft = line;
        if (world == null || !live()) return null;
        if (MachinePermissions.registered()) for (var rotor : shaft) {
            if (rotor == this) continue;
            int x = BlockPos.x(rotor.pos), y = BlockPos.y(rotor.pos), z = BlockPos.z(rotor.pos);
            var target = Blocks.type(world, x, y, z);
            if (target == null || MachinePermissions.check(new MachinePermissions.Contact(world, player, x, y, z,
                    Direction.DOWN, MachinePermissions.Kind.USE, SteamTurbines.TURBINE, target, ItemStack.EMPTY,
                    condensate ? "Water" : "Steam"))
                    == MachinePermissions.Decision.DENY) return null;
        }
        for (var rotor : shaft) {
            if (rotor.world != world || rotor.line != shaft || !rotor.live()) return null;
            for (long frame : Assemblies.parts(world, rotor.pos)) {
                if (!Blocks.state(world, BlockPos.x(frame), BlockPos.y(frame), BlockPos.z(frame)).startsWith(Assembly.BUILT)) return null;
            }
        }
        return condensate ? makeup : steam;
    }

    /** Manual return only. Connected pipes still see the steam inlet as fill-only. */
    public FluidPort steamReturn() { return recovery; }
    public FluidPort water() { return water; }
    public int steamPerTick() { return steamDraw; }
    public int waterPerTick() { return condensate; }
    public float steamRate() { return working() ? PowerClock.average(lastSteam, tps) : 0; }
    public float waterRate() { return working() ? PowerClock.average(lastWater, tps) : 0; }
    public float productionRate() { return working() ? PowerClock.average(lastMade, tps) : 0; }
    public int chainSize() { return line.size(); }
    public float speed() { return speed; }
    public float efficiency() { return (float) milliEnergyPerUnit / RATED_MILLI_ENERGY; }
    public boolean working() { return status == Status.WORKING; }
    public boolean paused() { return status == Status.PAUSED; }
    public boolean condense() { return condense; }
    public boolean ventWater() { return ventWater; }
    public void setVentWater(boolean enabled) {
        if (ventWater == enabled) return;
        ventWater = enabled;
        dirty();
    }
    public boolean singleTank() { return singleTank; }
    public boolean sharedChamber() { return chamber != null; }
    public void setSingleTank(boolean enabled) {
        if (singleTank == enabled) return;
        singleTank = enabled;
        dirty();
    }
    public boolean spilling() { return spilling; }
    public void setCondense(boolean enabled) {
        condense = enabled;
        dirty();
    }
    public Status status() { return status; }

    @Override @Nonnull
    public FluidPort fluidPort(@Nullable Direction side) {
        return side == Direction.DOWN ? water : steam;
    }

    /** Keep the old default tank for single-reservoir callers. Pipes choose by transfer direction. */
    @Override public List<FluidPort> fluidPorts(@Nullable Direction side) {
        return side == Direction.DOWN ? List.of(water, steam) : List.of(steam, water);
    }

    long available() {
        return extract(outputLimit(), true);
    }

    /** Each outlet and each contributing reserve has its own 50,000 E/t allowance. Pull locally
     * first, then along the shaft. A cached outlet must never bridge a missing controller. */
    @Override
    public long extract(long amount, boolean simulate) {
        if (amount <= 0 || paused() || !live()) return 0;
        long requested = Math.min(amount, outputLimit() - sent);
        long left = requested - draw(requested, simulate);
        if (left > 0 && line.size() > 1) {
            int local = line.indexOf(this);
            for (int step = -1; step <= 1 && left > 0; step += 2) {
                for (int i = local + step; i >= 0 && i < line.size() && left > 0; i += step) {
                    var rotor = line.get(i);
                    if (rotor.line != line || rotor.paused() || !rotor.live()) break;
                    left -= rotor.draw(left, simulate);
                }
            }
        }
        long moved = requested - left;
        if (!simulate && moved > 0) {
            sent += moved;
            out.add(ticks, moved);
        }
        return moved;
    }

    private long draw(long requested, boolean simulate) {
        long taken = Math.min(requested, Math.min(energy, outputLimit() - drawn));
        if (!simulate && taken > 0) {
            drawn += taken;
            energy -= taken;
            dirty();
        }
        return taken;
    }

    void begin(@Nullable World world, long pos, boolean paused) {
        this.world = world;
        this.pos = pos;
        ticks++;
        line = alone;
        chamber = singleTank ? this : null;
        made = sent = drawn = 0;
        spilling = false;
        steamDraw = condensate = milliEnergyPerUnit = 0;
        speed = 0;
        status = paused ? Status.PAUSED : Status.IDLE;
    }

    /** Each rotor keeps its own clock across saves, splits and signal stops. No credit builds up at idle. */
    private void clock(int rate, boolean supplied) {
        tps = Math.max(1, rate);
        double elapsed = 20.0 / tps - delay;
        turns = supplied ? Math.max(0, (int) Math.ceil(elapsed - 1e-9)) : 0;
        double next = Math.max(0, turns - elapsed);
        if (delay != next) {
            delay = next;
            dirty();
        }
    }

    /** Measure pressure once per twentieth of a second, before any one rotor takes its share. */
    static void spin(List<SteamTurbine> rotors, int tps) {
        int amount = 0;
        SteamTurbine chamber = null;
        for (var rotor : rotors) {
            rotor.line = rotors;
            amount += rotor.feed;
            if (chamber == null && rotor.singleTank) chamber = rotor;
        }
        int strokes = 1;
        for (var rotor : rotors) {
            rotor.chamber = chamber;
            rotor.clock(tps, amount > 0);
            strokes = Math.max(strokes, rotor.turns);
        }
        int count = rotors.size();
        int capacity = chamber == null ? count * TANK : TANK;
        for (int step = 0; step < strokes && amount > 0; step++) {
            int available = Math.min(amount, capacity);
            float pressure = (float) available / capacity;
            int rate = outputAt(pressure);
            int total = chamber == null ? count * Math.max(1, FLOW * available / capacity)
                : Math.max(1, FLOW * available * count / capacity);
            for (int i = 0; i < count; i++) {
                var rotor = rotors.get(i);
                int flow = total / count + (i < total % count ? 1 : 0);
                if (flow != 0) rotor.turn(flow, pressure, rate, step < rotor.turns);
            }
            if (step + 1 < strokes) amount = rotors.getFirst().steam.stored();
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

    private void turn(int flow, float pressure, int perUnit, boolean due) {
        int available = steam.stored();
        if (available == 0) {
            return;
        }
        int space = Math.max(0, (chamber == null ? TANK * line.size() : TANK) - water.stored());
        if (!ventWater && space == 0) {
            status = Status.WATER_FULL;
            return;
        }
        // Power and water overflow are independent. Never remove previously stored water.
        var ledger = chamber == null ? this : chamber;
        long fits = condense ? flow : ((CAPACITY - energy) * 1000 + 999 - ledger.remainder) / perUnit;
        if (fits == 0) {
            status = Status.ENERGY_FULL;
            return;
        }
        int limit = ventWater ? flow : Math.min(flow, (space * 10 + 9 - ledger.drops) / 9);
        int dose = (int) Math.min(fits, Math.min(available, limit));
        int generated = dose * perUnit + ledger.remainder;
        spilling = CAPACITY - energy < generated / 1000;
        milliEnergyPerUnit = perUnit;
        speed = 25 * pressure;
        status = Status.WORKING;
        if (!due) return;
        lastMade = Math.min(CAPACITY - energy, generated / 1000);
        ledger.remainder = spilling ? 0 : generated % 1000;
        lastSteam = dose;
        lastWater = Math.min(space, (ledger.drops + dose * 9) / 10);
        ledger.drops = (ledger.drops + dose * 9) % 10;
        if (ledger != this) ledger.dirty();
        energy += lastMade;
        made += lastMade;
        steamDraw += dose;
        condensate += lastWater;
        steam.process(dose);
        water.process(lastWater);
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
        // A mode change never deletes existing fluid. Drain excess stock to reopen this tank.
        @Override public int capacity() { return chamber == null ? connected(true) : Math.max(TANK, amount()); }
        @Override public boolean canInsert() { return this == steam || this == makeup; }
        @Override public boolean canExtract() { return this == water || this == recovery; }

        @Override public int amount() { return connected(false); }

        /** Read the same connected segment a cached pipe can actually reach after a break. */
        private int connected(boolean capacity) {
            int total = capacity ? TANK : intake ? feed : returned;
            if (line.size() == 1) return total;
            if (!live()) return 0;
            int local = line.indexOf(SteamTurbine.this);
            for (int step = -1; step <= 1; step += 2) {
                for (int i = local + step; i >= 0 && i < line.size(); i += step) {
                    var rotor = line.get(i);
                    if (rotor.line != line || !rotor.live()) break;
                    total += capacity ? TANK : intake ? rotor.feed : rotor.returned;
                }
            }
            return total;
        }

        /** The shaft scan has already validated every member for the current stroke. */
        private int stored() {
            int total = 0;
            for (var rotor : line) {
                total += intake ? rotor.feed : rotor.returned;
            }
            return total;
        }

        @Override
        public int insert(@Nonnull String id, int amount, boolean simulate) {
            return canInsert() && (intake ? "Steam" : "Water").equals(id) ? transfer(amount, simulate, true) : 0;
        }

        @Override
        public int extract(@Nonnull String id, int amount, boolean simulate) {
            return canExtract() && (intake ? "Steam" : "Water").equals(id) ? transfer(amount, simulate, true) : 0;
        }

        /** A rotor takes from the inlet and adds to the return. A pipe works in the opposite direction. */
        private void process(int amount) {
            transfer(amount, false, false);
        }

        /** Use the local tank first, then walk each side outward. A stale line must never allow
         * a pipe on the far end to reach past a controller that was just removed or unloaded. */
        private int transfer(int requested, boolean simulate, boolean pipe) {
            if (requested <= 0 || pipe && !live()) return 0;
            boolean fill = this == makeup || pipe == intake && this != recovery;
            if (fill && chamber != null) requested = Math.min(requested, Math.max(0, TANK - (pipe ? amount() : stored())));
            if (requested == 0) return 0;
            int left = requested - move(SteamTurbine.this, requested, fill, simulate, pipe);
            if (left == 0 || line.size() == 1) return requested - left;
            int local = line.indexOf(SteamTurbine.this);
            for (int step = -1; step <= 1 && left > 0; step += 2) {
                for (int i = local + step; i >= 0 && i < line.size() && left > 0; i += step) {
                    var rotor = line.get(i);
                    if (pipe && (rotor.line != line || !rotor.live())) break;
                    left -= move(rotor, left, fill, simulate, true);
                }
            }
            return requested - left;
        }

        private int move(SteamTurbine rotor, int left, boolean fill, boolean simulate, boolean mark) {
            int stored = intake ? rotor.feed : rotor.returned;
            int moved = Math.min(left, fill ? TANK - stored : stored);
            if (moved > 0 && !simulate) {
                int delta = fill ? moved : -moved;
                if (intake) rotor.feed += delta;
                else rotor.returned += delta;
                if (mark) rotor.dirty();
            }
            return moved;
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
        copy.condense = condense;
        copy.ventWater = ventWater;
        copy.singleTank = singleTank;
        copy.delay = delay;
        return copy;
    }
}
