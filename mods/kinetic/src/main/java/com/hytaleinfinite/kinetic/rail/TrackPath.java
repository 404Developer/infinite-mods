package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;

/** Track ends are always in world space. A trailing move can enter either fork of a switch. */
record TrackPath(Direction front, Direction right) {
    static TrackPath at(World world, long pos) {
        var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
        return new TrackPath(Direction.of(Blocks.rotate(rotation, 0, 0, -1)),
            Direction.of(Blocks.rotate(rotation, 1, 0, 0)));
    }

    @Nullable
    Direction exit(Rail rail, Direction from, boolean divert) {
        if (front == null || right == null || front.dy != 0 || right.dy != 0) return null;
        if (rail.kind() == CURVE) return from == front ? right : from == right ? front : null;
        if (from == front || rail.kind() == SWITCH && from == right) return front.opposite();
        if (from != front.opposite()) return null;
        return rail.kind() == SWITCH && divert ? right : front;
    }

    @Nullable
    static Direction route(World world, long pos, Rail rail, Direction from, int line) {
        boolean divert = rail.kind() == SWITCH && (rail.line() == line || Railways.on(world, pos, rail));
        return at(world, pos).exit(rail, from, divert);
    }

    static boolean connects(World world, long pos, Direction face) {
        long next = offset(pos, face);
        Rail rail = Railways.at(world, next);
        return rail != null && at(world, next).exit(rail, face.opposite(), false) != null;
    }

    /** A car already rolling over the joint has priority, including after a save. */
    static boolean reserved(World world, long pos, long origin) {
        for (Direction side : Direction.ALL) {
            if (side.dy != 0) continue;
            long other = offset(pos, side);
            if (other == origin) continue;
            Rail rail = Railways.at(world, other);
            if (rail != null && rail.car != null && rail.car.phase > 0 && rail.car.out == side.opposite()) {
                return true;
            }
        }
        return false;
    }
}
