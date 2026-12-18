package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class WorkshopScenes {
    private WorkshopScenes() {}

    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String BAR = "Kinetic_Zinc_Bar";

    static void batches(GuideScene s) {
        s.cue("The top of the Depot sits one level below the chest.",
            "Two bars set the sample and batch size. You keep both bars.",
            "With Exactly set to two, the first bar waits for its partner.");
        double t = s.cycle(5);
        s.still("store", CHEST, 0, .5, -.5);
        s.still("landing", s.part(0), 0, -.5, .5 + (s.step == 0 ? s.approach() : 0));
        if (s.step == 0) return;
        s.face("mouth", s.part(1), 0, .5, .5, Math.PI, 0);
        if (s.step == 1) {
            double reach = Math.sin(Math.PI * t);
            for (int i : new int[]{-1, 1}) s.loose("sample" + i, BAR, .34 * i, .6, 2.2 - reach);
        } else {
            s.loose("card", s.part(2), 1.25, .5, .5);
            double enter = ease((t - .6) * 4);
            if (enter < 1) {
                s.loose("first", BAR, -.24, .06 + .44 * enter, .5 - .8 * enter);
                if (t > .24) s.loose("second", BAR, .24, .06 + .44 * enter,
                    .5 + 1.6 * (1 - ease((t - .24) * 4)) - .8 * enter);
            }
        }
    }

    static void deposit(GuideScene s) {
        s.cue("Point at the flap to send your stack into the chest.",
            "Only Zinc Bars are on this card. The brass stays outside.",
            "Your pack empties through the flap. The wrench stays in your hotbar.");
        double t = s.cycle(4);
        s.still("store", CHEST, 0, 0, -1);
        s.state("flap", s.part(0), 0, 0, 0, 0, 0, t >= .35 && t < .88 ? "Open" : "");
        if (s.step == 1) {
            s.loose("card", s.part(1), 1.2, 0, 0);
            s.loose("rejected", "Kinetic_Brass_Billet", -.85, 0, 1.6 - .75 * Math.sin(Math.PI * t));
        }
        if (s.step == 2) s.loose("kept", "Infinite_Wrench", 1.4, .4, 1.5);
        for (int i = 0; i < (s.step == 2 ? 3 : 1); i++) {
            double f = ease((t - .15 * i) * 2);
            if (f < 1) s.loose("accepted" + i, s.part(2), -i * .6 * (1 - f), 0, 1.85 - 2.6 * f);
        }
    }

    static void pinning(GuideScene s) {
        s.cue("Mount one plan. Each sheet remembers its own recipe.",
            "The count on the plan looks for three casings in your bag.",
            "One press crafts four stairs. Add more sheets for other recipes.");
        double t = s.cycle(5);
        for (int i = 0; i < 4; i++) {
            double x = i % 2 - .5, y = i / 2 - .5;
            s.still("wall" + i, "Wood_Hardwood_Planks", x, y, -.5);
            if (i == 0 || s.step == 2 && t > i * .12) {
                double approach = s.step == 0 ? s.approach() : 0;
                s.still("sheet" + i, s.part(0), x, y, .5 + approach);
            }
        }
        if (s.step == 1) {
            for (int i = 0; i < 3; i++) {
                double f = ease((t - .16 * i) * 3);
                s.loose("input" + i, s.part(1), 2.65 - f, i - 1, .5);
            }
        }
        if (s.step == 2) {
            double f = ease((t - .41) * 3);
            if (f > 0) for (int i = 0; i < 4; i++) {
                s.loose("output" + i, s.part(2), .5 + (1 + i % 2) * f, (i / 2 - .5) * f, .65);
            }
        }
    }

    static void shelves(GuideScene s) {
        s.cue("Select a saved drawing from your bag.",
            "Export keeps the original. A copy goes to the selected file.",
            "Import needs a blank scroll. Bring the result to the printer.");
        double t = s.cycle(5);
        s.still("table", s.part(0), -1, -.5, 0);
        if (s.step == 0) {
            s.loose("drawing", s.part(1), -1, .55 + s.approach(), 0);
        } else if (s.step == 1) {
            s.loose("drawing", s.part(1), -1, .55, 0);
            double f = ease((t - .12) * 2);
            if (f > 0) s.loose("file", s.part(1), -1 + 2.5 * f, .55 + Math.sin(f * Math.PI), 0);
        } else {
            s.still("printer", s.part(2), 1.5, -.5, 0);
            double f = ease((t - .32) * 2);
            s.loose("scroll", s.part(1), -1 + 2.5 * f, .55 + Math.sin(f * Math.PI), 1.7 * (1 - ease(t * 4)));
        }
    }
}
