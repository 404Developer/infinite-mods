package com.hytaleinfinite.kinetic.tutorial;

import org.joml.Quaterniond;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class BenchScenes {
    private BenchScenes() {}

    static void sprocket(GuideScene s) {
        s.cue("No signal. Both shafts turn at 16 RPM.",
            "An input of 16 RPM on the adjustable drive gives 32 RPM on the regular one.",
            "Drive the regular one at 16 RPM instead. The adjustable shaft turns at 8 RPM.");
        double left = s.rpm(s.step == 2 ? 8 : 16), right = s.rpm(s.step == 1 ? 32 : 16);
        s.toward("left", "Kinetic_Shaft", -.5, 0, .5, left);
        s.toward("right", "Kinetic_Shaft", .5, 0, .5, right);
        s.state("adjustable", s.part(0), -.5, 0, -.5, 0, QUARTER, s.step == 0 ? "" : "Shifted");
        s.toward("normal", s.part(1), .5, 0, -.5, 0);
        s.state("signal", "Kinetic_Analog_Lever", -.5, 1, -.5, 0, 0, s.step == 0 ? "" : "Level_15");
        s.face("motor", "Kinetic_Creative_Motor", s.step == 2 ? .5 : -.5, 0, -1.5, 0, QUARTER);
        if (s.step == 2) s.toward("gauge", s.part(2), -.5, 0, 1.5, 0);
    }

    static void drivebench(GuideScene s) {
        s.cue("Set the source to 16 RPM.",
            "Keep the rim clear of the bench.", "Face the axle socket toward the input shaft.");
        double angle = s.rpm(16);
        s.across("motor", s.part(0), -2, 0, 0, 0);
        s.across("shaft", "Kinetic_Shaft", -1, 0, 0, angle);
        if (s.step > 0) {
            s.across("rim", s.part(1), 0, 0, 0, angle);
            s.across("output", "Kinetic_Shaft", 1, 0, 0, angle);
        }
        if (s.step == 2) s.add("generator", s.part(2), 2, 0, 0, new Quaterniond().rotateZ(QUARTER), 1);
    }

    static void supplies(GuideScene s) {
        s.cue("Send one sample type from the crate through a funnel.",
            "Stop at the water setting before connecting the pump.",
            "Reverse the pump and set the creative tank to Drain to empty the line.");
        double t = s.cycle(6);
        if (s.step == 0) {
            s.still("crate", s.part(0), 0, .5, -.5);
            s.face("funnel", "Kinetic_Funnel", 0, .5, .5, Math.PI, 0);
            s.still("depot", "Kinetic_Depot", 0, -.5, .5);
            s.loose("sample", "Kinetic_Plate_Iron", 0, .45 - .4 * ease(t * 3), .5);
        } else if (s.step == 1) {
            String state = t < .3 ? "Lava" : t < .6 ? "Drain" : "";
            s.state("tank", s.part(1), 0, 0, 0, 0, 0, state);
            s.loose("wrench", "Infinite_Wrench", 1, .2, 1 - .6 * Math.sin(t * Math.PI * 3));
        } else {
            boolean drain = t >= .5;
            int level = (int) Math.round(8 * (drain ? 2 - t * 2 : t * 2));
            s.state("source", s.part(1), -1, 0, 0, 0, 0, drain ? "Drain" : "");
            s.across("pump", s.part(2), 0, 0, 0, 0);
            s.across("gear", "Kinetic_Cogwheel", 0, 1, 0, s.rpm(drain ? 24 : -24));
            s.state("tank", "Kinetic_Fluid_Tank", 1, 0, 0, 0, 0, level == 0 ? "" : "Fill" + level);
        }
    }

    static void harvesting(GuideScene s) {
        s.cue("Dress a growing plant.", "The reels take the ripe grain and leave a growing row.",
            "Leave room for a mature tree on every side.");
        double t = s.cycle(5);
        if (s.step == 2) {
            s.still("earth", "Soil_Dirt", 0, -1.5, 0);
            if (t < .42) {
                s.still("tree", "Plant_Sapling_Oak", 0, -.5, 0);
                s.loose("dose", s.part(2), 1.4 - ease(t * 2.5), 0, .45);
            } else {
                for (int i = 0; i < 2; i++) s.still("trunk" + i, "Wood_Oak_Trunk", 0, i - .5, 0);
                for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
                    s.still("leaf" + x + z, "Plant_Leaves_Oak", x, 1.5, z);
                s.still("crown", "Plant_Leaves_Oak", 0, 2.5, 0);
            }
            return;
        }
        boolean picking = s.step == 1;
        if (picking) s.across("drive", "Kinetic_Shaft", -2, 0, -.5, s.rpm(32));
        else s.loose("dose", s.part(0), 1 - ease(t * 2), 1.3 - .88 * ease(t * 2), .75);
        for (int i = -1; i <= 1; i++) {
            double size = picking ? (t < .5 ? 1 : .3) : i == 0 && t > .5 ? .65 : .4;
            s.still("bed" + i, "Soil_Dirt", i, -1, .5);
            s.add("crop" + i, "Plant_Crop_Wheat_Block", i, (size - 1) * .5, .5, new Quaterniond(), size);
            if (!picking) continue;
            s.still("reel" + i, s.part(1), i, 0, -.5);
            if (t >= .5) {
                double f = ease((t - .5) * 3);
                s.loose("grain" + i, "Plant_Crop_Wheat_Item", i, .7 * Math.sin(f * Math.PI), .5 + f);
            }
        }
    }
}
