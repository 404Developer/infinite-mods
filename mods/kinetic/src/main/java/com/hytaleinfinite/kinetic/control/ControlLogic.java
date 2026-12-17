package com.hytaleinfinite.kinetic.control;

import java.util.BitSet;

/** One call to step consumes the inputs settled at the previous signal boundary. */
final class ControlLogic {
    static final int MAX_STEPS = 72_000;
    static final int DEFAULT_STEPS = 20;
    private static final int PULSE = 2;

    enum Kind {
        LEVER("Kinetic_Analog_Lever"),
        REPEATER("Kinetic_Pulse_Repeater"),
        EXTENDER("Kinetic_Pulse_Extender"),
        TIMER("Kinetic_Timer"),
        POWERED_LATCH("Kinetic_Powered_Latch"),
        TOGGLE_LATCH("Kinetic_Toggle_Latch");

        final String block;

        Kind(String block) {
            this.block = block;
        }

        int clamp(int value) {
            return switch (this) {
                case LEVER -> Math.clamp(value, 0, 15);
                case REPEATER, EXTENDER, TIMER -> Math.clamp(value, 2, MAX_STEPS);
                case POWERED_LATCH, TOGGLE_LATCH -> 0;
            };
        }
    }

    // A control saved before per-block defaults used one second and queued every edge.
    // New repeater and extender block templates explicitly supply two steps.
    int value = -1;
    int phase;
    int active;
    boolean rearHigh;
    boolean inverted;
    boolean queue = true;
    private boolean resumeHigh;
    boolean resetHigh;
    private boolean resumeReset;
    private final BitSet pending = new BitSet(0);

    int setting(Kind kind) {
        return kind.clamp(value < 0 && kind != Kind.LEVER ? DEFAULT_STEPS : value);
    }

    int output(Kind kind) {
        return kind == Kind.LEVER ? setting(kind) : (active > 0) != inverted ? 15 : 0;
    }

    /** An interval change starts a new timer cycle. Already scheduled pulses keep their due time. */
    boolean configure(Kind kind, int requested) {
        int next = kind.clamp(requested);
        if (setting(kind) == next) {
            return false;
        }
        value = next;
        if (kind == Kind.TIMER) {
            phase = 0;
        }
        return true;
    }

    /** Returns whether saved state changed. Active includes the step being emitted. */
    boolean step(Kind kind, boolean rear, boolean reset) {
        int oldPhase = phase, oldActive = active;
        boolean oldRear = rearHigh, oldReset = resetHigh;
        boolean fired = false;
        // At load the driver has yet to publish its first inputs. A held signal must not
        // look like a release and another press just because the chunk was reloaded.
        if (resumeHigh) {
            rear = true;
            resumeHigh = false;
        }
        if (resumeReset) {
            reset = true;
            resumeReset = false;
        }
        switch (kind) {
            case LEVER -> { return false; }
            case REPEATER -> {
                fired = repeat(rear && !rearHigh && (queue || pending.isEmpty()));
                rearHigh = rear;
            }
            case EXTENDER -> active = rear ? setting(kind) + 1 : Math.max(0, active - 1);
            case TIMER -> {
                if (rear) {
                    phase = 0;
                    active = 0;
                } else if (++phase >= setting(kind)) {
                    phase = 0;
                    active = Math.min(PULSE, setting(kind) - 1);
                } else if (active > 0) {
                    active--;
                }
            }
            case POWERED_LATCH -> {
                // A single asserted input determines the state. With both asserted, keep
                // the last change, giving reset priority only for simultaneous rises.
                if (rear != reset) active = rear ? 1 : 0;
                else if (rear && (!rearHigh || !resetHigh)) active = resetHigh ? 1 : 0;
                rearHigh = rear;
                resetHigh = reset;
            }
            case TOGGLE_LATCH -> {
                if (rear && !rearHigh) {
                    active = active == 0 ? 1 : 0;
                }
                rearHigh = rear;
            }
        }
        return fired || oldPhase != phase || oldActive != active || oldRear != rearHigh || oldReset != resetHigh;
    }

    /** A bounded ring keeps separate rising edges in flight, even at the longest delay. */
    private boolean repeat(boolean rising) {
        if (rising) {
            // The rise was at the previous boundary, so one step has already elapsed.
            pending.set((phase + setting(Kind.REPEATER) - 1) % MAX_STEPS);
        }
        boolean fired = pending.get(phase);
        if (fired) {
            pending.clear(phase);
            active = PULSE;
        } else if (active > 0) {
            active--;
        }
        phase = pending.isEmpty() ? 0 : (phase + 1) % MAX_STEPS;
        return fired;
    }

    int queued() {
        return pending.cardinality();
    }

    int[] pending() {
        return pending.stream().toArray();
    }

    boolean flip(Kind kind, boolean rear, boolean reset) {
        if (kind != Kind.TOGGLE_LATCH && (kind != Kind.POWERED_LATCH || rear != reset)) return false;
        active = active == 0 ? 1 : 0;
        rearHigh = rear;
        resetHigh = reset;
        resumeHigh = resumeReset = false;
        return true;
    }

    void restoreReset(boolean high) {
        resetHigh = high;
        resumeReset = high;
    }

    void restoreRear(boolean high) {
        rearHigh = high;
        resumeHigh = high;
    }

    /** Translate slots of the former 1,200-step clock without postponing a wrapped pulse. */
    void restoreMinuteClock(int[] slots) {
        for (int slot : slots) {
            if (slot >= 0 && slot < 1200) pending.set(slot < phase ? slot + 1200 : slot);
        }
    }

    void restorePending(int[] slots) {
        pending.clear();
        if (slots == null) {
            return;
        }
        for (int slot : slots) {
            if (slot >= 0 && slot < MAX_STEPS) {
                pending.set(slot);
            }
        }
    }

    ControlLogic copy() {
        ControlLogic copy = new ControlLogic();
        copy.value = value;
        copy.phase = phase;
        copy.active = active;
        copy.rearHigh = rearHigh;
        copy.inverted = inverted;
        copy.queue = queue;
        copy.resumeHigh = resumeHigh;
        copy.resetHigh = resetHigh;
        copy.resumeReset = resumeReset;
        copy.pending.or(pending);
        return copy;
    }
}
