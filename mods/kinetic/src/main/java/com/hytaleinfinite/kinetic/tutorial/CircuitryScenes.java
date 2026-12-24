package com.hytaleinfinite.kinetic.tutorial;

import static com.hytaleinfinite.kinetic.tutorial.GuideScene.QUARTER;
import static com.hytaleinfinite.kinetic.tutorial.GuideScene.ease;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hytaleinfinite.api.assembly.Assembly;

final class CircuitryScenes {
    private CircuitryScenes() {}

    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String CABLE = "Circuitry_Cable";
    private static final String REFINERY = "Circuitry_Refinery";
    private static final String CHAMBER = "Circuitry_Refinery_Chamber";
    private static final String REACTOR = "Circuitry_Crystal_Reactor";
    private static final String FLOW = "Circuitry_Field_Channel";
    private static final String BEND = "Circuitry_Field_Bend";
    private static final String SENSOR = "Circuitry_Field_Detector";

    /** Use the installed controller's own assembly plan, including non-frame slots such as reactor rods. */
    private static void assembly(GuideScene s, String key, String controller, double x, double y, double z, double delay) {
        s.still(key, controller, x, y, z);
        var data = Assembly.of(BlockType.getAssetMap().getAsset(controller));
        if (data == null) return;
        var spots = data.blueprint().spots();
        for (int i = 0; i < spots.size(); i++) {
            var spot = spots.get(i);
            double u = (s.time - delay) * 1.6 - 2.0 * i / spots.size();
            double lift = 1 - ease(u);
            s.still(key + i, spot.part(), x + spot.x() * (1 + lift * .34),
                y + spot.y() + .65 * lift, z + spot.z() * (1 + lift * .34));
        }
    }

    static void electric(GuideScene s) {
        s.cue("Add furnace fuel. Watch the generator store energy.", "Run cable from the generator to the battery.",
            "Feed a powered machine from the battery and follow the charge level.");
        double t = s.cycle(5);
        s.state("power", s.part(0), -2, 0, 0, 0, 0, t > .25 ? "Burning" : "");
        if (s.step == 0) s.loose("coal", "Ingredient_Charcoal", -2, 1.4 - ease(t * 3), .38);
        else {
            s.state("wire", s.part(1), -1, 0, 0, 0, 0, "Sides_WE");
            int charge = s.step == 1 ? (int) (t * 8) + 1 : 8 - (int) (t * 8);
            s.state("cell", s.part(2), 0, 0, 0, 0, 0, "Charge_" + charge);
            if (s.step == 2) {
                s.state("out", CABLE, 1, 0, 0, 0, 0, "Sides_WE");
                s.state("mill", "Circuitry_Pulverizer", 2, 0, 0, 0, 0, "Working");
            }
        }
    }

    static void modules(GuideScene s) {
        s.cue("Use the controller to locate the missing frames.",
            "Fit the Control Module to a machine face. Choose a gate or meter.",
            "A Throughput Module adds Speed and Processing. Leave space for both products.");
        if (s.step == 0) assembly(s, "lab", "Circuitry_Quantum_Research", -.5, -.5, 0, 0);
        else {
            s.still("processor", "Circuitry_Pulverizer", 0, 0, 0);
            s.state("module", s.part(s.step), 1 + s.approach(), 0, 0, 0, -QUARTER, s.cycle(3) < .5 ? "" : "On");
            if (s.step == 2) for (int i = 0; i < 2; i++) {
                s.loose("output" + i, "Circuitry_Prism_Dust", -2 + s.cycle(3), .35 * i, .5);
            }
        }
    }

    static void quarry(GuideScene s) {
        s.cue("Leave the deposit exposed below. Fit all 26 parts around the drill controller.",
            "Fit a frame in front of the laser. Keep the beam path clear.",
            "Run a continuous border against the front frame. Lock it and check the depth.");
        if (s.step == 0) {
            assembly(s, "drill", s.part(0), 0, -1, 1, 0);
            s.still("deposit", "Circuitry_Seam_Iron", 0, -2, 0);
        } else {
            assembly(s, "laser", s.part(1), 0, 0, -2, 0);
            if (s.step == 1) {
                for (int i = 0; i <= 2; i++) if (s.cycle(5) * 3 < i + 1)
                    s.still("rock" + i, "Rock_Stone", 0, 0, i);
            } else {
                for (int x = -2; x <= 2; x++) for (int z = 0; z <= 2; z++) {
                    if (Math.abs(x) == 2 || z != 1) s.still("marker" + x + z, s.part(2), x, s.approach() * .6, z);
                }
            }
        }
    }

    static void refine(GuideScene s) {
        s.cue("Fit the nine frames around the Refinery. Choose the recipe before filling.",
            "Place the chamber over the controller with five more frames.",
            "Give each fraction a separate pipe and storage tank.");
        assembly(s, "base", REFINERY, -.5, -.9, 1, 0);
        if (s.step > 0) assembly(s, "tier", CHAMBER, -.5, 1.1, 1, .75);
        if (s.step == 2) for (int i = 0; i <= 1; i++) {
            s.still("pipe" + i, s.part(2), 1.5, -.9 + i * 2, 1);
            s.still("tank" + i, "Circuitry_Fluid_Tank", 2.5, -.9 + i * 2, 1);
        }
    }

    static void prism(GuideScene s) {
        s.cue("Pulverize a green crystal for two measures of Prism Dust.",
            "One dust and 500 mB of water feed the gel recipe with a single chamber.",
            "Use both chambers. Add gel and another 500 mB of water for a Prism Wafer.");
        double t = s.cycle(5);
        if (s.step == 0) {
            s.state("mill", "Circuitry_Pulverizer", 0, 0, 0, 0, 0, t < .5 ? "Working" : "");
            if (t < .5) s.loose("crystal", "Ingredient_Crystal_Green", -2 + 3 * t, 0, 0);
            else for (int i = 0; i < 2; i++) s.loose("dust" + i, s.part(0), .6 + 2 * (t - .5), i * .4, 0);
        } else {
            assembly(s, "base", REFINERY, -.5, -1.5, 1, 0);
            assembly(s, "top", CHAMBER, -.5, .5, 1, .35);
            if (s.step == 2) assembly(s, "last", CHAMBER, -.5, 1.5, 1, .7);
            s.loose("water", "Infinite_Canister_Water", -1.7, .8, 1);
            s.loose("work", s.part(t < .5 ? s.step - 1 : s.step), -2 + 4 * t, -.85, 1.8);
        }
    }

    static void ducts(GuideScene s) {
        s.cue("Mount the fan on the source. Choose the resource and direction.",
            "Line the sections up from the fan to the receiving container.",
            "Open the end cover and send one item before starting a full batch.");
        s.still("origin", "Kinetic_Item_Vault", -2.5, 0, 0);
        s.across("fan", s.part(0), -1.5 + s.approach() * .4, 0, 0, 0);
        if (s.step > 0) {
            s.across("first", s.part(1), -.5, 0, 0, 0);
            s.across("next", s.part(1), .5, 0, 0, 0);
            s.still("store", "Kinetic_Item_Vault", 2.5, 0, 0);
        }
        if (s.step == 2) {
            s.across("cover", s.part(2), 1.5, 0, 0, 0);
            s.loose("test", "Ingredient_Bar_Iron", -2.5 + 5 * s.cycle(5), 0, .6);
        }
    }

    static void plant(GuideScene s) {
        s.cue("Place the reactor at the centre of the front edge and the rod in the middle.",
            "Complete the square with seven frames. Connect water and a steam outlet.",
            "Supply a Prism Cell. Watch heat and steam while running.");
        assembly(s, "base", REACTOR, 0, 0, 1, 0);
        if (s.step > 0) {
            s.still("feed", "Circuitry_Fluid_Pipe", -2, 0, 0);
            s.still("steam", "Circuitry_Fluid_Pipe", 0, -1, 0);
        }
        if (s.step == 2) s.loose("fuel", s.part(2), 0, 1.85 - 1.7 * ease(s.cycle(4) * 1.6), 1.62);
    }

    static void ring(GuideScene s) {
        s.cue("Align a ring directly above the reactor.", "Each new layer has a Prism Rod in the middle.",
            "Fit seven frames on each tier. All tiers draw from the same fuel slot.");
        assembly(s, "base", REACTOR, 0, -.5, 1, 0);
        if (s.step < 2) {
            s.still("top", s.part(0), 0, .5 + s.approach(), 1);
            if (s.step == 1) s.still("rod", s.part(1), 0, .5 + 1.5 * s.approach(), 0);
        } else assembly(s, "top", "Circuitry_Prism_Ring", 0, .5, 1, 1.1);
    }

    static void reclaim(GuideScene s) {
        s.cue("Set aside Faded Cells from the reactor output.",
            "Select Recover flakes. Feed nine Faded Cells to the powered reclaimer.",
            "Phase batch takes three Faded Cells and a Phase Crystal for three Resonant Cells.");
        double t = s.cycle(5);
        if (s.step == 0) {
            s.still("reactor", REACTOR, -1, 0, 0);
            s.loose("spent", s.part(0), -.3 + 1.7 * ease(t * 2), 0, .5);
            return;
        }
        s.state("reclaim", s.part(1), 0, 0, 0, 0, 0, t > .2 && t < .65 ? "Working" : "");
        s.still("port", CABLE, 0, -1, 0);
        int count = s.step == 2 ? 3 : t < .5 ? 9 : 1;
        for (int i = 0; i < count; i++) {
            String id = t < .5 ? s.part(0) : s.step == 2 ? s.part(2) : "Circuitry_Star_Flakes";
            s.loose("cell" + i, id, -1.8 + t * 3.6 - i / 3 * .55, i % 3 * .55, .65);
        }
        if (s.step == 2 && t < .5) s.loose("crystal", "Circuitry_Phase_Crystal", 0, 1.5 - t * 2, 0);
    }

    private static final int[] X = {0, 1, 2, 2, 2, 2, 1, 0, -1, -2, -2, -2, -2, -1};
    private static final int[] Z = {3, 3, 3, 2, 1, 0, 0, 0, 0, 0, 1, 2, 3, 3};

    static void field(GuideScene s) {
        boolean laps = s.lessonKey().equals("laps");
        if (laps) s.cue("Keep all 14 pieces level. Count the controller as part of the loop.",
            "Replace two opposite channels with detectors. The display side sends the pulse.",
            "Load Exotic Matter. Follow three laps before taking the Phase Crystal.");
        else s.cue("Centre the accelerator in the front edge of a hollow five by four rectangle.",
            "Aim both sockets around each bend and close the straight runs.",
            "Power the controller with a detector installed. A wafer gives two Exotic Matter.");
        double t = s.cycle(12);
        boolean done = t >= .875;
        int active = done ? -1 : (int) (t / .875 * 3 * X.length) % X.length;
        for (int i = 0; i < X.length; i++) {
            boolean bend = Math.abs(X[i]) == 2 && (Z[i] == 0 || Z[i] == 3);
            boolean sensor = (i == 3 || i == 10 && laps) && s.step >= (laps ? 1 : 2);
            String id = i == 0 ? "Circuitry_Field_Accelerator" : bend ? BEND : sensor ? SENSOR : FLOW;
            double yaw = switch (i) {
                case 3, 4, 5 -> QUARTER;
                case 6, 7, 8, 9 -> Math.PI;
                case 10, 11, 12 -> -QUARTER;
                default -> 0;
            };
            String state = i == 0 ? (done ? "Ready" : "Working") : active == i ? "Pulse" : "";
            double height = s.step == 0 && i > 0 ? .7 * (1 - ease(s.time - i * .16)) : 0;
            s.state("path" + i, id, X[i], height, Z[i] - 1.5, yaw, 0, state);
        }
        if (s.step == 2) {
            String input = laps ? "Circuitry_Exotic_Matter" : "Circuitry_Prism_Wafer";
            String product = laps ? s.part(2) : "Circuitry_Exotic_Matter";
            s.loose("work", done ? product : input, done ? .4 : 0, .7, 1.5);
            if (!laps && done) s.loose("second", product, -.4, .7, 1.5);
        }
    }

    static void quantum(GuideScene s) {
        s.cue("Fit a frame on the right of the controller. Place one above each bottom block.",
            "Combine two Exotic Matter with one Prism Wafer for two Echo Shards.",
            "Combine an Echo Shard and a Phase Crystal to make a Quantum Core.");
        assembly(s, "lab", s.part(0), -.5, -.5, 0, 0);
        double t = s.cycle(5);
        if (s.step == 0) return;
        if (t < .55) {
            double d = 1.5 - ease(t * 2);
            if (s.step == 1) {
                s.loose("first", s.part(1), -d, 1, 0);
                s.loose("second", s.part(1), -d, 1, .6);
                s.loose("wafer", "Circuitry_Prism_Wafer", d, 1, .4);
            } else {
                s.loose("shard", "Circuitry_Echo_Shard", -d, 1, .4);
                s.loose("phase", "Circuitry_Phase_Crystal", d, 1, .4);
            }
        } else if (s.step == 2) s.loose("core", s.part(2), 0, 1, .5);
        else for (int i : new int[]{-1, 1}) s.loose("echo" + i, "Circuitry_Echo_Shard", i * .55, 1, .5);
    }

    static void arcane(GuideScene s) {
        s.cue("Power the Rune Loom and check the item and crystal costs.",
            "Supply the item and the requested Rune Crystals. Recover returns one per rank.",
            "Select one friendly animal. Supply one Rune Crystal and 12,000 energy.");
        double t = s.cycle(4);
        s.state("loom", s.part(s.step == 2 ? 2 : 0), 0, 0, 0, 0, 0, t < .4 ? "" : "Working");
        s.state("wire", CABLE, -1, 0, 0, 0, 0, "Sides_WE");
        s.state("cell", "Circuitry_Battery", -2, 0, 0, 0, 0, "Charge_" + (8 - (int) (t * 8)));
        if (s.step > 0) s.loose("rune", s.part(1), 1.5 - ease(t * 2), .75, .4);
    }

    static void archive(GuideScene s) {
        s.cue("Place the Archive at the top centre of a three-wide, two-high wall.",
            "Claim the Archive, place Stone on the lid and capture it within a minute.",
            "Feed energy through a cable. Check the pattern cost and available charge.");
        assembly(s, "wall", "Circuitry_Archive", 0, .4, 0, 0);
        if (s.step >= 1) s.still("sample", "Rock_Stone", 0, 1.4 + s.approach(), 0);
        if (s.step == 2) {
            s.state("wire", CABLE, -2, -.6, 0, 0, 0, "Sides_WE");
            s.state("supply", "Circuitry_Battery", -3, -.6, 0, 0, 0, "Charge_" + (8 - (int) (s.cycle(5) * 8)));
        }
    }
}
