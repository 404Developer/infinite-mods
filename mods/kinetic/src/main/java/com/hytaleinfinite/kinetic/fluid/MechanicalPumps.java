package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.GearAxles;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockAnimations;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.PipeConnections;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** The world thread owns the loaded pipe graph, its transfer clock and the last flow readings. */
public final class MechanicalPumps {
    private static final WorldCache<MechanicalPumps> WORLDS = new WorldCache<>();
    private final LongOpenHashSet pumps = new LongOpenHashSet();
    private final LongOpenHashSet valves = new LongOpenHashSet();
    private final Long2IntOpenHashMap pipes = new Long2IntOpenHashMap();
    private final Long2ObjectOpenHashMap<FluidSet> filters = new Long2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap valveAxes = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap traffic = new Long2IntOpenHashMap();
    private final Long2ObjectOpenHashMap<String> flowing = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<PipeWindow> windows = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet activeWindows = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<PumpPath> paths = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet edits = new LongOpenHashSet();
    private long[] order = new long[0];
    private boolean reorder;
    private final Cooling.Contacts contacts = new Cooling.Contacts();
    private int recheck;
    private int priority;

    /** The latest committed liquid through an actual pipe. An idle pipe returns an empty string. */
    @Nullable
    public static String flowing(World world, int x, int y, int z) {
        if (FluidPipe.at(world, x, y, z) == null) return null;
        var line = WORLDS.get(world);
        return line == null ? "" : line.flowing.getOrDefault(BlockPos.pack(x, y, z), "");
    }

    private MechanicalPumps() {
        filters.defaultReturnValue(FluidSet.ALL);
    }

    private static MechanicalPumps of(World world) {
        return WORLDS.computeIfAbsent(world, ignored -> new MechanicalPumps());
    }

    @Nullable
    static GlassSleeve sleeve(World world, long pos) {
        MechanicalPumps network = WORLDS.get(world);
        PipeWindow window = network == null ? null : network.windows.get(pos);
        return window == null ? null : window.sleeve();
    }

    public static void setup(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        MechanicalPump.type = registry.registerComponent(MechanicalPump.class, MechanicalPump.ID, MechanicalPump.CODEC);
        FluidPipe.type = registry.registerComponent(FluidPipe.class, FluidPipe.ID, FluidPipe.CODEC);
        CarriedComponent.register(MechanicalPump.BLOCK, MechanicalPump.type);
        var stock = new IdleStock<>(FluidPipe.type) {
            @Override protected String emptyState(String id, FluidPipe pipe) { return pipe.jointState(RotationTuple.NONE, 0); }
            @Override protected void bind(FluidPipe pipe, UUID builder) { pipe.bind(builder); }
            @Override protected boolean idle(World world, long pos, FluidPipe pipe) {
                return pipe.buffered() == 0 && pipe.cover() == FluidPipe.Cover.NONE;
            }
        };
        for (String id : java.util.List.of(FluidPipe.BLOCK, FluidPipe.GLASS, FluidPipe.FILTERED, FluidPipe.ENCASED, FluidPipe.INDUSTRIAL)) {
            CarriedComponent.register(id, FluidPipe.type, FluidPipe::turnSockets);
            stock.register(id);
        }
        PipeConnections.register(FluidPipe.type, PipeConnections.Kind.FLUID, (world, x, y, z, face) -> {
            var pipe = FluidPipe.at(world, x, y, z);
            return pipe != null && pipe.open(face);
        });
        PipeConnections.register(MechanicalPump.type, PipeConnections.Kind.FLUID, (world, x, y, z, face) -> {
            var axis = front(world, x, y, z);
            return axis != null && axis.axis() == face.axis() && MechanicalPump.at(world, x, y, z) != null;
        });
        PipeConnections.register(FluidValve.type, PipeConnections.Kind.FLUID, (world, x, y, z, face) -> {
            var axis = FluidValves.axis(world, x, y, z);
            return axis != null && axis.axis() == face.axis();
        });
        // Only the eight teeth transmit rotation. Neither socket has an axle variant.
        GearAxles.register(MechanicalPump.BLOCK);
        Inspector.register(MechanicalPumps::inspect);
        WrenchInteraction.register((world, buffer, player, pos) -> {
            if (reverse(world, pos.x, pos.y, pos.z)) {
                PlayerRef viewer = buffer.getComponent(player, PlayerRef.getComponentType());
                var pump = MechanicalPump.at(world, pos.x, pos.y, pos.z);
                Direction out = pump == null ? null : outlet(world, pos.x, pos.y, pos.z, pump);
                if (viewer != null && out != null) {
                    viewer.sendMessage(Message.translation("kinetic.pump.direction")
                        .param("inlet", out.opposite().name()).param("outlet", out.name()));
                }
                return true;
            }
            FluidPipe pipe = FluidPipe.at(world, pos.x, pos.y, pos.z);
            if (pipe == null) {
                return false;
            }
            BlockHit hit = BlockHit.of(world, buffer, player, pos);
            if (hit == null) {
                return false;
            }
            return adjust(world, pos.x, pos.y, pos.z, pipe, hit);
        });
    }

    public static boolean adjust(World world, int x, int y, int z, FluidPipe pipe, BlockHit hit) {
        long here = BlockPos.pack(x, y, z);
        Direction mouth = mouth(world, here, pipe, connected(world, here, pipe));
        if (mouth == hit.face()) return toggle(world, x, y, z, mouth);
        if (pipe.selectsFilter(hit)) {
            return cycleFilter(world, x, y, z);
        }
        if (pipe.encased()) {
            return toggle(world, x, y, z, hit.face());
        }
        Direction face = WrenchInteraction.nearestEnd(hit, d -> pipe.socket(d)
            && (pipe.straight() || !pipe.open(d) || d == mouth || connects(world, here, d)));
        return face != null && toggle(world, x, y, z, face);
    }

    public static void start(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new PumpPlacement());
        plugin.getChunkStoreRegistry().registerSystem(new Changes());
        WorldTicks.register(world -> of(world).tick(world));
    }

    public static boolean reverse(World world, int x, int y, int z) {
        MechanicalPump pump = MechanicalPump.at(world, x, y, z);
        if (pump == null) {
            return false;
        }
        pump.flip();
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    /** Snapshot the actual open connections, including the far end's switch. */
    private static int connected(World world, long pos, FluidPipe pipe) {
        int mask = 0;
        for (Direction side : Direction.ALL) {
            if (pipe.open(side) && connects(world, pos, side)) mask |= FluidPipe.bit(side);
        }
        return mask;
    }

    @Nullable
    private static Direction straight(int mask) {
        for (Direction side : Direction.ALL) {
            if (side.sign() > 0 && mask == (FluidPipe.bit(side) | FluidPipe.bit(side.opposite()))) return side;
        }
        return null;
    }

    public static boolean straight(World world, int x, int y, int z) {
        var pipe = FluidPipe.at(world, x, y, z);
        return pipe != null && straight(connected(world, BlockPos.pack(x, y, z), pipe)) != null;
    }

    /** Authorize the fitting as a block edit before calling. The underlying pipe and its switches stay put. */
    public static boolean fit(World world, int x, int y, int z, FluidPipe.Cover cover) {
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (base == null || !FluidPipe.BLOCK.equals(base.getId())) return false;
        var pipe = FluidPipe.at(world, x, y, z);
        if (pipe == null || (cover == FluidPipe.Cover.NONE) == (pipe.cover() == FluidPipe.Cover.NONE)) return false;
        long pos = BlockPos.pack(x, y, z);
        int sockets = connected(world, pos, pipe);
        if (cover == FluidPipe.Cover.WINDOW || cover.bracket()) {
            Direction axis = straight(sockets);
            if (axis == null) return false;
            var rotation = RotationTuple.get(Blocks.rotationFacing(axis));
            if (!rotation.equals(Blocks.rotation(world, x, y, z)) && !Blocks.reorient(world, x, y, z, rotation)) return false;
        }
        pipe.fit(cover, sockets);
        BlockEntities.markChanged(world, x, y, z);
        of(world).refresh(pos);
        return true;
    }

    public static boolean toggle(World world, int x, int y, int z, Direction face) {
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe == null || !pipe.socket(face)) {
            return false;
        }
        long pos = BlockPos.pack(x, y, z);
        if (mouth(world, pos, pipe, connected(world, pos, pipe)) == face) pipe.expose(face);
        else pipe.toggle(face);
        BlockEntities.markChanged(world, x, y, z);
        of(world).refresh(BlockPos.pack(x, y, z));
        return true;
    }

    public static boolean sampleList(World world, int x, int y, int z, HandlingFilter card) {
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe == null || !pipe.sample(FluidSet.from(card))) return false;
        BlockEntities.markChanged(world, x, y, z);
        of(world).edits.add(BlockPos.pack(x, y, z));
        return true;
    }

    public static boolean sample(World world, int x, int y, int z, String fluid) {
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe == null || !pipe.sample(fluid)) return false;
        BlockEntities.markChanged(world, x, y, z);
        of(world).edits.add(BlockPos.pack(x, y, z));
        return true;
    }

    /** A use advances the current server value even if two players use the joint in the same tick. */
    public static boolean cycleFilter(World world, int x, int y, int z) {
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe == null || !pipe.cycle()) {
            return false;
        }
        BlockEntities.markChanged(world, x, y, z);
        of(world).edits.add(BlockPos.pack(x, y, z));
        return true;
    }

    /** React to storage placement as well as pipe changes. Never read another block from inside the ECS event. */
    private static final class Changes extends RefSystem<ChunkStore> {
        @Override
        public Query<ChunkStore> getQuery() {
            return BlockModule.BlockStateInfo.getComponentType();
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            var at = BlockEntities.position(ref, buffer);
            if (at == null) {
                return;
            }
            MechanicalPumps line = of(buffer.getExternalData().getWorld());
            long pos = BlockPos.pack(at.x, at.y, at.z);
            if (buffer.getComponent(ref, MechanicalPump.type) != null) {
                line.pumps.add(pos);
                line.reorder = true;
            } else if (buffer.getComponent(ref, FluidPipe.type) != null) {
                line.pipes.put(pos, 0);
                line.paths.clear();
            } else if (buffer.getComponent(ref, FluidValve.type) != null) {
                line.valves.add(pos);
                line.pipes.put(pos, 0);
                line.paths.clear();
            }
            line.refresh(pos);
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            var at = BlockEntities.position(ref, buffer);
            if (at == null) {
                return;
            }
            MechanicalPumps line = of(buffer.getExternalData().getWorld());
            long pos = BlockPos.pack(at.x, at.y, at.z);
            if (line.pumps.remove(pos)) {
                line.reorder = true;
                line.paths.remove(pos);
            }
            if (line.pipes.containsKey(pos)) {
                line.pipes.remove(pos);
                line.flowing.remove(pos);
                line.filters.remove(pos);
                // Retire the prop on the world thread outside ECS, even for the last pipe.
                // A same-tick replacement can reuse it if the glass is still on this axis.
                if (line.windows.containsKey(pos)) {
                    line.edits.add(pos);
                }
                line.valves.remove(pos);
                line.valveAxes.remove(pos);
                line.paths.clear();
            }
            line.refresh(pos);
        }
    }

    private void refresh(long pos) {
        if (pipes.isEmpty()) {
            return;
        }
        if (pipes.containsKey(pos)) {
            edits.add(pos);
        }
        for (Direction face : Direction.ALL) {
            long beside = BlockPos.offset(pos, face);
            if (pipes.containsKey(beside)) {
                edits.add(beside);
            }
        }
    }

    @Nullable
    private static Direction front(World world, int x, int y, int z) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        return block == null ? null : block.front(Blocks.rotation(world, x, y, z));
    }

    @Nullable
    private static Direction outlet(World world, int x, int y, int z, MechanicalPump pump) {
        Direction axis = front(world, x, y, z);
        if (axis == null) return null;
        float speed = KineticNetworks.of(world).speed(x, y, z);
        boolean reversed = speed == 0 ? Blocks.state(world, x, y, z).startsWith(KineticAnimation.REVERSE_STATE) : speed < 0;
        return backwards(pump.flipped(), reversed) ? axis.opposite() : axis;
    }

    static boolean connects(World world, long pos, Direction d) {
        long beside = BlockPos.offset(pos, d);
        int x = x(beside), y = y(beside), z = z(beside);
        var block = Blocks.type(world, x, y, z);
        if (block == null || Blocks.isClear(block)) {
            return false;
        }
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe != null) {
            return pipe.open(d.opposite());
        }
        if (MechanicalPump.at(world, x, y, z) != null) {
            Direction face = front(world, x, y, z);
            return face != null && face.axis() == d.axis();
        }
        Direction valve = FluidValves.axis(world, x, y, z);
        if (valve != null) {
            return valve.axis() == d.axis();
        }
        return FluidLookup.find(world, x, y, z, d.opposite()) != null;
    }

    /** A single connected arm continues straight out. Bends and tees have no additional open ends. */
    @Nullable
    private static Direction mouth(World world, long pos, FluidPipe pipe, int mask) {
        if (!KineticSettings.current().openPipeEnds() || Integer.bitCount(mask) != 1) return null;
        Direction end = Direction.ALL[Integer.numberOfTrailingZeros(mask)].opposite();
        if (!pipe.open(end)) return null;
        long cell = BlockPos.offset(pos, end);
        if (x(cell) != x(pos) + end.dx || y(cell) != y(pos) + end.dy || z(cell) != z(pos) + end.dz) return null;
        return PipeEnd.open(world, x(cell), y(cell), z(cell)) ? end : null;
    }

    private void updateJoints(World world, int rate) {
        for (long pos : valves) {
            Direction axis = FluidValves.axis(world, x(pos), y(pos), z(pos));
            int ends = axis == null ? 0 : FluidPipe.bit(axis) | FluidPipe.bit(axis.opposite());
            if (valveAxes.put(pos, ends) != ends) {
                refresh(pos);
            }
            int mask = FluidValves.open(world, x(pos), y(pos), z(pos)) ? ends : 0;
            if (pipes.put(pos, mask) != mask) {
                paths.clear();
            }
        }
        // A machine can finish assembly or expose a new port without replacing the adjacent block.
        if (++recheck >= rate) {
            recheck = 0;
            edits.addAll(pipes.keySet());
        }
        if (edits.isEmpty()) {
            return;
        }
        long[] pending = edits.toLongArray();
        edits.clear();
        for (long pos : pending) {
            FluidPipe pipe = pipes.containsKey(pos) ? FluidPipe.at(world, x(pos), y(pos), z(pos)) : null;
            if (pipe == null || !pipe.glass()) {
                PipeWindow previous = windows.remove(pos);
                if (previous != null) {
                    activeWindows.remove(pos);
                    previous.clear(world);
                }
            }
            if (pipe == null) {
                continue;
            }
            int mask = connected(world, pos, pipe);
            if (pipe.firstJoint(mask)) BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
            var mouth = mouth(world, pos, pipe, mask);
            if (pipe.exposed(mouth)) mask |= FluidPipe.bit(mouth);
            var allowed = pipe.allowed();
            var previous = allowed == FluidSet.ALL ? filters.remove(pos) : filters.put(pos, allowed);
            if (pipes.put(pos, mask) != mask || !previous.equals(allowed)) {
                paths.clear();
            }
            if (pipe.glass()) {
                windows.computeIfAbsent(pos, ignored -> new PipeWindow()).align(pipe);
                activeWindows.add(pos);
            } else {
                var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
                Blocks.setState(world, x(pos), y(pos), z(pos), pipe.jointState(rotation, mask));
            }
        }
    }

    private void tick(World world) {
        int rate = Math.max(1, world.getTps());
        updateJoints(world, rate);
        if (reorder) {
            order = pumps.toLongArray();
            Arrays.sort(order);
            reorder = false;
        }
        // Match BoilerRoom's steps even when the pump network wakes partway through a second.
        // A fresh-feed boiler can accept only one water bill between two firing steps.
        int steps = WorldTicks.steps(world.getTick(), rate, 20);
        for (int step = 0; step < steps; step++) {
            traffic.clear();
            flowing.clear();
            if (order.length > 0) {
                // Snapshot every drive first. Relay direction and speed must not depend on block order.
                var pressure = new PumpPressure((at, side) -> storage(world, at, side), this::passed);
                for (long pos : order) prepare(world, pos, pressure);
                int first = Math.floorMod(priority++, order.length);
                for (int i = 0; i < order.length; i++) pressure.run(order[(i + first) % order.length]);
                if (order.length > 1 && KineticSettings.current().pipeReactions()) {
                    pressure.meet(world, contacts, order);
                }
            }
            contacts.finishStep();
            var updates = activeWindows.iterator();
            while (updates.hasNext()) {
                long at = updates.nextLong();
                if (!windows.get(at).draw(world, at)) {
                    updates.remove();
                }
            }
        }
    }

    private void passed(long pos, String fluid, Direction direction, int amount) {
        traffic.addTo(pos, amount);
        if (amount > 0) flowing.put(pos, fluid);
        PipeWindow window = windows.get(pos);
        if (window != null) {
            window.sample(fluid, direction, amount);
            activeWindows.add(pos);
        }
    }

    private void prepare(World world, long pos, PumpPressure pressure) {
        int x = x(pos), y = y(pos), z = z(pos);
        MechanicalPump pump = MechanicalPump.at(world, x, y, z);
        Direction front = front(world, x, y, z);
        if (pump == null || front == null) {
            return;
        }
        var node = KineticNetworks.of(world).node(x, y, z);
        float speed = node == null ? 0 : node.speed();
        show(world, x, y, z, front, node, pump.flipped());
        pump.moved = 0;
        pump.relaying = false;
        int limit = MechanicalPump.rate(speed);
        if (limit == 0) {
            pump.status = "Stopped";
            return;
        }
        PumpPath path = paths.get(pos);
        if (path == null || path.front() != front) {
            path = PumpPath.trace(pos, front, pipes, filters);
            paths.put(pos, path);
        }
        pressure.add(pos, pump, path, backwards(pump.flipped(), speed < 0), limit);
    }

    /** Tank sections can share one reservoir even when each is a separate placed block. */
    @Nullable
    private static List<PumpPath.Storage> storage(World world, long at, Direction side) {
        int x = x(at), y = y(at), z = z(at);
        var ports = FluidLookup.findAll(world, x, y, z, side);
        if (ports.isEmpty()) {
            if (!KineticSettings.current().openPipeEnds()) return List.of();
            long previous = BlockPos.offset(at, side);
            var pipe = FluidPipe.at(world, x(previous), y(previous), z(previous));
            if (pipe != null) {
                if (!pipe.exposed(side.opposite())
                        || mouth(world, previous, pipe, connected(world, previous, pipe)) != side.opposite()) {
                    return List.of();
                }
                return List.of(new PumpPath.Storage(at, new PipeEnd(world, pipe, pipe.outlet, previous, at)));
            }
            var pump = MechanicalPump.at(world, x(previous), y(previous), z(previous));
            if (pump == null || !pump.worldEnds() || !PipeEnd.open(world, x, y, z)) return List.of();
            Direction axis = front(world, x(previous), y(previous), z(previous));
            if (axis == null || axis.axis() != side.axis()) return List.of();
            var socket = axis == side.opposite() ? pump.front : pump.back;
            return List.of(new PumpPath.Storage(at, new PipeEnd(world, pump, socket, previous, at)));
        }
        KineticTank tank = KineticTank.at(world, x, y, z);
        HosePulley hose = tank == null ? HosePulley.at(world, x, y, z) : null;
        Object identity = hose != null ? hose : tank != null && tank.volume != null ? tank.volume : Blocks.base(world, x, y, z);
        if (ports.size() == 1) return List.of(new PumpPath.Storage(identity, ports.getFirst()));
        var options = new ArrayList<PumpPath.Storage>(ports.size());
        for (var port : ports) options.add(new PumpPath.Storage(identity, port));
        return options;
    }

    /** After switching the arrow, resume at the same tooth phase as the driving gear. */
    private static boolean backwards(boolean flipped, boolean reverseSpin) {
        return flipped != (reverseSpin && KineticSettings.current().pumpFollowsRotation());
    }

    private static void show(World world, int x, int y, int z, Direction front,
                             @Nullable KineticNetworks.Node node, boolean flipped) {
        String old = Blocks.state(world, x, y, z);
        boolean reversed = node == null || node.speed() == 0
            ? old.startsWith(KineticAnimation.REVERSE_STATE) : node.speed() < 0;
        // The reverse clip swaps the painted arrow too. Compensate without changing the gear's spin.
        boolean swap = reversed != backwards(flipped, reversed);
        String state = (reversed ? KineticAnimation.REVERSE_STATE : "") + (swap ? "Flipped" : "");
        if (state.isEmpty()) {
            state = Blocks.DEFAULT_STATE;
        }
        if (old.equals(state) || !Blocks.setState(world, x, y, z, state) || node == null) {
            return;
        }
        BlockAnimationModule module = BlockAnimationModule.get();
        if (module == null) {
            return;
        }
        float frame = KineticAnimation.frame(node, front, 0, reversed, false, KineticAnimation.seconds());
        float rate = Math.abs(node.speed()) / KineticAnimation.ANIMATION_RPM;
        if (module.setBlockAnimationSpeed(world.getChunkStore(), x, y, z, rate, frame)
                && BlockAnimations.afterChange(world, x, y, z)) {
            module.setBlockAnimationPhase(world.getChunkStore(), x, y, z, frame);
            BlockAnimations.afterChange(world, x, y, z);
        }
    }

    private static void inspectEnd(List<String> lines, Direction face, PipeOutlet end) {
        if (end.buffer.amount() > 0) {
            lines.add("Held at " + face + " · " + end.buffer.amount() + " mB of " + FluidContainers.name(end.buffer.fluid()));
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        MechanicalPump pump = MechanicalPump.at(world, x, y, z);
        if (pump != null) {
            Direction out = outlet(world, x, y, z, pump);
            float speed = KineticNetworks.of(world).speed(x, y, z);
            if (out != null) {
                lines.add("Intake " + out.opposite() + " · outlet " + out + " · reach " + KineticSettings.current().pumpRange() + " blocks each way");
            }
            if (!pump.worldEnds()) lines.add("Sealed sockets · place the pump again to enable bare ends");
            else if (out != null && KineticSettings.current().openPipeEnds() && KineticSettings.current().spillUnplaceableFluids()
                    && PipeEnd.open(world, x + out.dx, y + out.dy, z + out.dz)) {
                lines.add("Open outlet · liquids with no source or spray are lost in full buckets");
            }
            if (pump.buffered() > 0) {
                var axis = front(world, x, y, z);
                if (axis != null) {
                    inspectEnd(lines, axis, pump.front);
                    inspectEnd(lines, axis.opposite(), pump.back);
                }
            }
            String status = pump.moved == 0 ? pump.status : pump.fluid;
            lines.add(status + " · " + pump.moved * 20 + " / " + MechanicalPump.rate(speed) * 20 + " mB/s");
            lines.add(pump.relaying ? "Relaying pressure · slowest pump limits the line"
                : "Wrench to reverse · line up powered arrows to extend reach");
            return;
        }
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe != null) {
            if (pipe.filter() != FluidPipe.Filter.PLAIN) {
                lines.add("Fluid filter · " + FluidContainers.name(pipe.selected()));
                lines.add("Wrench the center to change the filter or an end to toggle the connection.");
            }
            MechanicalPumps network = of(world);
            long pos = BlockPos.pack(x, y, z);
            if (pipe.cover() != FluidPipe.Cover.NONE) {
                lines.add("Pipe fitting · " + switch (pipe.cover()) {
                    case WINDOW -> "Sight glass";
                    case BRACE -> "Metal bracket · straight only";
                    case WOOD_BRACE -> "Wooden bracket · straight only";
                    default -> "Casing · branches locked";
                });
                lines.add("Use the wrench's primary action to remove the fitting.");
            }
            PipeWindow window = network.windows.get(pos);
            if (window != null) {
                lines.add(window.description());
            }
            if (pipe.straight() || pipe.encased()) {
                lines.add("Use the wrench to close or reopen a port.");
            }
            var mouth = mouth(world, pos, pipe, connected(world, pos, pipe));
            if (mouth != null) lines.add(pipe.exposed(mouth) ? "Open end · " + mouth + " · wrench to close"
                : "Wrench " + mouth + " face to open to the world");
            if (mouth != null && pipe.exposed(mouth) && KineticSettings.current().spillUnplaceableFluids()) {
                lines.add("Liquids with no source or spray are lost in full buckets");
            }
            if (pipe.buffered() > 0) {
                lines.add("Held at end · " + pipe.buffered() + " mB of " + FluidContainers.name(pipe.buffer.fluid()));
            }
            int connections = Integer.bitCount(network.pipes.get(pos));
            lines.add("Pipe connections " + connections + " · " + network.traffic.get(pos) * 20 + " mB/s");
        }
    }
}
