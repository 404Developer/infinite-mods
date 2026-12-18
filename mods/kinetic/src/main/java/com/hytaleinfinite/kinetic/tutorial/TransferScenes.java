package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class TransferScenes {
    private TransferScenes() {}

    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String VAULT = "Kinetic_Item_Vault";

    private static void belt(GuideScene s, String key, int x, double z, String part) {
        s.face(key + x, "Kinetic_Belt_" + part, x, -.5, z, QUARTER, 0);
    }

    static void splice(GuideScene s) {
        s.cue("Extend by one block. A waiting parallel shaft becomes the new end.",
            "Join the two touching ends without losing their pulleys.", "Split between two pairs of end shafts.");
        double t = s.cycle(6);
        boolean late = t > .5;
        if (s.step == 0) {
            belt(s, "run", -2, 0, "Start");
            belt(s, "run", -1, 0, "Middle");
            belt(s, "run", 0, 0, late ? "Pulley" : "End");
            if (late) belt(s, "run", 1, 0, "End");
            else s.toward("shaft", s.part(1), 1, -.5, 0, 0);
        } else {
            boolean separate = s.step == 1 ? !late : late;
            for (int i = -2; i <= 3; i++) {
                String part = switch (i) {
                    case -2 -> "Start";
                    case 3 -> "End";
                    case 0 -> separate ? "End" : s.step == 1 ? "Pulley" : "Middle";
                    case 1 -> separate ? "Start" : s.step == 1 ? "Pulley" : "Middle";
                    default -> "Middle";
                };
                belt(s, "run", i, 0, part);
            }
            if (s.step == 1 || late) {
                s.toward("inside0", s.part(1), 0, -.5, -1, 0);
                s.toward("inside1", s.part(1), 1, -.5, -1, 0);
            }
        }
        s.loose("tool", s.part(s.step == 2 ? 2 : 0), 0, 1.35 - .95 * Math.sin(Math.PI * t), .4);
    }

    static void sync(GuideScene s) {
        s.cue("Build two parallel belts.", "A row of two tunnels connects the lanes.",
            "The first plate waits for the second. The pair can then leave together.");
        double t = s.cycle(8);
        for (int lane = 0; lane < 2; lane++) {
            double z = lane - .5;
            for (int x = -2; x <= 2; x++) belt(s, "lane" + lane + "_", x, z,
                x == -2 ? "Start" : x == 2 ? "End" : "Middle");
            if (s.step == 0) {
                s.loose("roll" + lane, s.part(0), -2 + 4 * t, .55, z);
                continue;
            }
            double arrival = .25 + lane * .35;
            s.state("tunnel" + lane, s.part(1), 0, .5 + (s.step == 1 ? (lane + 1) * .7 * s.approach() : 0), z,
                0, 0, s.step == 2 && t >= arrival && t <= .66 ? "Receiving" : "");
            if (s.step == 2 && t >= arrival - .25) {
                double x = -2 + 2 * ease((t - arrival + .25) * 4) + 2 * ease((t - .66) * 3);
                s.loose("plate" + lane, s.part(2), x, .12, z);
            }
        }
        s.toward("drive", "Kinetic_Shaft", -2, -.5, -1.5, -s.rpm(24));
    }

    static void marking(GuideScene s) {
        s.cue("Crouch and use Place on the port to mark it.", "Lower the high depot one block to put it in reach.",
            "The arm takes from one marked depot and delivers to the other.");
        double t = s.cycle(6);
        if (s.step == 0) {
            s.still("in", s.part(1), 0, -.5, 0);
            s.loose("tool", s.part(0), 0, 1.35 - ease(t * 2), 0);
        } else if (s.step == 1) {
            s.still("arm", s.part(0), -1.5, -2, 0);
            s.still("depot", s.part(1), 1.5, 2 - ease((t - .4) * 4), 0);
        } else {
            double reach = ease((t - .15) * 2);
            s.face("shaft", s.part(2), 0, -1, 0, s.rpm(24), 0);
            s.face("base", s.part(0), 0, 0, 0, QUARTER - Math.PI * (reach - ease((t - .75) * 4)), 0);
            s.still("in", s.part(1), -2, 0, 0);
            s.still("out", s.part(1), 2, 0, 0);
            s.loose("cargo", IRON, -2 + 4 * reach, .6 + Math.sin(Math.PI * reach), 0);
        }
    }

    static void updraft(GuideScene s) {
        s.cue("Reserve a side outlet at the top.", "Draw up with a fan above the chute.",
            "Read UPDRAFT through the goggles and open an inspection window.");
        double t = s.cycle(6);
        s.still("in", VAULT, -.5, -1.5, 0);
        s.still("out", VAULT, .5, .5, 0);
        s.still("base", s.part(0), -.5, -.5, 0);
        s.state("upper", s.part(0), -.5, .5 + (s.step == 0 ? s.approach() : 0), 0, 0, 0,
            s.step == 2 ? "Window" : "");
        if (s.step > 0) {
            s.face("fan", s.part(1), -.5, 1.5, 0, 0, Math.PI);
            s.face("shaft", "Kinetic_Shaft", -.5, 2.5, 0, s.rpm(-64), 0);
            s.loose("cargo", IRON, -.5 + ease((t - .7) * 4), -1.5 + 2 * ease(t * 1.45), .5);
        }
        if (s.step == 2) s.loose("goggles", s.part(2), .75, 1.5, .8);
    }

    static void direct(GuideScene s) {
        s.cue("Run both halves of the shaft.", "Raise the lever to stop the output without stopping the input.",
            "The same lever now controls the clutch through a matched pair.");
        double t = s.cycle(6);
        boolean on = s.step > 0 && t >= .25 && t < .75;
        double moving = s.step == 0 ? s.time : s.time - 3 * Math.floor(s.time / 6) - Math.clamp(6 * t - 1.5, 0, 3);
        s.across("drive", "Kinetic_Shaft", -1, 0, 0, s.rpm(24));
        s.state("clutch", s.part(0), 0, 0, 0, QUARTER, QUARTER, on ? "Shifted" : "");
        s.across("output", "Kinetic_Shaft", 1, 0, 0, moving * 24 * GuideScene.TURN / 60);
        if (s.step == 0) return;
        boolean relay = s.step == 2;
        double x = relay ? -2 : 0, z = relay ? 2 : 1;
        s.still("base", "Kinetic_Riveted_Casing", x, -1, z);
        s.state("lever", s.part(1), x, 0, z, 0, 0, on ? "Level_9" : "");
        if (relay) {
            s.still("mount", "Kinetic_Riveted_Casing", -1, -1, 2);
            s.still("bracket", "Kinetic_Riveted_Casing", 0, -1, 1);
            s.state("send", s.part(2), -1, 0, 2, 0, 0, on ? "On" : "");
            s.state("receive", s.part(2), 0, 0, 1, 0, 0, on ? "ReceiveOn" : "Receive");
        }
    }
}
