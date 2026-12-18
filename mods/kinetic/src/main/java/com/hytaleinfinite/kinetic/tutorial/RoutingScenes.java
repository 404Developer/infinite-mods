package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

import com.hytaleinfinite.kinetic.handling.Handling;

/** The item paths are traced locally. No world cargo is created. */
final class RoutingScenes {
    private RoutingScenes() {}

    static void tunnels(GuideScene s) {
        s.cue("Use a flat belt for a tunnel.", "Leave an item on the main belt and send one down the side.",
            "A matching item takes the filtered exit. Keep the other moving forward.");
        for (int i = -2; i <= 2; i++) {
            s.face("line" + i, "Kinetic_Belt_" + (i == -2 ? "Start" : i == 2 ? "End" : "Middle"), i, -.5, 0, QUARTER, 0);
        }
        double t = s.cycle(6);
        s.toward("drive", "Kinetic_Shaft", -2, -.5, -1, s.rpm(-24));
        if (s.step == 0) {
            s.loose("connect", s.part(0), 4 * t - 2, .3, 0);
            return;
        }
        s.still("branch", "Kinetic_Belt_Start", 0, -.5, 1);
        s.still("end", "Kinetic_Belt_End", 0, -.5, 2);
        s.state("tunnel", s.part(s.step), 0, .5, 0, 0, 0, t >= .45 && t < .6 ? "Receiving" : "");
        s.loose("main", "Kinetic_Plate_Iron", 4 * t - 2, .12, 0);
        String part = s.step == 2 ? "Kinetic_Plate_Brass" : "Kinetic_Plate_Iron";
        s.loose("divert", part, Math.min(0, 4 * t - 2), .2, Math.max(0, 4 * t - 2) + .08);
    }

    static void spring(GuideScene s) {
        s.cue("Crouch to mark the destination first.", "Set the spring four blocks away on the same line.",
            "Drive the side shaft. The stack now follows the marked arc.");
        s.still("target", s.part(0), 2, -.6, 0);
        double t = s.cycle(4);
        if (s.step == 0) {
            s.loose("mark", s.part(1), 2, .18 + .8 * (1 - ease(t * 2)), 0);
            return;
        }
        boolean fly = s.step == 2 && t >= .32;
        s.state("ejector", s.part(1), -2, -.6 + (s.step == 1 ? s.approach() : 0), 0, QUARTER, 0,
            !fly ? "Loaded" : t < .45 ? "Launch" : "");
        if (s.step == 1) return;
        s.toward("shaft", s.part(2), -2, -.6, 1, s.rpm(32));
        double p = Math.clamp((t - .32) * 4 / Handling.flightSeconds(4, 0), 0, 1);
        double y = Handling.flightHeight(4, 0, p) - .89;
        s.loose("cargo", "Kinetic_Plate_Brass", -2 + p * 4, y, 0);
    }

    static void vaults(GuideScene s) {
        s.cue("A square end accepts another four blocks at once.", "A Funnel on the front connects to the belt below.",
            "Measure the contents from the side of a section.");
        double t = s.cycle(5);
        for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 2; z++) {
            String state = (z == 0 ? "WideHead" : "WideTail") + (s.step > 0 && t >= .5 ? "Loaded" : "");
            double gap = s.step == 0 && z > 0 ? 1 - ease(t * 2) : 0;
            s.state("vault" + x + y + z, s.part(0), x - .5, y, z - 1.5 + gap, 0, 0, gap == 0 ? state : "");
        }
        if (s.step > 0) {
            s.face("mouth", s.part(1), -.5, 0, .5, Math.PI, 0);
            s.face("start", "Kinetic_Belt_Start", -1.5, -1, .5, QUARTER, 0);
            s.face("end", "Kinetic_Belt_End", -.5, -1, .5, QUARTER, 0);
            if (t < .5) s.loose("cargo", "Kinetic_Zinc_Bar", -1.5 + t * 2, -.37, .5);
        }
        if (s.step == 2) s.state("switch", s.part(2), .5, 0, .5, 0, -QUARTER, t < .5 ? "" : "Level1");
    }

    static void sensing(GuideScene s) {
        s.cue("The observer sees its neighbour.", "The switch turns on at six measures out of eight.",
            "Keep the lamp lit as the level falls. It goes dark at two measures.");
        double t = s.cycle(8);
        int cycle = (int) (t * 16);
        int level = cycle <= 8 ? cycle : 16 - cycle;
        boolean on = cycle >= 6 && cycle < 14;
        s.state("tank", "Kinetic_Fluid_Tank", 0, 0, -1, 0, 0, level == 0 ? "" : "Fill" + level);
        if (s.step == 0) {
            s.state("eye", s.part(0), 0, 0, 0, 0, 0, level == 0 ? "" : "On");
        } else {
            String state = level == 0 ? "" : (on ? "On" : "Level") + (1 + level / 2);
            s.state("sensor", s.part(1), 0, 0, 0, 0, -QUARTER, state);
            if (s.step == 2) s.state("lamp", s.part(2), 0, 0, 1, 0, 0, on ? "Green" : "");
        }
    }
}
