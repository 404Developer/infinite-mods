package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;
import java.util.List;
import org.joml.Quaterniond;

final class ProductionScenes {
    private ProductionScenes() {}

    static void steam(GuideScene s) {
        s.cue("Give the burner fuel and leave room for the crank.", "Join four tanks above the burner. Bring a water supply to the side.",
            "Mount the engine on a tank face. Attach a shaft to its crank.");
        s.state("fire", s.part(0), -.5, -1, -.5, 0, 0, s.step == 0 && s.cycle(2) < .5 ? "" : "Lit");
        if (s.step == 0) {
            s.loose("fuel", "Ingredient_Charcoal", -.5, .7 - 1.2 * ease(s.cycle(2) * 2), -.5);
            return;
        }
        for (int x = -1; x <= 0; x++) for (int z = -1; z <= 0; z++)
            s.still("tank" + x + z, s.part(1), x + .5, s.step == 1 ? s.approach() : 0, z + .5);
        s.across("feed", "Kinetic_Glass_Fluid_Pipe", -1.5, 0, -.5, 0);
        if (s.step == 2) {
            s.face("motor", s.part(2), 1.5, 0, .5, QUARTER, 0);
            s.toward("crank", "Kinetic_Shaft", 2.5, 0, .5, s.rpm(32));
        }
    }

    static void plate(GuideScene s) {
        s.cue("Place one iron bar on the Depot.", "Leave one empty block between Press and Depot.",
            "Take the plate after the press lifts.");
        double t = s.cycle(3);
        s.still("tray", s.part(0), 0, -1, 0);
        if (s.step > 0) {
            s.still("press", s.part(1), 0, 1 + (s.step == 1 ? s.approach() : 0), 0);
            s.across("power", "Kinetic_Shaft", -1, 1, 0, s.rpm(32));
        }
        boolean pressed = s.step == 2 && t >= .5;
        double travel = s.step == 2 ? ease((t - .2) * 4) - ease((t - .55) * 4) : 0;
        if (travel > 0) s.add("ram", "Kinetic_Steel_Casing", 0, .72 - travel, 0, new Quaterniond(), .58);
        s.loose("work", pressed ? s.part(2) : "Ingredient_Bar_Iron", pressed ? 1.6 * ease((t - .8) * 6) : 0,
            -.48 + (s.step == 0 ? 1.4 * s.approach() : 0), 0);
    }

    static void zinc(GuideScene s) {
        s.cue("Look for pale blue crystals in fresh rock between heights 8 and 95 by default.",
            "Each ore drops raw zinc and a piece of its host rock. Smelt the zinc for a bar.",
            "Feed the gap from above. One grit is guaranteed and a second has a 50% chance.");
        double t = s.cycle(3);
        if (s.step == 0) {
            s.still("host", "Rock_Stone", -1, 0, 0);
            s.still("zinc", s.part(0), 0, 0, s.approach());
            s.still("rock", "Rock_Stone", 1, 0, 0);
            s.still("vein", s.part(0), 0, 1, 0);
        } else if (s.step == 1) {
            if (t < .25) s.still("zinc", s.part(0), 0, 0, 0);
            else {
                double spread = ease(2 * (t - .25));
                s.loose("metal", s.part(1), spread, .4 - .8 * spread * spread, 0);
                s.loose("chip", "Rock_Stone_Cobble", -spread, .4 - .8 * spread * spread, 0);
            }
        } else {
            wheels(s, s.part(2));
            s.loose("work", t < .5 ? s.part(1) : "Kinetic_Zinc_Grit", 0, 1.6 - 3.2 * t, 0);
            if (t >= .5 && s.cycle(6) > .5) s.loose("bonus", "Kinetic_Zinc_Grit", .1, 2 - 3.2 * t, .2);
        }
    }

    static void brass(GuideScene s) {
        s.cue("Refine calcite into grit. Smelt the grit into zinc.", "Combine zinc and copper. A heated mixer gives two billets.",
            "Press a billet into a plate, then press that plate into four ferrules.");
        double t = s.cycle(4);
        if (s.step == 0) {
            s.still("mill", "Kinetic_Millstone", -1, 0, 0);
            s.loose("work", t < .4 ? "Rock_Calcite_Cobble" : t < .75 ? s.part(0) : "Kinetic_Zinc_Bar",
                -1 + 2.4 * ease((t - .4) * 2), 1.6 - t * 2, 0);
        } else if (s.step == 1) {
            s.still("basin", "Kinetic_Basin", 0, -.4, 0);
            s.state("heat", "Kinetic_Burner", 0, -1.4, 0, 0, 0, "Lit");
            s.still("mixer", "Kinetic_Mixer", 0, 1.6, 0);
            for (int i = -1; i <= 1; i += 2) {
                double side = t < .5 ? 1 - ease(t * 3) : ease((t - .55) * 3);
                String id = t < .5 ? i < 0 ? "Ingredient_Bar_Copper" : "Kinetic_Zinc_Bar" : s.part(1);
                s.loose("metal" + i, id, i * side * 1.4, side * .5, .2);
            }
        } else {
            s.still("press", "Kinetic_Press", 0, 1, 0);
            s.still("tray", "Kinetic_Depot", 0, -1, 0);
            if (t < .6) s.loose("stock", t < .3 ? s.part(1) : "Kinetic_Plate_Brass", 0, -.45, 0);
            else for (int i = 0; i < 4; i++) {
                s.loose("ring" + i, s.part(2), (i - 1.5) * ease((t - .6) * 3), -.35, 0);
            }
        }
    }

    private static void wheels(GuideScene s, String wheel) {
        s.toward("left", wheel, -1, 0, 0, -s.rpm(20));
        s.toward("right", wheel, 1, 0, 0, s.rpm(20));
    }

    static void mill(GuideScene s) {
        s.cue("Power the mill from below. Drop wheat into the top.", "Place two wheels with parallel axles and a one-block gap.",
            "Point both rims down toward the gap. Use a chute to keep hands away.");
        double t = s.cycle(3);
        if (s.step == 0) {
            s.still("mill", s.part(0), 0, 0, 0);
            s.face("shaft", "Kinetic_Shaft", 0, -1, 0, s.rpm(24), 0);
            s.loose("grain", t < .5 ? "Plant_Crop_Wheat_Item" : "Ingredient_Flour",
                t < .5 ? 0 : (t - .5) * 3, t < .5 ? 1.75 - 2.6 * t : .6, 0);
        } else {
            wheels(s, s.part(1));
            if (s.step == 2) {
                s.still("chute", s.part(2), 0, 1.5, 0);
                s.loose("load", t < .5 ? "Kinetic_Raw_Zinc" : "Kinetic_Zinc_Grit", 0, 1.5 - 3.1 * t, 0);
            }
        }
    }

    static void mix(GuideScene s) {
        s.cue("Load one recipe at a time into the Basin.", "Leave a gap. Drive the Mixer from above at 30 RPM or faster.",
            "Fuel the burner directly below the basin for a hot recipe.");
        s.still("basin", s.part(0), 0, -.5, 0);
        if (s.step > 0) {
            s.still("mixer", s.part(1), 0, 1.5, 0);
            s.face("drive", "Kinetic_Cogwheel", 1, 1.5, 0, s.rpm(-32), 0);
        }
        if (s.step == 2) s.state("burner", s.part(2), 0, -1.5 - s.approach() * .45, 0, 0, 0, "Lit");
        double spin = s.step == 0 ? .4 : s.rpm(32);
        for (int i = -1; i <= 1; i += 2) {
            s.loose("load" + i, i == 1 ? "Ingredient_Bar_Copper" : "Kinetic_Zinc_Bar",
                i * Math.cos(spin) * .28, s.step == 0 ? s.approach() : 0, i * Math.sin(spin) * .28);
        }
    }

    static void fan(GuideScene s) {
        s.cue("Connect a shaft behind the fan. Aim the air toward the work.",
            "Put a lit campfire in the stream before the Depot.", "A raw roll cooks into a grain roll in the heated air.");
        s.across("fan", s.part(0), -1, .5, 0, 0);
        s.across("power", "Kinetic_Shaft", -2, .5, 0, s.rpm(32));
        if (s.step > 0) {
            s.still("fire", "Bench_Campfire", 0, .5, 0);
            s.still("tray", s.part(1), 1, -.5, 0);
        }
        if (s.step == 2) s.loose("roll", s.cycle(4) < .6 ? "Kinetic_Raw_Roll" : s.part(2), 1, .22, 0);
    }

    static void craft(GuideScene s) {
        s.cue("Set three Crafters in one row, facing you.", "Power the backs. Iron bar, cogwheel, iron bar makes a gearbox.",
            "Join the arrows toward one exit. A pulse skips empty cells in patterns with gaps.");
        double t = s.cycle(4);
        for (int i = -1; i <= 1; i++) {
            s.still("face" + i, s.part(0), i, s.step == 0 ? (i + 1) * s.approach() * .6 : 0, 0);
            if (s.step > 0) {
                s.toward("drive" + i, "Kinetic_Cogwheel", i, 0, -1, s.rpm(i == 0 ? 16 : -16));
                if (t < .6) s.loose("material" + i, i == 0 ? "Kinetic_Cogwheel" : "Ingredient_Bar_Iron",
                    i * (1 - ease((t - .35) * 4)), 0, .78);
            }
        }
        if (s.step > 0 && t >= .6) s.loose("out", s.part(1), 0, -ease((t - .6) * 3) * 1.35, .75);
        if (s.step == 2) s.still("pulse", s.part(2), -2, 0, 0);
    }

    static void saw(GuideScene s) {
        s.cue("Face the blade up and drive it from the side.", "Move stock across the blade. Feed cut wood back for another pass.",
            "Filter for beams to finish hardwood planks. Collect at the exit.");
        s.face("saw", s.part(0), 0, 0, 0, QUARTER, 0);
        s.toward("drive", "Kinetic_Shaft", 0, 0, -1, s.rpm(30));
        if (s.step == 0) return;
        s.face("entry", "Kinetic_Belt_Start", -1, 0, 0, QUARTER, 0);
        s.face("exit", "Kinetic_Belt_End", 1, 0, 0, QUARTER, 0);
        double t = s.cycle(4);
        s.loose("stock", t < .5 ? "Wood_Hardwood_Planks" : "Wood_Hardwood_Beam", -1.55 + t * 3.1, .84, 0);
        if (s.step == 1) s.loose("connector", s.part(1), -1.6, -.65, .8);
        else s.still("funnel", s.part(2), 2, .5, 0);
    }

    static void tools(GuideScene s) {
        s.cue("Drive the drill from the back and keep its nose clear.",
            "Aim a horizontal saw at the base of the tree.", "Aim the Deployer down at the Depot. Feed the hand and power its gear.");
        double t = s.cycle(3);
        if (s.step < 2) {
            if (s.step == 0) s.across("drive", "Kinetic_Shaft", -1.5, 0, 0, s.rpm(24));
            else s.face("drive", "Kinetic_Shaft", -.5, -1, 0, s.rpm(24), 0);
            s.across("tool", s.part(s.step), -.5, 0, 0, 0);
            if (t < .65) {
                s.still("target", s.step == 0 ? "Rock_Stone" : "Wood_Oak_Trunk", .5, 0, 0);
                if (s.step == 1) s.still("trunk", "Wood_Oak_Trunk", .5, 1, 0);
            } else {
                double fly = (t - .65) * 3;
                s.loose("drop", s.step == 0 ? "Rock_Stone_Cobble" : "Wood_Oak_Trunk", .5 + fly,
                    -.6 * fly * fly, 0);
            }
        } else {
            s.still("target", "Kinetic_Depot", 0, -1, 0);
            s.still("hand", s.part(2), 0, 1, 0);
            s.face("drive", "Kinetic_Shaft", 0, 2, 0, s.rpm(24), 0);
            s.loose("held", "Kinetic_Shaft", 0, .45 - .8 * ease(1 - Math.abs(2 * t - 1)), 0);
        }
    }

    static void hands(GuideScene s) {
        s.cue("Leave space for the hand. The empty hand can turn this lamp off and on.",
            "Crouch with the wrench to switch modes. Aim a pick at the stone.",
            "Set a sample. A matching pick can enter the hand before the next stroke.");
        double t = s.cycle(4);
        boolean waiting = s.step == 2 && t < .42;
        double stroke = ease(1 - Math.abs(2 * t - 1));
        s.still("hand", s.part(0), 0, .65, 0);
        s.face("shaft", "Kinetic_Shaft", 0, 1.65, 0, s.rpm(30), 0);
        if (s.step == 0) {
            s.state("lamp", "Deco_Lantern", 0, -1.35, 0, 0, 0, t < .5 ? "" : "Off");
            s.still("stand", "Rock_Stone", 0, -2.35, 0);
            return;
        }
        if (s.step == 1) s.loose("wrench", s.part(1), -1 - s.approach(), .65, 0);
        else s.loose("sample", s.part(2), -1, .65, 0);
        s.loose("pick", "Tool_Pickaxe_Iron", waiting ? 2 * (1 - ease(t / .42)) : 0,
            waiting ? .65 : -.05 - .81 * (s.step == 1 ? stroke : ease(1 - Math.abs((t - .7) / .28))), 0);
        if (s.step == 2 || t < .5) s.still("stone", "Rock_Stone", 0, -1.35, 0);
        else s.loose("drop", "Rock_Stone_Cobble", 0, -1.35 + 1.31 * ease(2 * t - 1), 0);
    }

    static void seed(GuideScene s) {
        s.cue("Till five beds. Aim the Seed Wheel at the middle and keep seeds in the next slot.",
            "Mill hay for four Seed Meals. Add Plant Fiber, dirt and 500 mB water to one meal in a Basin.",
            "Use Field Dressing on a living crop, by hand or with a Deployer.");
        double t = s.cycle(4);
        if (s.step == 0) {
            s.loose("wheel", s.part(0), 0, 1 - ease(t * 4) * .6, 0);
            for (int x = -2; x <= 2; x++) {
                s.still("soil" + x, "Soil_Dirt", x, -.75, 0);
                if (t > .32 + Math.abs(x) * .12) s.add("crop" + x, "Plant_Crop_Wheat_Block",
                    x, -.1, 0, new Quaterniond(), .35);
            }
        } else if (s.step == 1) {
            s.still("mill", "Kinetic_Millstone", -1, 0, 0);
            s.still("basin", "Kinetic_Basin", 1, 0, 0);
            if (t < .3) s.loose("hay", "Ingredient_Hay", -1, 1.5 - t * 3, 0);
            else for (int i = 0; i < 4; i++) {
                double move = i == 3 ? ease((t - .5) * 2) : 0;
                s.loose("meal" + i, s.part(1), -1.6 + .38 * i + 1.46 * move,
                    .75 + Math.sin(move * Math.PI) * .5 - .45 * move, 0);
            }
        } else {
            s.still("soil", "Soil_Dirt", 0, -.8, 0);
            double growth = ease((t - .4) * 3);
            s.add("crop", "Plant_Crop_Wheat_Block", 0, -.1 + .3 * growth, 0, new Quaterniond(), .4 + .6 * growth);
            s.loose("feed", s.part(2), 1 - .7 * ease(t * 3), .7 + .25 * Math.cos(t * GuideScene.TURN), 0);
        }
    }

    static void lunch(GuideScene s) {
        s.cue("Mix wheat and corn for Grain Mix.", "Heat carrot, turnip, potato and salt for Root Stew.",
            "Pack a grain roll, orchard tart and root stew to make two Harvest Boxes.");
        var ingredients = switch (s.step) {
            case 0 -> List.of("Plant_Crop_Wheat_Item", "Plant_Crop_Corn_Item");
            case 1 -> List.of("Plant_Crop_Carrot_Item", "Plant_Crop_Turnip_Item", "Plant_Crop_Potato_Item", "Ingredient_Salt");
            default -> List.of("Kinetic_Grain_Roll", "Kinetic_Orchard_Tart", s.part(1));
        };
        double t = s.cycle(4);
        if (s.step == 1) {
            s.still("basin", "Kinetic_Basin", 0, -.8, 0);
            s.state("heat", "Kinetic_Burner", 0, -1.8, 0, 0, 0, "Lit");
            s.still("mixer", "Kinetic_Mixer", 0, 1.2, 0);
        }
        if (t < .6) {
            double side = 1 - ease((t - .2) * 2.5);
            for (int i = 0; i < ingredients.size(); i++) {
                s.loose("food" + i, ingredients.get(i), (i - (ingredients.size() - 1) * .5) * side, .5 * side, .4);
            }
        } else {
            double spread = ease((t - .6) * 4);
            s.loose("output", s.part(s.step), s.step == 2 ? -.55 * spread : 0, 0, .4);
            if (s.step == 2) s.loose("second", s.part(2), .55 * spread, 0, .4);
        }
    }
}
