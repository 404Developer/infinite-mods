package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/**
 * A load is translated just once. Its other drums move their own cable sections in
 * the same transaction. Rebuild membership from the physical mounts before each tick
 * so a split, a repair or a chunk reload never relies on a saved list of blocks.
 */
final class SharedHoist {
    final LongSet tips = new LongOpenHashSet();
    private final List<Stroke> others = new ArrayList<>();
    private final int before;
    private boolean braked;
    private boolean paused;
    private double rate;
    private int up;
    private int down;

    private SharedHoist(long tip, LinearDrive drive) {
        before = drive.length;
        tips.add(tip);
    }

    @Nullable
    static SharedHoist find(World world, long base, LinearDrive drive, LongSet handled) {
        long tip = offset(base, Direction.DOWN, drive.length);
        long root = BlockPos.offset(tip, Direction.DOWN);
        if (drive.tripped || !loaded(world, root) || empty(world, root)) return null;
        long[] cells = MotionGroup.stroke(world, root, Direction.DOWN, false, drive.cargo);
        if (cells.length < 2) return null;
        SharedHoist team = null;
        boolean released = drive.release;
        for (long cell : cells) {
            if (cell == root) continue;
            long end = BlockPos.offset(cell, Direction.UP);
            String name = id(world, end);
            long drum;
            if (PULLEY.equals(name)) {
                drum = end;
            } else if (HOOK.equals(name)) {
                var part = LinearPart.at(world, end);
                if (part == null || !PULLEY.equals(id(world, part.owner))) continue;
                drum = part.owner;
            } else continue;
            var other = LinearDrive.at(world, drum);
            if (other == null || offset(drum, Direction.DOWN, other.length) != end) continue;
            if (team == null) team = new SharedHoist(tip, drive);
            if (team.tips.add(end)) {
                team.others.add(new Stroke(world, drum, PULLEY, other, Direction.DOWN, null));
                released &= other.release;
            }
        }
        // Released lines are free to wind independently away from the cargo.
        if (released || team == null) return null;
        for (Stroke other : team.others) {
            if (!handled.add(other.base())) team.braked = true;
        }
        return team;
    }

    private static boolean available(World world, long base) {
        var node = KineticNetworks.of(world).node(BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        return node != null && switch (node.network().status()) {
            case IDLE, RUNNING -> true;
            default -> false;
        };
    }

    boolean ready(Stroke lead, LongSet claimed) {
        var drive = lead.drive();
        World world = lead.world();
        int tps = world.getTps();
        drive.drums = others.size() + 1;
        if (!available(world, lead.base())) return stop(lead, lead.base(), "Check pulley power");
        rate = drive.distance(rpm(world, lead.base()), tps);
        up = drive.length;
        down = Stroke.range(world, lead.base(), PULLEY, drive) - drive.length;
        for (var line : others) {
            var other = line.drive();
            other.drums = drive.drums;
            if (!other.tripped) other.issue = null;
            if (!available(world, line.base())) return stop(lead, line.base(), "Check pulley power");
            if (other.tripped || !line.intact()) return stop(lead, line.base(), "Check the other cable");
            if (other.stopMode != drive.stopMode) return stop(lead, line.base(), "Match the pulley stop modes");
            if (other.release != drive.release) return stop(lead, line.base(), "Set release on every hook");
            if (Math.abs(drive.travel - other.travel) > 1e-8) {
                // Independent hooks may have landed partway through different winding steps.
                drive.travel = 0;
                changed(world, lead.base());
                return stop(lead, line.base(), "Aligning hooks");
            }
            double speed = other.distance(rpm(world, line.base()), tps);
            if (rate == 0) rate = speed;
            if (speed != 0 && Math.abs(speed - rate) > 1e-8)
                return stop(lead, line.base(), "Match pulley speeds and directions");
            paused |= signal(world, line.base());
            braked |= MotionControl.brakes(world, line.base());
            up = Math.min(up, other.length);
            down = Math.min(down, Stroke.range(world, line.base(), PULLEY, other) - other.length);
            long tip = offset(line.base(), Direction.DOWN, other.length);
            if (other.length > 0 && (claimed.contains(tip) || line.blockedPart(tip))
                    || other.length > 1 && line.blockedPart(BlockPos.offset(tip, Direction.UP))) {
                return stop(lead, tip, "Other hook obstructed");
            }
        }
        if (rate > 0) {
            for (var line : others) {
                if (line.drive().length > 0 && !line.drive().loaded) {
                    drive.status = "Landed · reverse to lift";
                    return false;
                }
            }
        }
        return true;
    }

    private boolean stop(Stroke lead, long pos, String message) {
        lead.drive().status = message;
        AssemblyIssue.report(lead.drive(), lead.world(), pos, message);
        return false;
    }

    boolean paused() { return paused; }
    boolean braked() { return braked; }
    double rate() { return rate; }

    boolean limit(boolean outward, int length) {
        return outward ? length - before >= down : before - length >= up;
    }

    /** Undo in reverse order while the attachment cells are still vacant. */
    boolean shift(Stroke lead, int step) {
        int count = 0;
        for (var line : others) {
            if (!line.shiftTip(line.drive().length, step)) {
                restore(lead, count, step);
                return stop(lead, line.base(), "Other hook obstructed");
            }
            count++;
        }
        return true;
    }

    private void restore(Stroke lead, int count, int step) {
        for (int i = count - 1; i >= 0; i--) {
            Stroke line = others.get(i);
            if (!line.shiftTip(line.drive().length + step, -step)) {
                line.drive().tripped = true;
                lead.drive().tripped = true;
                changed(line.world(), line.base());
                changed(lead.world(), lead.base());
            }
        }
    }

    void restore(Stroke lead, int step) {
        restore(lead, others.size(), step);
    }

    void finish(Stroke lead) {
        var drive = lead.drive();
        World world = lead.world();
        int step = drive.length - before;
        for (var line : others) {
            var other = line.drive();
            if (other.tripped) continue;
            boolean dirty = step != 0 || other.travel != drive.travel || other.placed != drive.placed;
            other.placed = drive.placed;
            other.status = drive.status;
            other.issue = drive.issue;
            other.travel = drive.travel;
            other.resumeLoad = 0;
            other.cargo = null;
            if (step != 0) {
                other.length += step;
                other.loaded = other.length > 0;
                other.caught = false;
                other.workStop = drive.workStop;
                if (other.length == 0) other.release = false;
            }
            if (dirty) changed(world, line.base());
            if (other.placed()) {
                PistonDisplays.release(world, line.base());
            } else if (other.travel != 0 || PistonDisplays.moving(world, lead.base())) {
                PistonDisplays.cable(world, line.base(), other);
            } else if (PistonDisplays.viewed(world, line.base()) || MotionControl.fitted(world, line.base())) {
                PistonDisplays.hold(world, line.base(), Direction.DOWN, other, PULLEY);
            }
        }
    }
}
