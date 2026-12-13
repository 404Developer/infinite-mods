package com.hytaleinfinite.signals;

import com.hytaleinfinite.api.world.Blocks;

/** The suffix selects the visible cable ends in the control's local north, east, south, west order. */
final class SwitchAppearance {
    private SwitchAppearance() {}

    static boolean powered(String state) {
        return state.startsWith("On") || state.startsWith("High");
    }

    private static String leads(String state) {
        int split = state.indexOf('_');
        return split < 0 ? "" : state.substring(split);
    }

    /** Only a real press, release or throw plays an animation. Keep the original On and Off for bare switches. */
    static String move(String state, boolean on) {
        return (on ? "On" : "Off") + leads(state);
    }

    /** Adding or removing wire keeps the current position without replaying the movement. */
    static String connect(String state, int mask) {
        String suffix = mask == 0 ? "" : "_" + mask;
        if (leads(state).equals(suffix)) {
            return state;
        }
        if (powered(state)) {
            return "High" + suffix;
        }
        return mask == 0 ? Blocks.DEFAULT_STATE : "Low" + suffix;
    }
}
