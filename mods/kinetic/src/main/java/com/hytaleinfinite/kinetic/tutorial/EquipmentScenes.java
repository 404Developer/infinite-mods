package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.TURN;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.kinetic.assembly.DriveAssembly;
import org.joml.Quaterniond;

final class EquipmentScenes {
    private EquipmentScenes() {}

    static void wrench(GuideScene s) {
        s.cue("Follow the same axis. Aim at the half nearest the open end.",
            "Left-click to turn a compatible part. Crouch to take it back.", "Use one casing on the exposed axle.");
        double t = s.cycle(4);
        if (s.step == 1) {
            s.add("gear", "Kinetic_Cogwheel", 0, 0, 0,
                new Quaterniond().rotationX(QUARTER * (1 - ease((t - .3) * 4))), 1);
            s.add("tool", s.part(1), .23, .32, .55, new Quaterniond().rotationZ(.8 - ease((t - .3) * 4)), .78);
            return;
        }
        if (s.step == 0) {
            for (int i = -1; i <= 1; i++) {
                if (i >= 0 && t < .2 + .27 * i) continue;
                double approach = i < 0 ? 0 : 1 - ease((t - .2 - .27 * i) * 4);
                s.across("shaft" + i, s.part(0), i + approach, 0, 0, 0);
            }
        } else {
            s.across("drive", s.part(0), -1, 0, 0, s.rpm(16));
            s.across("shaft", t < .5 ? s.part(0) : "Kinetic_Encased_Shaft", 0, 0, 0, 0);
            if (t < .5) s.loose("cover", s.part(2), 0, 1.4 - ease(t * 2), .28);
        }
    }

    static void lens(GuideScene s) {
        s.cue("Apply one cloth stroke to a Cyan Crystal.", "Polish two lenses for a pair of goggles.",
            "Look at a working machine while wearing the goggles.");
        double t = s.cycle(4);
        if (s.step == 2) {
            s.across("drive", "Kinetic_Shaft", -1, .32, 0, s.rpm(32));
            s.still("press", "Kinetic_Press", 0, .32, 0);
            s.loose("head", s.part(2), .28, 0, 1.3 - .45 * ease(t));
        } else {
            s.still("stand", "Kinetic_Depot", 0, -.5, 0);
            s.loose("work", t < .5 ? "Ingredient_Crystal_Cyan" : s.part(1), 0, .19, 0);
            if (s.step == 0) s.loose("cloth", s.part(0), .21 * Math.sin(4 * TURN * t), .5 + .7 * ease((t - .45) * 4), .05);
            else s.loose("second", s.part(1), .84, .19, 0);
        }
    }

    static void paddles(GuideScene s) {
        s.cue("A small wheel turns at eight RPM.", "Three blocks wide. The larger wheel turns at four RPM.",
            "Bring the drive out through the hub.");
        double angle = s.rpm(s.step == 0 ? -8 : -4);
        s.toward("wheel", s.part(s.step == 0 ? 0 : 1), 0, 0, -.5, angle);
        if (s.step == 2) s.toward("axle", s.part(2), 0, 0, .5 + s.approach(), angle);
    }

    static void speed(GuideScene s) {
        s.cue("For this example, drive the large gear at 16 RPM.", "The small gear runs the other way at 32 RPM.",
            "Look at the fast shaft between the small gear and the dial.");
        double a = s.rpm(16);
        s.toward("large", s.part(0), -.5, -.5, -1, a);
        if (s.step > 0) s.toward("small", s.part(1), .5, .5, -1, -2 * a + Math.PI / 8);
        if (s.step > 1) {
            s.toward("fast", s.part(2), .5, .5, 0, -2 * a);
            s.state("speed", "Kinetic_Speed_Gauge", .5, .5, 1, 0, QUARTER, "Band" + DriveRules.current().tier(32).label());
        }
    }

    static void precision(GuideScene s) {
        int passes = DriveAssembly.passes();
        s.cue("A Brass Plate receives a Cogwheel.", "The second hand adds a Shaft to the Toothed Disc.",
            passes + (passes == 1 ? " pass" : " passes") + " on this server. Final press chance " + DriveAssembly.yieldPercent() + "%.");
        double t = s.cycle(5);
        boolean press = s.step == 2;
        s.still("top", "Kinetic_Depot", 0, -1, 0);
        if (press) {
            s.still("press", "Kinetic_Press", 0, 1, 0);
            s.across("drive", "Kinetic_Shaft", 1, 1, 0, s.rpm(32));
        } else {
            s.still("deployer", "Kinetic_Deployer", 0, 1, 0);
            s.face("drive", "Kinetic_Shaft", 0, 2, 0, s.rpm(32), 0);
            if (t < .5) s.loose("supply", s.step == 0 ? "Kinetic_Cogwheel" : "Kinetic_Shaft",
                0, .35 - .54 * ease(t * 2), 0);
        }
        String before = s.step == 0 ? "Kinetic_Plate_Brass" : s.part(s.step - 1);
        boolean repeat = press && passes > 1 && ((int) (s.time / 5)) % passes + 1 < passes;
        boolean failed = press && DriveAssembly.yieldPercent() == 0;
        String after = repeat ? DriveAssembly.UNFINISHED : failed ? DriveAssembly.PARTS.getFirst() : s.part(s.step);
        s.loose("work", t < .5 ? before : after, ease((t - .7) * 4), -.3, 0);
    }

    static void nozzle(GuideScene s) {
        s.cue("The air follows the fan's axis.", "A nozzle spreads the stream around the fan.",
            "Reverse the drive to pull items toward the nozzle.");
        double direction = s.step == 2 ? -1 : 1;
        s.across("fan", s.part(0), -1, 0, 0, 0);
        s.across("shaft", "Kinetic_Shaft", -2, 0, 0, s.rpm(32 * direction));
        if (s.step == 2) s.across("reverse", s.part(2), -3, 0, 0, 0);
        if (s.step > 0)
            s.state("nozzle", s.part(1), 0, 0, 0, 0, 0, s.step == 1 ? "Blow" : "Draw");
        for (int i = 0; i < 6; i++) {
            double t = s.cycle(4);
            double d = .68 + 1.76 * (s.step == 2 ? 1 - t : t);
            double theta = TURN * (i + .5) / 6;
            if (s.step == 0) s.loose("load" + i, "Kinetic_Plate_Iron", d + .25 * i - .7, .1, .22 * (i % 2));
            else s.loose("load" + i, "Kinetic_Plate_Iron", Math.cos(theta) * d, .1, Math.sin(theta) * d);
        }
    }

    static void dive(GuideScene s) {
        s.cue("Charge from above. Break the mount to take the filled tank.",
            "Right-click a live drive with a helmet to refill the reserve.", "Wear the boots for a firm step underwater.");
        double t = s.cycle(5);
        if (s.step == 0) {
            s.face("power", "Kinetic_Shaft", 0, 1, 0, s.rpm(32), 0);
            if (t < .7) s.still("mount", "Kinetic_Mounted_Copper_Backtank", 0, 0, 0);
            else s.loose("tank", s.part(0), 1.3 * ease((t - .7) * 4), 0, 0);
        } else if (s.step == 1) {
            s.across("power", "Kinetic_Shaft", 0, 0, 0, s.rpm(32));
            s.loose("helmet", s.part(1), 0, .7 - .25 * ease(t), 1.28 - .82 * ease(t));
        } else {
            double y = 1.4 * (1 - ease(t * 2));
            for (int x = -1; x <= 1; x++) s.still("bed" + x, "Rock_Basalt", x, -1.25, 0);
            s.loose("boots", s.part(2), 0, y - .45, 0);
            s.loose("air", s.part(0), 0, y + .25, -.14);
            s.loose("helmet", s.part(1), 0, y + 1, 0);
        }
    }
}
