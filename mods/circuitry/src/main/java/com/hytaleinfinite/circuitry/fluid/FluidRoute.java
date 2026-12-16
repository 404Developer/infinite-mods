package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** One extracting pipe and the outlets it shares with the rest of its network. Never cache live ports. */
record FluidRoute(long pos, int pull, List<Outlet> outlets) {
    private record Outlet(long pos, Direction side) {
        FluidPort resolve(World world) {
            return FluidLookup.find(world, x(pos), y(pos), z(pos), side);
        }
    }

    /** Walk each pipe once, including loops. Both ends of a joint must be open. */
    static List<FluidRoute> build(World world, long[] places, LongOpenHashSet edits) {
        Arrays.sort(places);
        var pipes = new Long2ObjectOpenHashMap<FluidPipe>();
        for (long pos : places) {
            FluidPipe pipe = FluidPipe.at(world, x(pos), y(pos), z(pos));
            if (pipe != null) {
                pipes.put(pos, pipe);
            }
        }

        List<FluidRoute> routes = new ArrayList<>();
        var visited = new LongOpenHashSet();
        var queue = new LongArrayFIFOQueue();
        for (long start : places) {
            if (!pipes.containsKey(start) || !visited.add(start)) {
                continue;
            }
            int firstRoute = routes.size();
            List<Outlet> outlets = new ArrayList<>();
            var sources = new LongOpenHashSet();
            boolean edited = false;
            queue.enqueue(start);
            while (!queue.isEmpty()) {
                long pos = queue.dequeueLong();
                edited |= edits.contains(pos);
                FluidPipe pipe = pipes.get(pos);
                int mask = 0, pull = 0;
                for (Direction d : Direction.ALL) {
                    pipe.follow(d, null);
                    if (!pipe.open(d)) {
                        continue;
                    }
                    long other = BlockPos.offset(pos, d);
                    FluidPipe adjacent = pipes.get(other);
                    if (adjacent != null) {
                        if (!adjacent.open(d.opposite())) {
                            continue;
                        }
                        if (visited.add(other)) {
                            queue.enqueue(other);
                        }
                    } else {
                        var block = Blocks.type(world, x(other), y(other), z(other));
                        if (block == null || Blocks.isClear(block)) {
                            continue;
                        }
                        PortableTank tank = PortableTank.at(world, x(other), y(other), z(other));
                        FluidPort port = FluidLookup.find(world, x(other), y(other), z(other), d.opposite());
                        if (port == null) {
                            if (tank != null) {
                                pipe.follow(d, tank.valve());
                            }
                            continue;
                        }
                        pipe.followPort(d, tank == null ? null : tank.valve(), port.canExtract());
                        if (pipe.pulls(d)) {
                            pull |= FluidPipe.bit(d);
                            sources.add(Blocks.base(world, x(other), y(other), z(other)));
                        } else if (port.canInsert()) {
                            outlets.add(new Outlet(other, d.opposite()));
                        }
                    }
                    mask |= FluidPipe.bit(d);
                }
                show(world, pos, mask, pull);
                if (pull != 0) {
                    routes.add(new FluidRoute(pos, pull, outlets));
                }
            }

            // A line wrapped around a source must never put its fluid back through another face.
            outlets.removeIf(out -> sources.contains(Blocks.base(world, x(out.pos), y(out.pos), z(out.pos))));
            outlets.sort(Comparator.comparingLong(Outlet::pos).thenComparing(Outlet::side));
            if (edited) {
                for (int i = firstRoute; i < routes.size(); i++) {
                    pipes.get(routes.get(i).pos).connected();
                }
            }
        }
        routes.sort(Comparator.comparingLong(FluidRoute::pos));
        return routes;
    }

    private static void show(World world, long pos, int mask, int pull) {
        int x = x(pos), y = y(pos), z = z(pos);
        String state = (pull == 0 ? "Pipe" : "Pull") + mask;
        boolean changed = !state.equals(Blocks.state(world, x, y, z));
        if (changed) {
            Blocks.setState(world, x, y, z, state);
        }
        BlockFrames frames = BlockFrames.of(world);
        if (pull == 0) {
            if (changed || frames.frame(x, y, z) >= 0) {
                frames.letGo(x, y, z);
            }
        } else {
            float frame = (pull + .5f) * 3;
            if (changed || frames.frame(x, y, z) != frame) {
                frames.hold(x, y, z, frame);
            }
        }
    }

    void transfer(World world, long step) {
        FluidPipe pipe = FluidPipe.at(world, x(pos), y(pos), z(pos));
        if (pipe == null || !pipe.due(step)) {
            return;
        }
        int count = outlets.size();
        int first = 0;
        if (count > 1) {
            first = pipe.firstOutlet(pos, count);
            BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        }
        boolean moved = false;
        if (count > 0) {
            for (Direction d : Direction.ALL) {
                if ((pull & FluidPipe.bit(d)) == 0) {
                    continue;
                }
                FluidPort from = FluidLookup.find(world, x(pos) + d.dx, y(pos) + d.dy, z(pos) + d.dz, d.opposite());
                if (from == null || !from.canExtract() || from.amount() == 0) {
                    continue;
                }
                int left = FluidPipe.LIMIT;
                for (int i = 0; i < count && left > 0 && from.amount() > 0; i++) {
                    FluidPort to = outlets.get((first + i) % count).resolve(world);
                    if (to != null) {
                        left -= FluidLookup.move(from, to, left);
                    }
                }
                moved |= left < FluidPipe.LIMIT;
            }
        }
        pipe.attempted(step, moved);
    }
}
