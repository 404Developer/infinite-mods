package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;
import org.joml.Quaterniond;

final class RailScenes {
    private RailScenes() {}

    private static final String TRACK = "Kinetic_Rail";
    private static final String STOP = "Kinetic_Rail_Stop";
    private static final String SIGNAL = "Kinetic_Rail_Signal";
    private static final String BOGIE = "Kinetic_Train_Bogie";

    static void line(GuideScene s, int cell, String special) {
        for (int i = -3; i <= 3; i++) rail(s, i, i == cell ? special : TRACK);
    }

    static void rail(GuideScene s, int x, String id) {
        if (SIGNAL.equals(id)) {
            boolean cab = s.lessonKey().equals("drive_train");
            boolean clear = s.cycle(cab ? 7 : 8) >= (cab ? .7 : .6);
            s.state("rail" + x, id, x, -.45, 0, -QUARTER, 0, clear ? "Clear" : "");
        } else s.face("rail" + x, id, x, -.45, 0, -QUARTER, 0);
    }

    static void car(GuideScene s, String name, String id, double x) {
        s.face(name, id, x, -.15, 0, QUARTER, 0);
    }

    static void wagon(GuideScene s) {
        s.cue("Join the straight rails along one axis. Keep the space above clear.",
            "Place storage below the stop. Set loading or unloading at the empty stop.",
            "Use the wagon on the track. Crouch to park or use an empty hand to brake.");
        if (s.step == 0) {
            for (int i = -3; i <= 3; i++) {
                double fall = 1 - ease(s.time * 1.5 - (i + 3) * .35);
                s.face("rail" + i, s.part(0), i, -.45 + fall * 1.3, 0, -QUARTER, 0);
            }
            return;
        }
        line(s, 1, s.part(1));
        s.still("store", "Kinetic_Item_Vault", 1, -1.45 - s.approach() * .5, 0);
        if (s.step == 2) {
            double t = s.cycle(7);
            car(s, "wagon", s.part(2), -3 + 4 * ease(t * 2.5) + 2 * ease((t - .75) * 4));
            if (t > .4) s.loose("load", "Ingredient_Bar_Iron", 1 + 2 * ease((t - .75) * 4), -1 + 1.5 * ease((t - .4) * 4), 0);
        }
    }

    /** The two end tangents stay parallel. Each step uses just one rail width for the entire example. */
    static void freeform(GuideScene s) {
        s.cue("Place the second straight eight blocks ahead and three aside. Keep it parallel.",
            "Use the first rail to start the curve. Both ends and the held rail must match.",
            "Confirm the other end to build. This example shows the same bend in wide gauge.");
        for (int i = 0; i <= 9; i++) {
            double t = i / 9.0;
            if (i > 0 && i < 9 && (s.step == 0 || t > s.cycle(6) * 1.75)) continue;
            double yaw = Math.atan2(-8, -18 * t * (1 - t));
            double y = i == 9 && s.step == 0 ? s.approach() : 0;
            s.face("path" + i, s.part(s.step), -4 + t * 8, y, -1.5 + ease(t) * 3, yaw, 0);
        }
    }

    static void drawbar(GuideScene s) {
        s.cue("Leave up to four clear rails between frame ends on a level straight.",
            "Crouch and wrench the parked car. The other rolls up until the hooks meet.",
            "Dismount. Crouch and wrench the drawbar to separate the two parked cars.");
        line(s, 0, TRACK);
        double t = s.cycle(5);
        double joined = s.step == 0 ? 0 : s.step == 1 ? ease(t * 1.8) : 1 - ease((t - .3) * 2);
        double right = 2 - 2.4 * joined;
        car(s, "car", s.part(0), -2);
        car(s, "bogie", s.part(1), right);
        if (joined > .97) s.face("bar", "Kinetic_Coupler_Bar", -1.2, -.1, 0, QUARTER, 0);
        if (s.step == 0) s.loose("wrench", "Infinite_Wrench", -2, 1 - .5 * ease(t * 3), .2);
    }

    static void drive(GuideScene s) {
        s.cue("Fit controls to the deck. Green drives ahead, red reverses and gold brakes.",
            "Use a free seat to board. Crouch to leave.", "The train waits before a red signal and continues after release.");
        line(s, 2, s.step == 2 ? s.part(2) : TRACK);
        double t = s.cycle(7);
        double x = s.step == 2 ? -2 + 3 * ease(t * 2.5) + 1.6 * ease((t - .7) * 3.4) : -1.5 + 3 * ease(t);
        car(s, "wagon", "Kinetic_Cargo_Wagon", x);
        s.face("cab", s.part(0), x + .5, .72, 0, -QUARTER, 0);
        if (s.step > 0) s.face("seat", s.part(1), x - .5, .72, 0, QUARTER, 0);
    }

    static void dispatch(GuideScene s) {
        s.cue("Name two stops with the timetable. Make sure the train can return.",
            "Set the stops and waits on a parked train. Check both directions.",
            "Point the arrow along the route and the lamps toward the arriving train.");
        for (int i = -3; i <= 3; i++)
            rail(s, i, Math.abs(i) == 3 ? s.part(0) : (i == 1 && s.step == 2 ? s.part(2) : TRACK));
        double t = s.cycle(8);
        if (s.step < 2) s.loose("plan", s.part(1), -3 + 6 * ease(t * 2), .85, .5);
        if (s.step == 1) car(s, "car", BOGIE, -3 + 6 * (ease(t * 3) - ease((t - .55) * 3)));
        if (s.step == 2) car(s, "car", BOGIE, -3 + 3 * ease(t * 3) + 3 * ease((t - .6) * 3));
    }

    static void services(GuideScene s) {
        s.cue("Two stops may share a name. Trains prefer a clear approach.",
            "Install a copied route in Dispatch. The arriving train takes a fresh copy.",
            "Count seated players separately when a creature is already riding.");
        double t = s.cycle(8);
        double x = 2.75 * (ease(t * 3) + ease((t - .66) * 3) - 1);
        if (s.step == 0) {
            for (int i = -3; i <= 3; i++) rail(s, i, Math.abs(i) == 3 ? s.part(0) : TRACK);
            s.loose("name", s.part(1), -3 + 6 * ease(t), .72, 0);
            return;
        }
        line(s, 0, s.part(0));
        car(s, "wagon", s.part(2), x);
        if (s.step == 1) s.loose("route", s.part(1), t < .5 ? 0 : x,
            .83 + .3 * Math.sin(Math.PI * t), 1.1 * (1 - ease((t - .33) * 4)));
        else {
            s.still("seat", "Kinetic_Seat", x, .67, 0);
            s.loose("ticket", s.part(1), x, 1.58, 1.8 * (1 - ease((t - .33) * 3)));
        }
    }

    static void cart(GuideScene s) {
        s.cue("Park two matching bogies and leave room at the ends.",
            "Glue the deck. Use the glue on the rail below a bogie to lift the joined body.",
            "Replace a straight rail with the assembler. Park a cart there before assembling.");
        double t = s.cycle(6);
        line(s, 0, s.step == 2 ? s.part(2) : TRACK);
        if (s.step == 2) {
            double x = 2 * ease((t - .55) * 2.5);
            car(s, "cart", "Kinetic_Workshop_Cart", x);
            s.still("store", "Kinetic_Mobile_Chest", x, .9 + 1 - ease(t * 2.5), 0);
        } else {
            car(s, "rear", s.part(0), -1);
            car(s, "front", s.part(0), 2 - ease(t * 3));
            if (s.step == 1) {
                for (int i = -1; i <= 1; i++) s.still("deck" + i, "Wood_Hardwood_Planks", i, .8 + .4 * ease((t - .55) * 3), 0);
                s.loose("glue", s.part(1), -1 + 2 * ease(t * 2), 1.1, .78);
            }
        }
    }

    static void workshop(GuideScene s) {
        s.cue("Park the bogie before placing a Mobile Chest on top.",
            "Face the drill along the route. Glue the body and lift it from the rail.",
            "Fit the harvester over a ripe row beside the rails. Leave free room in the chest.");
        line(s, 0, TRACK);
        double x = s.step == 0 ? 0 : -2 + 4 * ease(s.cycle(6));
        car(s, "car", BOGIE, x);
        s.still("chest", s.part(0), x, .85 + (s.step == 0 ? s.approach() : 0), 0);
        if (s.step == 1) s.across("bit", s.part(1), x + 1, .85, 0, 0);
        if (s.step == 2) {
            s.face("comb", s.part(2), x, .85, 1, 0, Math.PI);
            for (int i = -2; i <= 2; i++) {
                s.still("bed" + i, "Soil_Dirt", i, -1.15, 1);
                double size = i > x ? 1 : .35;
                s.add("crop" + i, "Plant_Crop_Wheat_Block", i, -.65 + .5 * size, 1, new Quaterniond(), size);
            }
        }
    }

    static void dock(GuideScene s) {
        s.cue("Aim the carriage socket toward the matching fixed socket.",
            "Leave one or two air blocks. Put storage behind the fixed end and unload the Mobile Chest.",
            "Use a round pair and matching tanks. Choose loading on the mobile tank.");
        for (int i = -2; i <= 2; i++) s.face("track" + i, TRACK, -2, -.55, i, 0, 0);
        double t = s.cycle(8);
        double z = -2 + 2 * ease(t * 4) + 2 * ease((t - .75) * 4);
        s.still("train", BOGIE, -2, -.15, z);
        boolean fluid = s.step == 2;
        String id = s.part(fluid ? 2 : 0);
        double end = fluid ? 2 : 1;
        boolean joined = t >= .25 && t <= .75;
        String sleeve = !joined ? "" : end == 2 ? "LinkedFar" : "Linked";
        s.state("storage", fluid ? "Kinetic_Mobile_Tank" : s.part(1), -2, .85, z, 0, 0,
            s.step > 0 && (fluid ? t >= .5 : t < .5) ? "Full" : "");
        s.state("car", id, -1, .85, z, QUARTER, QUARTER, sleeve);
        s.state("station", id, end, .85, 0, -QUARTER, QUARTER, sleeve);
        s.still("supply", fluid ? "Kinetic_Fluid_Tank" : "Kinetic_Item_Vault", end + 1, .85, 0);
        if (s.step > 0 && joined) {
            double u = (t - .25) * 2;
            double x = -1.8 + (end + 2.6) * (fluid ? 1 - u : u);
            s.loose("goods", fluid ? "Infinite_Canister_Water" : "Ingredient_Bar_Iron", x, .95, .5);
        }
    }
}
