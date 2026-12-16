package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Wagon.HALF;

/** Continuous clearance for a body on the same curves and straight joints as its displayed wagon. */
final class WagonClearance {
    private WagonClearance() {}

    /** Preflight the entire move from centre to centre. Recheck approaching obstacles during travel. */
    static boolean clear(Train train, @Nullable Direction nextExit) {
        var head = train.head();
        var tail = train.tail();
        // A freshly coupled trailer may have no boost of its own. Both move by the lead's step.
        int step = train.pace();
        return route(train, head, nextExit, step)
            && (tail == null || route(train, tail, nextExit == null ? null : head.wagon().out, step));
    }

    private static boolean route(Train train, Train.Car car, @Nullable Direction nextExit, int step) {
        var world = train.world();
        var w = car.wagon();
        var sweep = RailRiders.withSeats(world, w);
        if (sweep != null && sweep.standing != 0) return false;
        // A walker on the trailer must not get clearance through the leading car on a bend.
        var contacts = new RailContacts(train, car);
        if (sweep == null && contacts.empty()) return true;
        var cells = new LongOpenHashSet();
        int end = w.phase < 0 ? Math.min(0, w.phase + step) : w.phase == 0 ? HALF : Math.min(HALF, w.phase + step);
        if (!span(cells, sweep, car.pos(), w.in, w.out, w.phase, end, contacts)) return false;
        if (end == HALF && nextExit != null) {
            long next = offset(car.pos(), w.out);
            if (x(next) - x(car.pos()) != w.out.dx || z(next) - z(car.pos()) != w.out.dz
                || !span(cells, sweep, next, w.out.opposite(), nextExit, -HALF, 0, contacts)) return false;
        }
        if (cells.isEmpty()) return true;
        long lead = train.head().pos();
        if (Railways.intersects(world, lead, train.tail() == null ? lead : train.tail().pos(), cells)) return false;
        var networks = KineticNetworks.of(world);
        var walkers = contacts.walkers();
        for (long cell : cells) {
            if (networks.isSwept(x(cell), y(cell), z(cell))) return false;
            boolean clear = walkers.isEmpty() ? RailRiders.clear(train, cell)
                : RailSpace.clear(world, cell, train, null, walkers);
            if (!clear) return false;
        }
        return true;
    }

    static boolean intersects(World world, long pos, Wagon car, LongSet cells) {
        var sweep = RailRiders.withSeats(world, car);
        if (sweep == null) return false;
        var occupied = new LongOpenHashSet();
        if (!span(occupied, sweep, pos, car.in, car.out, car.phase, car.phase)) return true;
        for (long cell : occupied) if (cells.contains(cell)) return true;
        return false;
    }

    /** On straight track the swept volume is an axis-aligned box for each block. A bend needs
     * shorter arcs because an outside corner can sweep through cells neither endpoint occupies. */
    static boolean span(LongSet cells, WagonBody body, long pos, Direction in, Direction out, int start, int end) {
        return span(cells, body, pos, in, out, start, end, null);
    }

    private static boolean span(LongSet cells, @Nullable WagonBody body, long pos, Direction in, Direction out,
                                int start, int end, @Nullable RailContacts contacts) {
        boolean rotating = in.axis() != out.axis() && start != end;
        int steps = rotating ? 2 * (end - start) : 1;
        WagonPose a = WagonPose.at(pos, in, out, start);
        for (int i = 1; i <= steps; i++) {
            WagonPose b = WagonPose.at(pos, in, out, start + (end - start) * i / (double) steps);
            if (body != null && !sweep(cells, body, a, b, rotating)) return false;
            if (contacts != null && !contacts.sweep(cells, a, b, rotating)) return false;
            a = b;
        }
        return true;
    }

    /** Every corner lies within 4.04 blocks of the bend centre. Over half a phase (3.75 degrees)
     * the arc deviates from its chord by under .0022. Include that margin on all projection axes. */
    private static boolean sweep(LongSet cells, WagonBody body, WagonPose a, WagonPose b, boolean rotating) {
        Direction forward = body.forward();
        double cos = a.dx() * forward.dx + a.dz() * forward.dz;
        double sin = a.dx() * forward.dz - a.dz() * forward.dx;
        double startRadius = (Math.abs(a.dx()) + Math.abs(a.dz())) * .5;
        double endRadius = (Math.abs(b.dx()) + Math.abs(b.dz())) * .5;
        double margin = rotating ? .0022 : -1e-7; // Touching an adjacent cell flush is clear.
        double startLimit = startRadius + .5 + margin;
        double endLimit = startRadius + margin + .5 * (Math.abs(a.dx() * b.dx() + a.dz() * b.dz())
            + Math.abs(a.dx() * b.dz() - a.dz() * b.dx()));
        for (var part : body.parts()) {
            var from = a.center(part.dx(), part.dy(), part.dz(), forward);
            var to = b.center(part.dx(), part.dy(), part.dz(), forward);
            int lowX = (int) Math.floor(Math.min(from.x - startRadius, to.x - endRadius) - margin);
            int lowZ = (int) Math.floor(Math.min(from.z - startRadius, to.z - endRadius) - margin);
            int highX = (int) Math.floor(Math.max(from.x + startRadius, to.x + endRadius) + margin);
            int highZ = (int) Math.floor(Math.max(from.z + startRadius, to.z + endRadius) + margin);
            int y = (int) Math.floor(from.y);
            for (int x = lowX; x <= highX; x++) {
                for (int z = lowZ; z <= highZ; z++) {
                    // The two body axes eliminate empty corners of the world-aligned bounds.
                    double ux = x + .5 - from.x, uz = z + .5 - from.z;
                    double vx = x + .5 - to.x, vz = z + .5 - to.z;
                    if (outside(ux * cos - uz * sin, vx * cos - vz * sin, startLimit, endLimit)
                            || outside(uz * cos + ux * sin, vz * cos + vx * sin, startLimit, endLimit)) continue;
                    long cell = pack(x, y, z);
                    if (x(cell) != x || y(cell) != y || z(cell) != z) return false;
                    cells.add(cell);
                }
            }
        }
        return true;
    }

    private static boolean outside(double start, double end, double startLimit, double endLimit) {
        return start > startLimit && end > endLimit || start < -startLimit && end < -endLimit;
    }
}
