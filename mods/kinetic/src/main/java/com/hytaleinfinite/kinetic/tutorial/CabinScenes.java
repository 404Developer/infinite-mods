package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class CabinScenes {
    private CabinScenes() {}

    private static void floor(GuideScene s, double y) {
        s.still("controls", "Kinetic_Elevator_Controls", 0, y, 0);
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            if (x != 0 || z != 0) s.still("tile" + x + z, "Kinetic_Elevator_Platform", x, y, z);
        }
    }

    static void roofing(GuideScene s) {
        s.cue("Two posts rise from the same corner.",
            "Join the corner to the middle of the back edge.",
            "The cable meets the roof directly above the controls.");
        floor(s, -1.5);
        for (int i = 1; i <= 2; i++) {
            double rise = s.step == 0 ? s.approach() * i * .75 : 0;
            s.still("post" + i, s.part(0), -1, -1.5 + i + rise, -1);
        }
        if (s.step >= 1) {
            for (int i = 0; i <= 1; i++) {
                double rise = s.step == 1 ? s.approach() * (i + 1) * .75 : 0;
                s.still("roof" + i, s.part(1), i - 1, 1.5 + rise, -1);
            }
        }
        if (s.step == 2) {
            s.still("anchor", s.part(2), 0, 1.5 + s.approach(), 0);
            if (s.time > .8) {
                s.still("wire", "Kinetic_Elevator_Cable", 0, 2.5, 0);
                s.loose("glue", "Kinetic_Cabin_Glue", 0, 1 - 1.65 * ease(s.time - .8), .65);
            }
        }
    }

    static void landings(GuideScene s) {
        s.cue("Call from the centre of the edge, level with your feet.",
            "The lamp above the contact marks the arriving cabin.",
            "The cabin gate travels and the landing gate stays. Both open at the stop.");
        double t = s.cycle(6);
        double y = -.5 - 2 * (1 - ease(t * 1.5));
        boolean docked = y == -.5;
        floor(s, y);
        s.state("call", s.part(0), 2, .5, 0, -QUARTER, 0, docked ? "On" : "Up");
        if (s.step > 0) s.state("arrow", s.part(1), 2, 1.5, 0, -QUARTER, 0, docked ? "On" : "Up");
        if (s.step == 2) {
            s.still("step", "Rock_Stone", 0, -.5, 2);
            s.state("car", s.part(2), 0, y + 1, 1, 0, 0, docked ? "Open" : "");
            s.state("landing", s.part(2), 0, .5, 2, 0, 0, docked ? "Open" : "");
        }
    }

    static void gripping(GuideScene s) {
        s.cue("Blocks touching the adhesive move together.",
            "Grip for the outward trip. Release and return without the load.",
            "When the faces meet, the rear of a lamp set to Green receives power.");
        double t = s.cycle(6);
        double offset = 2 * (ease(t * 2.5) - ease((t - .6) * 2.5));
        if (s.step == 0) {
            s.still("bond", s.part(0), offset - 1, 0, 0);
            s.still("top", "Kinetic_Riveted_Casing", offset - 1, 1, 0);
            s.still("side", "Wood_Hardwood_Planks", offset, 0, 0);
        } else if (s.step == 1) {
            s.still("back", "Kinetic_Riveted_Casing", offset - 2, 0, 0);
            s.state("pad", s.part(1), offset - 1, 0, 0, QUARTER, QUARTER, t < .5 ? "On" : "");
            s.still("load", "Wood_Hardwood_Planks", t < .5 ? offset : 2, 0, 0);
        } else {
            String active = offset == 2 ? "On" : "";
            s.state("car", s.part(2), offset - 1.5, 0, 0, QUARTER, QUARTER, active);
            s.state("fixed", s.part(2), 1.5, 0, 0, -QUARTER, QUARTER, active);
            s.state("light", "Kinetic_Indicator_Lamp", 1.5, 0, 1, 0, 0, active.isEmpty() ? "" : "Green");
        }
    }
}
