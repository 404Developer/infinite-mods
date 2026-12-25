package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.signals.SignalLogic;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static com.hytaleinfinite.api.world.Direction.*;

/**
 * Kinetic's timer, extender and latches beside the ones from Signals, on the same settings and with every
 * switch thrown in the same tick. Someone may use either, so both must answer in the same step.
 */
final class TwinTimingTests {
    private static final String LEVER = "Signals_Lever", SHOW = "Signals_Display";
    /** The four settings that both have, in signal steps. */
    private static final int[] STEPS = {10, 20, 40, 80};
    private static final int START = 24, END = START + 400;

    /** Where a pair stands to the left of the middle: the one from Signals, then Kinetic's. */
    private enum Pair {
        TIMER("Signals_Timer", "Kinetic_Timer", -11),
        EXTENDER("Signals_Pulse_Extender", "Kinetic_Pulse_Extender", -5),
        TOGGLE("Signals_Toggle_Gate", "Kinetic_Toggle_Latch", 1),
        LATCH("Signals_Latch", "Kinetic_Powered_Latch", 7);

        final String ours, theirs;
        final int left;

        Pair(String ours, String theirs, int left) {
            this.ours = ours;
            this.theirs = theirs;
            this.left = left;
        }

        int twin() { return left + 3; }
    }

    private final SelfTest test;
    private final World world;
    private final List<Rig> rigs = new ArrayList<>();
    private final int[][] rises = new int[STEPS.length][Pair.values().length];
    private final int[][] last = new int[STEPS.length][Pair.values().length];
    private final Map<String, Integer> apart = new TreeMap<>();

    TwinTimingTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        for (var front : List.of(EAST, SOUTH, WEST, NORTH)) rigs.add(new Rig(test, world, x + 16, y + 4 * rigs.size(), z + 16, front));
    }

    int schedule() {
        test.step(2, () -> { for (var rig : rigs) build(rig); });
        test.step(12, this::settings);
        for (int i = 0; i < rigs.size(); i++) {
            var rig = rigs.get(i);
            int hold = STEPS[i] * 3 / 2;
            // Let the timers go, stop them in the middle of a run, and let them go again.
            both(rig, Pair.TIMER, START, START + 4 * hold + 7, START + 4 * hold + 31);
            // A second pulse arrives before the first hold has run out.
            both(rig, Pair.EXTENDER, START, START + 6, START + 6 + hold / 2, START + 12 + hold / 2);
            both(rig, Pair.TOGGLE, START, START + 9, START + 24, START + 33, START + 90, START + 99);
            for (int t : new int[] {START, START + 9, START + 60, START + 69, START + 140, START + 149}) test.step(t, () -> latch(rig, true));
            for (int t : new int[] {START + 30, START + 39, START + 100, START + 109}) test.step(t, () -> latch(rig, false));
        }
        for (int t = START; t < END; t++) {
            int now = t;
            test.step(t, () -> compare(now));
        }
        test.step(END, () -> {
            // Stop the timers for good. Later checks count the work that the whole world does.
            for (var rig : rigs) {
                rig.use(-1, 0, Pair.TIMER.left);
                rig.use(-1, 0, Pair.TIMER.twin());
            }
            test.expect(apart.isEmpty(), "Kinetic's and Signals' timing parts answer in the same step, first apart at " + apart);
            for (int i = 0; i < rigs.size(); i++) {
                test.expect(rises[i][0] >= 2 && rises[i][1] >= 1 && rises[i][2] == 2 && rises[i][3] == 3,
                    "each pair of timing parts really switched at " + STEPS[i] + " steps, " + java.util.Arrays.toString(rises[i]));
            }
        });
        return END + 1;
    }

    private void both(Rig rig, Pair pair, int... ticks) {
        for (int t : ticks) {
            test.step(t, () -> {
                rig.use(-1, 0, pair.left);
                rig.use(-1, 0, pair.twin());
            });
        }
    }

    /** Set and reset. Signals has them on its two sides, Kinetic at the back and on a side. */
    private void latch(Rig rig, boolean set) {
        int ours = Pair.LATCH.left, theirs = Pair.LATCH.twin();
        rig.use(0, 0, set ? ours - 1 : ours + 1);
        if (set) rig.use(-1, 0, theirs);
        else rig.use(0, 0, theirs + 1);
    }

    private void build(Rig rig) {
        for (var pair : Pair.values()) {
            for (int l : new int[] {pair.left, pair.twin()}) {
                for (int a = -1; a <= 1; a++) rig.put(a, -1, l, "Rock_Stone");
                rig.aim(0, 0, l, l == pair.left ? pair.ours : pair.theirs, EAST);
                rig.put(1, 0, l, SHOW);
                if (pair != Pair.LATCH || l != pair.left) rig.put(-1, 0, l, LEVER);
            }
        }
        for (int l : new int[] {Pair.LATCH.left - 1, Pair.LATCH.left + 1, Pair.LATCH.twin() + 1}) rig.floor(0, 0, l, LEVER);
        // Power at the back keeps both timers waiting.
        rig.use(-1, 0, Pair.TIMER.left);
        rig.use(-1, 0, Pair.TIMER.twin());
    }

    private void settings() {
        for (int i = 0; i < rigs.size(); i++) {
            var rig = rigs.get(i);
            for (var pair : List.of(Pair.TIMER, Pair.EXTENDER)) {
                for (int n = 0; n < 4 && logic(rig, pair).delay() != i + 1; n++) rig.use(0, 0, pair.left);
                test.expect(logic(rig, pair).delay() == i + 1, "set " + pair.ours + " to " + STEPS[i] + " steps");
                Controls.configure(world, rig.x(0, pair.twin()), rig.oy, rig.z(0, pair.twin()), STEPS[i]);
                test.expect(Controls.setting(world, rig.x(0, pair.twin()), rig.oy, rig.z(0, pair.twin())) == STEPS[i],
                    "set " + pair.theirs + " to " + STEPS[i] + " steps");
            }
        }
    }

    private SignalLogic logic(Rig rig, Pair pair) { return SignalLogic.at(world, rig.x(0, pair.left), rig.oy, rig.z(0, pair.left)); }

    private void compare(int tick) {
        for (int i = 0; i < rigs.size(); i++) {
            var rig = rigs.get(i);
            for (var pair : Pair.values()) {
                int ours = rig.input(1, 0, pair.left), theirs = rig.input(1, 0, pair.twin()), n = pair.ordinal();
                if (ours != theirs) apart.putIfAbsent(pair + " " + STEPS[i] + " steps, " + ours + " and " + theirs, tick - START);
                if (ours > 0 && last[i][n] == 0) rises[i][n]++;
                last[i][n] = ours;
            }
        }
    }
}
