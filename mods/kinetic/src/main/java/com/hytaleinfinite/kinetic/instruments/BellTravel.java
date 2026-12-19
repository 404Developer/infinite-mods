package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import org.joml.Vector3dc;

/** Follow the visible bell through cell changes. A steady motion never strikes it again at a seam. */
public final class BellTravel {
    record Sample(double x, double y, double z, double dx, double dy, double dz, long tick) {}

    private BellTravel() {}

    public static void show(World world, long cell, Vector3dc center) {
        var bell = Instrument.at(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
        if (bell == null) return;
        if (sample(world, bell, center)) changed(world, cell);
        if (Instruments.VEIL.equals(Instruments.block(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)))) {
            VeilBell.carried(world, bell, center);
        }
    }

    public static boolean sample(World world, Instrument bell, Vector3dc center) {
        long now = world.getTick();
        var last = bell.travel;
        double x = center.x(), y = center.y(), z = center.z();
        if (last == null || now < last.tick || now - last.tick > world.getTps()) {
            bell.travel = new Sample(x, y, z, 0, 0, 0, now);
            return false;
        }
        double dx = x - last.x, dy = y - last.y, dz = z - last.z;
        if (dx * dx + dy * dy + dz * dz < 1e-12) return settle(world, bell);
        bell.travel = new Sample(x, y, z, dx, dy, dz, now);
        // Curves turn the velocity gradually. A reversal sends it back the way it came.
        if (dx * last.dx + dy * last.dy + dz * last.dz >= -1e-12) return false;
        strike(world, bell, x, y, z);
        return true;
    }

    static void settle(World world, long cell, Instrument bell) {
        if (settle(world, bell)) changed(world, cell);
    }

    private static boolean settle(World world, Instrument bell) {
        var p = bell.travel;
        if (p == null || world.getTick() - p.tick < 3 || p.dx == 0 && p.dy == 0 && p.dz == 0) return false;
        bell.travel = new Sample(p.x, p.y, p.z, 0, 0, 0, world.getTick());
        if (world.getTick() - p.tick > world.getTps()) return false;
        strike(world, bell, p.x, p.y, p.z);
        return true;
    }

    private static void changed(World world, long cell) {
        BlockEntities.markChanged(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
    }

    /** The arrival score will strike this bell in order. Suppress its simultaneous motion stop. */
    public static void silenceStop(Instrument bell) { bell.travel = null; }

    public static void count(Instrument bell) {
        if (bell.count < Long.MAX_VALUE) bell.count++;
    }

    private static void strike(World world, Instrument bell, double x, double y, double z) {
        count(bell);
        InstrumentUse.sound(world, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z), bell.tone.sound);
    }
}
