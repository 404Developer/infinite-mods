package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.ArrayList;
import java.util.List;

/** Trace every signal step through the five wired controls, then verify each strength on all lever faces. */
final class WiredControlTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    WiredControlTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    void schedule() {
        test.step(215, () -> clearControls(false));
        test.step(219, this::buildControls);
        test.step(225, this::configureControls);
        test.step(231, () -> {
            test.expect(SignalInputs.level(world, x + 28, y + 1, z + 5) == 15
                && SignalInputs.level(world, x + 27, y + 1, z + 6) == 15, "the solid block ahead powers both its far and side neighbours");
            test.place(x + 27, y + 1, z + 5, "air", Direction.UP);
            started = SignalNetwork.of(world).stepCount();
            startTick = world.getTick();
            trace();
        });
        for (int tick = 232; tick <= 350; tick++) {
            test.step(tick, this::trace);
        }
        test.step(291, () -> {
            test.expect(SignalInputs.level(world, x + 28, y + 1, z + 5) == 0, "removing the solid conductor breaks the path");
            long elapsed = SignalNetwork.of(world).stepCount() - started;
            long ticks = world.getTick() - startTick;
            test.expect(Math.abs(elapsed * world.getTps() - ticks * 20) < world.getTps(),
                "wired controls advance at 20 steps per second (" + elapsed + " steps in " + ticks + " ticks)");
        });
        test.step(351, this::checkTraces);
        test.step(352, () -> {
            for (Line line : List.of(latch, toggle)) {
                test.expect(Controls.flip(world, x + line.i, y + 1, z + line.j), "hand flip " + line.id);
            }
        });
        test.step(357, () -> {
            for (Line line : List.of(latch, toggle)) {
                test.expect(line.wire(1, 0) == (line.high ? 0 : 15), "manual state persists on the wire " + line.id);
            }
        });
        test.step(359, () -> clearControls(false));
        test.step(365, () -> clearControls(true));
    }

    private final Line repeater = new Line("Pulse_Repeater", 5, 4, Direction.EAST);
    private final Line extender = new Line("Pulse_Extender", 13, 4, Direction.WEST);
    private final Line timer = new Line("Timer", 21, 4, Direction.SOUTH);
    private final Line latch = new Line("Powered_Latch", 5, 12, Direction.NORTH);
    private final Line toggle = new Line("Toggle_Latch", 13, 12, Direction.EAST);
    private final List<Line> lines = List.of(repeater, extender, timer, latch, toggle);
    private long started, startTick;
    private int checked = -1;

    /** Local +Z is the output. Each input lever and the output display are one wire away. */
    private final class Line {
        final String id;
        final int i, j;
        final Direction front;
        final List<Integer> edges = new ArrayList<>();
        boolean rear, left, right, high, mismatch;

        Line(String name, int i, int j, Direction front) {
            this.id = "Kinetic_" + name;
            this.i = i;
            this.j = j;
            this.front = front;
        }

        int cx(int ahead, int side) { return x + i + ahead * front.dx + side * front.dz; }
        int cz(int ahead, int side) { return z + j + ahead * front.dz - side * front.dx; }

        void build() {
            test.expect(Blocks.place(world, x + i, y + 1, z + j, id, SignalPlacement.along(front.dx, front.dz)),
                "place " + id + " facing " + front);
            for (int sign : new int[]{-1, 1}) {
                put(sign, 0, "Signals_Wire");
                put(0, sign, "Signals_Wire");
                put(0, 2 * sign, "Signals_Lever");
            }
            put(-2, 0, "Signals_Lever");
            put(2, 0, "Signals_Display");
        }

        void put(int ahead, int side, String block) {
            test.place(cx(ahead, side), y + 1, cz(ahead, side), block, Direction.UP);
        }

        int wire(int ahead, int side) {
            return SignalNetwork.of(world).strength(cx(ahead, side), y + 1, cz(ahead, side));
        }

        void flip(int side) {
            int ahead = side == 0 ? -2 : 0;
            test.expect(LeverInteraction.use(world, cx(ahead, 2 * side), y + 1, cz(ahead, 2 * side)),
                id + " switch " + side + " at step " + checked);
            if (side == 0) rear = !rear;
            else if (side > 0) left = !left;
            else right = !right;
        }

        int setting() { return Controls.setting(world, x + i, y + 1, z + j); }

        void configure(int value, int expected) {
            Controls.configure(world, x + i, y + 1, z + j, value);
            test.expect(setting() == expected, id + " setting " + value + " gives " + expected);
        }

        void sample(int step) {
            int level = wire(1, 0);
            if (high != (level != 0)) {
                high = !high;
                edges.add(step);
            }
            int output = Controls.output(world, x + i, y + 1, z + j);
            String state = Blocks.state(world, x + i, y + 1, z + j);
            String display = Blocks.state(world, cx(2, 0), y + 1, cz(2, 0));
            if (!mismatch && (level != (high ? 15 : 0) || output != level
                    || !(high ? "On" : Blocks.DEFAULT_STATE).equals(state)
                    || !(high ? "Level15" : Blocks.DEFAULT_STATE).equals(display)
                    || wire(-1, 0) != (rear ? 15 : 0) || wire(0, 1) != (left ? 15 : 0)
                    || wire(0, -1) != (right ? 15 : 0))) {
                mismatch = true;
                test.fail(id + " at step " + step + " output " + output + ", state " + state + ", display " + display
                    + ", wires front/rear/left/right " + level + "/" + wire(-1, 0) + "/" + wire(0, 1) + "/" + wire(0, -1));
            }
        }
    }

    private void clearControls(boolean verify) {
        SignalNetwork signals = SignalNetwork.of(world);
        boolean empty = true;
        for (int i = 1; i <= 30; i++) {
            for (int j = 1; j <= 15; j++) {
                for (int h = 0; h <= 2; h++) {
                    if (!Blocks.isClear(Blocks.type(world, x + i, y + h, z + j))) {
                        empty = false;
                        test.place(x + i, y + h, z + j, "air", Direction.UP);
                    }
                    if (verify) empty &= signals.strength(x + i, y + h, z + j) == 0
                        && SignalInputs.level(world, x + i, y + h, z + j) == 0;
                }
            }
        }
        if (verify) test.expect(empty, "all controls, wires and receiver levels cleared");
    }

    private void buildControls() {
        for (Line line : lines) line.build();
        test.expect(Blocks.place(world, x + 26, y + 1, z + 5, "Kinetic_Toggle_Latch", SignalPlacement.along(1, 0)),
            "place a test latch aimed at plain stone");
        test.place(x + 27, y + 1, z + 5, "Rock_Stone", Direction.UP);
        test.place(x + 28, y + 1, z + 5, "Signals_Display", Direction.UP);
        test.place(x + 27, y + 1, z + 6, "Signals_Display", Direction.UP);
        test.place(x + 21, y + 1, z + 12, "Kinetic_Analog_Lever", Direction.UP);
        for (Direction d : Direction.ALL) {
            test.place(x + 21 + d.dx, y + 1 + d.dy, z + 12 + d.dz,
                d.dy == 0 ? "Signals_Wire" : "Signals_Display", Direction.UP);
        }
        test.place(x + 23, y + 1, z + 12, "Signals_Wire", Direction.UP);
    }

    private void analog(int expected, int next) {
        int ax = x + 21, ay = y + 1, az = z + 12;
        String state = expected == 0 ? Blocks.DEFAULT_STATE : "Level_" + expected;
        boolean correct = Controls.setting(world, ax, ay, az) == expected && Controls.output(world, ax, ay, az) == expected
            && state.equals(Blocks.state(world, ax, ay, az));
        for (Direction d : Direction.ALL) {
            int level = d.dy == 0 ? SignalNetwork.of(world).strength(ax + d.dx, ay, az + d.dz)
                : SignalInputs.level(world, ax, ay + d.dy, az);
            correct &= level == expected;
        }
        test.expect(correct && SignalNetwork.of(world).strength(ax + 2, ay, az) == Math.max(0, expected - 1),
            "analog lever shows " + state + ", powers all six faces at " + expected + " and loses one down the line");
        Controls.configure(world, ax, ay, az, next);
    }

    private void configureControls() {
        test.expect(Controls.flip(world, x + 26, y + 1, z + 5), "turn on the stone-facing latch");
        timer.flip(0);
        for (Line line : List.of(repeater, extender, timer)) {
            test.expect(line.setting() == (line == timer ? 20 : 2), line.id + " starts at its preset interval");
            line.configure(1, 2);
            line.configure(72_001, 72_000);
        }
        repeater.configure(7, 7);
        extender.configure(6, 6);
        timer.configure(8, 8);
    }

    // Switch after sampling. The wire changes next step and the control sees it one step later.
    private void trace() {
        int step = (int) (SignalNetwork.of(world).stepCount() - started);
        if (step == checked || step > 70) return;
        if (step != checked + 1) test.fail("missed control steps between " + checked + " and " + step);
        checked = step;
        for (Line line : lines) line.sample(step);
        // Walk through every lever state, then clamp both ends of the range.
        if (step <= 45 && step % 3 == 0) analog(step / 3, step / 3 + 1);
        if (step == 48) analog(15, -1);
        if (step == 51) analog(0, 0);
        switch (step) {
            case 0 -> {
                for (Line line : lines) if (line != timer) line.flip(0);
            }
            case 3 -> latch.flip(0);
            case 6 -> latch.flip(1);
            case 8 -> { latch.flip(1); toggle.flip(0); timer.flip(0); }
            case 10 -> latch.flip(0);
            case 12 -> { latch.flip(0); toggle.flip(0); extender.flip(0); }
            case 14 -> latch.flip(-1);
            case 16 -> { latch.flip(-1); toggle.flip(0); repeater.flip(0); }
            case 18, 20 -> { latch.flip(0); latch.flip(1); } // Simultaneous set and reset.
            case 22 -> repeater.configure(4, 4);
            case 24, 25 -> { repeater.flip(0); extender.flip(0); toggle.flip(0); }
            case 28, 30 -> extender.flip(0); // Retrigger during the extension.
            case 32, 35 -> {
                for (Line line : lines) if (line != latch) line.flip(-1);
            }
            case 37, 48 -> timer.flip(0);
            case 39, 49 -> latch.flip(1);
            case 42 -> test.expect(!Controls.flip(world, x + latch.i, y + 1, z + latch.j), "a side alone holds reset");
            case 43, 51 -> latch.flip(0);
            case 46 -> test.expect(Controls.flip(world, x + latch.i, y + 1, z + latch.j), "both inputs allow a hand flip");
            case 55, 57 -> latch.flip(-1);
        }
    }

    private void checkTraces() {
        test.expect(checked == 70, "observed 70 signal steps with wired controls");
        test.expect(latch.edges.equals(List.of(2, 8, 12, 16, 45, 47, 51, 57)),
            "powered latch accepts the latest rise, simultaneous reset and a manual flip " + latch.edges);
        test.expect(toggle.edges.equals(List.of(2, 14, 26)),
            "toggle latch changes only on rising rear edges " + toggle.edges);
        // The rising edge is settled one step after the external change. Delays run from that edge.
        test.expect(repeater.edges.equals(List.of(8, 10, 29, 31)),
            "seven then four steps of delay, one pulse per held or brief input " + repeater.edges);
        test.expect(extender.edges.equals(List.of(2, 20, 26, 38)),
            "extender holds throughout power and extends from the latest release " + extender.edges);
        test.expect(timer.edges.equals(List.of(17, 19, 25, 27, 33, 35, 57, 59, 65, 67)),
            "inhibited timer restarts a full eight-step interval between two-step pulses " + timer.edges);
    }
}
