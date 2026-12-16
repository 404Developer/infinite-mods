package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

/** Closing a hook draws the far train one cell toward the chosen socket. The parked formation
 * owns its final rails immediately, so an unload never saves a half-joined train. */
public final class CouplerTakeup {
    public static final int TICKS = 14;
    private static final long[] NONE = {};
    private static final Map<World, Yard> YARDS = Collections.synchronizedMap(new WeakHashMap<>());

    private CouplerTakeup() {}

    private static final class Yard {
        final List<Draw> draws = new ArrayList<>();
        final Map<Wagon, Draw> moving = new IdentityHashMap<>();

        void add(Draw draw) {
            draws.add(draw);
            for (var car : draw.path.arrived()) moving.put(car.wagon(), draw);
        }

        void remove(Draw draw) {
            draws.remove(draw);
            for (var car : draw.path.arrived()) moving.remove(car.wagon(), draw);
        }
    }

    private static final class Draw {
        final TakeupPath path;
        final long start;
        double rolled;

        Draw(TakeupPath path, long start) {
            this.path = path;
            this.start = start;
        }

        boolean engaged(long tick) {
            return tick - start < TICKS && path.anchor().wagon().parked && path.mate().wagon().parked
                && Train.same(path.anchor(), path.mate())
                && path.anchor().rail().car == path.anchor().wagon() && path.mate().rail().car == path.mate().wagon();
        }

        /** Rotate only wheels still present on this train. An unloaded copy resumes at its saved angle. */
        boolean advance(World world) {
            var pivot = path.anchor();
            if (Railways.at(world, pivot.pos()) != pivot.rail() || pivot.rail().car != pivot.wagon()) return false;
            for (var car : path.arrived()) {
                if (Railways.at(world, car.pos()) != car.rail() || car.rail().car != car.wagon()
                        || !Train.same(pivot, car) || !car.wagon().parked || car.wagon().phase != 0) return false;
            }
            double done = fraction(world.getTick() - start);
            for (var car : path.arrived()) {
                var wagon = car.wagon();
                if (wagon.spacer) continue;
                double radius = wagon.extended && car.rail().broad()
                    ? LongBogies.RADIUS : WagonPose.radius(car.rail().gauge());
                double travel = wagon.out == path.toward() ? done - rolled : rolled - done;
                wagon.wheel = (wagon.wheel - wagon.physicalSign() * travel / radius) % Math.TAU;
                if (done == 1) car.save(world);
            }
            rolled = done;
            return done < 1;
        }
    }

    /** Called inside the join transaction. Undo runs before any reversal is rolled back. */
    @Nullable
    static Runnable pull(Train moving, Direction toward) {
        var path = TakeupPath.plan(moving, toward);
        if (path == null) return null;
        World world = moving.world();
        var yard = YARDS.computeIfAbsent(world, ignored -> new Yard());
        var draw = new Draw(path, world.getTick());
        yard.add(draw);
        Runnable undo = () -> {
            if (!world.isInThread() || world.getTick() != draw.start || !yard.draws.contains(draw)
                    || Train.same(path.anchor(), path.mate()) || path.released().rail().occupied()) return;
            for (var car : path.arrived()) if (car.rail().car != car.wagon()) return;
            yard.remove(draw);
            if (yard.draws.isEmpty()) YARDS.remove(world);
            TakeupPath.move(world, path.mate(), moving.cars());
        };
        try {
            TakeupPath.move(world, path.released(), path.arrived());
            return undo;
        } catch (RuntimeException | Error failure) {
            undo.run();
            throw failure;
        }
    }

    static void tick(World world) {
        var yard = YARDS.get(world);
        if (yard == null) return;
        for (int i = yard.draws.size() - 1; i >= 0; i--) {
            var draw = yard.draws.get(i);
            if (!draw.advance(world)) yard.remove(draw);
        }
        if (yard.draws.isEmpty()) YARDS.remove(world);
    }

    /** Ease both ends of the pull. Chassis, contact surfaces, riders and wheels share this clock. */
    static double fraction(long elapsed) {
        double t = Math.clamp(elapsed, 0, TICKS) / (double) TICKS;
        return t * t * (3 - 2 * t);
    }

    static WagonPose pose(World world, long pos, Wagon wagon, WagonPose base) {
        var yard = YARDS.get(world);
        if (yard == null || !world.isInThread()) return base;
        var draw = yard.moving.get(wagon);
        if (draw == null || !draw.engaged(world.getTick())) return base;
        return TakeupPath.translate(base, draw.path.toward(), fraction(world.getTick() - draw.start) - 1);
    }

    static boolean active(Train train) {
        var yard = YARDS.get(train.world());
        if (yard == null) return false;
        for (var car : train.cars()) {
            var draw = yard.moving.get(car.wagon());
            if (draw != null && draw.engaged(train.world().getTick())) return true;
        }
        return false;
    }

    /** The trailing frame is still leaving this cell. Do not place or roll another train into it. */
    static boolean reserved(World world, long pos) {
        var yard = YARDS.get(world);
        if (yard == null) return false;
        for (var draw : yard.draws) {
            if (draw.path.released().pos() == pos && draw.engaged(world.getTick())) return true;
        }
        return false;
    }

    static boolean intersects(World world, LongSet own, LongSet cells) {
        var yard = YARDS.get(world);
        if (yard == null || cells.isEmpty()) return false;
        for (var draw : yard.draws) {
            if (own.contains(draw.path.mate().pos()) || !draw.engaged(world.getTick())) continue;
            for (long pos : cells) if (draw.path.swept().contains(pos)) return true;
        }
        return false;
    }

    /** Pairs of stationary socket and moving socket. Both use their final packed rail positions. */
    public static long[] pairs(World world) {
        var yard = YARDS.get(world);
        if (yard == null || !world.isInThread()) return NONE;
        var result = new long[yard.draws.size() * 2];
        int n = 0;
        for (var draw : yard.draws) {
            if (!draw.engaged(world.getTick())) continue;
            result[n++] = draw.path.anchor().pos();
            result[n++] = draw.path.mate().pos();
        }
        return n == result.length ? result : java.util.Arrays.copyOf(result, n);
    }

    /** Closure at either socket from zero to one. A resting link is fully closed. */
    public static double progress(World world, long pos) {
        var yard = YARDS.get(world);
        if (yard == null || !world.isInThread()) return 1;
        for (var draw : yard.draws) {
            if ((draw.path.anchor().pos() == pos || draw.path.mate().pos() == pos) && draw.engaged(world.getTick())) {
                return fraction(world.getTick() - draw.start);
            }
        }
        return 1;
    }
}
