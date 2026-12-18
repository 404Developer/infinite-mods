package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class ControlScenes {
    private ControlScenes() {}

    static void memory(GuideScene s) {
        s.cue("The rear input sets the latch. The side input clears it.",
            "Two rising edges give one on and one off.",
            "A one-second pulse and a two-second tail keep the lamp lit for three seconds.");
        double t = s.time % 6;
        boolean rear = t >= 1 && t < 2 || s.step == 1 && t >= 4 && t < 5;
        boolean reset = s.step == 0 && t >= 4 && t < 5;
        boolean lit = t >= 1 && t < 4;
        s.state("rear", "Kinetic_Analog_Lever", -1, 0, 0, 0, 0, rear ? "Level_15" : "");
        if (s.step == 0) s.state("side", "Kinetic_Analog_Lever", 0, 0, 1, 0, 0, reset ? "Level_15" : "");
        s.state("memory", s.part(s.step), 0, 0, 0, QUARTER, 0, lit ? "On" : "");
        s.state("light", "Kinetic_Indicator_Lamp", 1, 0, 0, QUARTER, 0, lit ? "Green" : "");
    }

    static void operator(GuideScene s) {
        s.cue("Set two channels. Crouch and wrench the lamps to Green to follow the output.",
            "Copy the first link to A and the second to B.",
            "Held keys overlap. Release each key to turn off its own channel.");
        double t = s.cycle(6);
        for (int i = 0; i < 2; i++) {
            boolean live = s.step == 2 && t >= .15 + .25 * i && t < .65 + .25 * i;
            double y = s.step == 0 ? s.approach() * (i + 1) : 0;
            s.state("link" + i, s.part(0), i * 2 - 1, y, 0, 0, QUARTER, live ? "ReceiveOn" : "Receive");
            s.state("lamp" + i, "Kinetic_Indicator_Lamp", i * 2 - 1, 0, 1, 0, 0, live ? "Green" : "");
        }
        if (s.step == 1) s.loose("remote", s.part(1), -1 + 2 * ease((t - .27) * 3), .98, 0);
        if (s.step == 2) {
            s.state("stand", s.part(2), 0, 0, -1.5, 0, 0, "On");
            s.loose("remote", s.part(1), 0, .65, -1.5);
        }
    }

    static void readouts(GuideScene s) {
        s.cue("The lever can hold a steady value.",
            "The two digits follow the strongest input.",
            "Pick the tube as a target. Repeat the sign through a Display Link.");
        int level = (int) (16 * s.cycle(6));
        if (s.step < 2) {
            s.state("lever", s.part(0), -1, 0, 0, 0, 0, level == 0 ? "" : "Level_" + level);
            if (s.step == 1) s.state("tube", s.part(1), 0, 0, 0, 0, 0, "Value" + level);
        } else {
            s.still("sign", s.part(2), -1, 0, -.5);
            s.state("link", "Kinetic_Display_Link", -1, 0, .5 + s.approach(), 0, 0, s.time < .8 ? "" : "On");
            s.state("tube", s.part(1), 1, 0, .5, 0, 0, s.time < .8 ? "" : "Value12");
        }
    }

    static void alarms(GuideScene s) {
        s.cue("The tube below reads 15 for the selected hour.",
            "The sunfinch appears at noon. The moon owl calls at 18:31.",
            "Step away before the chime. The clock is spent after one use.");
        double t = s.cycle(6);
        s.toward("drive", "Kinetic_Shaft", 0, 0, -1, s.rpm(32));
        if (s.step == 2) {
            if (t < .5) s.state("case", s.part(2), 0, 0, 0, 0, 0, "Hour11");
            return;
        }
        String face = s.step == 0 ? (t < .3 ? "Hour11" : t < .7 ? "Sunfinch" : "Hour1")
            : t < .5 ? "Sunfinch" : "Moonowl";
        s.state("clock", s.part(0), 0, 0, 0, 0, 0, face);
        if (s.step == 0) {
            s.state("tube", "Kinetic_Number_Tube", 0, -1, 0, 0, 0, t >= .3 && t < .7 ? "Value15" : "Value0");
        } else {
            s.state("reader", s.part(1), 1, 0, 0, QUARTER, 0, "On");
        }
    }
}
