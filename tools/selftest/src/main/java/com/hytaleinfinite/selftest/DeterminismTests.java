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
import com.hytaleinfinite.signals.SignalTimer;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Four rotated boards play the same score, then every board is rebuilt in the opposite order. */
final class DeterminismTests {
    private static final int LAST = 58;
    private record Board(int i, int j, Direction front) {
        int x(int ahead, int left) { return i + ahead * front.dx + left * front.dz; }
        int z(int ahead, int left) { return j + ahead * front.dz - left * front.dx; }
    }

    private record Cell(int ahead, int left, int h, String block) {}
    private static final List<Cell> CELLS = List.of(
        // Clock -> short pulse -> divide by two -> delay -> receiver.
        new Cell(-4, -4, 0, "Lever"), new Cell(-3, -4, 0, "Timer"), new Cell(-2, -4, 0, "Wire"),
        new Cell(-1, -4, 0, "Pulse_Gate"), new Cell(0, -4, 0, "Toggle_Gate"),
        new Cell(1, -4, 0, "Repeater"), new Cell(2, -4, 0, "Display"),
        // The clock's own output reaches its stop input. Its last high step must still finish.
        new Cell(-5, -1, 0, "Lever"), new Cell(-4, -1, 0, "Wire"), new Cell(-3, -1, 0, "Timer"),
        new Cell(-2, -1, 0, "Wire"), new Cell(-2, 0, 0, "Wire"), new Cell(-3, 0, 0, "Wire"),
        new Cell(-4, 0, 0, "Wire"),
        // A faster feedback path and its stop switch.
        new Cell(2, -1, 0, "Lever"), new Cell(2, 0, 0, "NOR"), new Cell(3, 0, 0, "Wire"),
        new Cell(3, 1, 0, "Wire"), new Cell(2, 1, 0, "Wire"),
        // Latch and edge register, with two independent switches per clock.
        new Cell(-4, 4, 0, "Display"), new Cell(-3, 4, 0, "Latch"), new Cell(-2, 4, 0, "Display"),
        new Cell(-3, 3, 0, "Lever"), new Cell(-3, 5, 0, "Lever"),
        new Cell(1, 4, 0, "Lever"), new Cell(2, 4, 0, "Data_Register"), new Cell(3, 4, 0, "Display"),
        new Cell(2, 3, 0, "Lever"), new Cell(2, 5, 0, "Lever"),
        // A second floor for independent pulse consumers and an observer facing a stone.
        new Cell(-4, -4, 4, "Button"), new Cell(-3, -4, 4, "Wire"), new Cell(-2, -4, 4, "Lamp"),
        new Cell(-4, -3, 4, "Bell"), new Cell(-3, -5, 4, "Note_Block"),
        new Cell(0, 0, 4, "Observer"), new Cell(1, 0, 4, "Rock_Stone"), new Cell(-1, 0, 4, "Display")
    );

    private record Frame(int clock, int next, int pulse, int bit, int delayed, int feedbackClock,
                         int oscillator, int front, int back, int data, int button, int glow,
                         boolean lamp, boolean bell, String note, int observer) {}

    private final SelfTest test;
    private final World world;
    private final SignalNetwork network;
    private final Board[] boards;
    private final Frame[] reference = new Frame[LAST + 1];
    private final int y;
    private long origin;
    private int seen;
    private boolean restarting;

    DeterminismTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.network = SignalNetwork.of(world);
        this.y = y;
        boards = new Board[] {new Board(x + 6, z + 6, EAST), new Board(x + 20, z + 6, NORTH),
            new Board(x + 6, z + 20, SOUTH), new Board(x + 20, z + 20, WEST)};
    }

    int schedule() {
        test.step(1, this::rates);
        test.step(1, this::readHeld);
        test.step(8, this::releaseHeld);
        round(2, false);
        round(120, true);
        test.step(232, this::leaveHeld);
        test.step(238, () -> {
            Board b = boards[0];
            test.expect(SignalLogic.at(world, b.i, y + 8, b.j).output() == 15,
                "select the front before holding both sides across a save");
            use(b, 0, 1, 8);
        });
        test.step(244, this::checkHeld);
        return 245;
    }

    // This small row is stationary. A subsequent server run can detect a duplicated toggle
    // or a lost latch selection before the other fixtures start changing their inputs.
    private void leaveHeld() {
        Board b = boards[0];
        for (Cell c : HELD) {
            int x = b.x(c.ahead, c.left), z = b.z(c.ahead, c.left);
            test.place(x, y + 7, z, "Rock_Stone", UP);
            if (!Blocks.place(world, x, y + 8, z, "Signals_" + c.block, SignalPlacement.along(1, 0))) {
                test.fail("could not place " + c.block + " on the saved row");
            }
        }
        use(b, 0, -1, 8);
        use(b, 4, 0, 8);
    }

    private static final List<Cell> HELD = List.of(
        new Cell(0, 0, 8, "Latch"), new Cell(0, -1, 8, "Lever"), new Cell(0, 1, 8, "Lever"),
        new Cell(4, 0, 8, "Lever"), new Cell(5, 0, 8, "Toggle_Gate"), new Cell(6, 0, 8, "Bell")
    );

    private void checkHeld() {
        Board b = boards[0];
        var latch = SignalLogic.at(world, b.i, y + 8, b.j);
        var toggle = SignalLogic.at(world, b.i + 5, y + 8, b.j);
        var bell = SignalTimer.at(world, b.i + 6, y + 8, b.j);
        test.expect(latch != null && latch.output() == 0 && latch.rearOutput() == 0
            && toggle != null && toggle.output() == 15 && bell != null
            && "Ring".equals(Blocks.state(world, b.i + 6, y + 8, b.j))
            && SignalTimer.CODEC.encode(bell, new ExtraInfo()).asDocument().getBoolean("InputHigh").getValue(),
            "held conflict, toggle and bell survive a save without another edge");
    }

    private void readHeld() {
        Board b = boards[0];
        restarting = SignalLogic.at(world, b.i + 5, y + 8, b.j) != null;
        if (restarting) {
            checkHeld();
            use(b, 0, 1, 8);
            use(b, 0, -1, 8);
        }
    }

    private void releaseHeld() {
        Board b = boards[0];
        if (restarting) {
            var latch = SignalLogic.at(world, b.i, y + 8, b.j);
            test.expect(latch != null && latch.output() == 15 && latch.rearOutput() == 0,
                "the stored front returns after releasing both sides following a server restart");
        }
        for (Cell c : HELD) {
            int x = b.x(c.ahead, c.left), z = b.z(c.ahead, c.left);
            Blocks.place(world, x, y + 8, z, "air", UP);
            Blocks.place(world, x, y + 7, z, "air", UP);
        }
    }

    private void rates() {
        // A common denominator gives an independent integer oracle, including ticks that
        // advance several steps and ticks that don't advance the simulation at all.
        int[] rates = {7, 61, 1, 29, 47, 13, 17, 30, 11, 60, 23, 20};
        long unit = 7L * 11 * 13 * 17 * 23 * 29 * 47 * 61 * 60;
        SignalNetwork.Clock clock = new SignalNetwork.Clock();
        long fraction = 0;
        int t = 0;
        for (; t < 2048; t++) {
            int rate = rates[(t * 7 + t / 13) % rates.length];
            fraction += 20 * (unit / rate);
            if (clock.advance(rate) != fraction / unit) {
                break;
            }
            fraction %= unit;
        }
        test.expect(t == 2048, "signal clock carries its fraction through " + t + " of 2,048 irregular ticks");
    }

    private void round(int at, boolean rebuilt) {
        test.step(at, this::clear);
        test.step(at + 2, () -> {
            for (int i = 0; i < boards.length; i++) {
                build(boards[i], (i % 2 == 1) != rebuilt);
            }
        });
        test.step(at + 10, () -> {
            origin = network.stepCount();
            seen = 0;
            check(0, rebuilt);
        });
        for (int tick = 11; tick <= 106; tick++) {
            test.step(at + tick, () -> {
                int step = (int) (network.stepCount() - origin);
                if (step > seen && step <= LAST) {
                    if (step != seen + 1) {
                        test.fail("missed a circuit step after " + seen);
                    }
                    seen = step;
                    check(step, rebuilt);
                }
            });
        }
        test.step(at + 108, () -> {
            test.expect(seen == LAST, "read the complete circuit trace, rebuilt " + rebuilt);
            clear();
        });
    }

    private void clear() {
        for (Board b : boards) {
            for (Cell c : CELLS) {
                int x = b.x(c.ahead, c.left), z = b.z(c.ahead, c.left);
                Blocks.place(world, x, y + c.h, z, "air", UP);
                Blocks.place(world, x, y + c.h - 1, z, "air", UP);
            }
        }
    }

    private void build(Board b, boolean reverse) {
        for (Cell c : reverse ? CELLS.reversed() : CELLS) {
            int x = b.x(c.ahead, c.left), z = b.z(c.ahead, c.left);
            test.place(x, y + c.h - 1, z, "Rock_Stone", UP);
            String id = "Signals_" + c.block;
            switch (c.block) {
                case "Timer", "Pulse_Gate", "Toggle_Gate", "Repeater", "NOR", "Latch", "Data_Register" -> {
                    if (!Blocks.place(world, x, y + c.h, z, id, SignalPlacement.along(b.front.dx, b.front.dz))) {
                        test.fail("could not place rotated " + id + " facing " + b.front);
                    }
                }
                case "Observer" -> test.place(x, y + c.h, z, id, b.front);
                case "Rock_Stone" -> test.place(x, y + c.h, z, c.block, UP);
                default -> test.place(x, y + c.h, z, id, UP);
            }
        }
        use(b, -4, -4, 0);
        use(b, -5, -1, 0);
        use(b, 2, -1, 0);
        use(b, -3, -5, 4);
    }

    private void use(Board b, int a, int l, int h) {
        if (!LeverInteraction.use(world, b.x(a, l), y + h, b.z(a, l))) {
            test.fail("could not switch " + b.front + " circuit at " + a + "," + l + "," + h);
        }
    }

    private void change(Board b, int step, boolean reversed) {
        if (step == 0) {
            use(b, -4, -4, 0);
            use(b, -5, -1, 0);
            use(b, 2, -1, 0);
            use(b, -3, 3, 0);
            use(b, 1, 4, 0);
            use(b, 2, 5, 0);
        }
        if (step == 0 || step == 24) {
            use(b, -4, -4, 4);
        }
        if (step == 0 || step == 3 || step == 9) {
            // The middle change is inside the observer pulse and must be absorbed.
            test.place(b.x(1, 0), y + 4, b.z(1, 0), step == 3 ? "Rock_Stone" : "air", UP);
        }
        if (step == 3 || step == 12) {
            use(b, -3, 5, 0);
        }
        if (step == 15) {
            use(b, -3, 3, 0);
        }
        if (step == 4 || step == 16) {
            use(b, 1, 4, 0);
        }
        if (step == 4 || step == 8 || step == 20) {
            // An uninterrupted clock remains high across a handoff. Releasing both
            // latch inputs in the same sample must restore the saved side.
            for (int side : reversed ? new int[]{5, 3} : new int[]{3, 5}) {
                use(b, 2, side, 0);
                if (step != 4) {
                    use(b, -3, side, 0);
                }
            }
        }
        if (step == 11 || step == 16 || step == 21) {
            use(b, 2, 5, 0);
        }
        if (step == 12) {
            use(b, 2, 3, 0);
        }
        if (step == 30) {
            use(b, 2, -1, 0);
        }
    }

    private static int on(boolean value) { return value ? 15 : 0; }

    private static Frame expected(int t) {
        boolean button = t >= 1 && t <= 20 || t >= 25 && t <= 44;
        int press = button ? (t <= 20 ? 21 : 45) - t : 0;
        int glow = t >= 21 && t <= 24 ? 25 - t : t >= 45 && t <= 48 ? 49 - t : 0;
        return new Frame(on(t >= 11 && (t - 11) % 10 < 2), t == 0 ? 0 : 10 - (t - 1) % 10,
            on(t >= 12 && (t - 12) % 10 < 2), on(t >= 13 && (t - 13) % 20 < 10),
            on(t >= 15 && (t - 15) % 20 < 10), on(t >= 11 && (t - 11) % 12 < 2),
            on(t >= 2 && t <= 30 && t % 2 == 0), on(t >= 2 && t < 5 || t >= 10 && t < 14),
            on(t < 2 || t >= 14 && t < 17 || t >= 22), on(t >= 2 && t < 14 || t >= 23),
            press, glow, button || glow > 0, button, button ? "Lit1" : "Pitch1",
            on(t == 3 || t == 4 || t == 12 || t == 13));
    }

    private int input(Board b, int a, int l, int h) {
        return SignalInputs.level(world, b.x(a, l), y + h, b.z(a, l));
    }

    private int strength(Board b, int a, int l) {
        return network.strength(b.x(a, l), y, b.z(a, l));
    }

    private Frame frame(Board b) {
        return new Frame(strength(b, -2, -4), SignalLogic.at(world, b.x(-3, -4), y, b.z(-3, -4)).remaining(),
            strength(b, -1, -4), strength(b, 0, -4), input(b, 2, -4, 0), strength(b, -3, -1), strength(b, 2, 0),
            input(b, -2, 4, 0), input(b, -4, 4, 0), input(b, 3, 4, 0),
            SignalTimer.at(world, b.x(-4, -4), y + 4, b.z(-4, -4)).remaining(),
            SignalTimer.at(world, b.x(-2, -4), y + 4, b.z(-2, -4)).remaining(),
            "On".equals(Blocks.state(world, b.x(-2, -4), y + 4, b.z(-2, -4))),
            "Ring".equals(Blocks.state(world, b.x(-4, -3), y + 4, b.z(-4, -3))),
            Blocks.state(world, b.x(-3, -5), y + 4, b.z(-3, -5)), input(b, -1, 0, 4));
    }

    private void check(int step, boolean rebuilt) {
        Frame expected = expected(step);
        for (int i = 0; i < boards.length; i++) {
            Board b = boards[i];
            Frame actual = frame(b);
            if (!rebuilt && i == 0) {
                reference[step] = actual;
            }
            boolean match = actual.equals(expected) && actual.equals(reference[step]);
            String label = b.front + " circuit step " + step + (rebuilt ? " after rebuild" : "");
            test.expect(match, match ? label : label + " expected " + expected + ", got " + actual);
            if (step == 18 || step == 50) {
                boolean warned = Inspector.inspect(world, b.x(2, 0), y, b.z(2, 0)).stream()
                    .anyMatch(line -> line.contains("Rapid switching"));
                test.expect(warned == (step == 18), label + " marks only sustained rapid feedback");
            }
            if (i == 0 && (step == 1 || step == 4 || step == 11 || step == 12 || step == 17
                    || step == 20 || step == 21 || step == 24 || step == 25 || step == 48)) {
                saved(b, label, rebuilt);
            }
            change(b, step, (i % 2 == 1) != rebuilt);
        }
    }

    private void saved(Board b, String label, boolean restore) {
        boolean exact = true;
        for (Cell c : CELLS) {
            int x = b.x(c.ahead, c.left), z = b.z(c.ahead, c.left);
            var logic = SignalLogic.at(world, x, y + c.h, z);
            if (logic != null) {
                var data = SignalLogic.CODEC.encode(logic, new ExtraInfo());
                var copy = SignalLogic.CODEC.decode(data, new ExtraInfo()).clone();
                exact &= !logic.sleeping() && data.equals(SignalLogic.CODEC.encode(copy, new ExtraInfo()));
                if (restore && !c.block.equals("NOR")) {
                    // Preserve the oscillator's transient Probe history. All other controls
                    // continue the trace on a fresh placement with the saved events.
                    replace(c, x, z);
                    var placed = SignalLogic.at(world, x, y + c.h, z);
                    SignalLogic.CODEC.decode(data, placed, new ExtraInfo());
                    exact &= logic != placed && data.equals(SignalLogic.CODEC.encode(placed, new ExtraInfo()));
                }
            }
            var timer = SignalTimer.at(world, x, y + c.h, z);
            if (timer != null) {
                var data = SignalTimer.CODEC.encode(timer, new ExtraInfo());
                var copy = SignalTimer.CODEC.decode(data, new ExtraInfo()).clone();
                exact &= data.equals(SignalTimer.CODEC.encode(copy, new ExtraInfo()));
                if (c.block.equals("Lamp") || c.block.equals("Bell") || c.block.equals("Note_Block")) {
                    exact &= data.asDocument().getBoolean("InputHigh").getValue() == (input(b, c.ahead, c.left, c.h) > 0);
                }
                if (restore && !c.block.equals("Display")) {
                    replace(c, x, z);
                    var placed = SignalTimer.at(world, x, y + c.h, z);
                    SignalTimer.CODEC.decode(data, placed, new ExtraInfo());
                    exact &= timer != placed && data.equals(SignalTimer.CODEC.encode(placed, new ExtraInfo()));
                }
            }
        }
        test.expect(exact, label + " saves held inputs, conflicts, queued events and active pulse phases");
    }

    private void replace(Cell c, int x, int z) {
        int h = y + c.h;
        var rotation = Blocks.rotation(world, x, h, z);
        String state = Blocks.state(world, x, h, z);
        test.place(x, h, z, "air", UP);
        if (!Blocks.place(world, x, h, z, "Signals_" + c.block, rotation)
                || !Blocks.setState(world, x, h, z, state)) {
            test.fail("could not restore " + c.block + " in state " + state);
        }
    }
}
