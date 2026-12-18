package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class PlanScenes {
    private PlanScenes() {}

    static void reading(GuideScene s) {
        s.cue("Aim at a machine for its lesson.",
            "The recipe shows the input, machine and result.",
            "Keep a blank list in the next hotbar slot.");
        double t = s.cycle(5);
        if (s.step == 0) {
            s.still("press", s.part(1), 0, .5, 0);
            s.loose("guide", s.part(0), -1.6 + 1.1 * ease(t * 2), .45, 1);
        } else if (s.step == 1) {
            s.still("press", s.part(1), 0, 1, 0);
            s.still("base", "Kinetic_Depot", 0, -1, 0);
            s.across("drive", "Kinetic_Shaft", 1, 1, 0, s.rpm(24));
            s.loose("stock", t < .5 ? "Ingredient_Bar_Iron" : "Kinetic_Plate_Iron", 0, -.3, 0);
        } else {
            s.loose("guide", s.part(0), -.5, 0, 0);
            s.loose("paper", s.part(2), .5, 0, 0);
            s.loose("bar", "Ingredient_Bar_Iron", -.5 + ease(t * 2), .9, 0);
        }
    }

    static void reflections(GuideScene s) {
        s.cue("Set the centre and choose X.",
            "Pay for each reflected placement.", "With matching breaks off, one pillar stays.");
        double t = s.cycle(5);
        for (int i = -2; i <= 2; i++) s.still("ground" + i,
            i == 0 ? "Kinetic_Gilt_Casing" : "Kinetic_Riveted_Casing", i, -1, 0);
        s.loose("compass", s.part(0), 0, -.1 + (s.step == 0 ? s.approach() : 0), .5);
        if (s.step == 0) return;
        for (int i : new int[]{-1, 1}) {
            double rise = s.step == 1 ? s.approach() : 0;
            s.still("base" + i, s.part(1), i * 2, rise, 0);
            if (s.step == 1 && t > .36 || s.step == 2 && (t < .5 || i > 0))
                s.still("top" + i, s.part(1), i * 2, 1, 0);
        }
    }

    static void brushes(GuideScene s) {
        s.cue("Choose a small Box and Fill.", "Fill the clear cells with the sample.",
            "Replace just the centre stripe with steel.");
        double t = s.cycle(5);
        s.loose("staff", s.part(0), -1.5 + 3 * ease(t), 1, .25);
        if (s.step == 0) return;
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            boolean passed = t > .28 * (x + 1);
            if (!passed && s.step == 1) continue;
            s.still("floor" + x + z, s.part(s.step == 2 && z == 0 && passed ? 2 : 1), x, -.5, z);
        }
    }
}
