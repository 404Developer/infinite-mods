package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class CounterScenes {
    private CounterScenes() {}

    static void stalls(GuideScene s) {
        s.cue("Matching copper finishes join along the shared edge.",
            "Display goods on a cloth and supply a counter from the rear.",
            "Choose a destination before opening the shipping counter.");
        double t = s.cycle(5);
        if (s.step == 0) {
            s.state("left", s.part(0), -.5, 0, 0, 0, 0, t < .5 ? "ClothCopperJoin0" : "ClothCopperJoin2");
            s.state("right", s.part(0), .5, 0, 0, 0, 0, t < .5 ? "" : "ClothCopperJoin8");
            if (t < .5) s.loose("plate", "Kinetic_Plate_Copper", .5, 1.6 - ease(t * 2), 0);
        } else if (s.step == 1) {
            s.still("cloth", s.part(0), -1, 0, .5);
            s.still("shop", s.part(1), 1, 0, .5);
            s.still("supply", "Kinetic_Item_Vault", 1, 0, -.5);
            for (int i = 0; i < 4; i++) if (t >= i * .18) {
                s.loose("sample" + i, "Kinetic_Grain_Roll", -1.25 + .5 * (i & 1), .72, .25 + .5 * (i / 2));
            }
        } else {
            s.still("shop", s.part(0), -1.5, 0, 0);
            s.still("bale", s.part(2), .5, 0, 0);
            s.still("press", "Kinetic_Packager", 1.5, 0, 0);
            s.still("link", "Kinetic_Stock_Link", 1.5, 0, 1);
            s.loose("label", "Kinetic_Address_Tag", -1.5, 1.75 - ease(t * 2), .1);
        }
    }

    static void supports(GuideScene s) {
        s.cue("Attach the support to the axle.",
            "The fitted metal bracket leaves the gear teeth exposed.",
            "A brace isolates the two straight sockets.");
        double t = s.cycle(5);
        String work = switch (s.step) {
            case 0 -> "Kinetic_Shaft";
            case 1 -> "Kinetic_Cogwheel";
            default -> "Kinetic_Fluid_Pipe";
        };
        if (s.step == 2) {
            if (t < .5) s.state("pipe", work, 0, 0, 0, 0, 0, "Pipe48");
            else s.state("pipe", work, 0, 0, 0, QUARTER, QUARTER, "Brace0");
            s.state("in", "Kinetic_Fluid_Tank", -1, 0, 0, 0, 0, "Fill4");
            s.still("out", "Kinetic_Fluid_Tank", 1, 0, 0);
        } else {
            String state = s.step == 0 ? "FittedBracket_Wooden" : "FittedBracket_Metal";
            s.state("drive", work, 0, 0, 0, QUARTER, QUARTER, t < .5 ? "" : state);
            for (int i : new int[]{-1, 1}) s.across("shaft" + i, "Kinetic_Shaft", i, 0, 0, s.rpm(16));
            if (s.step == 1) s.across("mate", "Kinetic_Cogwheel", 0, 1, 0, s.rpm(-16));
        }
        if (t < .5) s.loose("fitting", s.part(s.step), 0, 0, 1.6 - 1.2 * ease(t * 2));
    }

    static void inspection(GuideScene s) {
        s.cue("Match the height of the worktop to the belt.",
            "Cargo passes through the lit opening.", "Keep the wall fittings clear of the belt.");
        double t = s.cycle(4);
        for (int i = -2; i <= 2; i++) {
            String part = i == -2 ? "Start" : i == 2 ? "End" : "Middle";
            s.face("belt" + i, "Kinetic_Belt_" + part, i, -.5, .5, QUARTER, 0);
        }
        s.still("table", s.part(0), -1, -.5, -.5);
        if (s.step > 0) s.face("light", s.part(1), 0, .5, .5, QUARTER, 0);
        if (s.step == 2) {
            for (int i = -1; i <= 0; i++) s.still("wall" + i, "Kinetic_Riveted_Casing", -1, i + .5, -1.5);
            s.still("rack", s.part(2), -1, .5, -.5);
        }
        s.loose("load", "Kinetic_Plate_Brass", -2 + t * 4, .14, .5);
    }

    static void music(GuideScene s) {
        s.cue("Open the player.", "Put a cylinder into the box.",
            "An idle powered arm with a delivery mark on the box dances to the music.");
        double t = s.cycle(4);
        s.still("box", s.part(0), 1, 0, 0);
        if (s.step == 0) s.loose("tune", s.part(1), 1, 1.5 - .65 * s.approach(), 0);
        else if (s.step == 1) {
            if (t < .65) s.loose("tune", s.part(1), 1, 1.75 - 1.5 * ease(t / .65), 0);
        } else {
            s.face("drive", "Kinetic_Shaft", -1, -1, 0, s.rpm(24), 0);
            s.face("arm", s.part(2), -1, 0, 0, QUARTER + .8 * Math.sin(t * Math.PI * 6), 0);
        }
    }
}
