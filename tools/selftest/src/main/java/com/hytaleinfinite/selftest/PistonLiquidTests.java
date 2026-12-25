package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.hytaleinfinite.api.world.Direction.*;

/** Pistons beside water and lava, in all six directions. The head or its load takes the place of the liquid. */
final class PistonLiquidTests {
    private static final String PISTON = "Signals_Piston", STICKY = "Signals_Sticky_Piston", HEAD = "Signals_Piston_Head",
        STICKY_HEAD = "Signals_Sticky_Piston_Head", OBSERVER = "Signals_Observer", POWER = "Signals_Constant",
        STONE = "Rock_Stone", FENCE = "Wood_Softwood_Fence", AIR = "air";
    private static final String WATER = "Water_Source", LAVA = "Lava_Source", STREAM = "Water";
    private static final int ON = 24, OFF = 56, END = 88;

    /** One piston in a box of its own. The base is at -1, its head comes out at 0 and power is at -2. */
    private final class Lane {
        final int x, y, z;
        final Direction front, side;
        int pulses;
        boolean lit;

        Lane(int cell, Direction front) {
            x = PistonLiquidTests.this.x + 3 + cell % 5 * 6;
            y = PistonLiquidTests.this.y + 3 + cell / 25 * 6;
            z = PistonLiquidTests.this.z + 3 + cell / 5 % 5 * 6;
            this.front = front;
            side = front.dy == 0 ? UP : EAST;
        }

        int x(int a) { return x + a * front.dx; }
        int y(int a) { return y + a * front.dy; }
        int z(int a) { return z + a * front.dz; }

        void put(int a, String id, Direction way) { test.place(x(a), y(a), z(a), id, way); }
        void put(int a, String id) { put(a, id, UP); }

        /** Stone all round one cell, except on the piston's side and where something stands already. */
        void seal(int a) {
            for (var d : Direction.ALL) {
                if (d != front.opposite() && Blocks.isClear(Blocks.type(world, x(a) + d.dx, y(a) + d.dy, z(a) + d.dz)))
                    test.place(x(a) + d.dx, y(a) + d.dy, z(a) + d.dz, STONE, UP);
            }
        }

        void pour(int a, String liquid, int level) {
            test.expect(Fluids.set(world, x(a), y(a), z(a), liquid, level), "pour " + liquid + " for a piston facing " + front);
        }

        boolean is(int a, String id) {
            var type = Blocks.withoutState(Blocks.type(world, x(a), y(a), z(a)));
            return AIR.equals(id) ? Blocks.isClear(type) : type != null && id.equals(type.getId());
        }

        boolean dry(int a) { return Fluids.fluid(world, x(a), y(a), z(a)) == null; }

        @Override public String toString() {
            var out = new StringBuilder(front.toString());
            for (int a = -1; a <= 2; a++) {
                var type = Blocks.type(world, x(a), y(a), z(a));
                var fluid = Fluids.fluid(world, x(a), y(a), z(a));
                out.append(" ").append(a).append("=").append(type == null ? "unloaded" : type.getId()).append(fluid == null ? "" : "+" + fluid.getId());
            }
            return out.toString();
        }
    }

    private record Case(String what, boolean pull, Consumer<Lane> build, Consumer<Lane> late, Predicate<Lane> out, Predicate<Lane> back) {}

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Case> cases = new ArrayList<>();

    PistonLiquidTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private void stone(String liquid, int level) {
        cases.add(new Case("a piston pushes a stone into " + liquid, false, lane -> {
            lane.put(0, STONE);
            lane.seal(1);
        }, lane -> lane.pour(1, liquid, level), lane -> lane.is(0, HEAD) && lane.is(1, STONE) && lane.dry(1),
            lane -> lane.is(0, AIR) && lane.is(1, STONE) && lane.dry(1)));
    }

    int schedule() {
        stone(WATER, 1);
        stone(LAVA, 1);
        stone(STREAM, 5);
        cases.add(new Case("a piston's head goes into water", false, lane -> lane.seal(0), lane -> lane.pour(0, WATER, 1),
            lane -> lane.is(0, HEAD) && lane.dry(0), lane -> lane.is(0, AIR) && lane.dry(0)));
        cases.add(new Case("a sticky piston pulls the stone back out of the cell it took", true, lane -> {
            lane.put(0, STONE);
            lane.seal(1);
        }, lane -> lane.pour(1, WATER, 1), lane -> lane.is(0, STICKY_HEAD) && lane.is(1, STONE) && lane.dry(1),
            lane -> lane.is(0, STONE) && lane.is(1, AIR) && lane.dry(1)));
        cases.add(new Case("a sticky piston pulls a stone through water", true, lane -> lane.seal(0), lane -> {}, lane -> lane.is(0, STICKY_HEAD),
            lane -> lane.is(0, STONE) && lane.dry(0) && lane.is(1, AIR)));
        cases.add(new Case("a piston pushes a fence that stands in water, and the water is gone", false, lane -> {
            lane.put(0, FENCE);
            lane.seal(0);
            lane.put(1, AIR);
            lane.seal(1);
        }, lane -> lane.pour(0, WATER, 1), lane -> lane.is(0, HEAD) && lane.is(1, FENCE) && lane.dry(0) && lane.dry(1), lane -> lane.is(1, FENCE)));
        var lanes = new EnumMap<Direction, List<Lane>>(Direction.class);
        int cell = 0;
        for (var front : Direction.ALL) {
            var list = new ArrayList<Lane>();
            for (int k = 0; k < cases.size(); k++) list.add(new Lane(cell++, front));
            lanes.put(front, list);
        }
        test.step(4, () -> each(lanes, (c, lane) -> {
            c.build.accept(lane);
            lane.put(-1, c.pull ? STICKY : PISTON, lane.front);
        }));
        test.step(ON - 4, () -> each(lanes, (c, lane) -> c.late.accept(lane)));
        test.step(ON, () -> each(lanes, (c, lane) -> lane.put(-2, POWER)));
        test.step(OFF - 4, () -> {
            report(lanes, Case::out, " · powered");
        });
        test.step(OFF, () -> each(lanes, (c, lane) -> lane.put(-2, AIR)));
        // Water in the cell of the head itself is still there when the stone comes back to it.
        test.step(OFF - 2, () -> { for (var front : Direction.ALL) lanes.get(front).get(5).pour(0, WATER, 1); });
        test.step(END, () -> report(lanes, Case::back, " · let go"));
        return Math.max(line(EAST, 45), Math.max(watched(), END + 1));
    }

    /** Twelve blocks, the most that one piston moves, with water behind the last. */
    private int line(Direction front, int cell) {
        var lane = new Lane(cell, front);
        test.step(4, () -> {
            for (int a = 0; a < 12; a++) lane.put(a, STONE);
            lane.seal(12);
            lane.put(-1, PISTON, front);
        });
        test.step(ON - 4, () -> lane.pour(12, WATER, 1));
        test.step(ON, () -> lane.put(-2, POWER));
        test.step(OFF, () -> test.expect(lane.is(0, HEAD) && lane.is(12, STONE) && lane.dry(12), "a line of twelve ends in water · " + lane));
        return OFF + 1;
    }

    /** An observer beside the water sees one change, however the piston is turned. */
    private int watched() {
        var lanes = new ArrayList<Lane>();
        for (int k = 0; k < 2; k++) lanes.add(new Lane(42 + k, k == 0 ? SOUTH : UP));
        test.step(4, () -> {
            for (var lane : lanes) {
                var s = lane.side;
                lane.put(0, STONE);
                test.place(lane.x(1) + s.dx, lane.y(1) + s.dy, lane.z(1) + s.dz, OBSERVER, s.opposite());
                lane.seal(1);
                lane.put(-1, PISTON, lane.front);
            }
        });
        test.step(ON - 14, () -> { for (var lane : lanes) lane.pour(1, WATER, 1); });
        for (int t = ON; t < OFF; t++) {
            test.step(t, () -> {
                for (var lane : lanes) {
                    var s = lane.side;
                    boolean now = Blocks.state(world, lane.x(1) + s.dx, lane.y(1) + s.dy, lane.z(1) + s.dz).startsWith("On");
                    if (now && !lane.lit) lane.pulses++;
                    lane.lit = now;
                }
            });
        }
        test.step(ON, () -> { for (var lane : lanes) lane.put(-2, POWER); });
        test.step(OFF, () -> {
            for (var lane : lanes) test.expect(lane.pulses == 1 && lane.is(1, STONE) && lane.dry(1),
                "an observer sees the water make way once, saw " + lane.pulses + " · " + lane);
        });
        return OFF + 1;
    }

    private interface Step { void run(Case c, Lane lane); }

    private void each(Map<Direction, List<Lane>> lanes, Step step) {
        for (var list : lanes.values()) for (int k = 0; k < cases.size(); k++) step.run(cases.get(k), list.get(k));
    }

    private interface Due { Predicate<Lane> of(Case c); }

    private void report(Map<Direction, List<Lane>> lanes, Due due, String when) {
        for (int k = 0; k < cases.size(); k++) {
            var wrong = new ArrayList<Lane>();
            for (var list : lanes.values()) if (!due.of(cases.get(k)).test(list.get(k))) wrong.add(list.get(k));
            test.expect(wrong.isEmpty(), cases.get(k).what + when + (wrong.isEmpty() ? "" : " · " + wrong.size() + " wrong, first " + wrong.getFirst()));
        }
    }
}
