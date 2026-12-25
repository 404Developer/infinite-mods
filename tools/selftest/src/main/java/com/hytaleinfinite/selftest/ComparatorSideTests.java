package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Every part that sends its signal into the side of a comparator counts there, whichever way the pair faces. */
final class ComparatorSideTests {
    private static final String LEVER = "Signals_Lever", STONE = "Rock_Stone";

    /** A part beside the comparator, with the switches that turn it on. */
    private enum Side {
        REPEATER("Signals_Repeater", false), DIODE("Signals_Diode", false), OR("Signals_OR", false),
        AND("Signals_AND", false), NOT("Signals_NOT", true), LATCH("Signals_Latch", true),
        OBSERVER("Signals_Observer", false), LEVER_ONLY(LEVER, false), TORCH("Signals_Torch", false),
        BUTTON("Signals_Button", false), WIRE("Signals_Wire", false), SOURCE("Signals_Constant", true);

        final String id;
        final boolean atRest;

        Side(String id, boolean atRest) {
            this.id = id;
            this.atRest = atRest;
        }

        /** A switch or torch sends no signal of its own into a side. */
        boolean counts() { return this != LEVER_ONLY && this != TORCH && this != BUTTON; }
    }

    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    ComparatorSideTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        int n = 0;
        for (var side : Side.values()) {
            var rigs = new ArrayList<Rig>();
            for (var front : List.of(EAST, SOUTH, WEST, NORTH)) {
                // Sixteen to a floor, each in its own eight blocks.
                rigs.add(new Rig(test, world, x + 4 + n % 4 * 8, y + n / 16 * 4, z + 4 + n / 4 % 4 * 8, front));
                n++;
            }
            for (var rig : rigs) trial(side, rig);
        }
        return 61;
    }

    private void trial(Side side, Rig rig) {
        test.step(2, () -> build(side, rig));
        test.step(20, () -> expect(side, rig, side.counts() && side.atRest, "before its switch moves"));
        if (side == Side.OBSERVER) {
            int[] dark = {0};
            test.step(21, () -> rig.put(0, 0, 2, STONE));
            for (int tick = 21; tick < 45; tick++) test.step(tick, () -> { if (rig.level(0, 0, 0) == 0) dark[0]++; });
            test.step(45, () -> {
                test.expect(dark[0] > 0, "an observer's pulse reaches a comparator's side · " + rig.where(0, 0, 0));
                expect(side, rig, false, "after its pulse");
            });
            return;
        }
        test.step(21, () -> press(side, rig, true));
        test.step(40, () -> expect(side, rig, side.counts() && (!side.atRest || side == Side.SOURCE), "once its switch has moved"));
        // One keeps what it was told, one comes back up by itself and one has no switch.
        if (side == Side.LATCH || side == Side.BUTTON || side == Side.SOURCE) return;
        test.step(41, () -> press(side, rig, false));
        test.step(60, () -> expect(side, rig, side.counts() && side.atRest, "once its switch is back"));
    }

    private void build(Side side, Rig rig) {
        for (int a = -1; a <= 1; a++) for (int l = 0; l <= 2; l++) rig.put(a, -1, l, STONE);
        rig.aim(0, 0, 0, "Signals_Comparator", EAST);
        rig.use(0, 0, 0); // Subtract, so any strength at the side shows.
        rig.put(-1, 0, 0, "Signals_Constant");
        switch (side) {
            case REPEATER, DIODE, NOT -> {
                rig.aim(0, 0, 1, side.id, SOUTH);
                rig.put(0, 0, 2, LEVER);
            }
            case OR, AND -> {
                rig.aim(0, 0, 1, side.id, SOUTH);
                rig.put(-1, 0, 1, LEVER);
                rig.put(1, 0, 1, LEVER);
            }
            // The back of a latch is lit until it is set.
            case LATCH -> {
                rig.aim(0, 0, 1, side.id, NORTH);
                rig.put(-1, 0, 1, LEVER);
                rig.put(1, 0, 1, LEVER);
            }
            case OBSERVER -> rig.put(0, 0, 1, side.id, NORTH);
            case WIRE -> {
                rig.put(0, 0, 1, side.id);
                rig.put(0, 0, 2, LEVER);
            }
            case LEVER_ONLY, TORCH, BUTTON, SOURCE -> rig.put(0, 0, 1, side.id);
        }
    }

    private void press(Side side, Rig rig, boolean on) {
        switch (side) {
            case REPEATER, DIODE, NOT, WIRE -> rig.use(0, 0, 2);
            case OR -> rig.use(1, 0, 1);
            case AND -> {
                rig.use(-1, 0, 1);
                rig.use(1, 0, 1);
            }
            // The set input is on the right of the way it faces.
            case LATCH -> rig.use(1, 0, 1);
            case LEVER_ONLY, BUTTON -> rig.use(0, 0, 1);
            default -> { }
        }
    }

    private void expect(Side side, Rig rig, boolean lit, String when) {
        int level = rig.level(0, 0, 0);
        test.expect(level == (lit ? 0 : 15), "a comparator " + (side.counts() ? "takes " : "ignores ") + side + " at its side "
            + when + ", gave " + level + " with " + rig.level(0, 0, 1) + " beside it · " + rig.where(0, 0, 0));
    }
}
