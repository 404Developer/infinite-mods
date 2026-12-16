package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A corner and its two plain approach rails on each side share a quarter circle.
 * The grid path still owns routing, cargo and signals. Each cell owns one fifth
 * of the swept track, so wheels, decks and rails agree on both sides of a joint. */
final class RailBends {
    private static final double RADIUS = 2.5;
    private static final double STEP = Math.PI / 10;
    private static final Direction[] AXES = {Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH};
    private static final Map<World, RailBends> YARDS = Collections.synchronizedMap(new WeakHashMap<>());

    private final LongOpenHashSet edits = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<Segment> pieces = new Long2ObjectOpenHashMap<>();

    private record Segment(long corner, Direction from, Direction to, int index) {
        WagonPose sample(boolean backwards, double phase) {
            double t = (backwards ? -phase : phase) / (2.0 * Wagon.HALF);
            double a = (index + RADIUS + t) * STEP;
            double s = Math.sin(a);
            double c = Math.cos(a);
            double sign = backwards ? -1 : 1;
            return new WagonPose(
                x(corner) + .5 + RADIUS * (from.dx * (1 - s) + to.dx * (1 - c)),
                y(corner) + .5,
                z(corner) + .5 + RADIUS * (from.dz * (1 - s) + to.dz * (1 - c)),
                sign * (to.dx * s - from.dx * c), sign * (to.dz * s - from.dz * c));
        }

        String state(TrackPath axes) {
            if (index == 0) return "Sweep";
            Direction away = index < 0 ? from : to;
            Direction across = index < 0 ? to : from;
            return "Sweep" + (away == axes.front() ? "N" : "S") + (across == axes.right() ? "E" : "W")
                + Math.abs(index);
        }
    }

    static WagonPose pose(World world, long pos, Direction in, Direction out, double phase, int grade) {
        RailBends bends = grade == 0 && world != null ? YARDS.get(world) : null;
        Segment piece = bends == null ? null : bends.pieces.get(pos);
        if (piece == null) return WagonPose.at(pos, in, out, phase, grade);
        Direction approach = piece.index <= 0 ? piece.from : piece.to.opposite();
        return piece.sample(in != approach, phase);
    }

    static boolean curved(World world, long pos) {
        RailBends yard = YARDS.get(world);
        return yard != null && yard.pieces.containsKey(pos);
    }

    static void changed(World world, long pos) {
        YARDS.computeIfAbsent(world, w -> new RailBends()).edits.add(pos);
    }

    static void refresh(World world) {
        RailBends yard = YARDS.get(world);
        if (yard == null || yard.edits.isEmpty()) return;
        // Moving a rail or loading a chunk may complete a corner or break one.
        // Refresh old footprints too, even when the original corner no longer exists.
        var check = new LongOpenHashSet();
        for (long pos : yard.edits) {
            check.add(pos);
            for (Direction side : AXES) {
                for (int d = 1; d <= 4; d++) {
                    long candidate = offset(pos, side.dx * d, 0, side.dz * d);
                    if (d <= 2) check.add(candidate);
                    if (yard.pieces.containsKey(candidate) || corner(world, candidate)) {
                        arms(check, candidate);
                    }
                }
            }
        }
        yard.edits.clear();
        for (long pos : check) {
            Rail rail = Railways.at(world, pos);
            if (rail == null || !rail.wide() || rail.kind() > Rail.CURVE) {
                yard.pieces.remove(pos);
                continue;
            }
            TrackPath axes = TrackPath.at(world, pos);
            Segment segment = resolve(world, pos, rail, axes);
            if (segment == null) yard.pieces.remove(pos);
            else yard.pieces.put(pos, segment);
            Blocks.setState(world, x(pos), y(pos), z(pos),
                segment == null ? Blocks.DEFAULT_STATE : segment.state(axes));
        }
    }

    private static void arms(LongOpenHashSet check, long pos) {
        check.add(pos);
        for (Direction d : AXES) {
            check.add(offset(pos, d));
            check.add(offset(pos, 2 * d.dx, 0, 2 * d.dz));
        }
    }

    private static boolean corner(World world, long pos) {
        Rail rail = Railways.at(world, pos);
        return rail != null && rail.wide() && rail.kind() == Rail.CURVE;
    }

    private static Segment resolve(World world, long pos, Rail rail, TrackPath path) {
        if (rail.kind() == Rail.CURVE) {
            return room(world, pos, path) ? new Segment(pos, path.front(), path.right(), 0) : null;
        }
        for (int step = -2; step <= 2; step++) {
            if (step == 0) continue;
            long center = offset(pos, step * path.front().dx, 0, step * path.front().dz);
            if (!corner(world, center)) continue;
            var turn = TrackPath.at(world, center);
            var arm = step > 0 ? path.front().opposite() : path.front();
            if ((turn.front() == arm || turn.right() == arm) && room(world, center, turn)) {
                return new Segment(center, turn.front(), turn.right(), turn.front() == arm ? -Math.abs(step) : Math.abs(step));
            }
        }
        return null;
    }

    private static boolean room(World world, long center, TrackPath turn) {
        return clear(world, center, turn.front()) && clear(world, center, turn.right());
    }

    private static boolean clear(World world, long center, Direction side) {
        // No special rails inside the sweep. Two nearby bends must never claim the same straight.
        for (int d = 1; d <= 4; d++) {
            long cell = offset(center, d * side.dx, 0, d * side.dz);
            Rail rail = Railways.at(world, cell);
            if (d <= 2) {
                if (rail == null || !rail.wide() || rail.kind() != Rail.STRAIGHT
                    || TrackPath.at(world, cell).front().axis() != side.axis()) return false;
            } else if (rail != null && rail.wide() && rail.kind() == Rail.CURVE) {
                TrackPath next = TrackPath.at(world, cell);
                if (next.front() == side.opposite() || next.right() == side.opposite()) return false;
            }
        }
        return true;
    }
}
