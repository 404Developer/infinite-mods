package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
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
        String name = id(world, pos);
        return (CARRIAGE.equals(name) || MobileWorkshop.CAR.equals(name)) && facing(world, pos) == side;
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
        boolean braked = false, ready = first != null, servicing = false;
        LongArrayList track = new LongArrayList();
        for (long pos = base; shaft(world, pos, axis); pos = BlockPos.offset(pos, axis)) {
            track.add(pos);
            braked |= signal(world, pos);
            LinearDrive drive = LinearDrive.at(world, pos);
            ready &= drive != null && rpm(world, pos) * facing(world, pos).sign() == rate;
            servicing |= drive != null && drive.servicing != 0;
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
        if (step == 0 && !servicing) {
            return;
        }
        Direction way = first.distance(rate, world.getTps()) > 0 ? axis : axis.opposite();
        // Leading cars leave first. A moved car is never picked up again on this pass.
        for (int i = 0; i < track.size(); i++) {
            long pos = track.getLong(way == axis ? track.size() - 1 - i : i);
            LinearDrive drive = LinearDrive.at(world, pos);
            int active = drive.servicing;
            if (step == 0 && active == 0) {
                continue;
            }
            drive.servicing = 0;
            drive.status = "Screw turning " + way;
            boolean moved = false, blocked = false;
            for (Direction side : Direction.ALL) {
                int bit = 1 << side.ordinal();
                if (side.axis() == axis.axis() || step == 0 && (active & bit) == 0) {
                    continue;
                }
                long car = BlockPos.offset(pos, side);
                if (!rides(world, car, side) || claimed.contains(car)) {
                    continue;
                }
                if (MobileWorkshop.CAR.equals(id(world, car))) {
                    long[] group = MotionGroup.workshop(world, car, pos);
                    if (group.length == 0 || !supported(world, group, way, i == 0)) {
                        drive.status = "Check load, anchors and track";
                        continue;
                    }
                    var result = WorkshopStep.run(world, group, way, claimed, i == 0, step != 0);
                    drive.status = result.status();
                    if (result.servicing()) {
                        drive.servicing |= bit;
                    }
                    moved |= result.moved();
                    continue;
                }
                if (step == 0) {
                    continue;
                }
                if (i == 0) {
                    drive.status = "End of track";
                    continue;
                }
                long[] load = MotionGroup.discover(world, car, pos);
                if (load.length == 0 || !supported(world, load, way, false) || !MotionGroup.move(world, load, way, claimed)) {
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

    private static boolean supported(World world, long[] load, Direction way, boolean stopped) {
        for (long part : load) {
            String name = id(world, part);
            if (MobileWorkshop.CAR.equals(name) && part != load[0]) {
                return false;
            }
            if (CARRIAGE.equals(name) || MobileWorkshop.CAR.equals(name)) {
                Direction side = facing(world, part);
                long socket = BlockPos.offset(part, side.opposite());
                if (side.axis() == way.axis() || !shaft(world, socket, way) || !stopped && !shaft(world, BlockPos.offset(socket, way), way)) {
                    return false;
                }
            }
        }
        return true;
    }
}
