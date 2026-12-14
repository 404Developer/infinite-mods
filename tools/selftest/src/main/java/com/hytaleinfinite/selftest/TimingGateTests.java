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

/** Exact pulse and hold traces, including a restart during a pulse and a last-step retrigger. */
final class TimingGateTests {
    private static final String TIMER = "Signals_Timer";
    private static final String EXTENDER = "Signals_Pulse_Extender";
    private static final String LEVER = "Signals_Lever";
    private static final String DISPLAY = "Signals_Display";
    private static final int CLOCK = -1;
    private static final int HOLD = 2;
    private record Line(int i, int j, Direction front, int setting, String time) {}
    private static final Line[] LINES = {
        new Line(4, 5, EAST, 1, "0.5 s"),
        new Line(11, 5, WEST, 2, "1 s"),
        new Line(4, 12, SOUTH, 3, "2 s"),
        new Line(11, 12, NORTH, 4, "4 s")
    };

    private final SelfTest test;
    private final World world;
    private final SignalNetwork network;
    private final int x, y, z;
    private long start;
    private int checked;

    TimingGateTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        network = SignalNetwork.of(world);
    }

    int schedule() {
        // Reuse the memory plate floors after the whole-world idle measurements.
        test.step(533, this::build);
        test.step(536, this::configure);
        test.step(538, () -> {
            start = network.stepCount();
            check(0);
            for (Line line : LINES) {
                flip(line, CLOCK);
                flip(line, HOLD);
            }
            switches();
        });
        for (int tick = 539; tick <= 664; tick++) {
            test.step(tick, () -> {
                int step = (int) (network.stepCount() - start);
                if (step != checked && step <= 83) {
                    test.expect(step == checked + 1, "read timing plates at step " + step);
                    checked = step;
                    check(step);
                }
            });
        }
        test.step(665, () -> {
            test.expect(checked == 83, "read the falling edge of the four-second timer");
            for (int h : new int[]{CLOCK, HOLD}) {
                for (int i = 1; i <= 14; i++) {
                    for (int j = 2; j <= 14; j++) {
                        Blocks.place(world, x + i, y + h, z + j, "air", UP);
                    }
                }
            }
        });
        return 666;
    }

    private void put(int i, int h, int j, String id) {
        test.place(x + i, y + h, z + j, id, UP);
    }

    private void plate(int i, int h, int j, String id, Direction front) {
        test.expect(Blocks.place(world, x + i, y + h, z + j, id, SignalPlacement.along(front.dx, front.dz)),
            "place " + id + " toward " + front);
    }

    private void use(int i, int h, int j) {
        test.expect(LeverInteraction.use(world, x + i, y + h, z + j), "operate timing control " + i + "," + h + "," + j);
    }

    private void flip(Line line, int h) {
        use(line.i - line.front.dx, h, line.j - line.front.dz);
    }

    private void switches() {
        use(3, CLOCK, 8);
        use(11, HOLD, 8);
    }

    private void build() {
        for (Line line : LINES) {
            int i = line.i, j = line.j, dx = line.front.dx, dz = line.front.dz;
            for (int h : new int[]{CLOCK, HOLD}) {
                put(i - dx, h, j - dz, LEVER);
                flip(line, h);
                plate(i, h, j, h == CLOCK ? TIMER : EXTENDER, line.front);
                put(i + dx, h, j + dz, "Signals_Wire");
                put(i + 2 * dx, h, j + 2 * dz, DISPLAY);
                put(i + dz, h, j - dx, DISPLAY);
            }
        }
        // Direct clock-to-hold links with opposite rotations and opposite placement orders.
        put(3, CLOCK, 8, LEVER);
        plate(4, CLOCK, 8, TIMER, EAST);
        plate(5, CLOCK, 8, EXTENDER, EAST);
        put(6, CLOCK, 8, DISPLAY);
        put(8, HOLD, 8, DISPLAY);
        plate(9, HOLD, 8, EXTENDER, WEST);
        plate(10, HOLD, 8, TIMER, WEST);
        put(11, HOLD, 8, LEVER);
        switches();
    }

    private void configure() {
        for (Line line : LINES) {
            for (int h : new int[]{CLOCK, HOLD}) {
                int clicks = line.setting == 1 ? 4 : line.setting - 1;
                for (int n = 0; n < clicks; n++) {
                    use(line.i, h, line.j);
                }
                int cx = x + line.i, cy = y + h, cz = z + line.j;
                var probe = Inspector.inspect(world, cx, cy, cz);
                String label = h == CLOCK ? "Interval " + line.time + " · Pulse 0.1 s" : "Hold " + line.time;
                test.expect(SignalLogic.at(world, cx, cy, cz).delay() == line.setting && probe.contains(label),
                    "F selects " + label + " " + probe);
            }
        }
    }

    private void check(int step) {
        for (Line line : LINES) {
            boolean pulse = switch (line.setting) {
                // Stop on the due step. The current pulse finishes, the next interval starts on step 15.
                case 1 -> step == 11 || step == 12 || step >= 25 && (step - 25) % 10 < 2;
                // Reset a running one-second interval to two seconds after step 29.
                case 2 -> step == 21 || step == 22 || step == 69 || step == 70;
                case 3 -> step == 41 || step == 42 || step == 81 || step == 82;
                default -> step == 81 || step == 82;
            };
            boolean held = switch (line.setting) {
                // Retrigger on the last hold step, then send an isolated one-step input.
                case 1 -> step <= 22 || step >= 27 && step <= 37;
                case 2 -> step < 44;
                case 3 -> step < 42;
                default -> step < 82;
            };
            verify(line, CLOCK, step, pulse ? 15 : 0);
            verify(line, HOLD, step, held ? 15 : 0);
        }
        int linked = step >= 12 && step < 54 ? 15 : 0;
        test.expect(SignalInputs.level(world, x + 6, y + CLOCK, z + 8) == linked
            && SignalInputs.level(world, x + 8, y + HOLD, z + 8) == linked,
            "repeated pulses bridge two opposite builds through step " + step);
        switch (step) {
            case 4 -> use(11, HOLD, 5);
            case 10 -> {
                flip(LINES[0], CLOCK);
                flip(LINES[0], HOLD);
            }
            case 11, 25, 26 -> flip(LINES[0], HOLD);
            case 14 -> flip(LINES[0], CLOCK);
            case 29 -> use(11, CLOCK, 5);
            case 44 -> switches();
        }
    }

    private void verify(Line line, int h, int step, int expected) {
        int cx = x + line.i, cy = y + h, cz = z + line.j;
        int dx = line.front.dx, dz = line.front.dz;
        int wire = network.strength(cx + dx, cy, cz + dz);
        int display = SignalInputs.level(world, cx + 2 * dx, cy, cz + 2 * dz);
        int side = SignalInputs.level(world, cx + dz, cy, cz - dx);
        SignalLogic logic = SignalLogic.at(world, cx, cy, cz);
        String label = (h == CLOCK ? TIMER : EXTENDER) + " setting " + line.setting + " step " + step;
        test.expect(logic.output() == expected && wire == expected && display == expected && side == 0,
            label + " expected " + expected + ", got " + logic.output() + "/" + wire + "/" + display + " side " + side);
        if (step == 1 || step == 11 || step == 81) {
            var saved = SignalLogic.CODEC.encode(logic, new ExtraInfo());
            SignalLogic copy = SignalLogic.CODEC.decode(saved, new ExtraInfo()).clone();
            test.expect(saved.equals(SignalLogic.CODEC.encode(copy, new ExtraInfo()))
                && copy.output() == expected && copy.remaining() == logic.remaining() && copy.delay() == logic.delay(),
                label + " saves the active interval and pulse");
        }
        if (line.setting == 4 && (step == 0 || step == 41 || step == 81)) {
            String expectedState = switch (step) {
                case 0 -> h == CLOCK ? "Stopped" : "Live";
                case 41 -> h == CLOCK ? "Dial4" : "Hold5";
                default -> h == CLOCK ? "Pulse" : "Hold1";
            };
            String picture = Blocks.state(world, cx, cy, cz);
            test.expect(picture.equals("Time4" + expectedState), label + " expected " + expectedState + ", got " + picture);
        }
    }
}
