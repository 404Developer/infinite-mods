package com.hytaleinfinite.kinetic.tutorial;

import com.hytaleinfinite.kinetic.KineticSettings;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class ToolScenes {
    private ToolScenes() {}

    private static void slab(GuideScene s, int x, String id, double rise) {
        s.still("block" + x, id, x, -.6 + rise, 0);
    }

    static void plans(GuideScene s) {
        s.cue("Mark opposite corners with a Blueprint. Check the captured plan.",
            "Load the printer and supply the missing blocks before printing.",
            "A mirror pairs placements. Supply enough blocks for both sides.");
        double t = s.cycle(5);
        if (s.step == 0) {
            for (int i = -1; i <= 1; i++) slab(s, i, "Wood_Hardwood_Planks", 0);
            s.still("post", "Wood_Hardwood_Beam", 1, .4, 0);
            double f = ease((t - .15) * 1.8);
            s.loose("page", s.part(0), -1 + 2 * f, -.45 + f, .85);
        } else if (s.step == 1) {
            s.still("printer", s.part(1), -2, -.6, 0);
            s.loose("plan", s.part(0), -2, .3 - .32 * ease(t * 5), .4);
            for (int i = 0; i < 3; i++) if (t >= .15 + .15 * i) slab(s, i, "Wood_Hardwood_Planks", 0);
            if (t >= .75) s.still("post", "Wood_Hardwood_Beam", 2, .4, 0);
        } else {
            s.loose("mirror", s.part(2), 0, 0, .5);
            for (int i : new int[]{-1, 1}) {
                slab(s, i, "Wood_Hardwood_Planks", .9 * s.approach());
                if (t > .5) s.still("beam" + i, "Wood_Hardwood_Beam", i, .4, 0);
            }
        }
    }

    static void copy(GuideScene s) {
        s.cue("Read the configured Timer with a Work Clipboard.",
            "Crouch and use the clipboard on the second Timer to copy its settings.",
            "Use the Extension Grip to reach controls from up to " + KineticSettings.current().gripReach() + " blocks away.");
        double t = s.cycle(6);
        boolean lit = s.cycle(2) < .45;
        s.state("timer", "Kinetic_Timer", -1.6, 0, 0, 0, 0, lit ? "On" : "");
        if (s.step > 0) s.state("second", "Kinetic_Timer", 1.6, 0, 0, 0, 0, t > .55 && lit ? "On" : "");
        double x = s.step == 0 ? -1.6 : -1.6 + 3.2 * ease((t - .15) * 2.5);
        s.loose("tool", s.part(s.step == 2 ? 2 : 0), x, .16, .78);
    }

    static void land(GuideScene s) {
        s.cue("Select a mode and sample the material. Check the affected area before shaping it.",
            "Pick a shape. Preview, then confirm within eight seconds with enough blocks.",
            "Set a small radius and gather loose items with the Pickup Tool.");
        double t = s.cycle(5);
        for (int x = -2; x <= 2; x++) {
            slab(s, x, "Rock_Stone", 0);
            if (s.step == 0 && x <= t * 6 - 2) s.still("fill" + x, "Rock_Stone_Cobble", x, .4, 0);
            if (s.step == 1 && t > .5) {
                s.still("wall" + x, "Wood_Hardwood_Planks", x, .4, 0);
                if (Math.abs(x) == 2) s.still("edge" + x, "Wood_Hardwood_Beam", x, 1.4, 0);
            }
            if (s.step == 2) {
                double move = ease((t - .25) * 2);
                if (move < 1) s.loose("drop" + x, "Rock_Stone_Cobble", x * (1 - move), .18 + move, .55);
            }
        }
        s.loose("tool", s.part(s.step), s.step == 2 ? 0 : 4 * ease(t) - 2, 1.38, .72);
    }

    static void toolbox(GuideScene s) {
        s.cue("Store a stack in the selected drawer. Crouch and press F to link the hotbar slot.",
            "Copy shortages at the printer or share notes with the clipboard in the next slot.",
            "Use the grip on a Depot to collect. Crouch and use it to send.");
        double t = s.cycle(4);
        if (s.step == 0) {
            s.still("box", s.part(0), -1, 0, 0);
            s.loose("stock", "Kinetic_Shaft", -1 + 2.5 * ease((t - .2) * 2), .2, .55);
        } else if (s.step == 1) {
            s.still("printer", "Kinetic_Blueprint_Printer", -1, 0, 0);
            s.loose("board", s.part(1), -1 + 2 * ease(t), 0, .72);
            s.loose("blank", s.part(1), 1.6, 0, 0);
        } else {
            s.still("depot", "Kinetic_Depot", 1.5, -.5, 0);
            s.loose("grip", s.part(2), -1.5, .3, 0);
            s.loose("work", "Ingredient_Bar_Iron", 1.5 - 2.7 * Math.sin(t * Math.PI), .25, 0);
        }
    }

    private static void floor(GuideScene s) {
        for (int x = -2; x <= 2; x++) slab(s, x, "Rock_Stone", 0);
    }

    static void wire(GuideScene s) {
        s.cue("Put a lever and a lamp on the same surface.",
            "Run wire between them on continuous solid support.", "Toggle the lever. Trace the bright run toward the lamp.");
        floor(s);
        boolean on = s.step == 2 && s.cycle(4) < .5;
        s.state("switch", s.part(0), -2, .4 + (s.step == 0 ? s.approach() : 0), 0, 0, 0, on ? "On" : "");
        s.state("lamp", s.part(2), 2, .4, 0, 0, 0, on ? "On" : "");
        if (s.step > 0) for (int i = -1; i <= 1; i++) {
            double gap = s.step == 1 ? .8 * (1 - ease(s.time * 2 - (i + 1) * .45)) : 0;
            s.state("line" + i, s.part(1), i, .4 + gap, 0, 0, 0, on ? "Bright10From8" : "Dark10");
        }
    }

    static void timing(GuideScene s) {
        s.cue("A button powers the input wire for one second.",
            "The repeater delays the output. This example uses four marks for 0.4 seconds.",
            "A change at the Observer sends a short pulse through the repeater.");
        floor(s);
        double t = s.time % 3;
        double pulse = s.step == 2 ? .25 : 1;
        boolean live = t < pulse;
        boolean delayed = s.step > 0 && t >= .4 && t < .4 + pulse;
        s.state("trigger", s.step == 2 ? s.part(2) : s.part(0), -2, .4, 0, 0, s.step == 2 ? -QUARTER : 0, live ? "On" : "");
        s.state("wire", "Signals_Wire", -1, .4, 0, 0, 0, live ? "Bright10From8" : "Dark10");
        if (s.step > 0) {
            s.state("gate", s.part(1), 0, .4, 0, -QUARTER, 0, delayed ? "Delay4On" : "Delay4Off");
            s.state("out", "Signals_Wire", 1, .4, 0, 0, 0, delayed ? "Bright10From8" : "Dark10");
            s.state("lamp", "Signals_Lamp", 2, .4, 0, 0, 0, delayed ? "On" : "");
        }
        if (s.step == 2 && t < 1) s.still("change", "Rock_Stone", -3, .4, 0);
    }

    static void remote(GuideScene s) {
        s.cue("Match a sender and receiver within the link range. Default range is 256 blocks.",
            "Use the remote on the link to copy its frequency.", "Send a pulse. Read the output at the front of the receiver.");
        boolean on = s.cycle(3) < .5;
        s.state("send", s.part(0), -1, 0, 0, QUARTER, 0, on ? "On" : "");
        s.state("receive", s.part(0), 1, 0, 0, QUARTER, 0, on ? "ReceiveOn" : "Receive");
        if (s.step > 0) s.loose("remote", s.part(1), -1 + ease(s.cycle(3)), .5, .65);
        if (s.step == 2) s.state("lamp", s.part(2), 2, 0, 0, QUARTER, 0, on ? "Green" : "");
    }

    static void door(GuideScene s) {
        s.cue("Place matching leaves together. Open both with a single use.",
            "Point the receiver toward the pair and set its frequency.", "Use the remote to send a pulse. A steady input holds the pair open.");
        boolean on = s.cycle(4) < .5;
        s.state("left", s.part(0), -.5, -.5, 0, 0, 0, on ? "LeftOpen" : "LeftClosed");
        s.state("right", s.part(0), .5, -.5, 0, 0, 0, on ? "RightOpen" : "RightClosed");
        if (s.step > 0) s.state("receiver", s.part(1), -1.5, -.5, 0, QUARTER, 0, on ? "ReceiveOn" : "Receive");
        if (s.step == 2) s.loose("remote", s.part(2), -2.2, .4, 0);
    }

    static void display(GuideScene s) {
        s.cue("Put the source behind the link. Choose a reading and use # for the value.",
            "Match the channel and power the rear gears at 30 RPM or faster.", "Connect a bell to mark changes. Wrench it to select a tone.");
        boolean high = s.cycle(4) < .5;
        s.state("link", s.part(0), -1.5, 0, 0, 0, 0, high ? "On" : "");
        s.state("timer", "Kinetic_Timer", -1.5, 0, -1, 0, 0, high ? "On" : "");
        if (s.step > 0) {
            s.state("board", s.part(1), 0, 0, 0, 0, 0, high ? "Value15" : "Value00");
            s.toward("gear", "Kinetic_Cogwheel", 0, 0, -1, s.rpm(32));
        }
        if (s.step == 2) s.state("bell", s.part(2), 1.5, 0, 0, 0, 0, s.cycle(2) < .2 ? "Ringing" : "");
    }
}
