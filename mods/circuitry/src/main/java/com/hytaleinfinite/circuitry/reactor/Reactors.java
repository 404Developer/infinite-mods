package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One base and up to three adjacent rings, built and checked separately by the assembly system. */
public final class Reactors {
    public static final String REACTOR = "Circuitry_Crystal_Reactor";
    public static final String RING = "Circuitry_Prism_Ring";
    public static final String ROD = "Circuitry_Prism_Rod";
    public static final String RECLAIMER = "Circuitry_Cell_Reclaimer";
    public static final String CELL = "Circuitry_Prism_Cell";
    public static final String RESONANT = "Circuitry_Resonant_Cell";
    public static final String FADED = "Circuitry_Faded_Cell";
    public static final String FLAKES = "Circuitry_Star_Flakes";
    public static final int MAX_LAYERS = 4;

    private static ComponentType<ChunkStore, CrystalReactor> type;
    private static ComponentType<ChunkStore, PrismRing> ringType;
    private static ComponentType<ChunkStore, CellReclaimer> reclaimerType;

    private Reactors() {}

    public static void setup(JavaPlugin plugin) {
        FissionPlants.setup(plugin);
        ReactorDisplays.setup(plugin);
        var registry = plugin.getChunkStoreRegistry();
        type = registry.registerComponent(CrystalReactor.class, CrystalReactor.ID, CrystalReactor.CODEC);
        ringType = registry.registerComponent(PrismRing.class, PrismRing.ID, PrismRing.CODEC);
        reclaimerType = registry.registerComponent(CellReclaimer.class, CellReclaimer.ID, CellReclaimer.CODEC);
        CarriedComponent.register(RECLAIMER, reclaimerType);
        EnergyLookup.registerSideHost(REACTOR, Reactors::controller);
        EnergyLookup.registerSideHost(RING, Reactors::controller);
        EnergyLookup.registerComponent(reclaimerType);
        EnergyLookup.registerProvider((world, x, y, z, side) -> {
            // Cable joins may start at a fitted frame. Use the same live outlet for joins and transfers.
            long pos = Assemblies.base(world, BlockPos.pack(x, y, z));
            int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
            var base = direct(world, bx, by, bz);
            var part = base == null ? ring(world, bx, by, bz) : null;
            var ports = base != null ? base.ports : part != null ? part.ports : null;
            return ports == null ? null : ports.energy(side);
        });
        ItemLookup.registerComponent(type);
        ItemLookup.registerComponent(ringType);
        ItemLookup.registerComponent(reclaimerType);
        FluidLookup.registerComponent(type);
        FluidLookup.registerComponent(ringType);
        SignalInputs.register(REACTOR);
        SignalInputs.register(RECLAIMER);
        SignalOutputs.register(RING, (world, x, y, z) -> {
            var reactor = at(world, x, y, z);
            int alarm = reactor == null ? 0 : reactor.tripped() ? 15 : reactor.warning() ? 8 : 0;
            return new SignalOutputs.Output(alarm, Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1)));
        });
        for (String id : List.of(REACTOR, RING)) {
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var reactor = at(world, x, y, z);
                if (reactor == null) return null;
                return switch (kind) {
                    case ACTIVITY -> new SignalReadings.Reading(kind, reactor.heat(), 100);
                    case ITEMS -> SignalReadings.inventory(reactor.fuel());
                    default -> null;
                };
            });
        }
        SignalReadings.register(RECLAIMER, (world, x, y, z, kind) -> {
            var r = reclaimer(world, x, y, z);
            if (r == null) return null;
            return switch (kind) {
                case ACTIVITY -> new SignalReadings.Reading(kind, r.progress(), 1);
                case ITEMS -> SignalReadings.inventory(r.output());
                default -> null;
            };
        });
        Inspector.register(Reactors::inspect);
    }

    public static void start(JavaPlugin plugin) {
        FissionPlants.start(plugin);
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new KeepEnergy<>(type, REACTOR, CrystalReactor::setEnergy) {});
        registry.registerSystem(new KeepEnergy<>(reclaimerType, RECLAIMER, CellReclaimer::setEnergy) {});
        registry.registerSystem(new ScatterOnBreak<>(type, CrystalReactor::contents) {});
        registry.registerSystem(new ScatterOnBreak<>(reclaimerType, CellReclaimer::contents, true) {});
        var bases = new BlockTracker(type) {};
        var rings = new BlockTracker(ringType) {};
        var reclaimers = new BlockTracker(reclaimerType) {};
        registry.registerSystem(bases);
        registry.registerSystem(rings);
        registry.registerSystem(reclaimers);
        WorldTicks.register(world -> {
            for (long p : bases.positions(world)) update(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p));
            for (long p : rings.positions(world)) updateRing(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p));
            for (long p : reclaimers.positions(world)) reclaim(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p));
            ReactorDisplays.of(world).finish(world);
        });
    }

    /** True while the exact cell face has a live connector, including a stroke in progress. */
    public static boolean connector(World world, int x, int y, int z, Direction face) {
        return world.isInThread() && ReactorDisplays.of(world).visible(world, x, y, z, face);
    }

    @Nullable
    private static CrystalReactor direct(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    static PrismRing ring(World world, int x, int y, int z) {
        return ringType == null ? null : BlockEntities.get(ringType, world, x, y, z);
    }

    @Nullable
    public static CellReclaimer reclaimer(World world, int x, int y, int z) {
        var station = reclaimerType == null ? null : BlockEntities.get(reclaimerType, world, x, y, z);
        if (station != null) station.bind(world, x, y, z);
        return station;
    }

    /** Every intervening layer must still be assembled and facing the same way. */
    @Nullable
    public static Vector3i controller(World world, int x, int y, int z) {
        long origin = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(origin), by = BlockPos.y(origin), bz = BlockPos.z(origin);
        int rotation = Blocks.rotation(world, bx, by, bz).index();
        for (int level = 0; level < MAX_LAYERS && by >= 0; level++, by--) {
            if (!Assemblies.isReady(world, bx, by, bz) || Blocks.rotation(world, bx, by, bz).index() != rotation) break;
            if (direct(world, bx, by, bz) != null) return new Vector3i(bx, by, bz);
            if (ring(world, bx, by, bz) == null) break;
        }
        return null;
    }

    @Nullable
    public static CrystalReactor at(World world, int x, int y, int z) {
        var base = controller(world, x, y, z);
        if (base == null) return null;
        var reactor = direct(world, base.x, base.y, base.z);
        if (reactor != null) reactor.bind(world, base.x, base.y, base.z);
        return reactor;
    }

    private static void update(World world, int x, int y, int z) {
        var reactor = direct(world, x, y, z);
        if (reactor == null) return;
        reactor.bind(world, x, y, z);
        if (!Assemblies.isReady(world, x, y, z)) {
            reactor.ports = updatePorts(world, x, y, z, y, null, null, reactor.ports);
            if (reactor.tick(0, 1, false)) BlockEntities.markChanged(world, x, y, z);
            return;
        }
        reactor.ports = updatePorts(world, x, y, z, y, reactor, null, reactor.ports);
        int height = 1;
        float quality = Cores.quality(world, x, y, z);
        int facing = Blocks.rotation(world, x, y, z).index();
        while (height < MAX_LAYERS && ring(world, x, y + height, z) != null
                && Assemblies.isReady(world, x, y + height, z)
                && facing == Blocks.rotation(world, x, y + height, z).index()) {
            quality += Cores.quality(world, x, y + height, z);
            height++;
        }
        boolean changed = reactor.tick(height, quality / height, SignalInputs.level(world, x, y, z) > 0);
        if (reactor.available() > 0) {
            long sent = height == 1 ? EnergyLookup.distribute(world, x, y, z, reactor.available(), reactor,
                () -> at(world, x, y, z) == reactor && Assemblies.isReady(world, x, y, z))
                : export(world, x, y, z, height, reactor);
            if (at(world, x, y, z) != reactor) return;
            changed |= sent > 0;
        }
        if (changed) BlockEntities.markChanged(world, x, y, z);
        Blocks.setState(world, x, y, z, state(reactor));
        ReactorDisplays.of(world).tier(world, reactor.ports);
    }

    /** Split a single transfer budget across all levels, counting each receiving machine once. */
    private static long export(World world, int x, int y, int z, int height, CrystalReactor reactor) {
        long available = reactor.available();
        var payment = EnergyLookup.payment(reactor, () -> {
            if (at(world, x, y, z) != reactor) return false;
            for (int level = 0; level < height; level++) {
                if (!Assemblies.isReady(world, x, y + level, z)) return false;
            }
            return true;
        });
        var own = new LongOpenHashSet();
        for (int i = 0; i < height; i++) {
            long p = BlockPos.pack(x, y + i, z);
            own.add(p);
            for (long part : Assemblies.parts(world, p)) own.add(part);
        }
        var seen = new LongOpenHashSet();
        var receivers = new ArrayList<EnergyStorage>();
        for (Direction face : Direction.ALL) {
            var mode = BlockSides.energy(world, x, y, z, face);
            if (mode != null && !mode.out()) continue;
            for (long p : own) {
                long next = BlockPos.offset(p, face);
                if (own.contains(next)) continue;
                int nx = BlockPos.x(next), ny = BlockPos.y(next), nz = BlockPos.z(next);
                if (Blocks.isClear(Blocks.type(world, nx, ny, nz))) continue;
                var target = EnergyLookup.find(world, nx, ny, nz, face.opposite());
                if (target != null && target.canInsert() && seen.add(Blocks.base(world, nx, ny, nz))) {
                    receivers.add(EnergyLookup.outlet(world, x, y, z, face, mode, target, payment));
                }
            }
        }
        return EnergyLookup.share(receivers, available, false);
    }

    private static String state(CrystalReactor r) {
        if (r.fault()) return "Fault";
        if (r.warning()) return "Warning";
        return r.working() ? "Working" : Assembly.BUILT;
    }

    private static void updateRing(World world, int x, int y, int z) {
        var part = ring(world, x, y, z);
        if (part == null) return;
        var base = controller(world, x, y, z);
        var owner = base == null ? null : direct(world, base.x, base.y, base.z);
        part.ports = updatePorts(world, x, y, z, base == null ? y : base.y, owner, part, part.ports);
        if (Assemblies.isReady(world, x, y, z)) {
            Blocks.setState(world, x, y, z, owner == null ? Assembly.BUILT : state(owner));
            if (part.ports != null) ReactorDisplays.of(world).tier(world, part.ports);
        }
    }

    /** A tier can gain or lose its owner without any of its own frame blocks changing. */
    @Nullable
    private static PrismPorts updatePorts(World world, int x, int y, int z, int baseY,
            @Nullable CrystalReactor owner, @Nullable PrismRing ring, @Nullable PrismPorts previous) {
        if (owner == null && previous == null) return null;
        if (previous != null && previous.owner() == owner && previous.world() == world && previous.baseY() == baseY
                && previous.x() == x && previous.y() == y && previous.z() == z) return previous;
        EnergyNetworks.of(world).refresh(x, y, z);
        return owner == null ? null : new PrismPorts(world, x, y, z, baseY, owner, ring);
    }

    private static void reclaim(World world, int x, int y, int z) {
        var station = reclaimer(world, x, y, z);
        if (station == null) return;
        if (station.tick(SignalInputs.level(world, x, y, z) > 0)) BlockEntities.markChanged(world, x, y, z);
        Blocks.setState(world, x, y, z, station.working() ? "Working" : Blocks.DEFAULT_STATE);
        ReactorDisplays.of(world).bench(world, x, y, z);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var station = reclaimer(world, x, y, z);
        if (station != null) {
            var mode = station.mode();
            lines.add("Cell reclaimer · " + label(mode) + " · " + label(station.status()));
            lines.add(mode.faded() + " faded" + (mode.ingredient().isEmpty() ? "" : " + " + material(mode.ingredient()))
                + " → " + mode.quantity() + " " + material(mode.product()));
            lines.add(Math.round(station.progress() * 100) + "% · " + station.cost() + " E/t · Signal pauses work");
            lines.add("Feed above or from the sides · Collect below");
            return;
        }
        boolean extension = ring(world, x, y, z) != null;
        if (!extension && direct(world, x, y, z) == null) return;
        var r = at(world, x, y, z);
        if (r == null) {
            lines.add("Each 3×3 layer needs a central Prism Rod and 7 frames or cores");
            lines.add(extension ? "Align above a finished Crystal Reactor · up to 3 rings" : "Controller at front center");
            return;
        }
        lines.add("Crystal reactor · " + label(r.status()) + " · " + r.layers() + " / 4 layers");
        lines.add(Format.number(r.madePerTick()) + " E/t · Rod power " + r.power() + "% · " + r.remaining() + " sparks");
        lines.add("Heat " + r.heat() + "% · Rod strain " + r.strain() + " / 3");
        lines.add("Water " + r.water().amount() + " mB · Steam " + r.steam().amount() + " mB");
        if (r.tripped()) {
            lines.add("Cool to 25% then " + (r.fault() ? "fit a spare Prism Rod and repair" : "reset and restart"));
        } else {
            lines.add("Water in above or beside · Steam and faded cells out below");
            lines.add("Signal on base pauses · Ring reports warning 8 or trip 15");
        }
    }

    private static String material(String id) {
        return id.replace("Circuitry_", "").replace('_', ' ');
    }

    private static String label(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
