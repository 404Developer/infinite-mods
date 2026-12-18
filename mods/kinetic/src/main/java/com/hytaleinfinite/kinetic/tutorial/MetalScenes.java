package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class MetalScenes {
    private MetalScenes() {}

    static void ores(GuideScene s) {
        s.cue("The first piece is certain. The second appears on three of four example passes.",
            "Each piece yields one bar. Look for clay beside it.",
            "An iron stud is possible alongside the iron bar.");
        double t = s.cycle(4);
        int pass = (int) (s.time / 4) % 4;
        if (s.step == 0) {
            s.toward("left", s.part(0), -1, 0, 0, s.rpm(-20));
            s.toward("right", s.part(0), 1, 0, 0, s.rpm(20));
            s.loose("rock", t < .5 ? "Ore_Copper" : s.part(1), 0, 1.8 - 3.6 * t, 0);
            if (t >= .5 && pass < 3) s.loose("extra", s.part(1), 0, 1.8 - 3.6 * t, .55);
        } else {
            boolean copper = s.step == 1;
            s.across("drive", "Kinetic_Shaft", -2, .5, 0, s.rpm(32));
            s.across("fan", "Kinetic_Fan", -1, .5, 0, 0);
            s.across("wash", "Kinetic_Mist_Screen", 0, .5, 0, 0);
            s.still("depot", "Kinetic_Depot", 1, -.5, 0);
            String metal = copper ? "Ingredient_Bar_Copper" : "Ingredient_Bar_Iron";
            s.loose("yield", t < .55 ? s.part(s.step) : metal, 1, .23, 0);
            if (t >= .55 && (copper ? pass % 2 == 0 : pass < 3)) {
                s.loose("extra", copper ? "Soil_Clay" : "Ingredient_Stud_Iron", 1.55, .23, 0);
            }
        }
    }

    private static void apply(GuideScene s, String input, String supply, String output) {
        double t = s.cycle(5), drop = ease((t - .22) * 3);
        s.still("tray", "Kinetic_Depot", 0, -1, 0);
        s.still("hand", "Kinetic_Deployer", 0, 1, 0);
        s.face("drive", "Kinetic_Shaft", 0, 2, 0, s.rpm(32), 0);
        if (drop < 1) s.loose("addition", supply, 0, .6 - .7 * drop, 0);
        s.loose("stock", drop < 1 ? input : output, 0, -.32, 0);
    }

    private static void press(GuideScene s, String input, String output) {
        s.still("tray", "Kinetic_Depot", 0, -1, 0);
        s.still("press", "Kinetic_Press", 0, 1, 0);
        s.across("drive", "Kinetic_Shaft", -1, 1, 0, s.rpm(32));
        double t = s.cycle(5);
        s.loose("stock", t < .5 ? input : output, 0, -.32 + .6 * ease((t - .6) * 3), .8 * ease((t - .6) * 3));
    }

    static void wrapping(GuideScene s) {
        s.cue("Take the stripped blank after the first cut.",
            "Bronze produces the riveted finish.",
            "Brass produces lacquer on the same kind of blank.");
        if (s.step == 0) {
            double t = s.cycle(5);
            s.face("saw", "Kinetic_Mechanical_Saw", 0, -.5, 0, QUARTER, 0);
            s.toward("drive", "Kinetic_Shaft", 0, -.5, -1, s.rpm(32));
            s.loose("wood", t < .5 ? "Wood_Oak_Trunk" : s.part(0), -1.2 + 2.4 * t, .3, 0);
        } else {
            apply(s, s.part(0), s.part(s.step), s.step == 1 ? "Kinetic_Riveted_Casing" : "Kinetic_Lacquer_Casing");
        }
    }

    static void rugged(GuideScene s) {
        s.cue("Add the first bar to a plate.",
            "Add the second bar after the first press.", "Press the second brace into the frame.");
        if (s.step == 0) apply(s, "Kinetic_Plate_Iron", "Ingredient_Bar_Iron", s.part(0));
        else if (s.step == 1) apply(s, s.part(1), "Ingredient_Bar_Iron", "Kinetic_Braced_Frame");
        else press(s, "Kinetic_Braced_Frame", s.part(2));
    }

    static void tempering(GuideScene s) {
        s.cue("Use 500 mB of lava to start the blank.",
            "The first pass folds the rim.", "The second pass seals it.");
        if (s.step == 0) {
            double t = s.cycle(5);
            s.still("tray", "Kinetic_Depot", 0, -1, 0);
            s.state("spout", "Kinetic_Spout", 0, 1, 0, 0, 0, t >= .25 && t < .65 ? "FillingLava" : "Lava");
            s.loose("blank", t < .65 ? "Rock_Magma_Cooled" : s.part(0), 0, -.3, 0);
        } else press(s, s.part(s.step - 1), s.part(s.step));
    }

    static void circuits(GuideScene s) {
        s.cue("Press the copper bar.",
            "Trace with gold. The next Deployer fits a Cyan Crystal.",
            "The final press completes the board.");
        if (s.step == 0) press(s, "Ingredient_Bar_Copper", s.part(0));
        else if (s.step == 1) {
            if (s.time % 10 < 5) apply(s, s.part(0), s.part(1), "Kinetic_Traced_Plate");
            else apply(s, "Kinetic_Traced_Plate", "Ingredient_Crystal_Cyan", "Kinetic_Crystal_Board");
        } else press(s, "Kinetic_Crystal_Board", s.part(2));
    }
}
