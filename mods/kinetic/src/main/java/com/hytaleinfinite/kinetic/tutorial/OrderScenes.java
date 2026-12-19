package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class OrderScenes {
    private OrderScenes() {}

    private static final String VAULT = "Kinetic_Item_Vault";
    private static final String GAUGE = "Kinetic_Factory_Gauge";
    private static final String BOX = "Kinetic_Package";
    private static final String BRONZE = "Ingredient_Bar_Bronze";
    private static final String SHAFT = "Kinetic_Shaft";

    static void pairing(GuideScene s) {
        s.cue("Mount the link on a Packager that draws from storage.",
            "Use Paper at the idle link to make a new group.", "Copy the pair first. Then place the requester.");
        s.still("stock", VAULT, -2, 0, 0);
        s.face("pack", "Kinetic_Packager", -1, 0, 0, -QUARTER, 0);
        s.face("link", s.part(0), -1, 1 + (s.step == 0 ? s.approach() : 0), 0, 0, QUARTER);
        if (s.step == 1) s.loose("paper", s.part(1), -1, 1.25, 1.5 - ease(s.cycle(4) * 2));
        if (s.step == 2) {
            double t = ease((s.cycle(6) - .18) * 2);
            s.face("request", s.part(2), -1 + 2.5 * t, 1 - t, 1 - t, Math.PI, 0);
        }
    }

    static void programs(GuideScene s) {
        s.cue("Choose four shafts and an address before opening Code.",
            "COUNT reads the four shafts. IF skips the first STOP.",
            "ORDER packs a real parcel. The final STOP ends this run.");
        double t = s.cycle(8);
        s.still("stock", VAULT, -2, 0, 0);
        s.face("pack", "Kinetic_Packager", -1, 0, 0, -QUARTER, 0);
        s.face("link", s.part(0), -1, 1 + (s.step == 0 ? s.approach() : 0), 0, 0, QUARTER);
        double into = s.step == 2 ? ease((t - .15) * 3) : 0;
        for (int i = 0; i < 4 && into < 1; i++) {
            double rise = s.step == 1 ? .28 * Math.sin(Math.PI * ease(t * 5 - i)) : 0;
            double x = .2 + .65 * i;
            s.loose("shaft" + i, s.part(1), x - (x + 1) * into, rise, .5 * (1 - into));
        }
        if (into == 1) s.loose("shipment", s.part(2), -1 + 3 * ease((t - .5) * 2.5), .25, 0);
    }

    static void restock(GuideScene s) {
        s.cue("Set a target of eight with no shafts on hand.", "Link the store for finished goods to the counted network.",
            "Two crafts turn two bars into eight shafts. The gauge counts the returns.");
        double t = s.cycle(8);
        s.face("gauge", s.part(0), -2, .45 + (s.step == 0 ? s.approach() : 0), 0, Math.PI, 0);
        if (s.step == 0) {
            s.loose("sample", s.part(2), -1, .45, .3);
            return;
        }
        s.still("stock", VAULT, 2, 0, 0);
        s.face("pack", "Kinetic_Packager", 1, 0, 0, QUARTER, 0);
        s.face("link", s.part(1), 1, 1 + (s.step == 1 ? s.approach() : 0), 0, 0, QUARTER);
        if (s.step < 2) return;
        for (int i = 0; i < 2; i++) {
            double u = Math.clamp((t - .32 * i) * 1.8, 0, 1);
            if (u < .4) s.loose("bar" + i, "Ingredient_Bar_Iron", -2 + u * 3, -.65, i * .75);
            else for (int j = 0; j < 4; j++) {
                double x = -.85 + (j % 2) * .45 + 2.6 * ease((u - .4) / .6);
                s.loose("shaft" + (4 * i + j), s.part(2), x, -.65 + j / 2 * .55, .85 + i * .6);
            }
        }
    }

    static void sources(GuideScene s) {
        s.cue("Start at the gauges for your two ingredients.",
            "Mark each ingredient and connect it to the same product.", "A complete pair can supply one cogwheel.");
        double t = s.cycle(6);
        for (int i = -1; i <= 1; i++) {
            double rise = s.step == 0 ? s.approach() * (2 + i) * .35 : 0;
            s.still("back" + i, "Kinetic_Riveted_Casing", 2 * i, 0, -1);
            s.face("panel" + i, s.part(0), i * 2, rise, 0, Math.PI, 0);
        }
        double u = s.step == 2 ? ease(t * 2) : 0;
        if (u < 1) {
            s.loose("sampleA", SHAFT, -2 + u * 1.7, .1, .55);
            s.loose("sampleB", BRONZE, 2 - u * 1.7, .1, .55);
        } else s.loose("product", s.part(2), 0, .1 + .8 * ease(t * 2 - 1), .55);
        if (s.step == 1) {
            double x = (t < .5 ? -2 : 2) * (1 - ease((t % .5) * 2.4));
            s.loose("wand", s.part(1), x, -.55, .8);
        }
    }

    static void wallmail(GuideScene s) {
        s.cue("Each supplier packs its share of the same order.", "Wait for both matching parts before unpacking.",
            "Load both cells at once. Aim the two arrows at one exit.");
        double t = s.cycle(7);
        if (s.step > 0) s.state("combine", s.part(1), -1, 0, 0, -QUARTER, 0,
            t > .37 && t < .62 ? "Loaded" : "");
        if (s.step == 2) {
            s.state("left", s.part(2), 0, 0, 0, 0, 0, t > .7 ? "ActiveRight" : "Right");
            s.state("right", s.part(2), 1, 0, 0, 0, 0, t > .8 ? "ActiveDown" : "");
            s.toward("drive0", "Kinetic_Cogwheel", 0, 0, -1, s.rpm(16));
            s.toward("drive1", "Kinetic_Cogwheel", 1, 0, -1, s.rpm(-16));
            if (t > .65 && t < .87) {
                s.loose("bronze", BRONZE, ease((t - .7) * 6.5), .25, .65);
                s.loose("shaft", SHAFT, 1, -.25, .65);
            }
            if (t >= .87) s.loose("result", "Kinetic_Cogwheel", 1, -.4 - ease((t - .87) * 8), .4);
        }
        for (int i = 0; i < 2; i++) {
            double u = ease((t - .22 * i) * 2.6);
            if (u >= 1 && s.step > 0) continue;
            double x = -3 + 2 * u;
            s.loose("parcel" + i, s.part(0), x, (.9 - i * 1.8) * (s.step == 0 ? 1 : 1 - u), 0);
            if (s.step == 0) s.loose("part" + i, i == 0 ? BRONZE : SHAFT, x + .65, .9 - i * 1.8, 0);
        }
    }

    static void routing(GuideScene s) {
        s.cue("Label three boxes. Exact name, group and fallback.", "A matching name takes the parcel first.",
            "Dock 2 goes to Dock *. Yard goes to the last box marked *.");
        double t = s.cycle(8);
        int target = s.step == 1 ? -1 : t < .5 ? 0 : 1;
        double u = s.step == 2 ? ease((t % .5) * 2.5) : ease(t * 1.5);
        for (int i = -1; i <= 1; i++) {
            boolean full = s.step > 0 && (i == target && u > .92 || i == 0 && target == 1);
            s.state("mail" + i, s.part(2), 2, 0, i * 1.8, 0, 0, full ? "Loaded" : "");
        }
        if (s.step == 0) s.loose("tag", s.part(0), 1.25, .55, -1.8 + 3.6 * ease(t));
        else {
            s.face("port", s.part(1), -2, 0, 0, -QUARTER, 0);
            if (u < .94) s.loose("parcel", BOX, -2 + 4 * u, .7 + Math.sin(Math.PI * u), target * 1.8 * u);
        }
    }
}
