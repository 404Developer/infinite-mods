package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class TrimScenes {
    private TrimScenes() {}

    static void platforms(GuideScene s) {
        s.cue("Stand two pillars on each foundation.", "Run the beam from column to column.",
            "Turn the high side of the stairs toward the landing.");
        if (s.step == 2) {
            s.still("landing", "Kinetic_Lacquer_Casing", 0, 0, -1);
            s.still("steps", s.part(2), 0, s.approach(), 0);
            s.still("slab", "Kinetic_Lacquer_Slab", 1, 0, 0);
            for (int i = 0; i <= 1; i++) s.still("base" + i, "Kinetic_Lacquer_Casing", i, -1, 0);
            return;
        }
        for (int x : new int[]{-1, 1}) {
            s.still("base" + x, "Kinetic_Riveted_Casing", x, -1.5, 0);
            for (int i = 0; i < 2; i++) {
                double gap = s.step == 0 ? (i + 1) * s.approach() : 0;
                s.still("column" + x + i, s.part(0), x, i - .5 + gap, 0);
            }
        }
        if (s.step == 1) for (int i = -1; i <= 1; i++) {
            double gap = 1 - ease((s.time - (i + 1) * .16) * 2);
            s.face("beam" + i, s.part(1), i, 1.5 + gap, 0, QUARTER, 0);
        }
    }

    static void edges(GuideScene s) {
        s.cue("Set the walkway low against the foundation.",
            "The top of the grate meets the top of the casing.",
            "Fit the two rails into the corner at right angles.");
        if (s.step < 2) {
            s.still("base", "Kinetic_Lacquer_Casing", 0, 0, 0);
            s.still("low", s.part(0), -1, s.step == 0 ? s.approach() : 0, 0);
            if (s.step == 1) s.still("high", s.part(1), 1, s.approach(), 0);
        } else {
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
                s.still("deck" + x + z, "Kinetic_Verdigris_Grate", x, -.5, z);
            for (int i = -1; i <= 0; i++) {
                s.still("front" + i, s.part(2), i, .5, 1);
                s.face("end" + i, s.part(2), 1, .5, i, QUARTER, 0);
            }
            s.still("corner", "Kinetic_Verdigris_Corner_Rail", 1, .5 + s.approach(), 1);
        }
    }

    static void shutters(GuideScene s) {
        s.cue("Power opens the shutter. Removing power lets it close.",
            "The hatch slides back at floor level.",
            "A manual latch keeps the light on after the lever is off.");
        double t = s.cycle(6);
        boolean high = t >= .22 && t < .6;
        String mode = s.step == 2 ? (high ? "On" : t >= .78 ? "Manual" : "") : high ? "Open" : "Closed";
        s.state("control", s.part(s.step), 0, 0, 0, 0, 0, mode);
        s.state("input", "Kinetic_Analog_Lever", 1, 0, 0, 0, 0, high ? "Level_15" : "");
        s.still("support", "Kinetic_Riveted_Casing", 1, -1, 0);
        if (s.step == 0) {
            s.still("counter", "Kinetic_Gilt_Casing", 0, -1, 0);
            s.still("wall", "Kinetic_Gilt_Casing", -1, 0, 0);
        } else if (s.step == 1) {
            for (int z : new int[]{-1, 1}) s.still("floor" + z, "Kinetic_Porcelain_Grate", 0, 0, z);
        } else {
            s.still("wall", "Kinetic_Riveted_Casing", 0, 0, -1);
            if (t > .6 && t < .88)
                s.loose("tool", "Infinite_Wrench", 0, 0, 1.8 - 1.45 * ease((t - .6) * 6));
        }
    }

    static void infill(GuideScene s) {
        s.cue("Fit a framed window between two casings.",
            "The thin panes stand in a row.", "The metal vent fills its own cell.");
        if (s.step == 1) {
            for (int i = -1; i <= 1; i++) {
                double gap = 1 - ease((s.time - .2 * (i + 1)) * 2);
                s.still("base" + i, "Kinetic_Gilt_Casing", i, -.5, 0);
                s.still("glass" + i, s.part(1), i, .5 + gap, 0);
            }
        } else {
            for (int i : new int[]{-1, 1})
                s.still("frame" + i, s.step == 0 ? "Kinetic_Riveted_Casing" : "Kinetic_Steel_Casing", i, 0, 0);
            s.still("centre", s.part(s.step), 0, 0, 1.6 * s.approach());
        }
    }
}
