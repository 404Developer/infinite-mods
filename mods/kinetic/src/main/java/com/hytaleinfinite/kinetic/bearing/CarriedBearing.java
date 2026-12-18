package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.Map;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;

/** A bearing keeps a selection of actual blocks. Only take a stationary, intact selection. */
public final class CarriedBearing {
    private CarriedBearing() {}

    static void setup() {
        BlockMotion.registerFitting(Bearings.MECHANICAL, CarriedBearing::capture);
        BlockMotion.registerFitting(Bearings.CLOCKWORK, CarriedBearing::capture);
    }

    public static boolean spindle(String name) {
        return Bearings.MECHANICAL.equals(name) || Bearings.CLOCKWORK.equals(name);
    }

    @Nullable static Bearing at(World world, long pos) {
        return Bearing.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    public static boolean collect(World world, long base, LongPredicate include) {
        var bearing = at(world, base);
        return bearing != null && bearing.carry(world, base, include);
    }

    @Nullable private static BlockMotion.Settings capture(World world, long from) {
        var bearing = at(world, from);
        var cells = new LongArrayList();
        if (bearing == null || !bearing.carry(world, from, cells::add)) return null;
        return new Spindle(from, BearingLoad.face(world, from), cells.toLongArray(), bearing.clone());
    }

    private record Spindle(long from, Direction axis, long[] cells, Bearing saved) implements BlockMotion.Settings {
        @Override public boolean canMove(Map<Long, Long> moves) {
            long to = moves.get(from);
            for (long cell : cells) {
                // A parallel bearing and its platform move as a unit, even under a rotating parent.
                long translated = BlockPos.offset(to, BlockPos.x(cell) - BlockPos.x(from),
                    BlockPos.y(cell) - BlockPos.y(from), BlockPos.z(cell) - BlockPos.z(from));
                Long landing = moves.get(cell);
                if (landing == null || landing != translated) return false;
            }
            return true;
        }

        @Override public boolean restore(World world, long to) {
            var bearing = at(world, to);
            if (bearing == null || bearing.kind() != saved.kind()
                    || cells.length > 0 && axis != BearingLoad.face(world, to)) return false;
            saved.copyTo(bearing);
            BlockEntities.markChanged(world, BlockPos.x(to), BlockPos.y(to), BlockPos.z(to));
            return true;
        }
    }
}
