package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The grid owns routing, cargo and signals. A saved curve takes precedence over a
 * conventional corner, which can borrow two plain approach rails on either side. */
final class RailBends {
    private static final double RADIUS = 2.5;
    private static final Direction[] AXES = {Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH};
    private static final Map<ChunkStore, RailBends> YARDS = Collections.synchronizedMap(new WeakHashMap<>());

    private final LongOpenHashSet edits = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<Segment> pieces = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<FlexSpan> spans = new Long2ObjectOpenHashMap<>();

    private record Segment(long corner, Direction from, Direction to, int index) {
        WagonPose sample(boolean backwards, double phase) {
            double t = (backwards ? -phase : phase) / (2.0 * Wagon.HALF);
            // Ease the whole corner once. Easing each fifth separately would
            // accelerate the car at every internal segment boundary.
            double q = (index + t) / 5;
            return backwards ? WagonPose.arc(corner, to, from, RADIUS, -q)
                : WagonPose.arc(corner, from, to, RADIUS, q);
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
        RailBends bends = world == null ? null : YARDS.get(world.getChunkStore());
        FlexSpan span = bends == null ? null : bends.span(world, pos);
        if (span != null) return span.path(pos, in, out).travel(in, phase);
        Segment piece = bends == null || grade != 0 ? null : bends.pieces.get(pos);
        if (piece == null) return WagonPose.at(pos, in, out, phase, grade);
        Direction approach = piece.index <= 0 ? piece.from : piece.to.opposite();
        return piece.sample(in != approach, phase);
    }

    static boolean curved(World world, long pos) {
        RailBends yard = YARDS.get(world.getChunkStore());
        return yard != null && (yard.span(world, pos) != null || yard.pieces.containsKey(pos));
    }

    @Nullable
    static FlexSpan flex(World world, long pos) {
        RailBends yard = YARDS.get(world.getChunkStore());
        return yard == null ? null : yard.span(world, pos);
    }

    /** Placements and removals take effect before the next traffic tick refreshes the mesh. */
    @Nullable
    private FlexSpan span(World world, long pos) {
        return edits.contains(pos) ? read(world, pos, Railways.at(world, pos)) : spans.get(pos);
    }

    @Nullable
    private static FlexSpan read(World world, long pos, @Nullable Rail rail) {
        return rail != null && rail.flex != null && rail.accepts(world, pos, rail.flex) ? rail.flex : null;
    }

    static void changed(World world, long pos) {
        YARDS.computeIfAbsent(world.getChunkStore(), w -> new RailBends()).edits.add(pos);
    }

    static void refresh(World world) {
        RailBends yard = YARDS.get(world.getChunkStore());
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
            FlexSpan span = read(world, pos, rail);
            if (span != null) {
                yard.pieces.remove(pos);
                FlexSpan previous = yard.spans.put(pos, span);
                Blocks.setState(world, x(pos), y(pos), z(pos), "Flex");
                if (previous != span) FlexRails.changed(world, pos);
                continue;
            }
            if (yard.spans.remove(pos) != null) FlexRails.changed(world, pos);
            if (rail == null || !rail.broad() || rail.shape() > Rail.CURVE) {
                yard.pieces.remove(pos);
                // A compact or ramp proxy can also lose its saved span or reload in a new position.
                if (rail != null && (rail.shape() <= Rail.CURVE || rail.shape() == Rail.RAMP || rail.shape() == Rail.CROSSING)
                        && "Flex".equals(Blocks.state(world, x(pos), y(pos), z(pos)))) {
                    Blocks.setState(world, x(pos), y(pos), z(pos), Blocks.DEFAULT_STATE);
                }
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
        return rail != null && rail.flex == null && rail.broad() && rail.shape() == Rail.CURVE;
    }

    private static boolean level(TrackPath path) {
        return path.front() != null && path.right() != null && path.front().dy == 0 && path.right().dy == 0;
    }

    private static Segment resolve(World world, long pos, Rail rail, TrackPath path) {
        if (!level(path)) return null;
        int gauge = rail.gauge();
        if (rail.shape() == Rail.CURVE) {
            return room(world, pos, path, gauge) ? new Segment(pos, path.front(), path.right(), 0) : null;
        }
        for (int step = -2; step <= 2; step++) {
            if (step == 0) continue;
            long center = offset(pos, step * path.front().dx, 0, step * path.front().dz);
            Rail bend = Railways.at(world, center);
            if (bend == null || bend.flex != null || bend.shape() != Rail.CURVE || bend.gauge() != gauge) continue;
            var turn = TrackPath.at(world, center);
            var arm = step > 0 ? path.front().opposite() : path.front();
            if (level(turn) && (turn.front() == arm || turn.right() == arm) && room(world, center, turn, gauge)) {
                return new Segment(center, turn.front(), turn.right(), turn.front() == arm ? -Math.abs(step) : Math.abs(step));
            }
        }
        return null;
    }

    private static boolean room(World world, long center, TrackPath turn, int gauge) {
        return clear(world, center, turn.front(), gauge) && clear(world, center, turn.right(), gauge);
    }

    private static boolean clear(World world, long center, Direction side, int gauge) {
        // No special rails inside the sweep. Two nearby bends must never claim the same straight.
        for (int d = 1; d <= 4; d++) {
            long cell = offset(center, d * side.dx, 0, d * side.dz);
            Rail rail = Railways.at(world, cell);
            // The first two cells must join. Beyond them a gap, different gauge
            // or misaligned straight also ends any competing corner's reach.
            if (rail == null || rail.flex != null || rail.gauge() != gauge) return d > 2;
            TrackPath next = TrackPath.at(world, cell);
            if (!level(next)) return d > 2;
            if (rail.shape() == Rail.CURVE) {
                return d > 2 && next.front() != side.opposite() && next.right() != side.opposite();
            }
            if (rail.shape() != Rail.STRAIGHT || next.front().axis() != side.axis()) return d > 2;
        }
        return true;
    }
}
