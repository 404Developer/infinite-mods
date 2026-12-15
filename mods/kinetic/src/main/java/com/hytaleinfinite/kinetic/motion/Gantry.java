package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongSet;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** A continuous lead screw has one clock, even with opposite-facing sections and multiple carriages. */
final class Gantry {
    private Gantry() {}

    static boolean shaft(World world, long pos, Direction axis) {
        return GANTRY.equals(id(world, pos)) && facing(world, pos).axis() == axis.axis();
    }

    static boolean rides(World world, long pos, Direction side) {
        return CARRIAGE.equals(id(world, pos)) && facing(world, pos) == side;
    }

    private static Direction positive(World world, long pos) {
        Direction axis = facing(world, pos);
        return axis.sign() > 0 ? axis : axis.opposite();
    }

    static String reverse(World world, long pos) {
        Direction axis = positive(world, pos);
        while (shaft(world, BlockPos.offset(pos, axis.opposite()), axis)) {
            pos = BlockPos.offset(pos, axis.opposite());
        }
        LinearDrive first = LinearDrive.at(world, pos);
        if (first == null) {
            return "waiting";
        }
        boolean reverse = !first.reverse;
        for (; shaft(world, pos, axis); pos = BlockPos.offset(pos, axis)) {
            LinearDrive drive = LinearDrive.at(world, pos);
            if (drive != null) {
                drive.reverse = reverse;
                drive.travel = 0;
                changed(world, pos);
            }
        }
        return reverse ? "reversed" : "normal";
    }

    static void tick(World world, long base, LongSet claimed) {
        Direction axis = positive(world, base);
        // Starting at the low end means a carriage can never catch a second step on the next section.
        if (shaft(world, BlockPos.offset(base, axis.opposite()), axis)) {
            return;
        }
        LinearDrive first = LinearDrive.at(world, base);
        float rate = rpm(world, base) * facing(world, base).sign();
        boolean braked = false, ready = first != null;
        LongArrayList track = new LongArrayList();
        for (long pos = base; shaft(world, pos, axis); pos = BlockPos.offset(pos, axis)) {
            track.add(pos);
            braked |= signal(world, pos);
            ready &= LinearDrive.at(world, pos) != null && rpm(world, pos) * facing(world, pos).sign() == rate;
        }
        if (!ready || braked || rate == 0) {
            for (long pos : track) {
                LinearDrive drive = LinearDrive.at(world, pos);
                if (drive != null) {
                    drive.status = braked ? "Signal brake" : "Stopped";
                }
            }
            return;
        }
        int step = first.advance(rate, world.getTps());
        changed(world, base);
        if (step == 0) {
            return;
        }
        Direction way = step > 0 ? axis : axis.opposite();
        // Leading cars leave first. A moved car is never picked up again on this pass.
        for (int i = 0; i < track.size(); i++) {
            long pos = track.getLong(step > 0 ? track.size() - 1 - i : i);
            LinearDrive drive = LinearDrive.at(world, pos);
            drive.status = "Screw turning " + way;
            boolean moved = false, blocked = false;
            for (Direction side : Direction.ALL) {
                if (side.axis() == axis.axis()) {
                    continue;
                }
                long car = BlockPos.offset(pos, side);
                if (!rides(world, car, side) || claimed.contains(car)) {
                    continue;
                }
                if (i == 0) {
                    drive.status = "End of track";
                    continue;
                }
                long[] load = MotionGroup.discover(world, car, pos);
                if (load.length == 0 || !supported(world, load, way) || !MotionGroup.move(world, load, way, claimed)) {
                    blocked = true;
                    continue;
                }
                moved = true;
            }
            if (moved) {
                sound(world, pos);
            }
            if (blocked) {
                drive.status = "Carriage blocked";
            }
        }
    }

    private static boolean supported(World world, long[] load, Direction way) {
        for (long part : load) {
            if (CARRIAGE.equals(id(world, part))) {
                Direction side = facing(world, part);
                long socket = BlockPos.offset(part, side.opposite());
                if (side.axis() == way.axis() || !shaft(world, socket, way) || !shaft(world, BlockPos.offset(socket, way), way)) {
                    return false;
                }
            }
        }
        return true;
    }
}
