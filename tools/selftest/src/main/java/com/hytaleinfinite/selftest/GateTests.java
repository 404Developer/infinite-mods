package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalLogic;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;

import static com.hytaleinfinite.api.world.Direction.*;

/** Sample both sides together. The light at the front must trail the inputs by exactly one step. */
final class GateTests {
    private static final String LEVER = "Signals_Lever";
    private static final String WIRE = "Signals_Wire";
    private static final String LAMP = "Signals_Lamp";

    // Each table gives the output for neither, left, right and both, in that order.
    private record Gate(String name, int x, int z, Direction front, Direction left, String table) {
        int i(int across, int ahead) { return x + across * left.dx + ahead * front.dx; }
        int j(int across, int ahead) { return z + across * left.dz + ahead * front.dz; }
        int output(int inputs) { return table.charAt(inputs) == '1' ? 15 : 0; }
    }

    private static final Gate[] GATES = {
        new Gate("AND",   4,  4, NORTH, WEST,  "0001"),
        new Gate("NAND", 12,  4, EAST,  NORTH, "1110"),
        new Gate("OR",   20,  4, SOUTH, EAST,  "0111"),
        new Gate("NOR",   4, 12, WEST,  SOUTH, "1000"),
        new Gate("XOR",  12, 12, SOUTH, EAST,  "0110"),
        new Gate("XNOR", 20, 12, NORTH, WEST,  "1001")
    };
    // Swap the live side in a single step. XOR must stay high through the handoff.
    private static final int[] INPUTS = {0, 1, 1, 2, 2, 3, 3, 0, 0};
    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;
    private final int x, y, z;
    private long start;
    private int checked;

    GateTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.signals = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule(int at) {
        test.step(0, () -> {
            for (int i = 0; i <= 24; i++) {
                for (int j = 0; j <= 23; j++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        Blocks.place(world, x + i, y + dy, z + j, "air", UP);
                    }
                }
            }
        });
        test.step(at, this::build);
        test.step(at + 5, () -> {
            for (Gate g : GATES) {
                test.expect(level(g.x, g.z) == g.output(0) && level(g.i(0, -1), g.j(0, -1)) == 0,
                    g.name + " settles with both inputs off and leaves its rear wire dark");
                flip(g.i(0, -2), g.j(0, -2)); // Keep the unused rear wire powered.
            }
            flip(17, 21); // Hold the feedback loop low before tracing it.
        });
        test.step(at + 10, () -> {
            start = signals.stepCount();
            checkGates(0);
            flip(3, 19);
            flip(11, 19);
            flip(17, 21);
        });
        for (int t = 11; t < 30; t++) {
            test.step(at + t, this::trace);
        }
        test.step(at + 30, () -> test.expect(checked == INPUTS.length - 1, "complete gate trace"));
        // Reuse the same footprint after the trace. Clearing also prevents interference on replay.
        test.step(at + 32, () -> {
            for (int i = 0; i <= 24; i++) {
                for (int j = 0; j <= 23; j++) {
                    Blocks.place(world, x + i, y, z + j, "air", UP);
                }
            }
        });
        test.step(at + 35, () -> mounts(0));
        test.step(at + 50, () -> mounts(1));
        test.step(at + 65, () -> mounts(2));
        test.step(at + 80, () -> mounts(3));
        return at + 81;
    }

    /** A fixed source, adjustable repeater and output wire in each of the 24 orientations. */
    private void mounts(int stage) {
        for (Direction normal : ALL) {
            int a = x + 2 + normal.ordinal() * 4;
            int b = z + 2;
            for (Direction front : ALL) {
                if (front.axis() == normal.axis()) continue;
                String label = "repeater on " + normal + " pointing " + front;
                if (stage == 0) {
                    var turn = SignalPlacement.mounted(normal, front.dx - 4 * normal.dx,
                        front.dy - 4 * normal.dy, front.dz - 4 * normal.dz);
                    test.expect(Blocks.place(world, a, y, b, "Signals_Repeater", turn)
                        && LeverInteraction.use(world, a, y, b), "place and set " + label);
                    test.place(a - front.dx, y - front.dy, b - front.dz, "Signals_Constant", normal);
                    test.place(a + front.dx, y + front.dy, b + front.dz, WIRE, normal);
                } else {
                    var part = SignalLogic.at(world, a, y, b);
                    var now = Blocks.rotation(world, a, y, b);
                    boolean powered = stage != 2;
                    int output = signals.strength(a + front.dx, y + front.dy, b + front.dz);
                    test.expect(part != null && part.delay() == 2 && output == (powered ? 15 : 0)
                        && Direction.of(Blocks.rotate(now, 0, 1, 0)) == normal
                        && (Direction.of(Blocks.rotate(now, 0, 0, 1)) == front) == powered,
                        label + " keeps its setting and powers its front only at stage " + stage + ", got " + output);
                    int turns = stage == 1 ? 1 : stage == 2 ? 3 : 0;
                    for (int i = 0; i < turns; i++) {
                        test.expect(SignalPlacement.turn(world, a, y, b), "turn " + label + " in place");
                    }
                }
                b += 5;
            }
        }
    }

    private void put(int i, int j, String id) { test.place(x + i, y, z + j, id, UP); }
    private int level(int i, int j) { return signals.strength(x + i, y, z + j); }
    private void flip(int i, int j) {
        test.expect(LeverInteraction.use(world, x + i, y, z + j), "flip gate lever " + i + "," + j);
    }
    private void gate(int i, int j, String name, Direction d) {
        test.expect(Blocks.place(world, x + i, y, z + j, "Signals_" + name, SignalPlacement.along(d.dx, d.dz)),
            "place " + name + " facing " + d);
    }

    private void build() {
        for (Gate g : GATES) {
            gate(g.x, g.z, g.name, g.front);
            // Two wires on the left give strength 14. One on the right gives 15.
            for (int n : new int[]{-1, 1, 2}) {
                put(g.i(n, 0), g.j(n, 0), WIRE);
            }
            put(g.i(3, 0), g.j(3, 0), LEVER);
            put(g.i(-2, 0), g.j(-2, 0), LEVER);
            put(g.i(0, -2), g.j(0, -2), LEVER);
            put(g.i(0, -1), g.j(0, -1), WIRE);
            put(g.i(0, 1), g.j(0, 1), WIRE);
            put(g.i(0, 2), g.j(0, 2), LAMP);
        }
        // Two mirrored chains, built in opposite orders, each with a direct gate-to-gate turn.
        put(3, 19, LEVER);
        gate(3, 20, "OR", EAST);
        gate(4, 20, "XOR", SOUTH);
        put(4, 21, WIRE);
        put(10, 21, WIRE);
        gate(10, 20, "XOR", SOUTH);
        gate(11, 20, "OR", WEST);
        put(11, 19, LEVER);

        gate(17, 20, "NOR", EAST);
        put(18, 20, WIRE);
        put(18, 19, WIRE);
        put(17, 19, WIRE);
        put(17, 21, LEVER);
    }

    private void checkGates(int step) {
        int inputs = INPUTS[step];
        int previous = INPUTS[Math.max(0, step - 1)];
        int changes = step + 1 < INPUTS.length ? inputs ^ INPUTS[step + 1] : 0;
        int left = (inputs & 1) == 0 ? 0 : 14;
        int right = (inputs & 2) == 0 ? 0 : 15;
        for (int n = 0; n < GATES.length; n++) {
            Gate g = GATES[n];
            int output = g.output(previous);
            int lights = inputs | (output == 0 ? 0 : 4);
            String expected = lights == 0 ? Blocks.DEFAULT_STATE : "Gate" + lights;
            String state = Blocks.state(world, x + g.x, y, z + g.z);
            var probe = Inspector.inspect(world, x + g.x, y, z + g.z);
            test.expect(probe.contains("Left " + left + " / 15 · Right " + right + " / 15")
                && probe.contains("Output " + output + " / 15") && expected.equals(state),
                g.name + " step " + step + " expected " + expected + ", got " + state + " " + probe);
            int lampX = x + g.i(0, 2), lampZ = z + g.j(0, 2);
            test.expect(level(g.i(0, -1), g.j(0, -1)) == 15 && level(g.x, g.z) == output
                && level(g.i(0, 1), g.j(0, 1)) == output
                && SignalInputs.level(world, lampX, y, lampZ) == output
                && (output == 0 || "On".equals(Blocks.state(world, lampX, y, lampZ))),
                g.name + " step " + step + " drives only its front at " + output + " with a live rear wire");
            if (step == 0) {
                test.expect(!LeverInteraction.use(world, x + g.x, y, z + g.z), g.name + " has no manual setting");
            }
            if (g.output(inputs) != output) {
                var control = SignalLogic.at(world, x + g.x, y, z + g.z);
                var saved = SignalLogic.CODEC.encode(control, new ExtraInfo()).asDocument();
                var copy = SignalLogic.CODEC.decode(saved, new ExtraInfo());
                test.expect(saved.getInt32("Kind").getValue() == n + 4 && copy.remaining() == 1
                    && copy.output() == output && saved.equals(SignalLogic.CODEC.encode(copy, new ExtraInfo())),
                    g.name + " keeps its kind, output and pending change across a save");
            }
            if ((changes & 1) != 0) {
                flip(g.i(3, 0), g.j(3, 0));
            }
            if ((changes & 2) != 0) {
                flip(g.i(-2, 0), g.j(-2, 0));
            }
        }
    }

    private void trace() {
        int step = (int) (signals.stepCount() - start);
        if (step == checked || step >= INPUTS.length) {
            return;
        }
        test.expect(step == checked + 1, "observe gate step " + step);
        checked = step;
        checkGates(step);
        int first = step == 2 ? 15 : 0;
        int second = step == 3 ? 15 : 0;
        test.expect(level(3, 20) == first && level(11, 20) == first
            && level(4, 20) == second && level(10, 20) == second && level(4, 21) == second && level(10, 21) == second,
            "one-step pulse travels one gate per step in either build order at step " + step);
        test.expect(level(17, 20) == (step <= 6 && step % 2 == 0 ? 15 : 0),
            "NOR feedback alternates until the other side holds it low at step " + step);
        if (step == 1) {
            flip(3, 19);
            flip(11, 19);
        }
        if (step == 6) {
            flip(17, 21);
        }
    }
}
