package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.handling.Handling.Station;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** The same arc drives displays, contact tests and the builder's sight line. */
record EjectorArc(World world, int x, int y, int z, Direction front, int distance, int rise) {
    static final double PAD = 20 / 32.0;

    EjectorArc(Station at, int distance, int rise) {
        this(at.world(), at.x(), at.y(), at.z(), at.front(), distance, rise);
    }

    long landing() { return BlockPos.pack(x + distance * front.dx, y + rise, z + distance * front.dz); }

    private double height(double t) {
        double arch = .75 + .21 * distance + .55 * Math.abs(rise);
        return y + PAD + (1 + rise - PAD) * t + 4 * arch * t * (1 - t);
    }

    Vector3d point(double t) {
        return new Vector3d(x + .5 + front.dx * t * distance, height(t), z + .5 + front.dz * t * distance);
    }

    record Hit(long block, double t, boolean unloaded) {}

    /** Null until we touch a block, reach the open end of the arc or run out of loaded space. */
    @Nullable Hit trace(double from, double to) { return trace(from, to, .35); }

    @Nullable Hit trace(double from, double to, double clearance) {
        int steps = Math.max(1, (int) Math.ceil((to - from) * (24 + 6 * distance + 14 * Math.abs(rise))));
        double last = from;
        for (int i = 0; i <= steps; i++) {
            double t = from + (to - from) * i / steps;
            int along = (int) Math.floor(.5 + distance * t);
            int bx = x + front.dx * along, bz = z + front.dz * along;
            double bottom = height(t);
            for (int cell = (int) Math.floor(bottom); cell <= (int) Math.floor(bottom + clearance); cell++) {
                if (along == 0 && cell == y) continue;
                var type = Blocks.type(world, bx, cell, bz);
                if (!Blocks.isClear(type)) {
                    long hit = BlockPos.pack(bx, cell, bz);
                    return new Hit(hit, last, type == null || !loaded(hit));
                }
            }
            last = t;
        }
        return to < 1 ? null : new Hit(landing(), 1, !loaded(landing()));
    }

    private boolean loaded(long block) {
        int bx = BlockPos.x(block), by = BlockPos.y(block), bz = BlockPos.z(block);
        if (Blocks.sectionRef(world, bx, by, bz) == null) return false;
        long base = Blocks.base(world, bx, by, bz);
        return Blocks.sectionRef(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)) != null;
    }
}
