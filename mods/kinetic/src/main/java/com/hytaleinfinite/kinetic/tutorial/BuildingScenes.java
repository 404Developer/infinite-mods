package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

/** Construction sequences use the same joining and surface states as placed pieces. */
final class BuildingScenes {
    private BuildingScenes() {}

    static void access(GuideScene s) {
        s.cue("Aim at the upper end with a matching ladder.", "Climb the open frame and step onto the top deck.",
            "Join the bars over the deck. Add a side branch for a tee.");
        double t = s.cycle(5);
        for (int i = 0; i < 3; i++) {
            if (s.step == 0) {
                s.still("wall" + i, "Kinetic_Masonry_Stone_Brick", 0, i - 1, -.5);
                if (i == 0 || t > .2 * i)
                    s.still("ladder" + i, s.part(0), 0, i - 1, .5 + 1.2 * (1 - ease((t - .2 * i) * 5)));
            } else if (s.step == 1) {
                if (i == 0 || t > .2 * i)
                    s.still("tower" + i, s.part(1), 0, i - 1 + (i == 0 ? 0 : 1 - ease((t - .2 * i) * 5)), 0);
            } else {
                s.still("deck" + i, s.part(1), i - 1, -.5, 0);
                s.state("bar" + i, s.part(2), i - 1, .5, 0, 0, 0, i == 1 && t >= .5 ? "T" : "");
            }
        }
        if (s.step == 2) {
            s.still("side", s.part(1), 0, -.5, 1);
            s.face("branch", s.part(2), 0, .5, 2 - ease(t * 2), QUARTER, 0);
        }
    }

    static void cladding(GuideScene s) {
        s.cue("Press F with the material. The frame takes one block.", "One finish on a half-height step.",
            "Crouch and press F empty-handed to recover a finish.");
        double t = s.cycle(5);
        double gap = 1 - ease((t - .12) * 5) + ease((t - .72) * 5);
        boolean fitted = t >= .32 && t < .72;
        String state = fitted ? "Finish_Rock_Basalt" : "";
        s.state("frame", s.part(s.step), 0, 0, 0, 0, 0, state);
        if (s.step == 2) s.state("bars", "Kinetic_Cladding_Bars", 1, 0, 0, 0, 0, "Finish_Rock_Basalt");
        if (!fitted) s.loose("finish", "Rock_Basalt", 0, gap * .38, .58 + gap * 1.2);
    }

    static void glazing(GuideScene s) {
        s.cue("Adjacent blocks share a continuous window.", "One wool colour for a batch of eight glass blocks.",
            "Place a pane round the corner. The lead follows the bend.");
        double t = s.cycle(5);
        if (s.step == 2) {
            s.still("left", s.part(2), -1, 0, 0);
            s.state("bend", s.part(2), 0, 0, 0, 0, 0, t >= .5 ? "Corner" : "");
            s.face("end", s.part(2), 0, 0, 2 - ease(t * 2), QUARTER, 0);
            return;
        }
        int rows = s.step == 0 ? 1 : 2;
        for (int row = 0; row < rows; row++) {
            for (int i = 0; i < 4; i++) {
                double gap = .4 * (1 - ease(t * 2));
                String state = gap > 0 ? "" : "Join" + (rows == 1 ? "" : row == 0 ? "U" : "D")
                    + (i > 0 ? "W" : "") + (i < 3 ? "E" : "");
                s.state("glass" + row + i, s.part(s.step), (i - 1.5) * (1 + gap),
                    (row - (rows - 1) * .5) * (1 + gap), 0, 0, 0, state);
            }
        }
    }

    static void stone(GuideScene s) {
        s.cue("Lay three courses around a doorway.", "Stack pillars at the sides of the opening.",
            "Support the central carving over the doorway.");
        double t = s.cycle(6);
        for (int x = -2; x <= 2; x++) {
            for (int h = 0; h <= 2; h++) {
                if (x == 0 && (h < 2 || s.step != 2)) continue;
                int kind = x == 0 ? 2 : Math.abs(x) == 1 && h < 2 && s.step > 0 ? 1 : 0;
                double start = .16 * h + .09 * (2 - Math.abs(x));
                if (t < start) continue;
                s.still("stone" + x + "/" + h, s.part(kind), x, h - 1 + .7 * (1 - ease((t - start) * 8)), 0);
            }
        }
    }

    static void roof(GuideScene s) {
        s.cue("An exposed face can slowly turn green. Time is sped up here.",
            "Seal a bright shingle before it weathers.", "Polish off the wax, then take off one layer of patina per use.");
        String[] metal = {"Bright", "Dull", "Flecked", "Green"};
        double t = s.cycle(8);
        int n = (int) (t * 5);
        int stage = s.step == 2 ? Math.min(3, 4 - n) : Math.min(3, n);
        String treatment = s.step == 1 && n > 0 ? "WaxedBright" : s.step == 2 && n == 0 ? "WaxedGreen" : metal[stage];
        s.still("sample", "Kinetic_Copperwork_" + treatment + "_Shingle", 0, 0, 0);
        s.still("control", "Kinetic_Copperwork_" + metal[Math.min(3, n)] + "_Shingle", -1, 0, 0);
        if (s.step > 0 && (s.step == 2 || n == 0)) {
            double close = ease(1 - Math.abs((t * 5) % 1 - .88) / .4);
            s.loose("tool", s.part(s.step), .25 * (1 - close), 1.32 - close * .64, .04);
        }
    }

    static void placard(GuideScene s) {
        s.cue("Display one real item.", "Use a set filter to admit more than one key.",
            "A match sends a pulse through the support. The offered item stays in hand.");
        double t = s.cycle(5);
        boolean pulse = s.step == 2 && t >= .5 && t < .69;
        s.still("wall", "Kinetic_Masonry_Stone_Brick", 0, 0, 0);
        s.state("placard", s.part(0), 0, 0, 1, 0, 0, pulse ? "On" : "");
        if (s.step == 2) s.state("lamp", s.part(2), 0, 0, -1, Math.PI, 0, pulse ? "Green" : "");
        double gap = s.step == 2 ? 0 : 1 - ease(t * 3);
        s.loose("sample", s.step == 0 ? "Kinetic_Plate_Iron" : s.part(1), 0, 0, .87 + gap);
        if (s.step == 2)
            s.loose("key", "Kinetic_Plate_Iron", .5 + Math.abs(t - .5), .1, 1.25 + 2 * Math.abs(t - .5));
    }
}
