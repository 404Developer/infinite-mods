package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.transport.Transport;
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
    /** Recheck both contacts on each stroke. The pipe and gravity feed have no builder. */
    static boolean allowed(World world, int x, int y, int z, Direction towards) {
        if (!MachinePermissions.registered()) return true;
        return contact(world, x, y, z, towards.opposite())
            && contact(world, x + towards.dx, y + towards.dy, z + towards.dz, towards);
    }

    private static boolean contact(World world, int x, int y, int z, Direction travel) {
        var block = Blocks.type(world, x, y, z);
        return block != null && MachinePermissions.check(new MachinePermissions.Contact(world, null, x, y, z, travel,
            MachinePermissions.Kind.USE, block.getId(), block, ItemStack.EMPTY, "")) != MachinePermissions.Decision.DENY;
    }

    private record Outlet(long pos, Direction side) {
        List<FluidPort> resolve(World world) {
            return allowed(world, x(pos), y(pos), z(pos), side)
                ? FluidLookup.findAll(world, x(pos), y(pos), z(pos), side) : List.of();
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
                        if (Transport.attached(world, pos, other)) {
                            mask |= FluidPipe.bit(d);
                            continue;
                        }
                        var block = Blocks.type(world, x(other), y(other), z(other));
                        if (block == null || Blocks.isClear(block)) {
                            continue;
                        }
                        PortableTank tank = PortableTank.at(world, x(other), y(other), z(other));
                        var ports = FluidLookup.findAll(world, x(other), y(other), z(other), d.opposite());
                        if (ports.isEmpty()) {
                            if (tank != null) {
                                pipe.follow(d, tank.valve());
                            }
                            continue;
                        }
                        pipe.followPort(d, tank == null ? null : tank.valve(),
                            ports.stream().anyMatch(FluidPort::canExtract));
                        if (pipe.pulls(d)) {
                            pull |= FluidPipe.bit(d);
                            sources.add(Blocks.base(world, x(other), y(other), z(other)));
                        } else if (ports.stream().anyMatch(FluidPort::canInsert)) {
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
                if ((pull & FluidPipe.bit(d)) == 0 || !pipe.pulls(d) || !allowed(world, x(pos), y(pos), z(pos), d)) {
                    continue;
                }
                var sources = FluidLookup.findAll(world, x(pos) + d.dx, y(pos) + d.dy, z(pos) + d.dz, d.opposite());
                boolean boost = Transport.boostFluid(world, pos, pipe, true);
                int limit = boost ? FluidPipe.LIMIT * 100 : FluidPipe.LIMIT;
                int left = limit;
                // One face shares its whole pull budget even when it exposes multiple tanks.
                int start = pipe.firstSource(d, sources.size());
                for (int n = 0; n < sources.size() && left > 0; n++) {
                    int index = (start + n) % sources.size();
                    var from = sources.get(index);
                    int previous = left;
                    if (!from.canExtract() || from.amount() == 0) continue;
                    for (int i = 0; i < count && left > 0 && from.amount() > 0; i++) {
                        var targets = outlets.get((first + i) % count).resolve(world);
                        // Top up the matching liquid before spending a free cell in the same device.
                        for (int pass = 0; pass < 2 && left > 0 && from.amount() > 0; pass++) {
                            for (var to : targets) {
                                if ((to.amount() == 0) != (pass == 1)) continue;
                                left -= FluidLookup.move(from, to, left);
                                if (left == 0 || from.amount() == 0) break;
                            }
                        }
                    }
                    if (previous > left && sources.size() > 1) {
                        pipe.pulled(d, index, sources.size());
                        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
                    }
                }
                if (left < limit) {
                    moved = true;
                    if (boost) Transport.boostFluid(world, pos, pipe, false);
                }
            }
        }
        pipe.attempted(step, moved, Transport.boostFluid(world, pos, pipe, true));
    }
}
