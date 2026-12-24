package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.circuitry.reactor.FissionGrid.Part;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** The controller stores heat separately from the live shell so neither rebuilding nor unloading resets it. */
public final class FissionReactor implements Component<ChunkStore>, FissionGrid.Feed, EnergyStorage, EnergyLookup.ControllerPorts {
    public static final String ID = "CircuitryFissionReactor";
    public static final long CAPACITY = 50_000_000;
    /** The panel's warning level is independent of the physical overheat limit. */
    public static final int MAX_ALARM = 3_000;
    public static final BuilderCodec<FissionReactor> CODEC = BuilderCodec.builder(FissionReactor.class, FissionReactor::new)
        .append(new KeyedCodec<>("Stored", Codec.LONG), (r, v) -> r.stored = Math.clamp(v, 0, CAPACITY), r -> r.stored).add()
        .append(new KeyedCodec<>("Enabled", Codec.BOOLEAN), (r, v) -> r.enabled = v, r -> r.enabled).add()
        .append(new KeyedCodec<>("Safety", Codec.BOOLEAN), (r, v) -> r.safety = v, r -> r.safety).add()
        .append(new KeyedCodec<>("Extended", Codec.BOOLEAN), (r, v) -> r.extended = v, r -> r.extended).add()
        .append(new KeyedCodec<>("Alarm", Codec.INTEGER), FissionReactor::setAlarm, r -> r.alarm).add()
        .append(new KeyedCodec<>("Failure", Codec.INTEGER), (r, v) -> r.failure = Math.clamp(v, 0, FissionGrid.FAILURE_STEPS),
            r -> r.failure).add()
        .append(new KeyedCodec<>("Trip", Codec.INTEGER), (r, v) -> r.trip = Math.clamp(v, 0, FissionGrid.COOL_DOWN),
            r -> r.trip).add()
        .append(new KeyedCodec<>("Phase", Codec.DOUBLE), (r, v) -> r.clock.restore(v), r -> r.clock.phase()).add()
        .append(new KeyedCodec<>("Origin", Codec.LONG), (r, v) -> r.origin = v, r -> r.origin).add()
        .append(new KeyedCodec<>("Width", Codec.INTEGER), (r, v) -> r.width = v, r -> r.width).add()
        .append(new KeyedCodec<>("Heat", Codec.INT_ARRAY), (r, v) -> r.heat = v.length <= 4096 ? v : new int[0],
            r -> r.heat).add()
        .build();

    private long stored;
    private boolean enabled, safety, extended;
    private int alarm = 1_600;
    private int failure, trip;
    private long origin;
    private int width;
    private int[] heat = new int[0];

    private World world;
    private long panel;
    private FissionShell shell;
    private FissionAssembly assembly;
    private boolean seated, coldStep;
    private FissionGrid grid;
    private FissionPort[] feed;
    private final Long2ObjectOpenHashMap<FissionPort> ports = new Long2ObjectOpenHashMap<>();
    private final List<FissionGrid.Terminal> outlets = new ArrayList<>();
    private final List<FissionGrid.Terminal> monitors = new ArrayList<>();
    private List<FissionGrid.Terminal> terminals = List.of();
    private String problem = "Checking shell";
    private long nextInspection;
    private final PowerClock.Steps clock = new PowerClock.Steps();
    private int nextOutlet;
    private boolean signalled, pushing;
    private boolean warned;
    private long made;

    @Nullable public FissionGrid grid() { return grid; }
    public long stored() { return stored; }
    /** A beam can reach the reserve. Cables still need an outlet, which alone can spend its allowance. */
    @Override public boolean hasPort(World world, int x, int y, int z, Direction face) { return false; }
    @Override public boolean canExtract() { return false; }
    @Override public long extract(long amount, boolean simulate) { return 0; }
    @Override public long getAmount() { return stored; }
    @Override public long getCapacity() { return CAPACITY; }
    @Override public long insert(long amount, boolean simulate) {
        long accepted = Math.clamp(amount, 0, CAPACITY - stored);
        if (!simulate) stored += accepted;
        return accepted;
    }

    public long production() { return made; }
    public boolean enabled() { return enabled; }
    public boolean safety() { return safety; }
    public boolean extended() { return extended; }
    /** A reload or stalled shell retains its countdown. Never increase reach during a failure. */
    public void setExtended(boolean value) { if (failure == 0 || !value) extended = value; }
    public int alarm() { return alarm; }
    public int failure() { return failure; }
    public int trip() { return trip; }
    public int outlets() { return outlets.size(); }
    public boolean warning() { return grid != null && grid.peak() > alarm; }
    public boolean held() { return signalled || !enabled || trip > 0; }
    public boolean assembling() { return assembly != null && assembly.busy(); }

    public void setEnabled(boolean run) { enabled = run; }
    public void setSafety(boolean safe) { safety = safe; }
    public void setAlarm(int limit) { alarm = Math.clamp(limit, 0, MAX_ALARM); }

    public String status() {
        if (grid == null || grid.rods() == 0) return problem;
        if (trip > 0) return "Cooling lock · " + Math.ceilDiv(trip, 20) + " s";
        if (failure > 0) return (safety ? "Safety trip in " : "Meltdown in ")
            + Math.ceilDiv(FissionGrid.FAILURE_STEPS + 1 - failure, 20) + " s";
        if (held() && grid.active() > 0) return "Burning remaining fuel";
        if (signalled) return "Refill held by signal";
        if (!enabled) return "Refill off";
        if (grid.active() == 0) return "Load fuel above the rods";
        if (warning()) return "High temperature";
        if (outlets.isEmpty()) return "Fit a power outlet";
        return stored == CAPACITY ? "Full · fuel still burning" : "Generating";
    }

    @Nullable public FissionPort feed(int index) { return feed == null ? null : feed[index]; }

    boolean hasPort(long pos, FissionPort port) {
        return grid != null && ports.get(pos) == port && shell.intact();
    }

    boolean pushing() { return pushing; }

    @Override
    public boolean spend(int index, int amount, boolean reload) {
        boolean paid = feed[index].spend(amount, reload);
        if (grid.part(index).rods != 0 && paid != grid.lit(index)) {
            RodLights.change(world, panel, grid, index, paid);
        }
        return paid;
    }

    void export(long amount) {
        stored -= amount;
        dirty();
    }

    private void dirty() { BlockEntities.markChanged(world, BlockPos.x(panel), BlockPos.y(panel), BlockPos.z(panel)); }

    void disconnectVisuals() {
        if (assembly != null) assembly.detach(world);
        assembly = null;
        if (grid == null) return;
        for (var t : terminals) {
            if (t.kind() == Part.FUEL && grid.lit(t.index())) RodLights.change(world, panel, grid, t.index(), false);
        }
    }

    private void clear() {
        disconnectVisuals();
        for (var t : outlets) refresh(t.pos());
        shell = null;
        grid = null;
        coldStep = false;
        feed = null;
        terminals = List.of();
        ports.clear();
        monitors.clear();
        outlets.clear();
        made = 0;
    }

    private void refresh(long pos) {
        EnergyNetworks.of(world).refresh(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** Resolve all block entities before attaching even one input. A partly loaded machine never burns fuel. */
    private boolean rebuild() {
        clear();
        nextInspection = world.getTick() + Math.max(1, world.getTps());
        var scan = new FissionShell(world);
        var result = FissionGrid.inspect(scan, panel);
        problem = result.message();
        var next = result.grid();
        if (next == null) {
            // A structural opening releases the catches. An unloaded section is not evidence of one.
            if (!scan.waitingForSection()) seated = false;
            return false;
        }
        var points = next.terminals();
        for (var point : points) {
            FissionPort port = FissionPlants.port(world, point.pos());
            if (port == null || port.kind() != point.kind()) {
                problem = "Waiting for ports to load";
                ports.clear();
                return false;
            }
            ports.put(point.pos(), port);
        }
        scan.track(next);
        shell = scan;
        grid = next;
        terminals = points;
        heat = grid.restore(origin, width, heat);
        width = grid.width();
        origin = grid.origin();
        feed = new FissionPort[grid.size()];
        for (var point : terminals) {
            var port = ports.get(point.pos());
            port.link(panel, point.outward());
            if (port.intake()) feed[point.index()] = port;
            if (point.kind() == Part.OUTLET) {
                outlets.add(point);
                refresh(point.pos());
            }
            if (point.kind() == Part.SENSOR) monitors.add(point);
        }
        assembly = new FissionAssembly(world, panel, grid, !seated);
        seated = true;
        dirty();
        return true;
    }

    private boolean intact() {
        if (!shell.intact()) return false;
        for (var t : terminals) if (FissionPlants.port(world, t.pos()) != ports.get(t.pos())) return false;
        return true;
    }

    private boolean signal(long pos) {
        return SignalInputs.level(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != 0;
    }

    /** Feed gates stop loading new pellets. Already paid fuel always runs down, even with a full battery. */
    void tick(World current, long position) {
        if (world != current || panel != position) {
            if (world != null) clear();
            world = current;
            panel = position;
            // Older saves already record a complete shell's footprint and heat. The displayed
            // controller state may be temporarily idle until all of its neighbours finish loading.
            seated = width > 0 && heat.length > 0;
            nextInspection = world.getTick();
        }
        if (grid == null) {
            if (world.getTick() < nextInspection || !rebuild()) {
                idle();
                return;
            }
        } else if (!intact() && !rebuild()) {
            idle();
            return;
        }
        shell.refitPanes(assembly);
        signalled = signal(panel);
        for (var t : monitors) signalled |= signal(t.pos());
        int rate = Math.max(1, world.getTps());
        int steps = clock.advance(rate);
        if (steps == 0 && (grid.active() > 0 || grid.peak() > 0 || failure > 0 || trip > 0)) dirty();
        for (int step = 0; step < steps; step++) {
            boolean changed = grid.peak() > 0 || failure > 0 || trip > 0;
            made = grid.step(this, !held(), trip > 0);
            stored = Math.min(CAPACITY, stored + made);
            if (trip > 0) trip--;
            if (grid.active() > 0 && grid.peak() > FissionGrid.MAX_HEAT) failure++;
            else failure = 0;
            if (failure == 0 || safety) warned = false;
            else if (!warned || failure == FissionGrid.FAILURE_STEPS - 100) {
                FissionPlants.warn(world, panel, "Reactor meltdown", BlastWave.MAX_RADIUS, extended,
                    FissionGrid.FAILURE_STEPS + 1 - failure);
                warned = true;
            }
            if (failure > FissionGrid.FAILURE_STEPS) {
                trip = FissionGrid.COOL_DOWN;
                failure = 0;
                if (!safety) {
                    enabled = false;
                    for (var t : terminals) ports.get(t.pos()).flush(world, t.pos());
                    dirty();
                    FissionPlants.blast(world, panel, grid.radius(), extended, this);
                    return;
                }
            }
            if (made > 0 || changed) dirty();
            for (var t : terminals) {
                var port = ports.get(t.pos());
                port.flush(world, t.pos());
                if (port.kind() == Part.FUEL && grid.heat(t.index()) > 1700
                        && (world.getTick() + t.index()) % rate == 0) {
                    ParticleUtil.spawnParticleEffect("Circuitry_Prism_Flare", new Vector3d(BlockPos.x(t.pos()) + .5,
                        BlockPos.y(t.pos()) + 1.1, BlockPos.z(t.pos()) + .5), world.getEntityStore().getStore());
                }
            }
        }
        distribute();
        // Only an observed cold step followed by a paid one is ignition. A restored, already
        // burning grid has no active columns until its first step, even on an intact small plant.
        if (steps > 0) {
            if (coldStep && grid.active() > 0 && !held() && failure == 0) assembly.ignite(world);
            coldStep = grid.active() == 0;
        }
        // The catches seat when the shell closes. Only paid fuel animates the dial and rods.
        String state = trip > 0 ? "Cooling"
            : grid.active() == 0 ? "Sealed"
            : failure > 0 || warning() ? "Warning" : "Working";
        Blocks.setState(world, BlockPos.x(panel), BlockPos.y(panel), BlockPos.z(panel), state);
    }

    private void idle() {
        Blocks.setState(world, BlockPos.x(panel), BlockPos.y(panel), BlockPos.z(panel), Blocks.DEFAULT_STATE);
    }

    private void distribute() {
        int count = outlets.size();
        if (count == 0 || stored == 0) return;
        nextOutlet = (nextOutlet + 1) % count;
        for (int i = 0; i < count && stored > 0; i++) {
            var point = outlets.get((i + nextOutlet) % count);
            var port = ports.get(point.pos());
            if (port.available(world, this) == 0) continue;
            long to = BlockPos.offset(point.pos(), point.outward());
            var sink = EnergyLookup.find(world, BlockPos.x(to), BlockPos.y(to), BlockPos.z(to), point.outward().opposite());
            if (sink == null || !sink.canInsert()) continue;
            if (port.owner(world, point.pos()) != this || FissionPlants.port(world, point.pos()) != port) continue;
            long available = port.available(world, this);
            if (available <= 0) continue;
            // A receiver may immediately pull on another face. Hold this offer against the shared reserve.
            pushing = true;
            try {
                long amount = Math.clamp(sink.insert(available, false), 0, available);
                if (amount > 0) port.debit(world, this, amount);
            } finally {
                pushing = false;
            }
        }
    }

    @Override
    public FissionReactor clone() {
        var copy = new FissionReactor();
        copy.enabled = enabled;
        copy.safety = safety;
        copy.extended = extended;
        copy.alarm = alarm;
        copy.stored = stored;
        copy.failure = failure;
        copy.trip = trip;
        copy.clock.restore(clock.phase());
        copy.origin = origin;
        copy.width = width;
        copy.heat = heat.clone();
        return copy;
    }
}
