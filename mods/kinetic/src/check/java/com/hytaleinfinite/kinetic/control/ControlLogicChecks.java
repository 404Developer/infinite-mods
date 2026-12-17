package com.hytaleinfinite.kinetic.control;

import com.hytaleinfinite.kinetic.control.ControlLogic.Kind;
import java.util.Arrays;

/**
 * Standalone checks with just the JDK. From mods/kinetic, run
 * javac -d build/checks src/main/java/com/hytaleinfinite/kinetic/control/ControlLogic.java src/check/java/com/hytaleinfinite/kinetic/control/ControlLogicChecks.java
 * java -cp build/checks com.hytaleinfinite.kinetic.control.ControlLogicChecks
 */
public final class ControlLogicChecks {
    private ControlLogicChecks() {}

    public static void main(String[] args) {
        ControlLogic control = new ControlLogic();
        for (Kind kind : Kind.values()) {
            boolean timed = kind == Kind.REPEATER || kind == Kind.EXTENDER || kind == Kind.TIMER;
            check(control.setting(kind) == (timed ? 20 : 0), kind + " default");
            check(control.output(kind) == 0, kind + " idle");
        }
        check(!control.configure(Kind.TOGGLE_LATCH, 15), "fixed control");
        control.configure(Kind.LEVER, -5);
        check(control.output(Kind.LEVER) == 0, "lever minimum");
        control.configure(Kind.LEVER, 7);
        check(control.output(Kind.LEVER) == 7, "lever intermediate");
        control.configure(Kind.LEVER, 22);
        check(control.output(Kind.LEVER) == 15, "lever maximum");

        // Inputs are the previous boundary's settled levels, output is this boundary's level.
        trace(Kind.REPEATER, 2, "111111001000", "011000000110");
        trace(Kind.REPEATER, 6, "100100000000", "000001101100");
        trace(Kind.EXTENDER, 2, "11100010000", "11111011100");
        trace(Kind.EXTENDER, 4, "100100000", "111111110");
        trace(Kind.TIMER, 4, "0000000000", "0001100110");
        trace(Kind.TIMER, 4, "000011000000", "000100000110");
        trace(Kind.POWERED_LATCH, 0, "0100s01b10", "0111001011");
        trace(Kind.POWERED_LATCH, 0, "ssbbb0s1bb", "0011110100");
        trace(Kind.TOGGLE_LATCH, 0, "0111011010", "0111100011");

        for (Kind kind : new Kind[]{Kind.TIMER, Kind.EXTENDER, Kind.REPEATER}) {
            control = new ControlLogic();
            control.configure(kind, Integer.MIN_VALUE);
            check(control.setting(kind) == 2, kind + " minimum");
            control.configure(kind, Integer.MAX_VALUE);
            check(control.setting(kind) == 72_000, kind + " maximum");
        }
        trace(Kind.TIMER, 2, "0000000010", "0101010100");
        control = new ControlLogic();
        control.queue = false;
        control.inverted = true;
        control.configure(Kind.REPEATER, 6);
        for (int i = 1; i <= 12; i++) {
            control.step(Kind.REPEATER, i == 1 || i == 3, false);
            check(control.output(Kind.REPEATER) == (i == 6 || i == 7 ? 0 : 15), "single inverted pulse");
            control = control.copy();
        }
        control = new ControlLogic();
        control.phase = 1198;
        control.restoreMinuteClock(new int[]{0, -1, 1200, 1198});
        check(Arrays.equals(control.pending(), new int[]{1198, 1200}), "old wrapped delay");
        changeSettings();
        reloadHeldInput();
        for (int delay : new int[]{2, 3, 4, 20, 1199, 1200, 72_000}) {
            repeat(delay);
        }
        System.out.println("Control logic checks passed");
    }

    private static void reloadHeldInput() {
        for (Kind kind : new Kind[]{Kind.TOGGLE_LATCH, Kind.REPEATER}) {
            ControlLogic original = new ControlLogic();
            check(original.step(kind, true, false), "dirty on rise");
            ControlLogic loaded = new ControlLogic();
            loaded.active = original.active;
            loaded.phase = original.phase;
            loaded.restorePending(original.pending());
            loaded.restoreRear(original.rearHigh);
            // The first sample on load precedes publication of the previous rear level.
            loaded.step(kind, false, false);
            loaded.step(kind, true, false);
            check(loaded.output(kind) == original.output(kind), "held output on load");
            check(loaded.queued() == original.queued(), "no duplicate pulse on load");
            check(loaded.step(kind, false, false), "dirty on release");
            check(loaded.step(kind, true, false), "dirty on next rise");
            check(loaded.output(kind) == 0, "next toggle turns off");
            check(loaded.queued() == (kind == Kind.REPEATER ? 2 : 0), "next edge accepted");
        }
    }

    private static void changeSettings() {
        ControlLogic repeater = new ControlLogic();
        repeater.configure(Kind.REPEATER, 6);
        repeater.step(Kind.REPEATER, true, false);
        repeater.configure(Kind.REPEATER, 2);
        ControlLogic saved = repeater.copy();
        // The later rise has a shorter delay and arrives first.
        for (int step = 2; step <= 8; step++) {
            repeater.step(Kind.REPEATER, step == 3, false);
            saved.step(Kind.REPEATER, false, false);
            check(repeater.output(Kind.REPEATER) == (step >= 4 && step <= 7 ? 15 : 0), "new delay");
            check(saved.output(Kind.REPEATER) == (step >= 6 && step <= 7 ? 15 : 0), "independent copy");
        }
        ControlLogic timer = new ControlLogic();
        timer.step(Kind.TIMER, false, false);
        timer.configure(Kind.TIMER, 4);
        for (int step = 1; step <= 4; step++) {
            timer.step(Kind.TIMER, false, false);
            check(timer.output(Kind.TIMER) == (step == 4 ? 15 : 0), "restart timer");
            check(!timer.configure(Kind.TIMER, 4), "keep current timer");
        }
    }

    private static void trace(Kind kind, int setting, String input, String output) {
        ControlLogic control = new ControlLogic();
        control.configure(kind, setting);
        check(input.length() == output.length(), "trace length");
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            control.step(kind, c == '1' || c == 'b', c == 's' || c == 'b');
            check(control.output(kind) == (output.charAt(i) == '1' ? 15 : 0), kind + " step " + i);
            control = control.copy();
        }
    }

    private static void repeat(int delay) {
        ControlLogic control = new ControlLogic();
        control.configure(Kind.REPEATER, delay);
        for (int i = 1; i <= Math.max(4000, delay * 2 + 10); i++) {
            control.step(Kind.REPEATER, (i - 1) % 5 < 2, false);
            boolean high = i >= delay && (i - delay) % 5 < 2;
            check(control.output(Kind.REPEATER) == (high ? 15 : 0), "delay " + delay + " step " + i);
            if (i % 173 == 0) {
                int[] slots = control.pending();
                control = control.copy();
                check(Arrays.equals(slots, control.pending()), "copy delayed pulses");
                control.restorePending(slots);
            }
        }
    }

    private static void check(boolean success, String name) {
        if (!success) {
            throw new AssertionError(name);
        }
    }
}
