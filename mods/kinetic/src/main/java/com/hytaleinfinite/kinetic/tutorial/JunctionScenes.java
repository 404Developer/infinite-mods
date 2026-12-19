package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class JunctionScenes {
    private JunctionScenes() {}

    private static final String TRACK = "Kinetic_Rail";
    private static final String WAGON = "Kinetic_Cargo_Wagon";

    private static void straight(GuideScene s, int x, double y) {
        s.face("rail" + x, TRACK, x, y, 0, -QUARTER, 0);
    }

    static void junctions(GuideScene s) {
        s.cue("Turn through a quarter circle.", "Throw the switch toward the chosen branch.",
            "The crossing runs straight until you allow turns.");
        junction(s, false);
    }

    static void junction(GuideScene s, boolean cab) {
        double t = s.cycle(8);
        boolean second = t >= .5;
        double f = ease((t % .5) * 2);
        boolean bend = s.step == 0 || second;
        int sign = s.step == 1 ? -1 : 1;
        for (int i = 1; i <= 2; i++) {
            straight(s, -i, -.45);
            if (s.step > 0) straight(s, i, -.45);
            s.still("branch" + i, TRACK, 0, -.45, i * sign);
            if (s.step == 2) s.still("other" + i, TRACK, 0, -.45, -i);
        }
        String mode = switch (s.step) {
            case 1 -> second ? "LeftTurn" : "Left";
            case 2 -> second ? "Junction" : "";
            default -> "";
        };
        s.state("points", s.part(s.step), 0, -.45, 0, s.step == 0 ? Math.PI : -QUARTER, 0, mode);
        double x = 4 * f - 2, z = 0, yaw = QUARTER;
        if (bend && x > -.5) {
            double angle = Math.min(1, x + .5) * QUARTER;
            z = sign * (.5 * (1 - Math.cos(angle)) + Math.max(0, x - .5));
            x = -.5 + .5 * Math.sin(angle);
            yaw -= sign * angle;
        }
        s.face("wagon", WAGON, x, -.15, z, yaw, 0);
        if (cab) s.face("cab", s.part(0), x + .5 * Math.sin(yaw), .72, z + .5 * Math.cos(yaw), yaw - Math.PI, 0);
    }

    static void grades(GuideScene s) {
        s.cue("Point uphill from the low end. The ramp carries trains both ways.",
            "The brake releases when power arrives.", "The input reaches adjoining rails with matching arrows.");
        double t = s.cycle(6);
        boolean slope = s.step == 0, powered = t >= .5;
        for (int i = -2; i <= 2; i++) {
            if (i == 0 || s.step == 2 && Math.abs(i) == 1) {
                s.state("track" + i, s.part(s.step), i, slope ? -.95 : -.45, 0, -QUARTER, 0,
                    !slope && powered ? "Active" : "");
            } else straight(s, i, slope ? (i > 0 ? .05 : -.95) : -.45);
        }
        double stop = s.step == 2 ? -1 : 0;
        double x = slope ? 4 * ease(t) - 2 : -2 + (stop + 2) * ease(t * 3) + (2 - stop) * ease((t - .5) * 2);
        double rise = slope ? Math.clamp(x, -.5, .5) : 0;
        double tilt = slope && Math.abs(x) < .5 ? -QUARTER / 2 : 0;
        s.face("wagon", WAGON, x, -.15 + rise, 0, QUARTER, tilt);
    }

    static void lineside(GuideScene s) {
        s.cue("Name a linked station with the timetable.",
            "A hold at the post stops the train on the linked rail.",
            "The post lights while the matching load passes.");
        double t = s.cycle(6);
        for (int i = -2; i <= 2; i++) straight(s, i, -.45);
        double x = s.step == 2 ? 4 * ease(t) - 2 : -2 + 2 * ease(t * 3) + 2 * ease((t - .65) * 3);
        String mode = switch (s.step) {
            case 0 -> x == 0 ? "Waiting" : "Load";
            case 1 -> t < .65 ? "" : "Clear";
            default -> Math.abs(x) < .5 ? "Active" : "";
        };
        s.state("post", s.part(s.step), 0, -.45 + s.approach(), -1, -QUARTER, 0, mode);
        s.face("wagon", WAGON, x, -.15, 0, QUARTER, 0);
        if (s.step == 0) s.loose("plan", "Kinetic_Rail_Timetable", -1.25, .65, -1);
        if (s.step == 2) s.loose("cargo", "Kinetic_Zinc_Bar", x, .4, 0);
    }

    static void sections(GuideScene s) {
        s.cue("Admit one train at a time.", "A held exit keeps this chain signal red.",
            "Follow the arrow. Plan a separate path back.");
        double t = s.cycle(7);
        String gauge = switch (s.step) {
            case 1 -> "Kinetic_Standard_";
            case 2 -> "Kinetic_Wide_";
            default -> "Kinetic_";
        };
        boolean wait = t < .52 && s.step < 2;
        for (int i = -3; i <= 3; i++) {
            if (Math.abs(i) == 2) {
                boolean red = wait && (i < 0 || s.step == 1);
                s.state("signal" + i, s.part(s.step), i, -.45, 0, -QUARTER, 0, red ? "" : "Clear");
            } else s.face("line" + i, gauge + (i == 0 ? "Switch_Rail" : "Rail"), i, -.45, 0, -QUARTER, 0);
        }
        for (int i = 1; i <= 2; i++) s.still("branch" + i, gauge + "Rail", 0, -.45, i);
        double x = s.step == 2 ? -3 + 6 * ease(t) : -3 + ease(t * 4) + 5 * ease((t - .52) / .48);
        if (s.step == 0 && wait) s.face("ahead", WAGON, 4 * ease(t / .52) - 1, -.15, 0, QUARTER, 0);
        s.face("train", gauge + "Train_Bogie", x, -.15, 0, QUARTER, 0);
    }
}
