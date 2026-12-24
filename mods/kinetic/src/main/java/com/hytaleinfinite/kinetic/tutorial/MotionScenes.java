package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;
import org.joml.Quaterniond;

final class MotionScenes {
    private MotionScenes() {}

    static void gantry(GuideScene s) {
        s.cue("Align six gantry shafts. Stop the drive while fitting the carriage.",
            "Seat the wheels on a shaft and put the chest on the red pads.", "Aim the drill along the track. Start the drive and wrench a shaft to reverse.");
        for (int i = 0; i < 6; i++) {
            double y = s.step == 0 ? ease((i * .2 + 1 - s.time) * 2) * .7 : 0;
            s.across("rail" + i, s.part(0), i - 2.5, y - 1, 0, s.step == 2 ? s.rpm(15) : 0);
        }
        if (s.step > 0) {
            double x = s.step == 1 ? -2.5 : -2.5 + 4 * travel(s, 8);
            double gap = s.step == 1 ? s.approach() * .6 : 0;
            s.still("car", s.part(1), x, gap, 0);
            s.still("chest", "Kinetic_Mobile_Chest", x, 1 + gap * 2, 0);
            if (s.step == 2) s.across("drill", s.part(2), x + 1, 1, 0, 0);
        }
    }

    private static double travel(GuideScene s, double period) {
        return ease(1 - Math.abs(s.cycle(period) * 2 - 1));
    }

    /** Tool above a five-cell row, carriage on a parallel rail. */
    private static double row(GuideScene s, String storage) {
        double x = -2 + 4 * ease(s.cycle(6));
        for (int i = -2; i <= 2; i++) s.across("rail" + i, "Kinetic_Gantry_Shaft", i, -1, -1, s.rpm(12));
        s.still("car", "Kinetic_Work_Carriage", x, 0, -1);
        s.still("storage", storage, x, 1, -1);
        return x;
    }

    private static void crop(GuideScene s, int i, double size) {
        s.add("crop" + i, "Plant_Crop_Wheat_Block", i, -.5 + .5 * size, 0, new Quaterniond(), size);
    }

    static void garden(GuideScene s) {
        s.cue("Load the chest before starting the run.", "Point the comb down. The harvester leaves a replanted row.",
            "Select Plant with a seed sample. Carry the same seed in the chest.");
        double x = row(s, s.part(0));
        if (s.step == 0) s.loose("supply", "Plant_Crop_Wheat_Item", x, 1.8 - s.cycle(1.5) * .4, -1);
        else s.face("tool", s.part(s.step), x, 1, 0, 0, Math.PI);
        for (int i = -2; i <= 2; i++) {
            s.still("soil" + i, "Soil_Dirt", i, -1, 0);
            if (s.step == 1 || s.step == 2 && i <= x) crop(s, i, i <= x ? .32 : 1);
        }
    }

    static void tend(GuideScene s) {
        s.cue("Fill a Mobile Tank with water. Each watering uses 250 mB.",
            "Select Water on the downward-facing jaws.", "Face a living trunk. Carry saplings to replant after cutting.");
        double x = row(s, s.step == 2 ? "Kinetic_Mobile_Chest" : s.part(0));
        if (s.step == 0) {
            s.loose("water", "Infinite_Canister_Water", x, 1.8 - s.cycle(1.5) * .4, -1);
        } else if (s.step == 1) {
            s.face("tool", s.part(1), x, 1, 0, 0, Math.PI);
            for (int i = -2; i <= 2; i++) {
                s.still("soil" + i, "Soil_Dirt", i, -1, 0);
                crop(s, i, i <= x ? .8 : .6);
            }
        } else {
            s.toward("saw", s.part(2), x, 1, 0, 0);
            for (int i : new int[]{-1, 1}) {
                if (i > x) {
                    s.still("trunk" + i, "Wood_Oak_Trunk", i, 1, 1);
                    s.still("tree" + i, "Wood_Oak_Trunk", i, 2, 1);
                } else s.loose("wood" + i, "Wood_Oak_Trunk", i, .2, 1);
            }
        }
    }

    static void road(GuideScene s) {
        s.cue("Face the plough along the route. Choose Cultivate, Sweep or Strip.",
            "Supply paving blocks in the chest. Tap the roller with a sample.", "Aim the Roller down. Fill gaps bridges dry holes up to four blocks deep.");
        double x = row(s, s.part(1));
        if (s.step == 0) s.across("plough", s.part(0), x, 1, 0, 0);
        else s.face("roller", s.part(2), x, 1, 0, 0, Math.PI);
        if (s.step == 1) s.loose("stock", "Rock_Stone_Cobble", x, 1.8, -1);
        for (int i = -2; i <= 2; i++) {
            if (s.step == 2 && i <= x) s.still("tile" + i, "Rock_Stone_Cobble", i, 0, 0);
            else if (s.step != 2 || i != 0) s.still("soil" + i, "Soil_Dirt", i, 0, 0);
            if (s.step == 0 && i > x + .5) s.add("brush" + i, "Plant_Crop_Wheat_Block", i, .85, 0, new Quaterniond(), .7);
        }
    }

    static void dock(GuideScene s) {
        s.cue("Face the moving socket toward a matching fixed socket.",
            "Choose loading or unloading. The carriage waits with the sleeves aligned.",
            "Signals disable docking. Crouch and wrench the fixed socket to switch to reversal.");
        double t = s.cycle(6);
        double align = ease(t * 4) - ease((t - .75) * 4);
        boolean liquid = s.step == 2;
        String socket = liquid ? "Kinetic_Portable_Fluid_Interface" : "Kinetic_Portable_Item_Interface";
        double end = liquid ? 1.5 : 1;
        boolean joined = t >= .25 && t <= .75;
        String sleeve = !joined ? "" : end * 2 == 3 ? "LinkedFar" : "Linked";
        s.state("load", liquid ? "Kinetic_Mobile_Tank" : "Kinetic_Mobile_Chest", -end - 1, 0, 1 - align,
            0, 0, s.step > 0 && t < .5 ? "Full" : "");
        s.state("moving", socket, -end, 0, 1 - align, QUARTER, QUARTER, sleeve);
        s.state("fixed", socket, end, 0, 0, -QUARTER, QUARTER, sleeve);
        s.still("storage", liquid ? "Kinetic_Fluid_Tank" : "Kinetic_Item_Vault", end + 1, 0, 0);
        if (s.step > 0 && joined) {
            s.loose("transfer", liquid ? "Infinite_Canister_Water" : "Ingredient_Bar_Copper",
                (end + .8) * (4 * t - 2), .05, .55);
        }
    }

    static void bond(GuideScene s) {
        s.cue("Select opposite corners of the touching blocks with Assembly Glue.",
            "Fasten the joined body to a chassis on the stopped carriage.", "Check both directions before driving the glued load.");
        double x = s.step == 2 ? -1.5 + travel(s, 6) * 3 : 0;
        for (int i = -1; i <= 1; i++) {
            s.still("wall" + i, "Wood_Hardwood_Planks", x + i, 1, 0);
            s.across("rail" + i, "Kinetic_Gantry_Shaft", 2 * i, -2, 0, 0);
        }
        s.across("a", "Kinetic_Gantry_Shaft", -1, -2, 0, 0);
        s.across("b", "Kinetic_Gantry_Shaft", 1, -2, 0, 0);
        if (s.step == 0) s.loose("glue", s.part(0), -1 + 2 * ease(s.cycle(3)), 1, .8);
        if (s.step > 0) {
            s.still("chassis", s.part(1), x, s.step == 1 ? -s.approach() * .55 : 0, 0);
            s.still("carriage", s.part(2), x, -1, 0);
        }
    }
    private static void cylinder(GuideScene s, boolean sticky, double reach) {
        s.across("body", sticky ? "Kinetic_Sticky_Mechanical_Piston" : "Kinetic_Mechanical_Piston", -.5, 0, 0, 0);
        s.across("rear", "Kinetic_Extension_Pole", -2.5 + reach, 0, 0, 0);
        s.across("pole", "Kinetic_Extension_Pole", -1.5 + reach, 0, 0, 0);
        s.across("head", sticky ? "Kinetic_Sticky_Piston_Head" : "Kinetic_Piston_Head", .5 + reach, 0, 0, 0);
        s.face("drive", "Kinetic_Shaft", -.5, -1, 0, s.rpm(16), 0);
    }

    static void piston(GuideScene s) {
        s.cue("Add poles straight behind the blue end. Keep the red end clear.",
            "The head pushes a loose block. It stays out when the head retracts.",
            "A sticky piston pulls a glued chest back on the return stroke.");
        double t = s.cycle(6);
        double out = s.step == 0 ? 0 : ease(3 * t);
        double reach = out - (s.step > 0 ? ease(3 * t - 2) : 0);
        cylinder(s, s.step == 2, reach);
        if (s.step == 0) s.across("spare", s.part(0), -3.5 - .45 * s.approach(), 0, 0, 0);
        if (s.step == 1) s.still("cargo", "Rock_Stone", 1.5 + out, 0, 0);
        if (s.step == 2) s.still("cargo", "Kinetic_Mobile_Chest", 1.5 + reach, 0, 0);
    }

    private static void hoist(GuideScene s, double height) {
        s.still("drum", "Kinetic_Rope_Pulley", 0, 2, 0);
        s.across("shaft", "Kinetic_Shaft", -1, 2, 0, s.rpm(15));
        String line = "Kinetic_Pulley_Rope";
        for (int i = 0; i < 4 && height + 1 + i <= 1.51; i++)
            s.still("rope" + i, line, 0, height + 1 + i, 0);
    }

    static void rope(GuideScene s) {
        s.cue("Mount a pulley overhead. Connect a drive to the side.",
            "Glue the platform and lower the hook onto the load.", "Reverse the shaft to raise the platform. Set a stop with the Wrench.");
        double height = s.step == 0 ? 0 : s.step == 1 ? -.8 : -.8 + 1.3 * travel(s, 7);
        double hook = s.step == 1 ? height + 1.4 * s.approach() : height;
        hoist(s, hook);
        s.still("hook", "Kinetic_Pulley_Hook", 0, hook, 0);
        if (s.step == 0) return;
        if (s.step == 1) s.loose("glue", s.part(1), -1.3 + 2.6 * s.cycle(3), height - 1, .9);
        if (s.step == 2) s.across("shift", s.part(2), -2, 2, 0, 0);
        for (int i = -1; i <= 1; i++) s.still("deck" + i, "Wood_Hardwood_Planks", i, height - 1, 0);
    }

    static void pause(GuideScene s) {
        s.cue("Mount the control on a drive. Use it to pause and resume.",
            "A control on the carriage holds just that load.", "Stop the hoist at its panel before removing the cable.");
        double t = s.cycle(6);
        double travel = ease(t * 4) - ease((t - .65) * 4);
        if (s.step < 2) {
            for (int i = -2; i <= 2; i++) s.across("rail" + i, "Kinetic_Gantry_Shaft", i, -.5, 0, 0);
            s.still("car", s.part(1), -1.5 + 3 * travel, .5, 0);
            s.toward("control", s.part(0), s.step == 0 ? 0 : -1.5 + 3 * travel, s.step - .5, 1, 0);
        } else {
            hoist(s, -1.25 + travel * 1.6);
            s.still("hook", "Kinetic_Pulley_Hook", 0, -1.25 + travel * 1.6, 0);
            s.toward("control", s.part(0), 0, 2, 1, 0);
        }
    }

    static void lift(GuideScene s) {
        s.cue("Keep three clear blocks above the top stop. Power the overhead pulley.",
            "Place the controls under the pulley and build a floor around them.",
            "Line up contacts at two stops. Call at a contact. Choose a destination on board.");
        double t = s.cycle(8);
        double at = s.step == 2 ? ease((t - .1) * 3) - ease((t - .6) * 3) : 0;
        // Compressed scale leaves three full blocks from the upper controls to the pulley.
        double height = -1.8 + at * 1.8;
        s.add("drum", s.part(0), 0, 2.4, 0, new Quaterniond(), .6);
        s.add("shaft", "Kinetic_Shaft", -.6, 2.4, 0, new Quaterniond().rotateZ(-QUARTER).rotateY(s.rpm(16)), .6);
        if (s.step == 0) return;
        for (int i = 0; height + .6 * (i + 1) < 2; i++)
            s.add("wire" + i, "Kinetic_Elevator_Cable", 0, height + .6 * (i + 1), 0, new Quaterniond(), .6);
        s.add("board", s.part(1), 0, height, 0, new Quaterniond(), .6);
        for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
            if (i == 0 && j == 0) continue;
            double gap = s.step == 1 ? s.approach() * .6 : 0;
            s.add("floor" + i + j, "Kinetic_Elevator_Platform", i * (.6 + gap), height, .6 * j, new Quaterniond(), .6);
        }
        if (s.step == 2) for (int i = 0; i < 2; i++)
            s.add("stop" + i, s.part(2), 1.2, -1.2 + i * 1.8, 0, new Quaterniond().rotateY(-QUARTER), .6);
    }

    static void bearing(GuideScene s) {
        s.cue("Connect the shaft behind the bearing and attach the build at the front.",
            "A radial chassis keeps an arm together as it turns.", "Give each clock hand a separate layer. Attach both with F.");
        double spin = s.rpm(-5);
        s.toward("input", "Kinetic_Shaft", 0, 0, -2, spin);
        s.toward("hub", s.step == 2 ? s.part(2) : s.part(0), 0, 0, -1, 0);
        if (s.step == 0) {
            s.toward("body", "Wood_Hardwood_Planks", 0, 0, s.approach(), spin);
            return;
        }
        for (int arm = 0; arm < s.step; arm++) {
            double angle = arm == 0 ? spin : spin / 12 - QUARTER;
            s.toward("center" + arm, s.part(1), 0, 0, arm, angle);
            for (int i = 1; i <= 2 - arm; i++)
                s.add("hand" + arm + i, arm == 0 ? "Wood_Hardwood_Planks" : "Kinetic_Steel_Casing",
                    -i * Math.sin(angle), i * Math.cos(angle), arm, new Quaterniond().rotateZ(angle), 1);
        }
    }

    static void ride(GuideScene s) {
        s.cue("Feed the deck from below. Stand off centre to travel around the axis.",
            "A small gear beside the deck can drive it directly.", "Place the display item while stopped. Select orbit and start the drive.");
        double spin = s.rpm(10);
        s.face("deck", s.part(0), 0, 0, 0, spin, 0);
        if (s.step != 1) s.face("drive", "Kinetic_Shaft", 0, -1, 0, spin, 0);
        if (s.step == 1) s.face("wheel", s.part(1), 1, 0, 0, -spin, 0);
        if (s.step == 2) s.add("show", s.part(2), .38 * Math.cos(spin), .79, -.38 * Math.sin(spin),
            new Quaterniond().rotateY(spin), .5);
    }

    static void sequence(GuideScene s) {
        s.cue("Connect the input end to a drive. Press F to program a sequence.",
            "Extend one block, wait, then return.", "Send a single pulse. Let the cycle finish before triggering it again.");
        double t = s.cycle(6);
        double out = ease((t - .15) * 4), back = ease((t - .6) * 4);
        s.still("shift", s.part(0), -.5, -2, 0);
        if (s.step == 0) {
            s.face("shaft", "Kinetic_Shaft", -.5, -1, 0, s.rpm(16), 0);
            return;
        }
        cylinder(s, false, out - back);
        if (s.step == 2) s.still("trigger", s.part(2), .5, -2, 0);
    }
}
