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

/** A shared trunk built in both orders, six parallel logic functions and isolated surface wiring. */
final class BundledWireTests {
    private static final String[] COLOURS = {
        "White", "Orange", "Magenta", "Light_Blue", "Yellow", "Lime", "Pink", "Gray",
        "Light_Gray", "Cyan", "Purple", "Blue", "Brown", "Green", "Red", "Black"
    };
    private static final String LEVER = "Signals_Lever";
    private static final String BUNDLE = "Signals_Bundled_Wire";
    private static final String TAP = "Signals_Channel_Tap";
    private static final String RIBBON = "Signals_Ribbon_Display";
    private static final String GATE = "Signals_Bundled_Gate";
    private static final String WIRE = "Signals_Wire";
    private static final String DISPLAY = "Signals_Display";
    private static final String ROCK = "Rock_Stone";
    private static final int[] INPUT = {
        0, 1, 2, 4, 8, 16, 32, 64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384, 32768,
        0xaaaa, 0x5555, 0x349e, 0xffff, 0, 0x8001, 0
    };
    // Both sides carry green. Only the left carries white, and only the right carries black.
    // Each new operation is sampled for one step before it reaches the front.
    private static final int[] OUTPUT = {
        0, 0, 0x2000, 0x2000, 0xa001, 0xa001, 0x8001, 0x8001,
        0xdfff, 0xdfff, 0x5ffe, 0x5ffe, 0x7ffe, 0x7ffe, 0x2000, 0x2000, 0x8000
    };

    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;
    private final int x, y, z;
    private long start;
    private int checked;

    BundledWireTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        signals = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(120, () -> {
            if (SignalLogic.at(world, x + 19, y + 6, z + 21) != null) {
                held();
            }
            clear();
        });
        test.step(224, this::build);
        test.step(232, () -> {
            start = signals.stepCount();
            check(0);
        });
        for (int tick = 233; tick <= 274; tick++) {
            test.step(tick, this::trace);
        }
        test.step(275, () -> {
            test.expect(checked == INPUT.length - 1, "observed every channel transition");
            clear();
        });
        test.step(284, this::persistent);
        test.step(293, this::held);
        return 294;
    }

    private static String lead(int colour) { return "Signals_Insulated_" + COLOURS[colour - 1]; }

    private void put(int i, int h, int j, String id) {
        test.place(x + i, y + h, z + j, id, UP);
    }

    private void point(int i, int h, int j, String id, Direction face) {
        test.expect(Blocks.place(world, x + i, y + h, z + j, id, SignalPlacement.along(face.dx, face.dz)),
            "place " + id + " facing " + face);
    }

    private void use(int i, int h, int j) {
        test.expect(LeverInteraction.use(world, x + i, y + h, z + j), "operate signal part " + i + "," + h + "," + j);
    }

    private void erase(int h, int x0, int x1, int z0, int z1) {
        for (int i = x0; i <= x1; i++) {
            for (int j = z0; j <= z1; j++) {
                Blocks.place(world, x + i, y + h, z + j, "air", UP);
            }
        }
    }

    private void clear() {
        erase(0, 3, 27, 3, 7);
        erase(3, 20, 24, 3, 27);
        erase(0, 0, 24, 9, 13);
        erase(0, 1, 8, 16, 16);
        erase(1, 4, 8, 16, 16);
        for (int h = 0; h <= 2; h++) {
            erase(h, 9, 11, 20, 21);
        }
        erase(6, 9, 15, 6, 14);
        erase(6, 15, 24, 20, 23);
    }

    // Quarter-turn and reverse the second rig to vary both face and traversal order.
    private static int ix(int i, int h, int j) { return h == 3 ? 27 - j : i; }
    private static int iz(int i, int h, int j) { return h == 3 ? i : j; }

    private void row(int i, int h, int j, String item) {
        put(ix(i, h, j), h, iz(i, h, j), item);
    }

    private int display(int i, int h, int j) {
        return SignalInputs.level(world, x + ix(i, h, j), y + h, z + iz(i, h, j));
    }

    private String state(int i, int h, int j) {
        return Blocks.state(world, x + ix(i, h, j), y + h, z + iz(i, h, j));
    }

    private int mask(int i, int h, int j) {
        int bits = 0;
        for (int c = 1; c <= COLOURS.length; c++) {
            int level = signals.channelLevel(x + ix(i, h, j), y + h, z + iz(i, h, j), c);
            if (level != 0) {
                if (level != 15) {
                    return -1; // These rigs use full-strength switches only.
                }
                bits |= 1 << (c - 1);
            }
        }
        return bits;
    }

    private void build() {
        for (int h : new int[]{0, 3}) {
            for (int i = 3; i <= 24; i++) {
                row(h == 0 ? i : 27 - i, h, 5, BUNDLE);
            }
            for (int n = 0; n < 16; n++) {
                int c = h == 0 ? n : 15 - n;
                row(c + 6, h, 3, LEVER);
                row(c + 6, h, 4, lead(c + 1));
                row(c + 6, h, 6, lead(c + 1));
                row(c + 6, h, 7, DISPLAY);
            }
            point(ix(25, h, 5), h, iz(25, h, 5), TAP, h == 0 ? EAST : SOUTH);
            row(26, h, 5, WIRE);
            row(27, h, 5, DISPLAY);
            point(ix(3, h, 6), h, iz(3, h, 6), RIBBON, h == 0 ? SOUTH : WEST);
            row(3, h, 7, DISPLAY);
        }
        // Weak blue into a loop with a stronger removable blue source and an unrelated red lead.
        put(0, 0, 11, LEVER);
        for (int i = 1; i <= 15; i++) {
            put(i, 0, 11, WIRE);
        }
        put(16, 0, 11, lead(12));
        for (int i = 17; i <= 22; i++) {
            put(i, 0, 11, BUNDLE);
        }
        put(17, 0, 12, lead(12));
        put(16, 0, 12, LEVER);
        put(18, 0, 12, lead(15));
        put(18, 0, 13, DISPLAY);
        put(20, 0, 10, WIRE);
        put(20, 0, 9, DISPLAY);
        put(22, 0, 10, LEVER);
        put(22, 0, 12, DISPLAY);
        put(23, 0, 11, lead(12));
        put(24, 0, 11, DISPLAY);
        put(19, 0, 12, BUNDLE);
        put(20, 0, 12, BUNDLE);
        // Strong power through a solid, a stair rise, a coloured exit and a scalar gate.
        test.place(x + 1, y, z + 16, LEVER, WEST);
        put(2, 0, 16, ROCK);
        put(3, 0, 16, lead(6));
        put(4, 0, 16, BUNDLE);
        put(5, 0, 16, ROCK);
        put(5, 1, 16, BUNDLE);
        put(6, 1, 16, lead(6));
        point(7, 1, 16, "Signals_Diode", EAST);
        put(8, 1, 16, DISPLAY);
        // Top, wall and underside of one support.
        put(10, 1, 20, ROCK);
        put(9, 2, 20, LEVER);
        put(10, 2, 20, lead(3));
        test.place(x + 11, y + 1, z + 20, BUNDLE, EAST);
        test.place(x + 10, y, z + 20, lead(3), DOWN);
        test.place(x + 11, y + 1, z + 21, lead(8), EAST);
        // Both side inputs stop at the plate. Leave a one-block gap around the output line.
        point(12, 6, 10, GATE, SOUTH);
        for (int side : new int[]{-1, 1}) {
            for (int j = 6; j <= 10; j++) {
                put(12 + side, 6, j, BUNDLE);
            }
            for (int j : new int[]{6, 8, 10}) {
                put(12 + 2 * side, 6, j, lead(j == 6 ? 1 : j == 8 ? 14 : 16));
                put(12 + 3 * side, 6, j, LEVER);
            }
        }
        put(12, 6, 9, LEVER); // The rear is closed, even to a direct source.
        put(12, 6, 11, BUNDLE);
        put(12, 6, 12, BUNDLE);
        put(12, 6, 13, BUNDLE);
        put(12, 6, 14, DISPLAY);
    }

    private void trace() {
        int step = (int) (signals.stepCount() - start);
        if (step != checked && step < INPUT.length) {
            test.expect(step == checked + 1, "observe bundled step " + step);
            checked = step;
            check(step);
        }
    }

    private void check(int step) {
        for (int h : new int[]{0, 3}) {
            int bits = INPUT[step];
            int shown = 0;
            for (int c = 0; c < 16; c++) {
                if (display(c + 6, h, 7) == 15) {
                    shown |= 1 << c;
                }
            }
            int trunk = mask(24, h, 5);
            int ribbon = mask(3, h, 6);
            String label = "bundled row " + h + " step " + step;
            test.expect(shown == bits && trunk == bits && ribbon == bits,
                label + " expected " + bits + " got outputs " + shown + ", trunk " + trunk + ", ribbon " + ribbon);
            int channel = (step == 0 ? 0 : step - 1) % 16 + 1;
            boolean high = (bits & 1 << (channel - 1)) != 0;
            int bank = step % 4 + 1;
            int lights = bits >> ((bank - 1) * 4) & 15;
            String tap = !high && channel == 1 ? Blocks.DEFAULT_STATE : (high ? "On" : "Off") + channel;
            String screen = lights == 0 && bank == 1 ? Blocks.DEFAULT_STATE : "Bank" + bank + "_" + lights;
            test.expect(tap.equals(state(25, h, 5)) && display(27, h, 5) == (high ? 15 : 0)
                    && screen.equals(state(3, h, 6)) && display(3, h, 7) == 0,
                label + " expected " + tap + " and " + screen + " got " + state(25, h, 5) + " and " + state(3, h, 6));
            if (step + 1 < INPUT.length) {
                if (step > 0) {
                    use(ix(25, h, 5), h, iz(25, h, 5));
                }
                use(ix(3, h, 6), h, iz(3, h, 6));
                int flips = bits ^ INPUT[step + 1];
                for (int n = 0; n < 16; n++) {
                    int c = h == 0 ? n : 15 - n;
                    if ((flips & 1 << c) != 0) {
                        use(ix(c + 6, h, 3), h, iz(c + 6, h, 3));
                    }
                }
            }
        }
        checkGate(step);
        if (step >= 16) {
            cutGate(step);
        }
        checkSurface(step);
    }

    /** An interrupted bundled port cannot fall back to a direct or a single-colour output. */
    private void cutGate(int step) {
        if (step > 16) {
            int output = step < 21 ? 0 : 0x8000;
            test.expect(mask(12, 6, 10) == 0x8000 && mask(12, 6, 13) == output
                    && (step >= 21 || signals.strength(x + 12, y + 6, z + 11) == 0 && display(12, 6, 11) == 0),
                "cut and restore live bundled output at step " + step);
        }
        String replacement = switch (step) {
            case 16 -> "air";
            case 17 -> WIRE;
            case 18 -> lead(16);
            case 19 -> DISPLAY;
            case 20 -> BUNDLE;
            default -> null;
        };
        if (replacement != null) {
            put(12, 6, 11, replacement);
        }
    }

    private void checkGate(int step) {
        if (step >= OUTPUT.length) {
            return;
        }
        int expected = OUTPUT[step];
        int mode = step == 0 || step >= 13 ? 1 : (step - 1) / 2 + 1;
        int lamps = (step > 0 ? 3 : 0) | (expected == 0 ? 0 : 4);
        String picture = lamps == 0 ? Blocks.DEFAULT_STATE : "Mode" + mode + "_" + lamps;
        var logic = SignalLogic.at(world, x + 12, y + 6, z + 10);
        var probe = Inspector.inspect(world, x + 12, y + 6, z + 10);
        String label = "bundled gate step " + step;
        int front = mask(12, 6, 13);
        test.expect(logic != null && logic.operation() == mode && logic.channels() == expected
            && front == expected && picture.equals(state(12, 6, 10)) && display(12, 6, 14) == 0,
            label + " expected " + picture + " output " + expected + " got " + state(12, 6, 10) + " output " + front + " " + probe);
        test.expect(mask(13, 6, 10) == (step == 0 ? 0 : step >= 15 ? 0x8001 : 0x2001)
                && mask(11, 6, 10) == (step == 0 ? 0 : 0xa000),
            label + " output never drives inputs");
        if (logic != null && step % 2 == 1) {
            var saved = SignalLogic.CODEC.encode(logic, new ExtraInfo()).asDocument();
            var copy = SignalLogic.CODEC.decode(saved, new ExtraInfo()).clone();
            test.expect(saved.getInt32("Kind").getValue() == 26 && saved.getInt32("NextChannels").getValue() == OUTPUT[step + 1]
                && copy.remaining() == 1 && copy.channels() == expected && copy.operation() == mode
                && saved.equals(SignalLogic.CODEC.encode(copy, new ExtraInfo())), label + " saves committed and pending masks");
        }
        if (step == 0) {
            use(15, 6, 6);
            use(15, 6, 8);
            use(9, 6, 8);
            use(9, 6, 10);
            use(12, 6, 9);
        } else if (step == 14) {
            // Swap green for black while both inputs and the output stay lit.
            use(15, 6, 8);
            use(15, 6, 10);
        } else if (step % 2 == 0 && step < 14) {
            use(12, 6, 10);
        }
    }

    private void checkSurface(int step) {
        if (step == 0) {
            use(0, 0, 11);
            use(22, 0, 10);
            use(1, 0, 16);
            use(9, 2, 20);
            return;
        }
        int expected = step == 2 ? 15 : step <= 3 || step == 6 || step == 7 ? 1 : 0;
        int blue = signals.channelLevel(x + 22, y, z + 11, 12);
        test.expect(blue == expected && display(24, 0, 11) == (step == 6 ? 0 : expected)
                && signals.channelLevel(x + 22, y, z + 11, 15) == 0 && display(18, 0, 13) == 0
                && display(20, 0, 9) == 0 && display(22, 0, 12) == 0,
            "lossless loop step " + step + " expected blue " + expected + " got " + blue + " with no scalar or red leakage");
        boolean open = step != 2;
        test.expect(signals.strength(x + 3, y, z + 16) == 15 && signals.strength(x + 6, y + 1, z + 16) == (open ? 15 : 0)
            && state(4, 0, 16).contains("Up") == open && display(8, 1, 16) == (step == 1 || step == 3 ? 0 : 15),
            "stairs and delayed scalar gate step " + step + " got " + state(4, 0, 16));
        test.expect(signals.strength(x + 10, y, z + 20) == 15 && signals.strength(x + 11, y + 1, z + 21) == 0,
            "only the matching colour wraps from floor to wall to ceiling");
        if (step == 1 || step == 2) {
            use(16, 0, 12);
            put(4, 1, 16, step == 1 ? ROCK : "air");
        } else if (step == 3 || step == 7) {
            use(0, 0, 11);
        } else if (step == 5) {
            // A replacement has the same connection mask and a different colour.
            put(23, 0, 11, lead(15));
            use(0, 0, 11);
        } else if (step == 6) {
            put(23, 0, 11, lead(12));
        }
    }

    /** Leave the last bank, the last channel and a turned gate energized through a restart. */
    private void persistent() {
        put(17, 6, 20, LEVER);
        put(18, 6, 20, lead(16));
        put(19, 6, 20, BUNDLE);
        point(19, 6, 21, GATE, EAST);
        put(20, 6, 21, BUNDLE);
        put(21, 6, 21, BUNDLE);
        point(22, 6, 21, TAP, EAST);
        put(23, 6, 21, DISPLAY);
        point(21, 6, 22, RIBBON, SOUTH);
        use(17, 6, 20);
        use(19, 6, 21);
        for (int i = 1; i < 16; i++) {
            use(22, 6, 21);
        }
        for (int i = 1; i < 4; i++) {
            use(21, 6, 22);
        }
    }

    private void held() {
        var probe = Inspector.inspect(world, x + 21, y + 6, z + 22);
        var gate = Inspector.inspect(world, x + 19, y + 6, z + 21);
        test.expect(mask(20, 6, 21) == 0x8000 && "Mode2_5".equals(state(19, 6, 21))
                && "On16".equals(state(22, 6, 21)) && "Bank4_8".equals(state(21, 6, 22))
                && display(23, 6, 21) == 15 && probe.stream().anyMatch(line -> line.contains("Black 15"))
                && gate.contains("Front · Black"),
            "saved black channel, tap, bank and gate remain active " + gate + " " + probe);
    }
}
