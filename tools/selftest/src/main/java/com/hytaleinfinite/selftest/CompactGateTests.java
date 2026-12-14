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

/** Drive all eight gates from real wires, checking the lights and outputs at each signal step. */
final class CompactGateTests {
    private static final String WIRE = "Signals_Wire";
    private static final String LEVER = "Signals_Lever";

    // Index each truth table with left = 1, right = 2 and rear = 4. For the pulse gate,
    // check time instead, including a held input, a short press and two consecutive pulses.
    private record Gate(String name, int kind, int i, int h, int j, Direction front, String table) {
        Direction left() { return Direction.of(front.dz, 0, -front.dx); }
        Direction right() { return left().opposite(); }
        Direction rear() { return front.opposite(); }
        int x(Direction face, int distance) { return i + face.dx * distance; }
        int z(Direction face, int distance) { return j + face.dz * distance; }
        boolean sides() { return kind >= 15; }

        // The outermost lever gets two lengths of wire. Even a weak input should give a full output.
        int distance(Direction face) { return (i == 4 && face == WEST || i == 11 && face == EAST) ? 3 : 2; }
        int input(Direction face, int bits, int bit) {
            return (bits & bit) == 0 ? 0 : distance(face) == 3 ? 14 : 15;
        }

        int output(int step) {
            if (kind == 14) {
                return switch (step) {
                    case 4, 5, 10, 11, 14, 15, 16, 17 -> 15;
                    default -> 0;
                };
            }
            return table.charAt(INPUTS[Math.max(0, step - 1)]) == '1' ? 15 : 0;
        }
    }

    private static final Gate[] GATES = {
        new Gate("Diode",       12,  4, -1,  5, EAST,  "00001111"),
        new Gate("NOT",         13, 11, -1,  5, WEST,  "11110000"),
        new Gate("Pulse_Gate",  14, 11, -1, 11, WEST,  ""),
        new Gate("Multiplexer", 15,  4, -1, 11, NORTH, "00110101"),
        new Gate("AND3",        16,  4,  2,  5, NORTH, "00000001"),
        new Gate("NAND3",       17, 11,  2,  5, SOUTH, "11111110"),
        new Gate("OR3",         18,  4,  2, 11, NORTH, "01111111"),
        new Gate("NOR3",        19, 11,  2, 11, SOUTH, "10000000")
    };
    // 2 -> 5 changes all three inputs together, keeping the selected line high.
    private static final int[] INPUTS = {0, 1, 2, 5, 7, 6, 4, 3, 0, 4, 0, 0, 0, 4, 0, 4, 4, 0, 0, 0};

    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;
    private final int x, y, z;
    private long start;
    private int checked;

    CompactGateTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        signals = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(220, this::build);
        test.step(230, () -> {
            start = signals.stepCount();
            check(0);
            use(2, 4, 3);
            use(13, 4, 3);
            use(3, 4, 9);
        });
        for (int tick = 231; tick <= 280; tick++) {
            test.step(tick, this::trace);
        }
        test.step(281, () -> {
            test.expect(checked == INPUTS.length - 1, "observed the complete compact gate trace");
            use(8, 4, 13);
        });
        test.step(288, () -> {
            test.expect(level(7, 4, 13) == 15 && level(6, 4, 13) == 0 && level(5, 4, 13) == 0,
                "powering a diode from the front leaves the rear wire dark");
            clear();
        });
        return 289;
    }

    private void clear() {
        for (int h : new int[]{-1, 2, 4}) {
            for (int i = 1; i <= 14; i++) {
                for (int j = 2; j <= 14; j++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void put(int i, int h, int j, String id) {
        test.place(x + i, y + h, z + j, id, UP);
    }

    private void place(int i, int h, int j, String gate, Direction front) {
        test.expect(Blocks.place(world, x + i, y + h, z + j, "Signals_" + gate,
            SignalPlacement.along(front.dx, front.dz)), "place " + gate + " toward " + front);
    }

    private int level(int i, int h, int j) {
        return signals.strength(x + i, y + h, z + j);
    }

    private void use(int i, int h, int j) {
        test.expect(LeverInteraction.use(world, x + i, y + h, z + j), "throw compact gate lever " + i + "," + h + "," + j);
    }

    private void build() {
        for (Gate g : GATES) {
            place(g.i, g.h, g.j, g.name, g.front);
            for (Direction face : new Direction[]{g.left(), g.right(), g.rear()}) {
                int distance = g.distance(face);
                for (int n = 1; n <= distance; n++) {
                    put(g.x(face, n), g.h, g.z(face, n), n == distance ? LEVER : WIRE);
                }
            }
            put(g.x(g.front, 1), g.h, g.z(g.front, 1), WIRE);
            put(g.x(g.front, 2), g.h, g.z(g.front, 2), "Signals_Display");
        }
        // Two mirror chains, one built from the input and one from the output.
        put(2, 4, 3, LEVER);
        place(3, 4, 3, "Diode", EAST);
        place(4, 4, 3, "Pulse_Gate", EAST);
        place(5, 4, 3, "NOT", EAST);
        put(6, 4, 3, WIRE);
        put(9, 4, 3, WIRE);
        place(10, 4, 3, "NOT", WEST);
        place(11, 4, 3, "Pulse_Gate", WEST);
        place(12, 4, 3, "Diode", WEST);
        put(13, 4, 3, LEVER);

        // Changing a live rear wire between 14 and 15 must never trigger a new pulse.
        put(3, 4, 9, LEVER);
        put(4, 4, 9, WIRE);
        put(5, 4, 9, WIRE);
        put(5, 4, 8, LEVER);
        place(6, 4, 9, "Pulse_Gate", EAST);
        put(7, 4, 9, "Rock_Stone");
        put(8, 4, 9, WIRE);

        put(5, 4, 13, WIRE);
        place(6, 4, 13, "Diode", EAST);
        put(7, 4, 13, WIRE);
        put(8, 4, 13, LEVER);
    }

    private void trace() {
        int step = (int) (signals.stepCount() - start);
        if (step == checked || step >= INPUTS.length) {
            return;
        }
        test.expect(step == checked + 1, "observe compact gate step " + step);
        checked = step;
        check(step);
        int pulse = step == 3 || step == 4 ? 15 : 0;
        int inverted = step == 4 || step == 5 ? 0 : 15;
        test.expect(level(4, 4, 3) == pulse && level(11, 4, 3) == pulse
            && level(6, 4, 3) == inverted && level(9, 4, 3) == inverted,
            "direct gate chains agree in both construction orders on step " + step);
        test.expect(level(5, 4, 9) == (step >= 6 && step < 10 ? 15 : 14)
            && level(8, 4, 9) == (step == 2 || step == 3 ? 15 : 0),
            "a held input produces one pulse through stone despite strength changes on step " + step);
        if (step == 5 || step == 9) {
            use(5, 4, 8);
        }
    }

    private void check(int step) {
        int bits = INPUTS[step];
        int changes = step + 1 < INPUTS.length ? bits ^ INPUTS[step + 1] : 0;
        for (Gate g : GATES) {
            int rear = g.input(g.rear(), bits, 4);
            int left = g.input(g.left(), bits, 1);
            int right = g.input(g.right(), bits, 2);
            int output = g.output(step);
            int mask = (g.sides() ? bits & 3 : 0) | (rear == 0 ? 0 : 8) | (output == 0 ? 0 : 4);
            String expected = mask == 0 ? Blocks.DEFAULT_STATE : "Gate" + mask;
            int cx = x + g.i, cy = y + g.h, cz = z + g.j;
            var probe = Inspector.inspect(world, cx, cy, cz);
            String selection = g.kind == 15 ? (rear == 0 ? " · Right selected" : " · Left selected") : "";
            String actual = Blocks.state(world, cx, cy, cz);
            boolean input = level(g.x(g.left(), 1), g.h, g.z(g.left(), 1)) == left
                && level(g.x(g.right(), 1), g.h, g.z(g.right(), 1)) == right
                && level(g.x(g.rear(), 1), g.h, g.z(g.rear(), 1)) == rear;
            boolean display = level(g.i, g.h, g.j) == output && level(g.x(g.front, 1), g.h, g.z(g.front, 1)) == output
                && SignalInputs.level(world, x + g.x(g.front, 2), cy, z + g.z(g.front, 2)) == output;
            test.expect(input && display && expected.equals(actual) && probe.contains("Rear " + rear + " / 15" + selection)
                && (!g.sides() || probe.contains("Left " + left + " / 15 · Right " + right + " / 15"))
                && probe.contains("Output " + output + " / 15"),
                g.name + " step " + step + " expected " + expected + ", got " + actual + " " + probe);
            if (step == 0) {
                test.expect(!LeverInteraction.use(world, cx, cy, cz), g.name + " needs no manual setting");
                var block = Blocks.withoutState(Blocks.type(world, cx, cy, cz));
                boolean pictures = block != null;
                for (int n = 1; n < 16 && pictures; n++) {
                    if (g.sides() || (n & 3) == 0) {
                        pictures = block.getBlockForState("Gate" + n) != null;
                    }
                }
                test.expect(pictures, g.name + " has pictures for every input and output combination");
            }
            if (step == 3 || g.kind == 14 && (step == 4 || step == 6)) {
                SignalLogic logic = SignalLogic.at(world, cx, cy, cz);
                var saved = SignalLogic.CODEC.encode(logic, new ExtraInfo()).asDocument();
                var copy = SignalLogic.CODEC.decode(saved, new ExtraInfo());
                test.expect(saved.getInt32("Kind").getValue() == g.kind && copy.output() == output
                    && copy.remaining() == logic.remaining() && saved.equals(SignalLogic.CODEC.encode(copy, new ExtraInfo()))
                    && (g.kind != 14 || saved.getBoolean("PulseInput").getValue()
                        && copy.remaining() == (step == 3 ? 1 : step == 4 ? 2 : 0)),
                    g.name + " keeps its kind and timing across a save at step " + step);
            }
            if ((changes & 1) != 0) { flip(g, g.left()); }
            if ((changes & 2) != 0) { flip(g, g.right()); }
            if ((changes & 4) != 0) { flip(g, g.rear()); }
        }
    }

    private void flip(Gate gate, Direction face) {
        int d = gate.distance(face);
        use(gate.x(face, d), gate.h, gate.z(face, d));
    }
}
