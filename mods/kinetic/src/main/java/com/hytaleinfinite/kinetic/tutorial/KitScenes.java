package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class KitScenes {
    private KitScenes() {}

    static void wardrobe(GuideScene s) {
        s.cue("The stand holds one of each armour slot.",
            "Fit a keeper's cap to the head slot.", "Take the first cap back before hanging a second.");
        s.still("stand", s.part(0), 0, 0, 0);
        if (s.step == 0) {
            s.loose("gloves", "Kinetic_Diving_Gloves", .75 + s.approach(), .1, .4);
            s.loose("boots", "Kinetic_Diving_Boots", 0, -.25, .45);
        } else {
            double t = s.cycle(5);
            if (s.step == 2 && t < .5) s.loose("keeper", s.part(1), -1.75 * ease(t * 2), .8, 0);
            else {
                double rise = s.step == 1 ? s.approach() : 1 - ease((t - .5) * 3);
                s.loose("hat", s.part(s.step), rise, .8 + rise, 0);
            }
        }
    }

    static void parcelwear(GuideScene s) {
        s.cue("Wear the helmet, chestpiece, gloves and boots.",
            "Crouch with all four equipped. Stand to leave the box.",
            "The practice sword gives a shove and keeps its durability.");
        double t = s.cycle(5);
        if (s.step == 2) {
            s.face("sword", s.part(2), 0, 0, 0, QUARTER * (ease(t * 3) - ease((t - .5) * 3)), 0);
            return;
        }
        if (s.step == 1 && t >= .35 && t < .8) {
            s.still("parcel", "Kinetic_Package", 0, -.3, 0);
        } else {
            double gap = s.step == 0 ? s.approach() : 0;
            s.loose("head", s.part(0), 0, .9 + gap, 0);
            s.loose("body", s.part(1), 0, .12, 0);
            s.loose("hands", "Kinetic_Cardboard_Gloves", .72 + gap, .08, 0);
            s.loose("feet", "Kinetic_Cardboard_Boots", 0, -.64 - gap, 0);
        }
    }

    static void reinforced(GuideScene s) {
        s.cue("Apply Capacity Runes before charging.",
            "The stored air travels with the recovered tank.", "Check for four matching pieces.");
        double t = s.cycle(6);
        if (s.step == 0) {
            s.still("tank", "Kinetic_Mounted_Adamantite_Backtank", 0, 0, 0);
            s.face("drive", "Kinetic_Shaft", 0, 1, 0, s.rpm(32), 0);
            for (int i = 0; i < 3; i++) {
                double x = 1 - ease((t - i * .25) * 4);
                if (x > 0) s.loose("rune" + i, s.part(0), 1.5 * x, .7 - .65 * i, .55);
            }
        } else {
            double gap = .85 * s.approach();
            s.loose("tank", s.part(1), -.8 - gap, .14, 0);
            s.loose("helmet", "Kinetic_Adamantite_Diving_Helmet", .2, .9 + gap, 0);
            if (s.step == 2) {
                s.loose("hands", s.part(2), .8 + gap, .1, 0);
                s.loose("feet", "Kinetic_Adamantite_Diving_Boots", .2, -.66 - gap, 0);
            }
        }
    }

    static void produce(GuideScene s) {
        s.cue("Load from the slot after the cannon.",
            "Right-click once with a rune in the next slot.",
            "Only a direct hit can recover a round. A miss always spends it.");
        double t = s.cycle(5);
        s.loose("cannon", s.part(0), -1, 0, 0);
        if (s.step == 0) {
            double f = ease(t * 2.5);
            if (f < 1) s.loose("round", "Plant_Crop_Potato_Item", .6 - 1.6 * f, 0, 0);
            else if (t >= .5) {
                double fly = (t - .5) * 2;
                s.loose("shot", "Plant_Crop_Potato_Item", -.5 + 3 * fly, .25 + 2 * fly - 3 * fly * fly, 0);
            }
        } else {
            double f = ease(t * 2);
            if (f < 1) s.loose("rune", s.part(s.step), .5 - 1.5 * f, .12 * f, 0);
            s.loose("option", s.step == 1 ? "Kinetic_Punch_Rune" : "Kinetic_Looting_Rune", 1.55, 0, 0);
        }
    }
}
