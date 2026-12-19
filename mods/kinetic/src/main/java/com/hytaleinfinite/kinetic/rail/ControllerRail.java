package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.longs.LongSet;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Sample direct inputs only. An isolated run cannot amplify its own reported level. */
public final class ControllerRail {
    public static int range() { return KineticSettings.current().controllerRailRange(); }
    private ControllerRail() {}

    static Direction arrow(World world, long pos, Rail rail) {
        var front = TrackPath.at(world, pos).front();
        return rail.mode ? front.opposite() : front;
    }

    private record Feed(int distance, int level) {}
    private static final Feed NONE = new Feed(0, 0);

    private static Feed feed(World world, long pos, Direction way, Direction arrows, int gauge, int limit) {
        for (int i = 1; i <= limit; i++) {
            pos = BlockPos.offset(pos, way);
            var next = Railways.at(world, pos);
            if (next == null || !next.controller() || next.gauge() != gauge
                || arrow(world, pos, next) != arrows) break;
            int value = SignalInputs.level(world, x(pos), y(pos), z(pos));
            if (value > 0) return new Feed(i, value);
        }
        return NONE;
    }

    public static int level(World world, long pos) {
        var rail = Railways.at(world, pos);
        if (rail == null || !rail.controller()) return 0;
        int local = SignalInputs.level(world, x(pos), y(pos), z(pos));
        if (local > 0) return local;
        var arrows = arrow(world, pos, rail);
        // Two feeds can blend across the whole run if their individual ranges meet.
        int reach = range(), span = 2 * reach;
        var a = feed(world, pos, arrows, arrows, rail.gauge(), span - 1);
        int back = a == NONE ? reach : Math.max(reach, span - a.distance);
        var b = feed(world, pos, arrows.opposite(), arrows, rail.gauge(), back);
        int gap = a.distance + b.distance;
        if (a != NONE && b != NONE && gap <= span) {
            return Math.ceilDiv(a.level * b.distance + b.level * a.distance, gap);
        }
        if (a != NONE && a.distance <= reach) return a.level;
        return b.distance <= reach ? b.level : 0;
    }

    static String state(World world, long pos, Rail rail) {
        boolean powered = level(world, pos) > 0;
        if (rail.mode) return powered ? "ReverseActive" : "Reverse";
        return powered ? "Active" : Blocks.DEFAULT_STATE;
    }

    /** An edited or removed rail can affect either side of the gap. */
    static void refresh(World world, LongSet changed, LongSet dirty) {
        if (changed.isEmpty()) return;
        int limit = 2 * range() - 1;
        for (long source : changed) for (var way : Direction.ALL) {
            if (way.dy != 0) continue;
            long pos = source;
            for (int i = 0; i < limit; i++) {
                pos = BlockPos.offset(pos, way);
                var rail = Railways.at(world, pos);
                if (rail == null || !rail.controller()) break;
                dirty.add(pos);
            }
        }
        changed.clear();
    }
}
