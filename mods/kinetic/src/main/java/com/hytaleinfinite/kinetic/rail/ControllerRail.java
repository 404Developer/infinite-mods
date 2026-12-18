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

    private static Feed feed(World world, long pos, Direction way, int gauge) {
        for (int i = 1, limit = range(); i <= limit; i++) {
            pos = BlockPos.offset(pos, way);
            var next = Railways.at(world, pos);
            if (next == null || !next.controller() || next.gauge() != gauge
                || TrackPath.at(world, pos).front().axis() != way.axis()) break;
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
        var front = TrackPath.at(world, pos).front();
        var a = feed(world, pos, front, rail.gauge());
        var b = feed(world, pos, front.opposite(), rail.gauge());
        if (a.level == 0 || b.level == 0) return a.level + b.level;
        return Math.round((float) (a.level * b.distance + b.level * a.distance) / (a.distance + b.distance));
    }

    static String state(World world, long pos, Rail rail) {
        boolean powered = level(world, pos) > 0;
        if (rail.mode) return powered ? "ReverseActive" : "Reverse";
        return powered ? "Active" : Blocks.DEFAULT_STATE;
    }

    /** An edited or removed rail can affect either side of the gap. */
    static void refresh(World world, LongSet changed, LongSet dirty) {
        if (changed.isEmpty()) return;
        int limit = range();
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
