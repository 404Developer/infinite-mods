package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Map;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** A second drive travels as a complete stationary mechanism, then runs on its new power connection. */
final class NestedDrive {
    private NestedDrive() {}

    static void setup() {
        for (String id : List.of(PISTON, STICKY, PULLEY)) BlockMotion.registerFitting(id, NestedDrive::capture);
        for (String id : List.of(HEAD, STICKY_HEAD, ROD, ROPE, HOOK)) BlockMotion.registerFitting(id, NestedDrive::part);
        BlockMotion.registerFitting(POLE, (world, from) -> {
            LinearPart pole = LinearPart.at(world, from);
            if (pole == null || pole.index != 0) return null;
            return (where, to) -> POLE.equals(id(where, to)) && LinearPart.at(where, to) != null;
        });
    }

    private static boolean settled(LinearDrive drive) {
        return drive != null && !drive.tripped && drive.travel == 0 && drive.cargo == null
            && drive.resumeLoad == 0 && drive.servicing == 0 && !drive.waitingForMasks;
    }

    /** Follow the owned arm and attached load. Never pull a block into a free hook in transit. */
    static boolean collect(World world, long from, String name, LongPredicate include) {
        var drive = LinearDrive.at(world, from);
        if (!settled(drive)) return AssemblyIssue.fail(world, from, "Stop the nested drive on a full block");
        Direction face = travel(world, from, name);
        int rear = PULLEY.equals(name) ? 0 : PistonRack.count(world, from, face.opposite());
        for (int i = 1; i <= rear; i++) if (!include.test(offset(from, face.opposite(), i))) return false;
        for (int i = 1; i <= drive.length; i++) {
            long at = offset(from, face, i);
            if (!LinearPart.matches(world, at, from, i, section(name, i == drive.length), face))
                return AssemblyIssue.fail(world, at, "Incomplete nested drive");
            if (!include.test(at)) return false;
        }
        if (PISTON.equals(name) || drive.release || drive.placed()) return true;
        if (drive.length != 0 && !drive.loaded && !drive.caught) return true;
        long load = offset(from, face, drive.length + 1);
        if (!loaded(world, load)) return AssemblyIssue.fail(world, load, "Load unloaded");
        return empty(world, load) || BlockMotion.path(world, load) || include.test(load);
    }

    @Nullable private static BlockMotion.Settings capture(World world, long from) {
        var drive = LinearDrive.at(world, from);
        if (!settled(drive)) return null;
        String name = id(world, from);
        Direction face = travel(world, from, name);
        int rear = PULLEY.equals(name) ? 0 : PistonRack.count(world, from, face.opposite());
        for (int i = 1; i <= drive.length; i++) {
            if (!LinearPart.matches(world, offset(from, face, i), from, i, section(name, i == drive.length), face))
                return null;
        }
        return new Body(from, name, face, rear, drive.clone());
    }

    private record Body(long from, String name, Direction face, int rear, LinearDrive saved) implements BlockMotion.Settings {
        @Override public boolean canMove(Map<Long, Long> destinations) {
            for (int i = -rear; i <= saved.length; i++) {
                if (!destinations.containsKey(offset(from, face, i))) return false;
            }
            return true;
        }

        @Override public boolean restoreMoved(World world, long to, Map<Long, Long> destinations) {
            Direction next = travel(world, to, name);
            for (int i = -rear; i <= saved.length; i++) {
                if (destinations.get(offset(from, face, i)) != offset(to, next, i)) return false;
            }
            return restore(world, to);
        }

        @Override public boolean restore(World world, long to) {
            LinearDrive next = LinearDrive.at(world, to);
            if (next == null || !name.equals(id(world, to))) return false;
            saved.copyTo(next);
            next.rackFace = travel(world, to, name).ordinal();
            next.issue = null;
            next.path = null;
            next.dismantled = false;
            changed(world, to);
            return true;
        }
    }

    @Nullable private static BlockMotion.Settings part(World world, long from) {
        LinearPart part = LinearPart.at(world, from);
        if (part == null || part.index <= 0) return null;
        var drive = LinearDrive.at(world, part.owner);
        String name = id(world, part.owner);
        if (!isActuator(name) || !settled(drive) || part.index > drive.length
            || offset(part.owner, travel(world, part.owner, name), part.index) != from) return null;
        return new Section(part.owner, part.index);
    }

    private record Section(long owner, int index) implements BlockMotion.Settings {
        @Override public boolean canMove(Map<Long, Long> destinations) {
            return destinations.containsKey(owner);
        }

        @Override public boolean restoreMoved(World world, long to, Map<Long, Long> destinations) {
            return set(world, to, destinations.get(owner));
        }

        @Override public boolean restore(World world, long to) {
            return set(world, to, owner);
        }

        private boolean set(World world, long to, long base) {
            var part = LinearPart.at(world, to);
            if (part == null || !isPart(id(world, to)) || offset(base, facing(world, to), index) != to) return false;
            part.owner = base;
            part.index = index;
            changed(world, to);
            return true;
        }
    }
}
