package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class TreatmentScenes {
    private TreatmentScenes() {}

    static void outlets(GuideScene s) {
        s.cue("Aim the spout over the lower bowl. Leave the air above it clear.",
            "A product rule checks the recipe before it spends your ingredients.",
            "The sponge takes all liquid. The bar stays in the bowl.");
        double t = s.cycle(5);
        if (s.step == 0) {
            s.state("upper", s.part(0), -.5, .5, 0, 0, 0, t < .28 ? "" : "Spout_East");
            s.still("lower", s.part(0), .5, -.5, 0);
            if (t < .38) s.loose("tool", "Infinite_Wrench", .5, .55, 1.6 - ease(t * 4));
            double f = ease((t - .35) * 2);
            s.loose("product", "Kinetic_Brass_Billet", -.5 + ease(f * 2), .86 - ease(f * 2 - 1), 0);
        } else {
            s.still("bowl", s.part(0), 0, -.5, 0);
            if (s.step == 1) {
                s.loose("rule", s.part(1), 0, .15, 1.8 - Math.sin(Math.PI * t));
                s.loose("sample", "Kinetic_Brass_Billet", 1.3, .44, .5);
            } else {
                s.loose("solid", "Kinetic_Zinc_Bar", -.15, -.1, 0);
                s.loose("sponge", t < .5 ? s.part(2) : "Kinetic_Soaked_Sponge",
                    .24, 1.6 - 1.45 * Math.sin(Math.PI * t), 0);
            }
        }
    }

    static void fittings(GuideScene s) {
        s.cue("Open the exposed end opposite the pump. Repeat to close.",
            "Water passes through the straight sight glass.",
            "Wrench just the upper socket. Left and right stay connected.");
        double t = s.cycle(5);
        int level = s.step == 0 ? 0 : 1 + (int) (7 * t);
        s.state("supply", "Kinetic_Fluid_Tank", -2, 0, 0, 0, 0, "Fill" + (8 - level));
        s.across("pump", "Kinetic_Mechanical_Pump", -1, 0, 0, 0);
        s.across("gear", "Kinetic_Cogwheel", -1, 1, 0, s.rpm(-24));
        if (s.step == 0) {
            s.state("outlet", s.part(0), 0, 0, 0, 0, 0, t < .28 || t > .78 ? "Pipe16" : "Pipe48");
            s.loose("tool", "Infinite_Wrench", 1.45 - .6 * Math.abs(Math.sin(2 * Math.PI * t)), 0, .42);
            return;
        }
        s.state("receiving", "Kinetic_Fluid_Tank", 1, 0, 0, 0, 0, "Fill" + level);
        if (s.step == 1) {
            s.state("glass", s.part(1), 0, 0, 0, QUARTER, QUARTER, "WaterForward");
        } else {
            s.state("branch", s.part(2), 0, 0, 0, 0, 0, t < .45 ? "Pipe50" : "Pipe48");
            s.still("upper", "Kinetic_Fluid_Tank", 0, 1, 0);
            s.loose("tool", "Infinite_Wrench", 0, .45, 1.6 - Math.sin(t * Math.PI));
        }
    }

    private static void stream(GuideScene s) {
        s.across("shaft", "Kinetic_Shaft", -2, .5, 0, s.rpm(32));
        s.across("fan", "Kinetic_Fan", -1, .5, 0, 0);
        s.still("depot", "Kinetic_Depot", 1, -.5, 0);
    }

    static void screens(GuideScene s) {
        s.cue("Water washes flour into dough.", "Smoke bakes a Raw Roll.", "A kiln stream smelts Zinc Grit.");
        stream(s);
        s.across("screen", s.part(s.step), 0, .5, 0, 0);
        boolean done = s.cycle(5) >= .62;
        String cargo = switch (s.step) {
            case 0 -> done ? "Ingredient_Dough" : "Ingredient_Flour";
            case 1 -> done ? "Kinetic_Grain_Roll" : "Kinetic_Raw_Roll";
            default -> done ? "Kinetic_Zinc_Bar" : "Kinetic_Zinc_Grit";
        };
        s.loose("cargo", cargo, 1, .23, 0);
    }

    static void haunting(GuideScene s) {
        s.cue("Charcoal lights the coals. Snuff them and try Void Essence.",
            "The blue fire changes the Workshop Bell on the Depot.",
            "Ring the bell and check nearby floors for marks.");
        double t = s.cycle(5);
        if (s.step == 0) {
            s.state("cage", s.part(0), 0, 0, 0, 0, 0, t < .22 || t >= .45 && t < .72 ? "" : t < .45 ? "Coals" : "Veil");
            if (t < .22 || t >= .5 && t < .72) {
                String fuel = t < .5 ? "Ingredient_Charcoal" : "Ingredient_Void_Essence";
                s.loose("fuel", fuel, 0, .25, 1.8 - 1.4 * ease(t % .5 * 5));
            }
        } else if (s.step == 1) {
            stream(s);
            s.still("flame", s.part(1), 0, .5, 0);
            s.loose("bell", t < .62 ? "Kinetic_Workshop_Bell" : s.part(2), 1, .23, 0);
        } else {
            for (int x = -1; x <= 1; x++) s.still("floor" + x, "Rock_Stone", x, -.5, 0);
            double swing = Math.sin(44 * t) * .4 * (1 - ease(t * 2));
            s.face("alarm", s.part(2), 0, .5, 0, 0, swing);
        }
    }
}
