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

/** Check all memory terminals in two rotations, with opposite build and switch orders. */
final class MemoryGateTests {
    private static final String WIRE = "Signals_Wire";
    private static final String LEVER = "Signals_Lever";
    private static final String DISPLAY = "Signals_Display";

    // Left = 1, right = 2, rear = 4. Samples 6 and 12 mute opposite stored choices.
    // Sample 21 changes data and hands the clock to the other side in a single step.
    private static final int[] INPUT = {0, 4, 6, 2, 1, 5, 7, 4, 4, 6, 0, 0, 3, 3, 0, 1, 3, 0, 2, 3, 2, 5, 7, 0, 0};
    private static final String BACK = "1110011011000000101000101";

    private record Plate(String name, int kind, int i, int j, Direction front, String trace) {
        boolean latch() { return kind == 20; }
        boolean toggle() { return kind == 21; }
        Direction face(boolean rotated) { return rotated ? Direction.of(front.dz, 0, -front.dx) : front; }
        int h(boolean rotated) { return rotated ? 2 : -1; }
        int inputs(int bits) { return latch() ? bits & 3 : toggle() ? bits & 4 : bits; }
    }

    // Each column is one settled signal step. The displayed input can change a step before the output.
    private static final Plate[] PLATES = {
        new Plate("Latch",         20,  4,  5, EAST,  "0001100000111001000101000"),
        new Plate("Toggle_Gate",   21, 11,  5, SOUTH, "0011110000000000000000111"),
        new Plate("Data_Latch",    22,  4, 11, NORTH, "0001001111111000000000111"),
        new Plate("Data_Register", 23, 11, 11, WEST,  "0001111111111000000000000")
    };

    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;
    private final int x, y, z;
    private long start;
    private int checked;

    MemoryGateTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        signals = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        // This row survives the server restart, between the two floors of compact gates.
        test.step(100, this::afterRestart);
        test.step(292, this::build);
        test.step(300, () -> {
            start = signals.stepCount();
            check(0);
        });
        for (int tick = 301; tick <= 339; tick++) {
            test.step(tick, this::trace);
        }
        test.step(340, () -> {
            test.expect(checked == INPUT.length - 1, "observed every memory plate transition");
            for (int h : new int[]{-1, 2}) {
                for (int i = 1; i <= 14; i++) {
                    for (int j = 2; j <= 14; j++) {
                        Blocks.place(world, x + i, y + h, z + j, "air", UP);
                    }
                }
            }
            // High toggle input and high clock, both left in place for the next server run.
            put(2, 0, 3, LEVER);
            place(3, 0, 3, "Toggle_Gate", EAST);
            put(8, 0, 3, LEVER);
            place(9, 0, 3, "Data_Register", EAST);
            put(9, 0, 2, LEVER);
            use(2, 0, 3);
            use(9, 0, 2);
        });
        test.step(346, () -> use(8, 0, 3));
        test.step(352, this::held);
        return 353;
    }

    private void afterRestart() {
        if (SignalLogic.at(world, x + 3, y, z + 3) != null) {
            held();
        }
        for (int i = 2; i <= 9; i++) {
            for (int j = 2; j <= 3; j++) {
                Blocks.place(world, x + i, y, z + j, "air", UP);
            }
        }
    }

    private void held() {
        test.expect(signals.strength(x + 2, y, z + 3) == 15 && signals.strength(x + 3, y, z + 3) == 15,
            "a held switch toggles once, including across a server restart");
        test.expect(signals.strength(x + 8, y, z + 3) == 15 && signals.strength(x + 9, y, z + 2) == 15
            && SignalLogic.at(world, x + 9, y, z + 3) != null && signals.strength(x + 9, y, z + 3) == 0,
            "a held clock never resamples later data, including across a server restart");
    }

    private void put(int i, int h, int j, String item) {
        test.place(x + i, y + h, z + j, item, UP);
    }

    private void use(int i, int h, int j) {
        test.expect(LeverInteraction.use(world, x + i, y + h, z + j), "throw memory switch " + i + "," + h + "," + j);
    }

    private void place(int i, int h, int j, String name, Direction front) {
        test.expect(Blocks.place(world, x + i, y + h, z + j, "Signals_" + name,
            SignalPlacement.along(front.dx, front.dz)), "place " + name + " toward " + front);
    }

    private void build() {
        for (Plate p : PLATES) {
            for (boolean rotated : new boolean[]{false, true}) {
                int h = p.h(rotated);
                Direction front = p.face(rotated);
                if (!rotated) {
                    place(p.i, h, p.j, p.name, front);
                }
                for (Direction face : new Direction[]{NORTH, SOUTH, EAST, WEST}) {
                    boolean end = face.axis() == front.axis();
                    if (!end && p.toggle()) {
                        continue;
                    }
                    boolean output = face == front || p.latch() && end;
                    if (output && rotated) {
                        // The reverse output drives a solid block, the front a direct receiver.
                        if (face == front) {
                            put(p.i + face.dx, h, p.j + face.dz, DISPLAY);
                        } else {
                            put(p.i + face.dx, h, p.j + face.dz, "Rock_Stone");
                            put(p.i + 2 * face.dx, h, p.j + 2 * face.dz, WIRE);
                        }
                    } else {
                        put(p.i + face.dx, h, p.j + face.dz, WIRE);
                        put(p.i + 2 * face.dx, h, p.j + 2 * face.dz, output ? DISPLAY : LEVER);
                    }
                }
                if (rotated) {
                    place(p.i, h, p.j, p.name, front);
                }
            }
        }
    }

    private void trace() {
        int step = (int) (signals.stepCount() - start);
        if (step != checked && step < INPUT.length) {
            test.expect(step == checked + 1, "observe memory step " + step);
            checked = step;
            check(step);
        }
    }

    private void check(int step) {
        for (Plate plate : PLATES) {
            for (boolean rotated : new boolean[]{false, true}) {
                verify(plate, rotated, step);
            }
        }
    }

    private void verify(Plate p, boolean rotated, int step) {
        Direction front = p.face(rotated);
        int h = p.h(rotated);
        int cx = x + p.i, cy = y + h, cz = z + p.j;
        int input = p.inputs(INPUT[step]);
        int output = p.trace.charAt(step) == '1' ? 15 : 0;
        int back = p.latch() && BACK.charAt(step) == '1' ? 15 : 0;
        int mask = (input & 3) | (output > 0 ? 4 : 0) | (back > 0 || (input & 4) != 0 ? 8 : 0);
        String picture = mask == 0 ? Blocks.DEFAULT_STATE : "Gate" + mask;
        int displayOffset = rotated ? 1 : 2;
        var logic = SignalLogic.at(world, cx, cy, cz);
        var probe = Inspector.inspect(world, cx, cy, cz);
        String label = p.name + " facing " + front + " step " + step;
        test.expect(logic != null && logic.output() == output && logic.rearOutput() == back
            && picture.equals(Blocks.state(world, cx, cy, cz))
            && SignalInputs.level(world, cx + displayOffset * front.dx, cy, cz + displayOffset * front.dz) == output,
            label + " expected " + picture + ", got " + Blocks.state(world, cx, cy, cz) + " " + probe);
        if (p.latch()) {
            // The regular row has wire then display. The turned row has stone then wire.
            int wireOffset = rotated ? 2 : 1;
            int wire = signals.strength(cx - wireOffset * front.dx, cy, cz - wireOffset * front.dz);
            test.expect(wire == back && probe.contains("Front " + output + " / 15 · Back " + back + " / 15"),
                label + " expected back wire " + back + ", got " + wire + " " + probe);
            if (!rotated) {
                int display = SignalInputs.level(world, cx - 2 * front.dx, cy, cz - 2 * front.dz);
                test.expect(display == back, label + " expected back display " + back + ", got " + display);
            }
        }
        if (logic != null && (step == 1 || step == 2 || step == 6 || step == 7 || step == 13)) {
            var saved = SignalLogic.CODEC.encode(logic, new ExtraInfo()).asDocument();
            var copy = SignalLogic.CODEC.decode(saved, new ExtraInfo()).clone();
            test.expect(saved.getInt32("Kind").getValue() == p.kind
                && saved.equals(SignalLogic.CODEC.encode(copy, new ExtraInfo()))
                && copy.output() == output && copy.rearOutput() == back
                && (!p.toggle() || saved.getBoolean("PulseInput").getValue() == ((input & 4) != 0))
                && (p.kind != 23 || saved.getBoolean("PulseInput").getValue() == ((input & 3) != 0)),
                label + " keeps the sampled edge, stored value and next transition");
        }
        int changes = step + 1 == INPUT.length ? 0 : input ^ p.inputs(INPUT[step + 1]);
        Direction left = Direction.of(front.dz, 0, -front.dx);
        for (int bit : rotated ? new int[]{4, 2, 1} : new int[]{1, 2, 4}) {
            if ((changes & bit) != 0) {
                Direction d = bit == 1 ? left : bit == 2 ? left.opposite() : front.opposite();
                use(p.i + 2 * d.dx, h, p.j + 2 * d.dz);
            }
        }
    }
}
