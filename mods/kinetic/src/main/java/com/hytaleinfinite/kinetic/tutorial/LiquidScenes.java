package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.TURN;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

/** Liquid handling, full valve travel and the articles before and after processing. */
final class LiquidScenes {
    private LiquidScenes() {}

    static void valves(GuideScene s) {
        s.cue("At 16 RPM, wait a full second for the stop. Reverse to close.",
            "Set a filter with a filled container or a card.", "Select a refinery liquid. Leave the pump connected.");
        s.across("pump", "Kinetic_Mechanical_Pump", -1, 0, 0, 0);
        s.across("gear", "Kinetic_Cogwheel", -1, 1, 0, s.rpm(-32));
        s.across("glass", "Kinetic_Glass_Fluid_Pipe", 1, 0, 0, 0);
        if (s.step == 0) {
            double t = s.time % 4;
            double travel = Math.clamp(t < 2 ? t : 3 - t, 0, 1);
            int detent = Math.clamp((int) Math.round(8 * travel), 1, 7);
            String state = travel == 0 ? "" : travel == 1 ? "Open" : (t < 2 ? "Shut" : "ReversePassing") + detent;
            s.state("valve", s.part(0), 0, 0, 0, 0, 0, state);
            s.face("drive", "Kinetic_Shaft", 0, 1, 0, TURN * 16 / 60 * travel, 0);
            if (t >= 1 && t < 3) s.loose("flow", "Infinite_Canister_Water", t - 2, 0, .64);
        } else {
            boolean water = s.step == 1;
            s.state("filter", s.part(s.step), 0, 0, 0, 0, 0, water ? "Water48" : "Diesel48");
            var sample = water ? "Kinetic_Item_Filter" : "Infinite_Wrench";
            s.loose("sample", sample, .25, .6 + .54 * s.approach(), .72);
        }
    }

    static void pour(GuideScene s) {
        s.cue("An empty bottle waits on the Depot.", "The Spout measures four pours of 250 mB.",
            "The bottle stays on the grate. Pipe the liquid away.");
        double t = s.cycle(6);
        if (s.step == 1) {
            double beat = t * 5;
            int fills = (int) beat;
            String state = fills < 4 && beat - fills > .62 ? "FillingHoney" : "Honey";
            s.state("spout", s.part(0), 0, 1, 0, 0, 0, state);
            s.state("pot", s.part(1), 0, -1, 0, 0, 0, fills == 0 ? "" : "Honey" + fills);
        } else if (s.step == 0) {
            s.still("base", "Kinetic_Depot", 0, -1, 0);
            s.state("spout", s.part(0), 0, 1, 0, 0, 0, t >= .32 && t < .6 ? "FillingHoney" : "Honey");
            s.loose("bottle", t >= .6 ? "Kinetic_Honey_Bottle" : "Potion_Empty", 0, -.25 + s.approach(), 0);
        } else {
            s.state("drain", s.part(2), 0, -.3, 0, 0, 0, t < .5 ? "" : "Honey");
            s.loose("bottle", t < .5 ? "Kinetic_Honey_Bottle" : "Potion_Empty", 0, .44 + s.approach(), 0);
            s.across("pipe", "Kinetic_Glass_Fluid_Pipe", 1, -.3, 0, 0);
            s.across("pump", "Kinetic_Mechanical_Pump", 2, -.3, 0, 0);
            s.across("gear", "Kinetic_Cogwheel", 2, .7, 0, s.rpm(-32));
        }
        if (s.step < 2) s.across("feed", "Kinetic_Glass_Fluid_Pipe", -1, 1, 0, 0);
    }

    static void hive(GuideScene s) {
        s.cue("A nearby flower starts a 30-second batch. Time is sped up here.",
            "Collect a quarter bucket in an empty bottle.", "Glaze one apple with 100 mB of honey.");
        double t = s.cycle(5);
        if (s.step == 2) {
            s.still("base", "Kinetic_Depot", 0, -1, 0);
            s.state("spout", "Kinetic_Spout", 0, 1, 0, 0, 0, t >= .3 && t < .6 ? "FillingHoney" : "Honey");
            s.loose("fruit", t >= .6 ? s.part(2) : "Plant_Fruit_Apple", 0, -.25, 0);
            return;
        }
        for (int i = -1; i <= 0; i++) s.still("bed" + i, "Soil_Grass", i, -1, 0);
        s.still("flower", "Plant_Flower_Common_White", -1, 0, 0);
        boolean ready = t >= .3 && (s.step == 0 || t < .7);
        s.state("hive", s.part(0), 0, 0, 0, 0, 0, ready ? "Ready" : "");
        if (s.step == 1) s.loose("bottle", t >= .7 ? s.part(1) : "Potion_Empty", .7 + Math.abs(.7 - t), .1, .28);
    }

    static void bakery(GuideScene s) {
        s.cue("One Grain Mix and dough make two unbaked rolls.", "Fold the berries and apple into the pastry.",
            "The Ember Screen goes between the blowing Fan and the raw pastry.");
        double t = s.cycle(5);
        if (s.step == 2) {
            s.across("shaft", "Kinetic_Shaft", -2, .5, 0, s.rpm(32));
            s.across("fan", "Kinetic_Fan", -1, .5, 0, 0);
            s.across("heat", "Kinetic_Ember_Screen", 0, .5, 0, 0);
            s.still("depot", "Kinetic_Depot", 1, -.5, 0);
            s.loose("pastry", s.part(t < .65 ? 1 : 2), 1, .23, 0);
        } else {
            s.still("bench", "Bench_Cooking", 0, -.7, 0);
            double d = 1 - ease((t - .22) * 4);
            if (t < .47) {
                s.loose("mix", "Kinetic_Grain_Mix", -1.24 * d, .44, 0);
                s.loose("fill", s.step == 0 ? "Ingredient_Dough" : "Plant_Fruit_Apple", d, .44, 0);
                if (s.step == 1) for (int i = -1; i <= 1; i++)
                    s.loose("berry" + i, "Plant_Fruit_Berries_Red", i * .65 * d, .44 + .84 * d, 0);
            } else {
                s.loose("pastry", s.part(s.step), s.step == 0 ? -.47 : 0, .44, 0);
                if (s.step == 0) s.loose("second", s.part(0), .47, .44, 0);
            }
        }
    }

    static void sweets(GuideScene s) {
        s.cue("Mix two Spiral Nibs, 250 mB of honey and 750 mB of milk.",
            "Compact a quarter bucket of chocolate for each bar.", "Bottle 250 mB of the chocolate under the Spout.");
        double t = s.cycle(5);
        if (s.step == 2) {
            s.still("base", "Kinetic_Depot", 0, -1, 0);
            s.state("spout", "Kinetic_Spout", 0, 1, 0, 0, 0, t >= .34 && t < .6 ? "FillingChocolate" : "Chocolate");
            s.loose("glass", t < .6 ? "Potion_Empty" : s.part(2), 0, -.25, 0);
        } else if (s.step == 0) {
            s.still("basin", "Kinetic_Basin", 0, -.5, 0);
            s.still("mixer", "Kinetic_Mixer", 0, 1.5, 0);
            s.face("gear", "Kinetic_Cogwheel", 1, 1.5, 0, s.rpm(-32), 0);
            s.state("burner", "Kinetic_Burner", 0, -1.5, 0, 0, 0, "Lit");
            if (t < .8) for (int i = -1; i <= 1; i += 2)
                s.loose("nibs" + i, s.part(0), i * .26 * Math.cos(s.rpm(32)), .02, i * .26 * Math.sin(s.rpm(32)));
            else s.loose("yield", "Infinite_Canister_Chocolate", 1, .1, .35);
        } else {
            s.still("basin", "Kinetic_Basin", 0, -1, 0);
            s.still("press", "Kinetic_Press", 0, 1, 0);
            s.across("drive", "Kinetic_Shaft", 1, 1, 0, s.rpm(32));
            if (t >= .5) s.loose("bar", s.part(1), 0, -.38 + .52 * ease((t - .5) * 3), 0);
            else s.loose("chocolate", "Infinite_Canister_Chocolate", 1.3 - t * 2, -.2, .14);
        }
    }

    static void whistles(GuideScene s) {
        s.cue("Wrench the dial to read water or heat instead of pressure.",
            "Apply a signal. Wrench the base to tune the whistle.", "A short end tube lowers the note by a single semitone.");
        double t = s.cycle(6);
        s.state("burner", "Kinetic_Burner", 0, -1.5, 0, 0, 0, "Lit");
        s.state("tank", "Kinetic_Fluid_Tank", 0, -.5, 0, 0, 0, "Fill4");
        s.state("gauge", s.part(0), 0, -.5, 1, 0, 0, t < .33 ? "Level8" : t < .66 ? "Water8" : "Heat8");
        if (s.step > 0) {
            boolean high = t >= .2 && t < .7;
            s.state("whistle", s.part(1), 1, -.5, 0, -QUARTER, 0, high ? "Blowing13" : "Note13");
            if (s.step == 2) {
                s.still("extension", s.part(2), 1, .5, 0);
                s.state("end", s.part(2), 1, 1.5, 0, 0, 0, t < .5 ? "" : "Short");
            }
        }
    }
}
