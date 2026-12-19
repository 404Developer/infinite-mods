package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A ramp belongs to its lower block. Its uphill socket meets the next block one level higher. */
public final class RailGrade {
    private RailGrade() {}

    /** Signed rise across this cell in the direction of travel. Curves and switches stay level. */
    public static int grade(World world, long pos, Direction exit) {
        Rail rail = Railways.at(world, pos);
        if (rail == null || rail.shape() != Rail.RAMP || exit.dy != 0) return 0;
        Direction uphill = TrackPath.at(world, pos).front();
        return uphill == exit ? 1 : uphill == exit.opposite() ? -1 : 0;
    }

    private static long level(World world, long pos, Direction exit) {
        Rail rail = Railways.at(world, pos);
        if (rail == null) return offset(pos, exit);
        int sockets = RailAngles.sockets(rail.flex());
        int rise = rail.shape() == Rail.RAMP && TrackPath.at(world, pos).front() == exit ? 1 : 0;
        return offset(pos, RailAngles.dx(sockets, exit), rise, RailAngles.dz(sockets, exit));
    }

    /**
     * Locate the neighbouring root at this socket's height. A downhill neighbour owns the cell
     * below that height. In the absence of a match return the expected joint cell, so an ordinary
     * gap can still be distinguished from an unloaded border. Validate an occupied cell with joins.
     */
    public static long step(World world, long pos, Direction exit) {
        if (exit.dy != 0) return offset(pos, exit);
        long next = level(world, pos, exit);
        if (y(next) <= 0 || x(next) != x(pos) && z(next) != z(pos) || Railways.at(world, next) != null) return next;
        long below = offset(next, Direction.DOWN);
        return grade(world, below, exit.opposite()) > 0 && openAbove(world, below) ? below : next;
    }

    /** Match gauge, sockets and joint heights, including the high side of a ramp. */
    public static boolean joins(World world, long pos, Direction exit, long next) {
        if (exit.dy != 0) return false;
        Rail first = Railways.at(world, pos);
        Rail second = Railways.at(world, next);
        if (first == null || second == null || first.gauge(exit) != second.gauge(exit.opposite())) return false;
        TrackPath a = TrackPath.at(world, pos);
        TrackPath b = TrackPath.at(world, next);
        Direction entry = exit.opposite();
        if (!a.touches(first, exit) || !b.touches(second, entry)) return false;
        int sockets = RailAngles.sockets(first.flex());
        if (x(next) != x(pos) + RailAngles.dx(sockets, exit) || z(next) != z(pos) + RailAngles.dz(sockets, exit)
                || RailAngles.turn(sockets, exit) != RailAngles.turn(RailAngles.sockets(second.flex()), entry)) return false;
        boolean highA = first.shape() == Rail.RAMP && a.front() == exit;
        boolean highB = second.shape() == Rail.RAMP && b.front() == entry;
        return y(pos) + (highA ? 1 : 0) == y(next) + (highB ? 1 : 0)
            && (!highA || openAbove(world, pos)) && (!highB || openAbove(world, next));
    }

    /** Stacked track at a joint must win from both directions. A ramp's own filler isn't another track. */
    private static boolean openAbove(World world, long root) {
        long upper = offset(root, Direction.UP);
        return Railways.endOfLine(world, upper) || Blocks.origin(world, x(root), y(root) + 1, z(root)) == root;
    }

    /**
     * On a missing link, wait for both possible roots and their components before deciding that
     * the track was removed. A missing section must never uncouple cars or reverse a service.
     */
    public static boolean pending(World world, long pos, Direction exit) {
        if (exit.dy != 0) return false;
        if (Railways.at(world, pos) == null) return !Railways.endOfLine(world, pos);
        long next = level(world, pos, exit);
        if (y(next) > y(pos) && Railways.at(world, offset(pos, Direction.UP)) == null && !openAbove(world, pos)) {
            return true;
        }
        if (Railways.at(world, next) != null) return false;
        if (y(next) <= 0 || x(next) != x(pos) && z(next) != z(pos)) return !Railways.endOfLine(world, next);
        long below = offset(next, Direction.DOWN);
        if (!openAbove(world, below)) return true;
        if (Railways.at(world, below) != null) return false;
        var block = Blocks.type(world, x(below), y(below), z(below));
        if (block == null) return true;
        var waiting = Blocks.template(block, Rail.type);
        return waiting != null && waiting.shape() == Rail.RAMP && TrackPath.at(world, below).front() == exit.opposite();
    }
}
