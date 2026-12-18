package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;

final class CabScenes {
    private CabScenes() {}

    static void cab(GuideScene s) {
        s.cue("Use the brake, then K. W moves ahead. S reverses. Release to brake.",
            "Request a turn before arriving at the switch.", "Space queues a stop. The train comes to rest at the platform.");
        if (s.step == 1) {
            JunctionScenes.junction(s, true);
            return;
        }
        RailScenes.line(s, s.step == 2 ? 2 : -4, s.part(2));
        double t = s.cycle(7);
        double x = -2 + 4 * (s.step == 2 ? ease(t * 1.35) : ease(t * 2.6) - ease((t - .55) * 2.6));
        RailScenes.car(s, "wagon", "Kinetic_Cargo_Wagon", x);
        s.face("cab", s.part(0), x + .5, .72, 0, -QUARTER, 0);
    }

    static void crew(GuideScene s) {
        s.cue("Leave the block behind the controls free.", "Fit a burner directly behind the cab.",
            "The timetable checks the conductor before departure.");
        RailScenes.line(s, -1, "Kinetic_Rail_Stop");
        double t = s.cycle(7);
        double x = s.step == 2 ? -1 + 3 * ease((t - .25) * 1.6) : -1;
        RailScenes.car(s, "wagon", "Kinetic_Cargo_Wagon", x);
        s.face("cab", s.part(0), x + .5, .72 + (s.step == 0 ? s.approach() : 0), 0, -QUARTER, 0);
        if (s.step > 0) s.still("crew", s.part(1), x - .5, .72 + (s.step == 1 ? s.approach() : 0), 0);
        if (s.step == 2) s.loose("sheet", s.part(2), -1, 1.4 - .8 * ease(t * 5), .9);
    }

    static void mailtrain(GuideScene s) {
        s.cue("Address the package to the other postbox.", "Fetch picks up outgoing mail if the wagon has space.",
            "Deliver checks for a matching address and room to accept mail.");
        for (int i = -3; i <= 3; i++) RailScenes.rail(s, i, Math.abs(i) == 2 ? s.part(2) : "Kinetic_Rail");
        double t = s.cycle(8);
        boolean sent = s.step == 2;
        double x = -2 + (sent ? 4 * ease(t * 1.6) : 0);
        s.state("west", s.part(0), -2, -.45, 1, 0, 0,
            !sent && (s.step == 0 ? t > .55 : t < .35) ? "Loaded" : "");
        s.state("east", s.part(0), 2, -.45, 1, 0, 0, sent && t > .9 ? "Loaded" : "");
        if (s.step > 0) RailScenes.car(s, "wagon", "Kinetic_Cargo_Wagon", x);
        if (s.step == 1) s.loose("sheet", s.part(1), -1, 1 - .5 * ease(t * 4), 1);
        if (s.step == 0) s.loose("post", "Kinetic_Package", -2, 1.25 - ease(t * 2), 1);
        else {
            double ramp = sent ? ease((t - .68) * 4) : 1 - ease(t * 2.5);
            s.loose("post", "Kinetic_Package", x, .9 - .65 * ramp, ramp);
        }
    }

    static void gates(GuideScene s) {
        s.cue("Match the station names and rail widths in both worlds.",
            "One player links exactly two gates in Dispatch.", "Keep the receiving track clear and ride in a seat.");
        double t = s.cycle(7);
        for (int side : new int[]{-1, 1}) {
            for (int i = 1; i <= 3; i++) {
                double rise = s.step == 0 ? s.approach() * (4 - i) * .35 : 0;
                s.face("track" + i * side, i == 1 ? s.part(0) : "Kinetic_Rail", i * side, -.45 + rise, side, -QUARTER, 0);
            }
            if (s.step == 1) {
                double link = ease((t - (side > 0 ? .42 : 0)) * 3);
                s.loose("sheet" + side, s.part(1), side, 1.4 - link, side);
            }
        }
        if (s.step == 2) {
            boolean arrived = t >= .5;
            double x = arrived ? 1 + 1.65 * ease((t - .58) * 3) : -2.65 + 1.65 * ease(t * 2.5);
            s.face("wagon", s.part(2), x, -.15, arrived ? 1 : -1, QUARTER, 0);
            s.face("seat", "Kinetic_Seat", x, .72, arrived ? 1 : -1, QUARTER, 0);
        }
    }
}
