package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class KitchenScenes {
    private KitchenScenes() {}

    private static void bowl(GuideScene s, boolean mix) {
        s.still("bowl", "Kinetic_Basin", 0, -.75, 0);
        s.still("machine", mix ? "Kinetic_Mixer" : "Kinetic_Press", 0, 1.25, 0);
        if (mix) s.face("drive", "Kinetic_Cogwheel", 1, 1.25, 0, s.rpm(64), 0);
        else s.across("drive", "Kinetic_Shaft", 1, 1.25, 0, s.rpm(32));
    }

    private static void pour(GuideScene s, String liquid, String before, String after) {
        double t = s.cycle(5);
        s.still("base", "Kinetic_Depot", 0, -1, 0);
        s.state("spout", "Kinetic_Spout", 0, 1, 0, 0, 0, t >= .28 && t < .65 ? "Filling" + liquid : liquid);
        s.loose("item", t < .65 ? before : after, 0, -.25, 0);
    }

    private static void air(GuideScene s, boolean wash) {
        s.across("shaft", "Kinetic_Shaft", -2, .5, 0, s.rpm(32));
        s.across("fan", "Kinetic_Fan", -1, .5, 0, 0);
        s.across("screen", wash ? "Kinetic_Mist_Screen" : "Kinetic_Ember_Screen", 0, .5, 0, 0);
        s.still("depot", "Kinetic_Depot", 1, -.5, 0);
    }

    static void honeycomb(GuideScene s) {
        s.cue("Four bottles each supply 250 mB.",
            "Compact the full bucket into a block.",
            "Melt the block for the same amount of honey.");
        double t = s.cycle(6);
        if (s.step == 0) {
            s.state("grate", "Kinetic_Item_Drain", -1, 0, 0, 0, 0, t < .12 ? "" : "Honey");
            s.across("pump", "Kinetic_Mechanical_Pump", 0, 0, 0, 0);
            s.across("drive", "Kinetic_Cogwheel", 0, 1, 0, s.rpm(32));
            s.still("bowl", "Kinetic_Basin", 1, 0, 0);
            double f = t * 4 % 1;
            s.loose("bottle", f < .5 ? s.part(0) : "Potion_Empty", -1, .65 + Math.abs(f - .5) * 2, 0);
        } else {
            boolean melt = s.step == 2;
            bowl(s, melt);
            if (melt) s.state("heat", "Kinetic_Burner", 0, -1.75, 0, 0, 0, "Lit");
            double f = melt ? 1 - ease(t * 2) : ease((t - .52) * 3);
            if (f > 0) s.loose("block", s.part(1), 1.35 * f, -.15, .5);
            if (melt && t >= .5) {
                s.across("pump", "Kinetic_Mechanical_Pump", -1, -.75, 0, 0);
                s.across("gear", "Kinetic_Cogwheel", -1, -1.75, 0, s.rpm(32));
                s.state("tank", "Kinetic_Fluid_Tank", -2, -.75, 0, 0, 0, "Fill1");
            }
        }
    }

    static void portions(GuideScene s) {
        s.cue("Milk glazes a Grain Roll.", "A small pour of chocolate covers Wild Berries.",
            "Fill a bottle from the heated batch.");
        switch (s.step) {
            case 0 -> pour(s, "Milk", "Kinetic_Grain_Roll", s.part(0));
            case 1 -> pour(s, "Chocolate", "Plant_Fruit_Berries_Red", s.part(1));
            default -> pour(s, "BuildersTea", "Potion_Empty", s.part(2));
        }
    }

    static void hotcakes(GuideScene s) {
        s.cue("Feed the grain mix and both pieces of charcoal.",
            "A lava pour finishes the base.", "The finished cake produces fierce heat.");
        double t = s.cycle(5);
        if (s.step == 0) {
            bowl(s, false);
            double f = 1 - ease(t * 2);
            if (t < .5) {
                s.loose("grain", "Kinetic_Grain_Mix", 0, -.1, 1.2 * f);
                for (int i : new int[]{-1, 1}) s.loose("fuel" + i, "Ingredient_Charcoal", i * f, -.1, 0);
            } else s.loose("base", s.part(0), 1.35 * ease((t - .5) * 2), -.1, 0);
        } else if (s.step == 1) {
            pour(s, "Lava", s.part(0), s.part(1));
        } else {
            s.state("burner", s.part(2), 0, -.5, 0, 0, 0, t < .5 ? "" : "Hot");
            s.still("bowl", "Kinetic_Basin", 0, .5, 0);
            if (t < .5) s.loose("cake", s.part(1), 1.75 - 1.35 * ease(t * 2), -.5, 0);
        }
    }

    static void flours(GuideScene s) {
        s.cue("Wash Rice Flour for dough.", "A second route to dough starts with Potato Starch.",
            "Smoke both kernels together for one portion of popcorn.");
        air(s, s.step < 2);
        if (s.cycle(5) < .6) {
            double dx = s.step == 2 ? .25 : 0;
            s.loose("first", s.part(s.step), 1 - dx, .23, 0);
            if (s.step == 2) s.loose("second", s.part(2), 1 + dx, .23, 0);
        } else {
            s.loose("food", s.step == 2 ? "Food_Popcorn" : "Ingredient_Dough", 1, .23, 0);
        }
    }

    static void pies(GuideScene s) {
        s.cue("Wash Cornmeal into a crust.", "Add three apples and spices to the crust.",
            "Smoke the pie on a Depot.");
        double t = s.cycle(5);
        if (s.step == 1) {
            bowl(s, true);
            if (t < .62) {
                s.loose("crust", s.part(1), 0, -.2, 0);
                double f = 1 - ease(t * 2);
                for (int i = -1; i <= 1; i++)
                    s.loose("apple" + i, "Plant_Fruit_Apple", i * f, .15, 1.1 * f);
                s.loose("spice", "Ingredient_Spices", -1.5 * f, .3, 0);
            } else s.loose("pie", s.part(2), 1.5 * ease((t - .62) * 3), -.1, 0);
        } else {
            air(s, s.step == 0);
            String item = s.step == 0 ? s.part(t < .6 ? 0 : 1) : t < .6 ? s.part(2) : "Food_Pie_Apple";
            s.loose("food", item, 1, .23, 0);
        }
    }

    static void paperwork(GuideScene s) {
        s.cue("Four Plant Fiber make four portions of pulp.", "Press two sheets and pump out the water.",
            "One sheet and a copper bar make a tag.");
        double t = s.cycle(5);
        if (s.step < 2) {
            boolean mix = s.step == 0;
            bowl(s, mix);
            String input = mix ? "Ingredient_Fibre" : s.part(0);
            int n = mix ? 4 : 2;
            for (int i = 0; i < n; i++) {
                double f = t < .5 ? 1 - ease(t * 2) : ease((t - .5) * 2);
                s.loose("batch" + i, t < .5 ? input : s.part(s.step), (i - .5 * (n - 1)) * .6 * f, -.15, 1.35 * f);
            }
            if (!mix) {
                s.across("return", "Kinetic_Mechanical_Pump", -1, -.75, 0, 0);
                s.across("gear", "Kinetic_Cogwheel", -1, -1.75, 0, s.rpm(32));
                s.still("reuse", "Kinetic_Basin", -2, -.75, 0);
                if (t >= .5) s.loose("water", "Infinite_Canister_Water", -2 * ease((t - .5) * 2), -.65, .65);
            }
        } else {
            s.still("bench", "Bench_WorkBench", 0, -.75, 0);
            if (t < .5) {
                double f = 1 - ease(t * 2);
                s.loose("sheet", s.part(1), -f, .25, 0);
                s.loose("bar", "Ingredient_Bar_Copper", f, .25, 0);
            } else s.loose("tag", s.part(2), 0, .25 + .65 * ease((t - .5) * 2), 0);
        }
    }
}
