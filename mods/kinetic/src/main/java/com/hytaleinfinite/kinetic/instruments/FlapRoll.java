package com.hytaleinfinite.kinetic.instruments;

import com.hytaleinfinite.api.world.Blocks;

/** Transient movement of individual split flaps. A changing input cannot keep a wheel spinning forever. */
final class FlapRoll {
    private static final String[] MARKS = {"GlyphDot", "GlyphComma", "GlyphColon", "GlyphMinus", "GlyphPlus",
        "GlyphSlash", "GlyphQuestion", "GlyphBang", "GlyphPercent", "GlyphHash", "GlyphArrow", "GlyphEqual", "GlyphStar"};

    private final String[] targets;
    private final long[] deadlines;
    private final long[] lastChanges;

    FlapRoll(int cells) {
        targets = new String[cells];
        deadlines = new long[cells];
        lastChanges = new long[cells];
    }

    private FlapRoll(FlapRoll source) {
        targets = source.targets.clone();
        deadlines = source.deadlines.clone();
        lastChanges = source.lastChanges.clone();
    }

    FlapRoll copy() { return new FlapRoll(this); }
    int cells() { return targets.length; }

    boolean change(int slot, String state, long tick, int tps, float rpm, long position, boolean scrolling) {
        if (state.equals(targets[slot])) return false;
        boolean fresh = targets[slot] == null || tick - lastChanges[slot] > Math.max(1, tps / 5);
        lastChanges[slot] = tick;
        targets[slot] = state;
        if (Blocks.DEFAULT_STATE.equals(state)) {
            deadlines[slot] = 0;
            return false;
        }
        if (fresh && tick >= deadlines[slot]) {
            int cycle = cycle(state);
            // Adjacent letters, even identical ones, need not land on the same tick.
            long seed = position * 0x9E3779B97F4A7C15L + (slot + 1L) * 0x94D049BB133111EBL + tick * 0xBF58476D1CE4E5B9L;
            int moves = 4 + Math.floorMod(Long.hashCode(seed), Math.max(1, cycle * 7 / 4 - 3));
            float scale = 30f / rpm;
            int ticks = Math.max(1, Math.round(moves * (tps / 20f) * scale * scale));
            // Allow a scrolling message to rest before it advances again.
            if (scrolling) ticks = Math.min(ticks, Math.max(1, tps / 5));
            deadlines[slot] = tick + ticks;
        }
        return true;
    }

    private static int cycle(String state) {
        if (state.length() != 6) return MARKS.length;
        return Character.isDigit(state.charAt(5)) ? 10 : 26;
    }

    String show(int slot, long tick, int tps) {
        String state = targets[slot];
        if (tick >= deadlines[slot]) return state;
        int left = (int) Math.ceil((deadlines[slot] - tick) * 20.0 / tps);
        if (state.length() == 6) {
            char goal = state.charAt(5);
            char first = Character.isDigit(goal) ? '0' : 'A';
            return "Glyph" + (char) (first + Math.floorMod(goal - first - left, cycle(state)));
        }
        for (int i = 0; i < MARKS.length; i++) {
            if (state.equals(MARKS[i])) return MARKS[Math.floorMod(i - left, MARKS.length)];
        }
        return state;
    }
}
