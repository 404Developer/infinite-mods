package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;
import org.joml.Quaterniond;

final class SupplyScenes {
    private SupplyScenes() {}

    static void belt(GuideScene s) {
        s.cue("Space the parallel shafts three blocks apart. Drive either end.",
            "Use a single belt on both shafts to join them.", "Use a Funnel to send goods from storage onto the belt.");
        s.toward("drive", s.part(0), -1.5, 0, -1, -s.rpm(24));
        if (s.step == 0) {
            s.toward("start", s.part(0), -1.5, 0, 0, -s.rpm(24));
            s.toward("end", s.part(0), 1.5 + s.approach() * .5, 0, 0, 0);
            return;
        }
        for (int i = 0; i <= 3; i++) {
            s.face("belt" + i, "Kinetic_Belt_" + (i == 0 ? "Start" : i == 3 ? "End" : "Middle"),
                i - 1.5, 0, 0, QUARTER, 0);
        }
        if (s.step == 1) s.loose("tool", s.part(1), -1.5 + 3 * ease(s.cycle(3)), .9, 0);
        if (s.step == 2) {
            s.still("store", "Kinetic_Item_Vault", -1.5, 1, -1);
            s.face("mouth", s.part(2), -1.5, 1, 0, Math.PI, 0);
            s.loose("cargo", "Ingredient_Bar_Iron", -1.5 + 3 * s.cycle(3), .62, 0);
        }
    }

    static void arm(GuideScene s) {
        s.cue("Run a shaft into the base. Keep the two trays in reach.",
            "Mark a source, register it on the arm, then register a destination while crouching.",
            "Set the filter on the arm so only matching goods cross to the second tray.");
        s.face("motor", "Kinetic_Shaft", 0, -1, 0, s.rpm(20), 0);
        s.still("in", "Kinetic_Depot", -2, 0, 0);
        s.still("out", "Kinetic_Depot", 2, 0, 0);
        double t = s.cycle(5);
        double travel = ease((t - .15) * 2);
        double reach = travel - ease((t - .75) * 4);
        s.face("arm", s.part(0), 0, 0, 0, QUARTER - reach * Math.PI, 0);
        if (s.step == 1) {
            double mark = ease(t * 5) + ease((t - .48) * 5);
            s.loose("wand", s.part(1), -2 + 2 * mark, 1, .6);
        } else {
            s.loose("cargo", "Ingredient_Bar_Copper", -2 + 4 * travel, .63 + .85 * Math.sin(Math.PI * travel), 0);
            if (s.step == 2) {
                s.loose("filter", s.part(2), 0, 0, .8);
                s.loose("rejected", "Ingredient_Bar_Iron", -2, .63, .42);
            }
        }
    }

    static void chutes(GuideScene s) {
        s.cue("Put a chute under storage. A second chute can sit one across and one down.",
            "A Smart Chute can hold a batch until it has the exact count.", "Fit a card to filter items by property.");
        double t = s.cycle(4);
        s.still("source", "Kinetic_Item_Vault", -.5, 1.35, 0);
        s.still("upper", s.part(0), -.5, .35, 0);
        s.still("lower", s.part(s.step == 0 ? 0 : 1), .5, -.65, 0);
        s.still("catch", "Kinetic_Depot", .5, -1.65, 0);
        if (s.step == 2) s.loose("card", s.part(2), 1.3, -.65, .35);
        int batch = s.step == 1 ? 3 : 1;
        for (int i = 0; i < batch; i++) {
            double start = i * .14;
            if (t < start) continue;
            double across = ease((t - start) * 3);
            double drop = ease((t - .68) * 4);
            s.loose("load" + i, "Ingredient_Bar_Iron", -.5 + across, .55 - across - .6 * drop + i * .12, .58);
        }
    }

    static void parcel(GuideScene s) {
        s.cue("Use the Address Tag to assign the receiving postbox.",
            "Put stock behind a Packager. Apply the tag and press F.", "A Repackager can open the parcel or forward a sealed shipment.");
        double t = s.cycle(4);
        if (s.step == 0) {
            s.still("post", "Kinetic_Postbox", .5, 0, 0);
            s.loose("tag", s.part(0), -1.5 + 1.7 * ease(t * 2), 0, .68);
        } else {
            s.still("storage", "Kinetic_Item_Vault", -1.5, 0, 0);
            s.face("pack", s.part(1), -.5, 0, 0, -QUARTER, 0);
            s.loose("tag", s.part(0), -.5, .85, 0);
            if (s.step == 2) s.face("open", s.part(2), 1.5, 0, 0, QUARTER, 0);
            boolean sealed = t >= .3 && (s.step == 1 || t < .82);
            s.loose("load", sealed ? "Kinetic_Flat_Package" : "Ingredient_Bar_Copper", -1.5 + t * 3.5, .1, .66);
        }
    }

    static void post(GuideScene s) {
        s.cue("Put storage in front of the addressed box.", "Supply a Delivery Port from behind or press F with a sealed package.",
            "Face the Parcel Filter toward the port. Allow or deny one address.");
        double t = s.cycle(4);
        s.face("post", s.part(0), 1, 0, 0, -QUARTER, 0);
        s.still("catch", "Kinetic_Item_Vault", 2, 0, 0);
        if (s.step > 0) s.face("port", s.part(1), -1, 0, 0, -QUARTER, 0);
        if (s.step == 2) s.face("filter", s.part(2), -2, 0, 0, -QUARTER, 0);
        double x = s.step == 0 ? 1 + t : -2 + t * 4;
        s.loose("box", "Kinetic_Tall_Package", x, .72 + .6 * Math.sin(Math.PI * t), 0);
    }

    static void pump(GuideScene s) {
        s.cue("Mesh a powered cog beside the pump. Keep their axles parallel.",
            "Fit a sight glass in line with the outlet arrow.", "Pump toward the receiving tank. Wrench the pump to reverse.");
        int level = s.step == 2 ? (int) (8 * s.cycle(4)) : 0;
        s.state("supply", "Kinetic_Fluid_Tank", -2, 0, 0, 0, 0, "Fill" + (8 - level));
        s.across("inlet", "Kinetic_Fluid_Pipe", -1, 0, 0, 0);
        s.across("pump", s.part(0), 0, 0, 0, 0);
        s.across("drive", "Kinetic_Cogwheel", 0, 1, 0, s.rpm(-24));
        if (s.step > 0) s.across("glass", s.part(1), 1, 0, 0, 0);
        if (s.step == 2) {
            s.state("tank", s.part(2), 2, 0, 0, 0, 0, level == 0 ? "" : "Fill" + level);
            s.loose("water", "Infinite_Canister_Water", -2 + 4 * s.cycle(4), 0, .62);
        }
    }

    static void hose(GuideScene s) {
        s.cue("Connect the pipe opposite the shaft. Keep the column beneath the hose free.",
            "A Gearshift reverses between lowering and raising.", "Pump away from the tip to drain the pool. Reverse to refill it.");
        s.face("pulley", s.part(0), 0, 1, 0, QUARTER, 0);
        s.across("drive", "Kinetic_Shaft", -1, 1, 0, s.rpm(20));
        if (s.step > 0) s.across("shift", s.part(1), -2, 1, 0, 0);
        s.across("pipe", "Kinetic_Fluid_Pipe", 1, 1, 0, 0);
        if (s.step == 2) s.across("pump", s.part(2), 2, 1, 0, 0);
        double depth = 1 - Math.abs(1 - 2 * s.cycle(6));
        if (s.step == 2) depth = 1;
        for (int i = 0; i < 6; i++) {
            double drop = .32 * i;
            if (drop <= depth * 1.8) s.add("hose" + i, "Kinetic_Fluid_Pipe", 0, .32 - drop, 0, new Quaterniond(), .32);
        }
        s.loose("tip", "Kinetic_Glass_Fluid_Pipe", 0, .1 - depth * 1.8, 0);
        if (s.step == 2) {
            double t = s.cycle(5);
            s.loose("water", "Infinite_Canister_Water", 2 * ease((t - .5) * 2), -1.6 + 2.6 * ease(t * 2), .65);
        }
    }

    static void orders(GuideScene s) {
        s.cue("Attach a Stock Link to a Packager. Copy its network with a held link or requester.",
            "Copy up to nine lines from a gauge or shop onto a list.",
            "Set the order on a matching requester. Press F with an empty hand to send it.");
        s.face("source", "Kinetic_Packager", -1, 0, 0, -QUARTER, 0);
        s.still("stock", "Kinetic_Item_Vault", -2, 0, 0);
        s.face("link", s.part(0), -1, 1 + (s.step == 0 ? s.approach() * .6 : 0), 0, 0, QUARTER);
        if (s.step > 0) {
            s.face("client", s.step == 1 ? "Kinetic_Factory_Gauge" : s.part(2), 1.5, 0, 0, Math.PI, 0);
            s.loose("order", s.part(1), 1.5, .5 + .3 * Math.cos(s.rpm(18)), .8);
        }
        if (s.step == 2) s.loose("box", "Kinetic_Flat_Package", -.8 + 1.65 * ease(s.cycle(4)), 0, .5);
    }

    static void trade(GuideScene s) {
        s.cue("Read a local inventory from behind the gauge, or select a linked network.",
            "Choose Copy to write the goods onto your list.", "Supply the rear of the table, choose a price and open the sale.");
        double t = s.cycle(4);
        s.still("stock", "Kinetic_Item_Vault", -1, 0, 0);
        s.face("counter", s.step == 2 ? s.part(2) : s.part(0), 0, 0, 0, -QUARTER, 0);
        if (s.step > 0) s.loose("list", s.part(1), .6 + .7 * ease(t * 2), .9, .35);
        s.loose("goods", "Kinetic_Grain_Roll", s.step == 2 ? -.9 + 2.6 * t : -1, .9 + .1 * Math.cos(s.rpm(24)), 0);
    }

    static void chain(GuideScene s) {
        s.cue("Power one wheel from its axle. Keep the two wheels 2.5 to 32 blocks apart.",
            "Use the Spool on one wheel and then the other. The two strands run opposite ways.",
            "Set a station below a wheel. Choose Send or Both for outgoing packages.");
        s.face("drive", "Kinetic_Shaft", -2, -.5, 0, s.rpm(20), 0);
        s.face("wheel", s.part(0), -2, .5, 0, s.rpm(20), 0);
        s.face("far", s.part(0), 2, .5, 0, s.step == 0 ? 0 : s.rpm(20), 0);
        if (s.step == 0) return;
        for (int n = 0; n < 4; n++) s.face("span" + n, "Kinetic_Conveyor_Span", n - 1.5, .5, 0, QUARTER, 0);
        double t = s.cycle(5);
        if (s.step == 1) s.loose("spool", s.part(1), -2 + 4 * ease(t * 1.5), 1.4, 0);
        else s.still("station", s.part(2), 2, -.5, 0);
        for (int i = -1; i <= 1; i += 2) {
            double x = i * (4 * t - 2);
            s.face("link" + i, "Kinetic_Conveyor_Link", x, .5, .3 * i, QUARTER, 0);
        }
        if (s.step == 2) s.loose("mail", "Kinetic_Tall_Package", 4 * t - 2, -.28, .3);
    }
}
