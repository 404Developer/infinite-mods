package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class RollingScenes {
    private RollingScenes() {}

    static void bogies(GuideScene s) {
        s.cue("The stop chooses a matching short bogie.",
            "Place the long bogie on the middle of three free rails.",
            "Use the same gauge for the entire carriage.");
        String gauge = switch (s.step) {
            case 1 -> "Kinetic_Standard_";
            case 2 -> "Kinetic_Wide_";
            default -> "Kinetic_";
        };
        for (int i = -2; i <= 2; i++) {
            String rail = s.step == 0 && i == 0 ? "Rail_Stop" : "Rail";
            s.face("rail" + i, gauge + rail, i, -.45, 0, -QUARTER, 0);
        }
        double t = s.cycle(4);
        if (s.step == 0 && t < .5) s.loose("kit", s.part(0), 0, 1.4 - ease(t * 2), 0);
        else s.face("frame", s.step == 0 ? gauge + "Train_Bogie" : s.part(s.step),
            0, -.15 + (s.step == 0 ? 0 : 1.6 * (1 - ease(t * 2))), 0, QUARTER, 0);
    }

    static void angles(GuideScene s) {
        s.cue("Aim one block farther along the starting rail than across.",
            "Continue at 45 degrees. A Station Post works here too.",
            "Angle the crossing with Paper before joining the approaches.");
        double t = s.cycle(6);
        double turn = -QUARTER * 1.5;
        double unit = Math.sqrt(.5);
        if (s.step == 0) {
            s.face("start", s.part(1), -2.5, -.5, -1, -QUARTER, 0);
            s.loose("sheet", s.part(0), -2.5, .8 - .65 * ease(t * 3), -1);
            if (t < .25) return;
            s.face("bend", s.part(1), -1.57, -.5, -.82, -QUARTER * 1.25, 0);
        }
        for (int i = -3; i <= 3; i++) {
            if (s.step == 0 && i < -1 || s.step < 2 && t * 8 < i + 3) continue;
            s.face("angle" + i, s.part(1), i * unit, -.5, i * unit, turn, 0);
        }
        if (s.step == 1) {
            s.face("station", "Kinetic_Station_Post", 1.65, -.5, -1, -QUARTER, 0);
            s.face("wagon", "Kinetic_Cargo_Wagon", 2 * unit * (ease(t * 1.25) - 1), -.14,
                2 * unit * (ease(t * 1.25) - 1), turn, 0);
        } else if (s.step == 2) {
            s.loose("kit", s.part(2), -1.7, .9 - .4 * ease(t * 3), 1.5);
            for (int i = -3; i <= 3; i++) s.face("north" + i, s.part(1), 0, -.49, i, 0, 0);
            double distance = 4 * ease(t * 2) - 2;
            if (t < .5) s.face("wagon", "Kinetic_Cargo_Wagon", 0, -.14, distance, 0, 0);
            else {
                distance = 4 * ease(t * 2 - 1) - 2;
                s.face("wagon", "Kinetic_Cargo_Wagon", distance * unit, -.14, distance * unit, turn, 0);
            }
        }
    }

    static void platform(GuideScene s) {
        s.cue("Fit three casings on the marked line, including one at the stop.",
            "Glue the taller load on its own. Join the two planks as a second deck.",
            "Build all lifts both carriages together. Lower all returns both decks.");
        double t = s.cycle(6);
        for (int i = -2; i <= 2; i++) {
            s.face("track" + i, i == 1 ? "Kinetic_Rail_Stop" : "Kinetic_Rail", i, -.55, 0, -QUARTER, 0);
        }
        double lift = s.step == 2 ? .32 * (ease((t - .15) * 5) - ease((t - .75) * 5)) : 0;
        double x = s.step == 2 ? ease((t - .31) * 6) - ease((t - .5) * 5) : 0;
        for (int i = -1; i <= 1; i++) {
            double drop = ease((t - (1 - i) * .28) * 4);
            if (s.step == 0 && drop < 1) {
                s.loose("kit" + i, s.part(0), i, 1.55 - 1.55 * drop, 0);
            } else {
                s.face("frame" + i, "Kinetic_Train_Bogie", i + x, -.25, 0, QUARTER, 0);
            }
            if (s.step > 0) s.still("deck" + i, i == 1 ? "Rock_Stone_Brick" : "Wood_Hardwood_Planks", i + x, .65 + lift, 0);
        }
        if (s.step == 0) return;
        s.still("cap", "Kinetic_Seat", 1 + x, 1.65 + lift, 0);
        if (s.step == 1) s.loose("glue", s.part(1), t < .5 ? 1 : -ease((t - .5) * 2),
            t < .5 ? 1.65 - ease(t * 2) : .65, .8);
        else s.loose("timetable", s.part(2), -1.5, .65 + lift, .95);
    }

    static void trainkits(GuideScene s) {
        s.cue("Fit the wheel assembly first, then the plate.",
            "Press once. The Spout supplies 250 mB of water.",
            "Trim the cooled casing on the saw.");
        double t = s.cycle(6);
        s.face("start", "Kinetic_Belt_Start", -2, -1, 0, QUARTER, 0);
        s.face("end", "Kinetic_Belt_End", 2, -1, 0, QUARTER, 0);
        for (int i = -1; i <= 1; i++) {
            if (i == 0 && s.step == 2) {
                s.face("saw", "Kinetic_Mechanical_Saw", 0, -1, 0, QUARTER, 0);
                s.toward("power", "Kinetic_Shaft", 0, -1, -1, s.rpm(32));
            } else {
                String segment = s.step != 2 ? "Middle" : i < 0 ? "End" : "Start";
                s.face("belt" + i, "Kinetic_Belt_" + segment, i, -1, 0, QUARTER, 0);
            }
        }
        double x = -2 + ease(t * 6) + 2 * ease((t - .34) * 4) + ease((t - .77) * 5);
        if (s.step == 0) {
            for (int i = 0; i <= 1; i++) {
                int at = i * 2 - 1;
                double drop = ease((t - .16 - i * .43) * 6);
                s.still("hand" + i, "Kinetic_Deployer", at, 1, 0);
                s.face("axle" + i, "Kinetic_Shaft", at, 2, 0, s.rpm(32), 0);
                if (drop < 1) s.loose("supply" + i, i == 0 ? "Kinetic_Train_Bogie" : "Kinetic_Plate_Brass",
                    at, .55 - .6 * drop, 0);
            }
        } else if (s.step == 1) {
            s.still("press", "Kinetic_Press", -1, 1, 0);
            s.toward("axle", "Kinetic_Shaft", -1, 1, -1, s.rpm(32));
            s.state("spout", "Kinetic_Spout", 1, 1, 0, 0, 0, t >= .59 && t < .77 ? "FillingWater" : "Water");
        } else x = -2 + 4 * ease(t);
        int stage = s.step == 0 && t < .33 ? 0 : s.step == 2 && t >= .5 ? 2 : 1;
        s.loose("work", s.part(stage), x, -.22, 0);
    }

    static void carttypes(GuideScene s) {
        s.cue("The cart takes its glued deck to the other clamp.",
            "Load the cart with supplies for the journey.",
            "Charcoal fuels the train as it pulls away.");
        double t = s.cycle(6);
        for (int i = -2; i <= 2; i++) {
            boolean clamp = i == -2 || i == 2;
            s.face("track" + i, clamp ? "Kinetic_Cart_Assembler" : "Kinetic_Rail", i, -.45, 0, -QUARTER, 0);
        }
        double x = -2 + 4 * ease((t - .32) * 1.75);
        s.face("cart", s.part(s.step), x, -.15, 0, QUARTER, 0);
        if (s.step == 0) {
            s.still("deck", "Wood_Hardwood_Planks", x, .85, 0);
            if (t < .32) s.loose("glue", "Kinetic_Cabin_Glue", x, .4, 1.45 - ease(t * 4));
        } else if (t < .32) {
            s.loose("cargo", s.step == 1 ? "Kinetic_Riveted_Casing" : "Ingredient_Charcoal",
                x, 1.6 - 1.4 * ease(t * 3.2), 0);
        }
    }

    static void freighteye(GuideScene s) {
        s.cue("The detector lights when the wagon passes.",
            "The leading car trips the detector with the load still behind it.",
            "Match the water in the tank with a filled canister.");
        double t = s.cycle(6);
        double front = -2 + 5 * ease(t);
        boolean loaded = s.step > 0;
        boolean seen = front >= -.5 && front < (loaded ? 1.5 : .5);
        for (int i = -3; i <= 3; i++) {
            s.state("track" + i, i == 0 ? s.part(0) : "Kinetic_Rail", i, -.45, 0, -QUARTER, 0,
                i == 0 && seen ? "Active" : "");
        }
        s.face("front", "Kinetic_Cargo_Wagon", front, -.15, 0, QUARTER, 0);
        if (!loaded) return;
        s.face("rear", s.step == 1 ? "Kinetic_Cargo_Wagon" : "Kinetic_Train_Bogie", front - 1, -.15, 0, QUARTER, 0);
        if (s.step == 1) {
            s.loose("filter", s.part(1), 0, .45, 1.15);
            s.loose("bar", "Kinetic_Zinc_Bar", front - 1, .42, 0);
        } else {
            s.loose("sample", "Infinite_Canister_Water", 0, .45, 1.15);
            s.state("tank", s.part(2), front - 1, .85, 0, 0, 0, "Full");
        }
    }
}
