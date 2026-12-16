package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongSet;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** A single telescoping drive. The rear rack sets piston travel. A rope winds without a rack. */
record Stroke(World world, long base, String name, LinearDrive drive, Direction face) {
    static void tick(World world, long base, String name, LinearDrive drive, LongSet claimed) {
        new Stroke(world, base, name, drive, travel(world, base, name)).tick(claimed);
    }

    static int range(World world, long base, String name, LinearDrive drive) {
        if (PULLEY.equals(name)) {
            return drive.limit;
        }
        return Math.min(drive.limit, drive.length + poles(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)));
    }

    private void tick(LongSet claimed) {
        if (drive.tripped) {
            drive.status = "Safety stop · wrench to reset";
            return;
        }
        float speed = rpm(world, base);
        boolean paused = signal(world, base);
        // Check the entire line before a move, even if only the middle crosses a chunk boundary.
        if (!intact()) {
            return;
        }
        if (!PULLEY.equals(name)) {
            PistonRack.tick(this, paused, speed, claimed);
            return;
        }
        if (paused || speed == 0) {
            drive.status = paused ? "Signal brake" : "Stopped";
            return;
        }
        boolean outward = (speed > 0) != drive.reverse;
        if (!outward && drive.length == 0) {
            drive.status = "Home";
            return;
        }
        if (outward && drive.length >= drive.limit) {
            drive.status = "Travel limit";
            return;
        }
        int step = drive.advance(speed, world.getTps());
        changed(world, base);
        if (step == 0) {
            return;
        }
        boolean moved = step > 0 ? extend(claimed, false) : retract(claimed, false);
        if (moved) {
            drive.length += step;
            if (drive.length == 0) {
                drive.release = false;
            }
            drive.status = step > 0 ? "Lowering" : "Hoisting";
            sound(world, offset(base, face, drive.length));
        }
    }

    private boolean intact() {
        for (int i = 1; i <= drive.length; i++) {
            long pos = offset(base, face, i);
            if (!loaded(world, pos)) {
                return stop("Waiting for the full line to load");
            }
            String expected = section(name, i == drive.length);
            if (!LinearPart.matches(world, pos, base, i, expected, face)) {
                if (expected.equals(id(world, pos)) && LinearPart.at(world, pos) == null) {
                    return stop("Waiting for the full line to load");
                }
                // Only owned generated parts are cleared by the orphan pass. Never replace a player's block.
                PistonRack.refund(world, base, drive);
                drive.length = 0;
                drive.travel = 0;
                drive.tripped = true;
                drive.loaded = false;
                drive.release = false;
                changed(world, base);
                return stop("Safety stop · wrench to reset");
            }
        }
        return true;
    }

    private boolean stop(String reason) {
        drive.status = reason;
        return false;
    }

    private boolean blockedPart(long section) {
        return BlockMotion.occupied(world, section) || MotionGroup.glued(world, section);
    }

    boolean extend(LongSet claimed, boolean preview) {
        int n = drive.length;
        long next = offset(base, face, n + 1);
        if (!loaded(world, next) || claimed.contains(next) || MotionGroup.swept(world, next) || BlockMotion.occupied(world, next)
            || n > 0 && blockedPart(offset(base, face, n))) {
            return stop("Path obstructed or unloaded");
        }
        boolean rope = PULLEY.equals(name);
        boolean cargo = !empty(world, next);
        long[] payload = null;
        if (cargo) {
            if (rope && n > 0 && !drive.loaded) {
                return stop("Landed · reverse to lift glued loads, chassis or adhesive");
            }
            payload = rope ? MotionGroup.discover(world, next, offset(base, face, n)) : MotionGroup.push(world, next, face);
            if (payload.length == 0) {
                return stop("Load fixed, too large or unloaded");
            }
        } else if (!BlockMotion.clear(world, next)) {
            return stop("Path obstructed");
        }
        if (preview) {
            return payload == null || MotionGroup.canMove(world, payload, face, next, claimed) || stop("Load blocked");
        }
        if (payload != null && !MotionGroup.move(world, payload, face, claimed)) {
            return stop("Load blocked");
        }
        String head = section(name, true), stem = section(name, false);
        // Fit the new head last. Removing it on rollback would notify the replacement
        // listener at the payload's original position while the bonds are still there.
        boolean fitted = n == 0 || LinearPart.write(world, base, face, n, head, stem);
        if (!fitted || !LinearPart.write(world, base, face, n + 1, null, head)) {
            if (fitted && n > 0) {
                LinearPart.write(world, base, face, n, stem, head);
            }
            if (payload != null && !MotionGroup.rollback(world, payload, face)) {
                // The cargo landed but the arm could not follow. Persist the stop even at zero travel.
                drive.tripped = true;
                changed(world, base);
            }
            return stop("Head obstructed");
        }
        if (payload != null) {
            MotionGroup.commit(world, payload, face);
        }
        claimed.add(next);
        drive.loaded = cargo && !PISTON.equals(name);
        return true;
    }

    boolean retract(LongSet claimed, boolean preview) {
        int n = drive.length;
        long tip = offset(base, face, n);
        long front = BlockPos.offset(tip, face);
        boolean rope = PULLEY.equals(name);
        if (blockedPart(tip) || n > 1 && blockedPart(offset(base, face, n - 1))) {
            return stop("Head obstructed");
        }
        if (!drive.release && !PISTON.equals(name) && inBounds(world, front) && !loaded(world, front)) {
            return stop("Waiting for the load to come into view");
        }
        // An empty line landing on the floor only catches a marked pickup. It cannot mine the floor.
        boolean pickup = !drive.release && (STICKY.equals(name) || rope && (drive.loaded || pickup(front)));
        long[] payload = null;
        if (pickup && inBounds(world, front) && !empty(world, front)) {
            payload = MotionGroup.discover(world, front, tip);
            if (payload.length == 0 || !MotionGroup.canMove(world, payload, face.opposite(), tip, claimed)) {
                return stop("Load fixed, too large or obstructed");
            }
        }
        String head = section(name, true), stem = section(name, false);
        if (claimed.contains(tip)) {
            return stop("Head obstructed");
        }
        if (preview) {
            return true;
        }
        if (!LinearPart.write(world, base, face, n, head, null)) {
            return stop("Head obstructed");
        }
        boolean fitted = n == 1 || LinearPart.write(world, base, face, n - 1, stem, head);
        if (!fitted || payload != null && !MotionGroup.move(world, payload, face.opposite(), claimed)) {
            if (fitted && n > 1) {
                LinearPart.write(world, base, face, n - 1, head, stem);
            }
            LinearPart.write(world, base, face, n, null, head);
            return stop("Load blocked");
        }
        if (payload != null) {
            MotionGroup.commit(world, payload, face.opposite());
        }
        claimed.add(tip);
        drive.loaded = payload != null && n > 1;
        return true;
    }

    private boolean pickup(long pos) {
        String block = id(world, pos);
        return CHASSIS.equals(block) || RADIAL.equals(block) || ADHESIVE.equals(block)
            || inBounds(world, pos) && MotionGroup.glued(world, pos);
    }
}
