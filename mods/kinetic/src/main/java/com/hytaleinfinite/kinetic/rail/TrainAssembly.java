package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Train.Car;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.rail.CartWorks.*;
import static com.hytaleinfinite.kinetic.rail.RollingCouplers.*;

/** The linked train shown when a builder opens Assembly. Never collect a neighbouring train by proximity. */
record TrainAssembly(List<Frame> frames, boolean lower) {
    private record Frame(Car car, @Nullable WagonBody body, int buddy, Direction facing) {
        Frame(Car car) { this(car, car.wagon().body, car.wagon().buddy, car.wagon().out); }
    }
    private record Pair(Car owner, Car second) {}

    record Result(int blocks, int bodies, List<String> problems) {
        static Result error(String problem) { return new Result(0, 0, List.of(problem)); }
    }

    @Nullable
    static TrainAssembly capture(World world, long pos) {
        Train train = RailDispatch.editable(world, pos);
        if (train == null || train.count() < 2) return null;
        var frames = train.cars().stream().map(Frame::new).toList();
        boolean mounted = frames.stream().allMatch(f -> f.car.wagon().spacer || f.body != null || f.buddy != 0);
        return new TrainAssembly(frames, mounted);
    }

    int count() {
        int size = 0;
        for (var frame : frames) if (!frame.car.wagon().spacer) size++;
        return size;
    }

    Result apply(World world, long station) {
        if (!WagonAssembly.ready(world) || !equals(capture(world, station)))
            return Result.error("Train changed · Reopen Assembly");
        Train train = RailDispatch.editable(world, station);
        if (train == null || !stopped(train) || occupied(train)) return Result.error("Park the train and let everyone step off");
        if (!complete(train)) return Result.error("Finish setting down the interrupted carriage first");

        var batch = new WagonAssembly.Batch(world, lower);
        var problems = new ArrayList<String>();
        var pairs = new ArrayList<Pair>();
        var used = new HashSet<Wagon>();
        int blocks = 0, bodies = 0, number = 0;
        for (var frame : frames) {
            var car = frame.car;
            var w = car.wagon();
            if (!w.spacer) number++;
            String label = "Frame " + number + " · ";
            if (!straight(world, car) || w.out != train.head().wagon().out) {
                problems.add(label + "Park on level straight track · " + BlockPos.toString(car.pos()));
                continue;
            }
            if (w.spacer || used.contains(w)) continue;
            w.assembly = "";
            Car mate = null;
            if (lower) {
                if (w.buddy != 0) {
                    mate = train.buddy(w);
                    if (mate == null || !aligned(train, car, mate) || (w.body == null) == (mate.wagon().body == null)) {
                        problems.add(label + "Check both ends of the shared carriage");
                        continue;
                    }
                    if (w.body == null) continue; // Its owner will lower the shared deck.
                }
            } else {
                if (w.body != null || w.buddy != 0) continue;
                var sources = WagonAssembly.sources(world, car.pos());
                if (sources.length >= 2 && sources.length <= WagonBody.LIMIT)
                    mate = CarriageAssembly.partner(world, car, sources);
                if (!w.assembly.isEmpty()) {
                    problems.add(label + w.assembly + " · " + BlockPos.toString(car.pos()));
                    continue;
                }
                if (mate != null) {
                    String issue = pairIssue(train, car, mate);
                    if (issue != null || used.contains(mate.wagon())) {
                        problems.add(label + (issue == null ? "Two decks share a frame" : issue)
                            + " · " + BlockPos.toString(mate.pos()));
                        continue;
                    }
                }
            }
            used.add(w);
            if (mate != null) {
                used.add(mate.wagon());
                pairs.add(new Pair(car, mate));
            }
            int count = batch.plan(car.pos(), null, mate);
            if (count <= 0) {
                problems.add(label + (w.assembly.isEmpty() ? "Check the build at " + BlockPos.toString(car.pos()) : w.assembly));
                continue;
            }
            blocks += count;
            bodies++;
        }
        if (!problems.isEmpty()) return new Result(0, 0, List.copyOf(problems));
        if (bodies == 0) return Result.error("No carriages to change");
        boolean committed = batch.commit();
        // If the engine retained a partial body during rollback, its two pivots must remain paired.
        for (var pair : pairs.reversed()) {
            var owner = pair.owner.wagon();
            if (lower) {
                if (committed) {
                    var current = Train.find(world, pair.owner.pos(), pair.owner.rail());
                    if (current != null) TrainFormation.unpair(current, pair.owner, pair.second);
                }
            } else if (owner.body != null) {
                var mate = pair.second.wagon();
                owner.buddy = mate.index - owner.index;
                mate.buddy = -owner.buddy;
                owner.bodyCoupled = mate.bodyCoupled = cart(owner) || Math.abs(owner.buddy) == pitch(owner, mate);
                pair.owner.save(world);
                pair.second.save(world);
            }
        }
        if (!committed) {
            for (var car : train.cars()) if (!car.wagon().assembly.isEmpty()) problems.add(car.wagon().assembly);
            return problems.isEmpty() ? Result.error("Check the train and its return space") : new Result(0, 0, List.copyOf(problems));
        }
        return new Result(blocks, bodies, List.of());
    }

    @Nullable
    private static String pairIssue(Train train, Car pivot, Car mate) {
        var a = pivot.wagon();
        var b = mate.wagon();
        if (!train.contains(mate.pos())) return "Couple both frames before mounting the whole train";
        if (!(cart(a) && cart(b)) && !(isBogie(a.frame.getItemId()) && isBogie(b.frame.getItemId())))
            return "Use two bogies or two carts under one deck";
        if (b.buddy != 0 || b.body != null || b.fitting != null) return "Clear the second frame";
        if (!aligned(train, pivot, mate)) return "Leave straight track between both frames";
        return null;
    }
}
