package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.TankPage;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.PipeConnections;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** Tracks loaded pipes and tanks. Placement updates run even between the 20 transfer steps per second. */
public final class FluidTransport {
    private static final WorldCache<FluidTransport> WORLDS = new WorldCache<>();
    private final LongOpenHashSet tanks = new LongOpenHashSet();
    private final LongOpenHashSet pipes = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<FluidPipe> removed = new Long2ObjectOpenHashMap<>();
    private LongOpenHashSet edits = new LongOpenHashSet();
    private List<FluidRoute> routes = List.of();
    private long step;
    private final PowerClock.Steps clock = new PowerClock.Steps();

    private FluidTransport() {}

    static FluidTransport of(World world) {
        return WORLDS.computeIfAbsent(world, ignored -> new FluidTransport());
    }

    public static void setup(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        FluidPipe.type = registry.registerComponent(FluidPipe.class, FluidPipe.ID, FluidPipe.CODEC);
        PipeConnections.register(FluidPipe.type, PipeConnections.Kind.FLUID, (world, x, y, z, face) -> {
            var pipe = FluidPipe.at(world, x, y, z);
            return pipe != null && pipe.open(face);
        });
        FluidTank.type = registry.registerComponent(FluidTank.class, FluidTank.ID, FluidTank.CODEC);
        FluidLookup.registerComponent(FluidTank.type);
        TankPage.register(FluidTank.BLOCK, FluidTank.type, false);
        TankItems.registerReservoirs();
        CarriedComponent.register(FluidTank.BLOCK, FluidTank.type);
        for (String id : List.of("Circuitry_Fluid_Pipe", "Circuitry_Framed_Fluid_Pipe", "Circuitry_Fluid_Pipe_Duct")) {
            CarriedComponent.register(id, FluidPipe.type, FluidPipe::turn);
        }
        Inspector.register(FluidTransport::inspect);
    }

    public static void start(JavaPlugin plugin) {
        plugin.getChunkStoreRegistry().registerSystem(new Changes());
        plugin.getEntityStoreRegistry().registerSystem(new TankItems.Placing());
        WorldTicks.register(world -> of(world).tick(world));
    }

    /** Native connection rules can remove and immediately respawn the same pipe with a new model. */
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
            FluidTransport t = of(buffer.getExternalData().getWorld());
            long pos = BlockPos.pack(at.x, at.y, at.z);
            FluidPipe pipe = buffer.getComponent(ref, FluidPipe.type);
            FluidTank tank = buffer.getComponent(ref, FluidTank.type);
            if (pipe != null) {
                t.pipes.add(pos);
                FluidPipe old = t.removed.remove(pos);
                if (old != null && reason == AddReason.SPAWN) {
                    pipe.restore(old);
                }
            } else if (tank != null) {
                var stored = TankItems.contents(BlockDrops.placed(buffer.getExternalData().getWorld(), at, reason));
                if (stored != null && tank.fluidPort(null).amount() == 0) {
                    tank.restore(stored);
                    buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType()).markNeedsSaving();
                }
                t.tanks.add(pos);
            }
            t.refresh(pos);
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            var at = BlockEntities.position(ref, buffer);
            if (at == null) {
                return;
            }
            World world = buffer.getExternalData().getWorld();
            FluidTransport t = of(world);
            long pos = BlockPos.pack(at.x, at.y, at.z);
            t.refresh(pos);
            FluidPipe pipe = buffer.getComponent(ref, FluidPipe.type);
            if (pipe != null) {
                t.pipes.remove(pos);
                BlockFrames.of(world).letGo(at.x, at.y, at.z);
                if (reason == RemoveReason.REMOVE && !StorageTransfer.moving(world, pos)) {
                    t.removed.put(pos, pipe);
                }
            } else {
                FluidTank tank = buffer.getComponent(ref, FluidTank.type);
                if (tank != null && t.tanks.remove(pos) && reason == RemoveReason.REMOVE
                        && !StorageTransfer.moving(world, pos)) {
                    TankItems.broken(world, pos, tank);
                    ScatterOnBreak.release(world, at, tank.exchange().contents());
                }
            }
        }
    }

    static void changed(World world, int x, int y, int z) {
        BlockEntities.markChanged(world, x, y, z);
        of(world).refresh(BlockPos.pack(x, y, z));
    }

    /** Change the reported direction now and rebuild the route and model together next tick. */
    public static void storageChanged(World world, int x, int y, int z, SideMode flow) {
        FluidTransport transport = of(world);
        for (Direction face : Direction.ALL) {
            int nx = x + face.dx, ny = y + face.dy, nz = z + face.dz;
            FluidPipe pipe = FluidPipe.at(world, nx, ny, nz);
            if (pipe != null) {
                pipe.follow(face.opposite(), flow);
                transport.edits.add(BlockPos.pack(nx, ny, nz));
            }
        }
    }

    /** A machine valve changed without replacing the host block. Re-evaluate each adjoining pipe. */
    public static void portsChanged(World world, long pos) {
        of(world).refresh(pos);
    }

    private void refresh(long pos) {
        if (pipes.isEmpty()) {
            return;
        }
        if (pipes.contains(pos)) {
            edits.add(pos);
        }
        for (Direction face : Direction.ALL) {
            long adjacent = BlockPos.offset(pos, face);
            if (pipes.contains(adjacent)) {
                edits.add(adjacent);
            }
        }
    }

    private void rebuild(World world) {
        LongOpenHashSet pending = edits;
        if (!pending.isEmpty()) {
            edits = new LongOpenHashSet();
        }
        routes = FluidRoute.build(world, pipes.toLongArray(), pending);
    }

    private void tick(World world) {
        removed.clear();
        boolean refreshed = !edits.isEmpty();
        if (refreshed) {
            rebuild(world);
        }
        int steps = clock.advance(world.getTps());
        if (steps == 0) {
            return;
        }
        long[] places = tanks.toLongArray();
        Arrays.sort(places);
        for (int i = 0; i < steps; i++) {
            step++;
            // Ports can also become available without their block being replaced.
            if (!refreshed && step % 5 == 0 && !pipes.isEmpty()) {
                rebuild(world);
            }
            for (FluidRoute route : routes) {
                route.transfer(world, step);
            }
            // Lower tanks empty first, moving fluid at most one block down a stack per step.
            for (long pos : places) {
                FluidTank tank = FluidTank.at(world, x(pos), y(pos), z(pos));
                if (tank != null) {
                    tank.step(world, x(pos), y(pos), z(pos));
                }
            }
        }
        for (long pos : places) {
            FluidTank tank = FluidTank.at(world, x(pos), y(pos), z(pos));
            if (tank != null) {
                Blocks.setState(world, x(pos), y(pos), z(pos), tank.state());
            }
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        FluidTank tank = FluidTank.at(world, x, y, z);
        if (tank != null) {
            lines.add(FluidTank.describe(tank.fluidPort(null)));
            lines.add("Feeds the block below");
        }
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe == null) {
            return;
        }
        List<String> pulling = new ArrayList<>();
        List<String> closed = new ArrayList<>();
        List<String> controlled = new ArrayList<>();
        for (Direction face : Direction.ALL) {
            FluidPipe other = FluidPipe.at(world, x + face.dx, y + face.dy, z + face.dz);
            if (!pipe.open(face) || other != null && !other.open(face.opposite())) {
                closed.add(face.name());
            } else if (other == null) {
                if (pipe.pulls(face)) {
                    pulling.add(face.name());
                }
                if (pipe.storageControls(face)) {
                    controlled.add(face.name());
                }
            }
        }
        if (!pulling.isEmpty()) {
            lines.add("Set to pull fluid from " + String.join(", ", pulling));
        } else if (controlled.isEmpty()) {
            lines.add("To draw fluid, wrench a pipe end or the connected machine face.");
        }
        if (!controlled.isEmpty()) {
            lines.add("Storage controls " + String.join(", ", controlled) + ". Wrench the tank to change flow.");
        }
        if (!closed.isEmpty()) {
            lines.add("Disconnected on " + String.join(", ", closed));
        }
    }
}
