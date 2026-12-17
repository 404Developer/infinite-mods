package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import it.unimi.dsi.fastutil.longs.LongSet;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** A single telescoping drive. The rear rack sets piston travel. A rope winds without a rack. */
record Stroke(World world, long base, String name, LinearDrive drive, Direction face, @Nullable SharedHoist team) {
    private static final double EPSILON = 1e-9;

    static void tick(World world, long base, String name, LinearDrive drive, LongSet claimed, LongSet drums) {
        drive.drums = 1;
        var team = PULLEY.equals(name) ? SharedHoist.find(world, base, drive, drums) : null;
        var line = new Stroke(world, base, name, drive, travel(world, base, name), team);
        line.tick(claimed);
        if (team != null && !drive.tripped) team.finish(line);
    }

    private LongSet tips() {
        return team == null ? LongSet.of() : team.tips;
    }

    /** Breaking a suspended block must not make the hook lift an unrelated replacement. */
    static void detached(World world, long pos) {
        long hook = BlockPos.offset(pos, Direction.UP);
        if (!HOOK.equals(id(world, hook))) return;
        LinearPart part = LinearPart.at(world, hook);
        if (part == null || part.index <= 0 || !PULLEY.equals(id(world, part.owner))
                || offset(part.owner, Direction.DOWN, part.index) != hook) return;
        LinearDrive drive = LinearDrive.at(world, part.owner);
        if (drive != null && (drive.loaded || drive.caught) && drive.length == part.index) {
            drive.loaded = false;
            drive.caught = false;
            drive.workStop = false;
            drive.cargo = null;
            drive.resumeLoad = 0;
            drive.travel = 0;
            changed(world, part.owner);
        }
    }

    static int range(World world, long base, String name, LinearDrive drive) {
        if (PULLEY.equals(name)) {
            return Math.min(BlockPos.y(base), drive.stop(name));
        }
        return Math.min(drive.stop(name), drive.length + poles(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)));
    }

    private void tick(LongSet claimed) {
        // Even an immediate restart after dismantling is a new line. Retire the old one
        // on the world tick, outside the interaction's entity command buffer.
        if (drive.dismantled) PistonDisplays.release(world, base);
        if (drive.tripped) {
            drive.status = "Safety stop · wrench to reset";
            return;
        }
        // Check the entire line before a move, even if only the middle crosses a chunk boundary.
        drive.issue = null;
        if (!intact()) {
            drive.resumeLoad = drive.movingLoad();
            drive.cargo = null;
            return;
        }
        if (team != null && !team.ready(this, claimed)) return;
        if (drive.resumeLoad != 0 && !resume()) return;
        if (drive.cargo != null && !drive.cargo.intact(world, face, offset(base, face, drive.length), claimed, tips())) {
            settle("Load changed · checking attachments");
            return;
        }
        if (MotionControl.brakes(world, base) || team != null && team.braked() || drive.cargo != null && drive.cargo.stopped(world)) {
            park(claimed);
            return;
        }
        drive.dismantled = false;
        float speed = rpm(world, base);
        boolean paused = signal(world, base) || team != null && team.paused();
        double rate = team == null ? drive.distance(speed, world.getTps()) : team.rate();
        int direction = paused ? 0 : (int) Math.signum(rate);
        if (drive.placed()) {
            if (drive.placed == direction) {
                drive.status = "Placed · reverse or restart the shaft";
                return;
            }
            drive.placed = LinearDrive.FREE;
            changed(world, base);
        }
        // A signal holds the exact angle. Loss of shaft power settles a selected landing.
        if (!paused && direction == 0 && drive.canPlace()) {
            park(claimed);
            return;
        }
        drive.atLimit = false;
        double before = drive.position();
        if (!PULLEY.equals(name)) {
            AssemblyIssue.watching(drive).run(() -> PistonRack.tick(this, paused, speed, claimed));
        } else {
            if (paused || rate == 0) {
                drive.status = paused ? "Signal brake" : "Stopped";
            } else {
                AssemblyIssue.watching(drive).run(() -> wind(rate, claimed));
            }
            boolean moved = before != drive.position();
            if (moved) changed(world, base);
            if (drive.travel != 0 || moved && drive.length > 0 && drive.length < range(world, base, name, drive)) {
                PistonDisplays.cable(world, base, drive);
            }
        }
        if (drive.travel == 0 && drive.canPlace() && !drive.tripped && !paused
                && (drive.atLimit && !drive.workStop || drive.issue != null && drive.issue.obstruction())) {
            place(direction);
            return;
        }
        if (drive.travel == 0 && !PistonDisplays.moving(world, base)) {
            hold(claimed);
        } else if (drive.cargo != null && drive.travel <= 0) {
            drive.cargo.show(world, face, drive.travel, claimed);
        } else if (drive.cargo != null) {
            drive.cargo.reveal(world);
            drive.cargo = null;
        }
    }

    /** Leave the real, editable blocks on the grid. A constant drive cannot reassemble a jam every tick. */
    private void place(int direction) {
        if (drive.cargo != null) drive.cargo.reveal(world);
        drive.cargo = null;
        drive.resumeLoad = 0;
        drive.placed = direction;
        drive.status = "Placed · reverse or restart the shaft";
        PistonDisplays.release(world, base);
        changed(world, base);
    }

    private void settle(String status) {
        if (drive.travel != 0) {
            drive.travel = 0;
            changed(world, base);
        }
        drive.cargo = null;
        drive.status = status;
    }

    /** Never serialize blocks or inventory twice. Restore a partial stroke from its actual load. */
    private boolean resume() {
        boolean row = drive.resumeLoad == 2 && !PULLEY.equals(name);
        long front = offset(base, face, drive.length + 1);
        if (drive.travel < 0 && drive.length > 0) {
            if (!loaded(world, front)) return stop("Waiting for the load to come into view");
            // A drive component can reload while its line is still visible. Reuse only
            // its own masks. The real blocks and glue still decide the full membership.
            StrokeLoad previous = PistonDisplays.previous(world, base);
            if (previous != null && !previous.rootedAt(front)) previous = null;
            long[] cells = MotionGroup.stroke(world, front, face, row, previous);
            if (cells.length == 0 && !drive.waitingForMasks) {
                // Restored hardware may still be marked Sliding until this tick's recovery pass.
                drive.waitingForMasks = true;
                return stop("Checking the saved load");
            }
            if (cells.length == 0 || previous != null && !previous.same(cells)) {
                settle("Load changed · checking attachments");
            } else {
                drive.cargo = new StrokeLoad(world, cells, cells, row);
            }
        }
        drive.waitingForMasks = false;
        drive.resumeLoad = 0;
        return true;
    }

    /** A manual stop releases the real build for edits. A signal brake instead holds its exact fraction. */
    private void park(LongSet claimed) {
        drive.status = MotionControl.STOP;
        if (drive.travel != 0) {
            PistonRack.approachRest(drive, 1.0 / 6);
            changed(world, base);
        }
        if (drive.travel == 0) {
            if (!drive.dismantled && !drive.canPlace()) hold(claimed);
            else if (!drive.dismantled && (!drive.placed() || drive.placed != 0)) place(0);
            return;
        }
        if (PULLEY.equals(name)) {
            PistonDisplays.cable(world, base, drive);
        } else {
            int rear = PistonRack.count(world, base, face.opposite());
            PistonDisplays.show(world, base, face, drive, rear, STICKY.equals(name));
        }
        if (drive.cargo != null) drive.cargo.show(world, face, drive.travel, claimed);
    }

    /**
     * Keep the physical parts and the same pictures at their exact stop. The stationary rig
     * is a visual attachment only. No old list of cargo can authorize the next move or job.
     */
    private void hold(LongSet claimed) {
        boolean fitted = MotionControl.fitted(world, base) || PistonDisplays.viewed(world, base);
        StrokeLoad arrival = drive.cargo;
        drive.cargo = null;
        if (arrival != null) {
            // On the final return the real cells just moved into the old tip. Reuse the
            // source mapping from that commit, including adjacent identical containers.
            fitted |= arrival.fitted();
            if (fitted && !drive.release) arrival.hold(world, face);
            else arrival.reveal(world);
        } else if (!drive.release && (!PULLEY.equals(name) || drive.length == 0 || drive.loaded)) {
            long tip = offset(base, face, drive.length);
            long front = BlockPos.offset(tip, face);
            if (loaded(world, front) && !empty(world, front) && !claimed.contains(front)
                    && (fitted || MobileWorkshop.mounted(id(world, front)) || MotionGroup.glued(world, front))) {
                // Never pre-fit a loose push row, a neighbouring controller or another arm.
                long[] load = MotionGroup.stroke(world, front, face, false, null);
                if (load.length > 0 && (fitted || GantryDisplays.keepRig(world, load))
                        && MotionGroup.singleCarrier(world, load, tip, tips())) {
                    boolean free = true;
                    for (long cell : load) {
                        if (claimed.contains(cell)) {
                            free = false;
                            break;
                        }
                    }
                    if (free) {
                        GantryDisplays.hold(world, load, load, face);
                        fitted = true;
                    }
                }
            }
        }
        if (fitted) PistonDisplays.hold(world, base, face, drive, name);
    }

    private boolean limit(boolean outward) {
        if (team != null) return team.limit(outward, drive.length);
        return outward ? drive.length >= range(world, base, name, drive) : drive.length == 0;
    }

    /** The drum winds at the same pitch as a piston. Reversing unwinds the visible fraction first. */
    private void wind(double rate, LongSet claimed) {
        double delta = drive.travel + rate;
        if (Math.abs(delta) < EPSILON) delta = 0;
        boolean outward = rate > 0;
        drive.status = outward ? "Lowering" : "Hoisting";
        if (delta * rate <= 0) {
            drive.travel = delta;
            return;
        }
        if (limit(outward)) {
            drive.status = outward ? "Travel limit" : "Home";
            drive.travel = 0;
            atLimit(claimed, outward);
            return;
        }
        boolean ready = outward ? extend(claimed, true) : retract(claimed, true);
        if (!ready) {
            PistonRack.approachRest(drive, rate);
            return;
        }
        boolean pushing = outward && payload(offset(base, face, drive.length + 1));
        if (pushing || Math.abs(delta) >= 1 - EPSILON) {
            if (!(outward ? extend(claimed, false) : retract(claimed, false))) {
                PistonRack.approachRest(drive, rate);
                return;
            }
            int step = outward ? 1 : -1;
            drive.length += step;
            if (drive.length == 0) drive.release = false;
            delta -= step;
            if (Math.abs(delta) < EPSILON || delta < 0 && limit(false) || delta > 0 && limit(true)) delta = 0;
            sound(world, offset(base, face, drive.length));
        }
        drive.travel = delta;
    }

    boolean intact() {
        for (int i = 1; i <= drive.length; i++) {
            long pos = offset(base, face, i);
            if (!loaded(world, pos)) {
                AssemblyIssue.report(drive, world, pos, "Section unloaded");
                return stop("Waiting for the full line to load");
            }
            String expected = section(name, i == drive.length);
            if (!LinearPart.matches(world, pos, base, i, expected, face)) {
                if (expected.equals(id(world, pos)) && LinearPart.at(world, pos) == null) {
                    return stop("Waiting for the full line to load");
                }
                AssemblyIssue.report(drive, world, pos, "Missing or changed section");
                // Only owned generated parts are cleared by the orphan pass. Never replace a player's block.
                PistonRack.refund(world, base, drive);
                drive.length = 0;
                drive.travel = 0;
                drive.tripped = true;
                drive.loaded = false;
                drive.caught = false;
                drive.workStop = false;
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

    boolean blockedPart(long section) {
        return BlockMotion.occupied(world, section) || MotionGroup.glued(world, section);
    }

    /** Visit the last side-facing station once, without advancing the arm past its stop. */
    void atLimit(LongSet claimed, boolean outward) {
        drive.atLimit = true;
        if (!drive.workStop || drive.travel != 0 || drive.release) return;
        long tip = offset(base, face, drive.length);
        long front = BlockPos.offset(tip, face);
        if (!loaded(world, front) || claimed.contains(tip) || drive.length > 0 && blockedPart(tip)) return;
        if (!empty(world, front)) {
            long[] cells = MotionGroup.stroke(world, front, face, false, drive.cargo);
            if (cells.length == 0 || paused(world, cells)) return;
            if (!visit(cells, outward ? face : face.opposite(), tip, claimed, true)) return;
        }
        drive.workStop = false;
        changed(world, base);
    }

    /** Service at a real stop, once per visit. A retreating cap can vacate its own cell. */
    private boolean visit(long[] cells, Direction way, long tip, LongSet claimed, boolean end) {
        if (!MotionGroup.tools(world, cells)) return true;
        if (!MotionGroup.singleCarrier(world, cells, tip, tips())) return stop("Use one carrier per working assembly");
        if (!end && way != face && drive.cargo != null && drive.cargo.pulling) {
            return drive.cargo.same(cells) || stop("Load changed · checking attachments");
        }
        var result = WorkshopStep.prepare(world, cells, way, claimed, end, true, way == face ? cells[0] : tip,
            way == face ? LongSet.of() : tips(),
            Math.abs(team == null ? drive.distance(rpm(world, base), world.getTps()) : team.rate()) * world.getTps());
        if (result.ready() || result.finished()) return true;
        return stop(result.status());
    }

    private void landed(long[] cells, Direction way, boolean pushing) {
        long[] to = MotionGroup.commit(world, cells, way);
        drive.workStop = MotionGroup.tools(world, to);
        if (drive.workStop) {
            WorkshopStep.arrived(world, to);
        }
        drive.cargo = new StrokeLoad(world, cells, to, pushing);
    }

    boolean payload(long cell) {
        return !empty(world, cell) && (!BlockMotion.path(world, cell) || MotionGroup.glued(world, cell));
    }

    boolean extend(LongSet claimed, boolean preview) {
        int n = drive.length;
        long next = offset(base, face, n + 1);
        if (n > 0 && blockedPart(offset(base, face, n))) {
            AssemblyIssue.fail(world, offset(base, face, n), "Head obstructed");
            return stop("Head obstructed");
        }
        if (!loaded(world, next) || claimed.contains(next) || MotionGroup.swept(world, next) || BlockMotion.occupied(world, next)) {
            AssemblyIssue.fail(world, next, loaded(world, next) && BlockMotion.occupied(world, next) ? "Someone in the way" : "Path obstructed");
            return stop("Path obstructed or unloaded");
        }
        boolean rope = PULLEY.equals(name);
        boolean cargo = payload(next);
        long[] payload = null;
        if (cargo) {
            if (rope && n > 0 && !drive.loaded) {
                return stop(drive.caught || pickup(next) ? "Landed · reverse to lift" : "Landed · free hook");
            }
            payload = MotionGroup.stroke(world, next, face, !rope, drive.cargo);
            if (payload.length == 0) {
                return stop("Load fixed, too large or unloaded");
            }
            if (paused(world, payload)) return stop(MotionControl.STOP);
            if (preview && !visit(payload, face, offset(base, face, n), claimed, false)) return false;
        } else if (!BlockMotion.path(world, next)) {
            AssemblyIssue.fail(world, next, "Path obstructed");
            return stop("Path obstructed");
        }
        if (preview) {
            return payload == null || MotionGroup.canMove(world, payload, face, next, claimed) || stop("Load blocked");
        }
        if (payload != null && !MotionGroup.move(world, payload, face, claimed)) {
            return stop("Load blocked");
        }
        // Fit the new heads only after the payload has vacated every attachment cell.
        if (!shiftAll(n, 1)) {
            if (payload != null && !MotionGroup.rollback(world, payload, face)) {
                // The cargo landed but the arm could not follow. Persist the stop even at zero travel.
                drive.tripped = true;
                changed(world, base);
            }
            return stop("Head obstructed");
        }
        if (payload == null) {
            drive.cargo = null;
            drive.workStop = false;
        } else landed(payload, face, !rope);
        claimed.add(next);
        drive.loaded = cargo && !PISTON.equals(name);
        // Only the act of descending can latch a loose block. A replacement under
        // a stationary or broken hook must never be collected on the way back.
        long below = BlockPos.offset(next, face);
        drive.caught = rope && !cargo && KineticSettings.current().pulleyPickup()
            && loaded(world, below) && payload(below) && BlockMotion.carryable(world, below);
        return true;
    }

    boolean retract(LongSet claimed, boolean preview) {
        int n = drive.length;
        long tip = offset(base, face, n);
        long front = BlockPos.offset(tip, face);
        boolean rope = PULLEY.equals(name);
        if (claimed.contains(tip) || blockedPart(tip) || n > 1 && blockedPart(offset(base, face, n - 1))) {
            AssemblyIssue.fail(world, claimed.contains(tip) || blockedPart(tip) ? tip : offset(base, face, n - 1), "Head obstructed");
            return stop("Head obstructed");
        }
        if (!drive.release && !PISTON.equals(name) && inBounds(world, front) && !loaded(world, front)) {
            return stop("Waiting for the load to come into view");
        }
        boolean pickup = !drive.release && (STICKY.equals(name) || rope && (drive.loaded
            || drive.caught && KineticSettings.current().pulleyPickup() || pickup(front)));
        long[] payload = null;
        if (pickup && inBounds(world, front) && payload(front)) {
            payload = MotionGroup.stroke(world, front, face, false, drive.cargo);
            if (paused(world, payload)) return stop(MotionControl.STOP);
            if (preview && !visit(payload, face.opposite(), tip, claimed, false)) return false;
            if (payload.length == 0 || !MotionGroup.canMove(world, payload, face.opposite(), tip, claimed, tips())) {
                return stop("Load fixed, too large or obstructed");
            }
        }
        if (preview) {
            if (payload == null) {
                drive.cargo = null;
            } else if (drive.cargo == null || !drive.cargo.pulling || !drive.cargo.same(payload)) {
                drive.cargo = new StrokeLoad(world, payload, payload, false);
            }
            return true;
        }
        if (!shiftAll(n, -1)) return stop("Head obstructed");
        if (payload != null && !MotionGroup.move(world, payload, face.opposite(), claimed)) {
            if (team != null) team.restore(this, -1);
            undoTip(n - 1, 1);
            return stop("Load blocked");
        }
        if (payload == null) {
            drive.cargo = null;
            drive.workStop = false;
        } else landed(payload, face.opposite(), false);
        claimed.add(tip);
        drive.loaded = payload != null && n > 1;
        drive.caught = false;
        return true;
    }

    private boolean shiftAll(int n, int step) {
        if (!shiftTip(n, step)) return false;
        if (team == null || team.shift(this, step)) return true;
        undoTip(n + step, -step);
        return false;
    }

    private void undoTip(int n, int step) {
        if (shiftTip(n, step)) return;
        drive.tripped = true;
        changed(world, base);
    }

    /** Change just this arm. The caller still owns the load, claims and saved distance. */
    boolean shiftTip(int n, int step) {
        String head = section(name, true), stem = section(name, false);
        if (step > 0) {
            if (n != 0 && !LinearPart.write(world, base, face, n, head, stem)) return false;
            if (LinearPart.write(world, base, face, n + 1, null, head)) return true;
            if (n != 0) LinearPart.write(world, base, face, n, stem, head);
        } else {
            if (n <= 0 || !LinearPart.write(world, base, face, n, head, null)) return false;
            if (n == 1 || LinearPart.write(world, base, face, n - 1, stem, head)) return true;
            LinearPart.write(world, base, face, n, null, head);
        }
        return false;
    }

    private boolean pickup(long pos) {
        String block = id(world, pos);
        return CHASSIS.equals(block) || RADIAL.equals(block) || ADHESIVE.equals(block) || MobileWorkshop.cargo(block)
            || inBounds(world, pos) && MotionGroup.glued(world, pos);
    }

    /** Release in place. Preflight the entire owned line and put back the removed end if any write fails. */
    static boolean dismantle(World world, long base, String name, LinearDrive drive) {
        Direction face = travel(world, base, name);
        for (int i = 1; i <= drive.length; i++) {
            long part = offset(base, face, i);
            if (!LinearPart.matches(world, part, base, i, section(name, i == drive.length), face)
                    || !PistonRack.loose(world, part) || MotionGroup.glued(world, part)) return false;
        }
        for (int i = drive.length; i >= 1; i--) {
            if (!LinearPart.write(world, base, face, i, section(name, i == drive.length), null)) {
                for (int j = i + 1; j <= drive.length; j++) {
                    LinearPart.write(world, base, face, j, null, section(name, j == drive.length));
                }
                return false;
            }
        }
        PistonRack.refund(world, base, drive);
        drive.cargo = null;
        drive.resumeLoad = 0;
        drive.waitingForMasks = false;
        drive.length = 0;
        drive.workStop = false;
        drive.travel = 0;
        drive.loaded = false;
        drive.caught = false;
        drive.release = false;
        drive.tripped = false;
        drive.dismantled = true;
        drive.placed = LinearDrive.FREE;
        drive.issue = null;
        drive.status = MotionControl.STOP;
        changed(world, base);
        return true;
    }
}
