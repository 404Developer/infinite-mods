package com.hytaleinfinite.kinetic.tutorial;

import com.hytaleinfinite.kinetic.KineticSettings;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class BoilerScenes {
    private BoilerScenes() {}

    private static final String TANK = "Kinetic_Fluid_Tank";
    private static final String ENGINE = "Kinetic_Steam_Engine";
    private static final String FIRE = "Kinetic_Burner";
    private static final String ROD = "Kinetic_Shaft";
    private static final String PIPE = "Kinetic_Glass_Fluid_Pipe";

    private static void tank(GuideScene s, int width, int y, double rise, String state) {
        double edge = (width - 1) / 2.0;
        for (int x = 0; x < width; x++) for (int z = 0; z < width; z++) {
            s.state("tank" + x + y + z, TANK, x - edge, y + rise, z - edge, 0, 0, state);
        }
    }

    private static void engine(GuideScene s, String name, double x, double z, double radians) {
        s.face(name, ENGINE, x, 0, z, QUARTER, 0);
        s.toward(name + "Shaft", ROD, x + 1, 0, z, radians);
    }

    static void vessel(GuideScene s) {
        double t = s.cycle(6);
        String state = switch (s.step) {
            case 1 -> t > .5 ? "Covered" : "Fill4";
            case 2 -> t < .4 ? "Fill1" : t < .7 ? "Fill4" : "Fill7";
            default -> "";
        };
        boolean layer = KineticSettings.current().tankHeight() > 1;
        s.cue(layer ? "With four more tanks in hand, place one on the square end." : "Form a square base in a single layer.",
            "Use a wrench to hide or reveal the liquid.", "A window in the feed shows water moving toward the tank.");
        tank(s, 2, 0, !layer && s.step == 0 ? s.approach() : 0, state);
        if (s.step == 0 && layer) tank(s, 2, 1, s.approach(), "");
        if (s.step == 1) s.loose("tool", s.part(1), -1 + 2 * ease(t), .35, 1.5);
        if (s.step == 2) {
            s.state("feed", PIPE, -1.5, 0, .5, QUARTER, QUARTER, "WaterForward");
            s.across("pump", "Kinetic_Mechanical_Pump", -2.5, 0, .5, 0);
            s.across("gear", "Kinetic_Cogwheel", -2.5, 0, -.5, s.rpm(32));
        }
    }

    static void passive(GuideScene s) {
        s.cue("An unlit Burner warms a four-section tank.", "Passive heat can run one engine at 16 RPM.",
            "Light the Burner to raise the speed. Keep the water flowing.");
        double t = s.cycle(6);
        boolean lit = s.step == 2 && t >= .5;
        s.state("fire", FIRE, -.5, -1, .5, 0, 0, lit ? "Lit" : "");
        tank(s, 2, 0, s.step == 0 ? s.approach() : 0, "Fill4");
        s.across("water", PIPE, -1.5, 0, .5, 0);
        if (s.step > 0) {
            double fuelled = s.step == 2 ? Math.floor(s.time / 6) * 3 + Math.max(0, 6 * t - 3) : 0;
            engine(s, "motor", 1.5, .5, s.rpm(16) + fuelled * 48 * GuideScene.TURN / 60);
        }
        if (s.step == 2 && !lit) s.loose("fuel", "Ingredient_Charcoal", -1.75 + 1.25 * ease(2 * t), -1, .5);
    }

    static void replenish(GuideScene s) {
        s.cue("Check the inlet and leave space for more water.", "One engine can require new water for the entire boiler.",
            "Watch the pressure drop on a dry feed, then recover after pumping resumes.");
        double t = s.cycle(8);
        boolean flow = s.step != 2 || t < .2 || t > .7;
        boolean steam = s.step != 2 || t < .34 || t > .78;
        tank(s, 2, 0, 0, "Fill4");
        s.state("fire", FIRE, -.5, -1, .5, 0, 0, "Lit");
        s.state("feed", PIPE, -1.5, 0, .5, QUARTER, QUARTER, flow ? "WaterForward" : "");
        s.across("pump", s.part(0), -2.5, 0, .5, 0);
        double cycles = Math.floor(s.time / 8);
        double run = s.step == 2 ? s.time - cycles * 4 - Math.clamp(t - .2, 0, .5) * 8 : s.time;
        s.across("gear", "Kinetic_Cogwheel", -2.5, 0, -.5, run * 32 * GuideScene.TURN / 60);
        if (s.step > 0) {
            double active = s.step == 2 ? s.time - (cycles * .44 + Math.clamp(t - .34, 0, .44)) * 8 : s.time;
            engine(s, "motor", 1.5, .5, active * 64 * GuideScene.TURN / 60);
        }
        if (s.step == 2) s.state("gauge", s.part(2), .5, 0, 1.5, 0, 0, steam ? "Level8" : "");
    }

    static void tandem(GuideScene s) {
        s.cue("Nine sections are enough for two levels.", "Light two burners and keep the inlet supplied.",
            "Turn both cranks in the same direction along a common shaft.");
        double t = s.cycle(6);
        tank(s, 3, 0, s.step == 0 ? s.approach() : 0, "Fill4");
        s.across("feed", PIPE, -2, 0, 0, 0);
        for (int i = 0; i < 2; i++) {
            if (s.step > 0) s.state("fire" + i, FIRE, 0, -1, i, 0, 0, s.step == 1 && t < .2 + .3 * i ? "" : "Lit");
            if (s.step == 2) engine(s, "crank" + i, 2, i, s.rpm(64));
        }
    }

    static void admission(GuideScene s) {
        s.cue("Check the crank at full pressure.", "Raise the input from zero to five and then ten.",
            "Full power on the lever holds the crank still. Return to zero to reopen the valve.");
        tank(s, 2, 0, 0, "Fill4");
        s.state("fire", FIRE, -.5, -1, .5, 0, 0, "Lit");
        s.across("water", PIPE, -1.5, 0, .5, 0);
        double t = s.cycle(8) * 8;
        int power = s.step == 0 ? 0 : s.step == 1 ? t < 2 ? 0 : t < 5 ? 5 : 10 : t < 2 || t >= 6 ? 0 : 15;
        double turns = switch (s.step) {
            case 1 -> 64 * Math.min(2, t) + 43 * Math.clamp(t - 2, 0, 3) + 21 * Math.max(0, t - 5);
            case 2 -> 64 * (Math.min(2, t) + Math.max(0, t - 6));
            default -> 64 * t;
        };
        // Keep each shaft angle continuous when the lever sequence repeats.
        double perCycle = switch (s.step) {
            case 1 -> 2 * 64 + 3 * 43 + 3 * 21;
            case 2 -> 4 * 64;
            default -> 8 * 64;
        };
        double angle = (turns + Math.floor(s.time / 8) * perCycle) * GuideScene.TURN / 60;
        engine(s, "engine", 1.5, .5, angle);
        if (s.step > 0) s.state("lever", s.part(1), 1.5, 1, .5, 0, 0, power == 0 ? "" : "Level_" + power);
        if (s.step == 2) s.toward("dial", s.part(2), 2.5, 0, 1.5, angle);
    }
}
