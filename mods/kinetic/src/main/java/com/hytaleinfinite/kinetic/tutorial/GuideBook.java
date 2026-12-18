package com.hytaleinfinite.kinetic.tutorial;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A spread has three illustrated stops. Keys, unlike page numbers, survive changes to the index. */
public final class GuideBook {
    private GuideBook() {}

    public enum Section {
        ALL("All chapters"), POWER("Rotary power"), PRODUCTION("Production"), SUPPLY("Logistics"),
        MOTION("Moving builds"), RAIL("Railways"), TOOLS("Building tools"), SIGNAL("Signals"), INDUSTRY("Industry");

        final String title;

        Section(String title) { this.title = title; }
    }

    public enum Scene { DRIVE, GEARS, PRESS, BELT, PIPE, TRAVEL, HOIST, TRAIN, PULSE, PLANT, BUILD, WIND, FARM, HEAT, RING }

    public record Step(String item, String caption, String text) {}

    public record Lesson(String key, String title, Section section, Scene scene, String terms, String tip,
                         List<Step> steps) {
        public boolean available() {
            for (Step step : steps) {
                Item item = Item.getAssetMap().getAsset(step.item);
                if (item == null || !step.item.equals(item.getId())) return false;
            }
            return true;
        }

        public boolean matches(String[] words) {
            for (String word : words) {
                if (!terms.contains(word)) return false;
            }
            return true;
        }
    }

    private static Step step(String id, String name, String text) {
        String item = id.startsWith("S.") ? "Signals_" + id.substring(2)
            : id.startsWith("C.") ? "Circuitry_" + id.substring(2) : id.startsWith("Infinite_") ? id : "Kinetic_" + id;
        return new Step(item, name, text);
    }

    private static Lesson lesson(String key, String title, Section section, Scene scene, String tags, String tip,
                                 Step a, Step b, Step c) {
        var steps = List.of(a, b, c);
        StringBuilder terms = new StringBuilder(title).append(" ").append(section.title).append(" ").append(tags);
        for (Step part : steps) terms.append(' ').append(part.item).append(' ').append(part.caption);
        return new Lesson(key, title, section, scene, normalize(terms.toString()), tip, steps);
    }

    static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    public static String[] search(String query) {
        return normalize(query.substring(0, Math.min(48, query.length()))).split(" ");
    }

    /** Prefer a part's working lesson over a passing appearance in another build. */
    public static Lesson topic(List<Lesson> book, String block) {
        if (block.isEmpty()) return null;
        // Gauge variants share the same controls. Keep the exact ID for the illustrated step below.
        String part = block.startsWith("Kinetic_Standard_") ? "Kinetic_" + block.substring("Kinetic_Standard_".length())
            : block.startsWith("Kinetic_Wide_") ? "Kinetic_" + block.substring("Kinetic_Wide_".length()) : block;
        String preferred = switch (part) {
            case "Kinetic_Belt", "Kinetic_Funnel" -> "belt";
            case "Kinetic_Chute" -> "chutes";
            case "Kinetic_Smart_Observer", "Kinetic_Threshold_Switch" -> "sensing";
            case "Kinetic_Boiler_Gauge" -> "whistles";
            case "Kinetic_Mounted_Copper_Backtank", "Kinetic_Mounted_Adamantite_Backtank" -> "dive";
            case "Kinetic_Encased_Shaft", "Kinetic_Encased_Cogwheel", "Kinetic_Encased_Large_Cogwheel" -> "wrench";
            case "Kinetic_Fluid_Tank" -> "pump";
            case "Kinetic_Pulse_Repeater" -> "sequence";
            case "Kinetic_Chain_Junction" -> "chain";
            case "Kinetic_Mobile_Deployer" -> "tend";
            case "Kinetic_Elevator_Platform" -> "lift";
            case "Circuitry_Field_Detector", "Circuitry_Field_Channel" -> "laps";
            case "Kinetic_Filtered_Funnel" -> "batches";
            case "Kinetic_Item_Hatch" -> "deposit";
            case "Kinetic_Crafting_Plan" -> "pinning";
            case "Kinetic_Drafting_Table" -> "shelves";
            case "Kinetic_Fluid_Pipe", "Kinetic_Glass_Fluid_Pipe", "Kinetic_Encased_Fluid_Pipe" -> "fittings";
            case "Kinetic_Basin_Sponge", "Kinetic_Soaked_Sponge" -> "outlets";
            case "Kinetic_Mist_Screen", "Kinetic_Ember_Screen", "Kinetic_Kiln_Screen" -> "screens";
            case "Kinetic_Ember_Cage", "Kinetic_Veil_Brazier", "Kinetic_Veil_Bell" -> "haunting";
            case "Kinetic_Curved_Rail", "Kinetic_Switch_Rail", "Kinetic_Crossing_Rail" -> "junctions";
            case "Kinetic_Ramp_Rail", "Kinetic_Powered_Rail", "Kinetic_Controller_Rail" -> "grades";
            case "Kinetic_Station_Post", "Kinetic_Signal_Post", "Kinetic_Detector_Post" -> "lineside";
            case "Kinetic_Rail_Stop" -> "wagon";
            case "Kinetic_Cart_Assembler" -> "cart";
            case "Kinetic_Rail_Signal" -> "sections";
            case "Kinetic_Train_Casing", "Kinetic_Train_Bogie", "Kinetic_Long_Bogie" -> "bogies";
            case "Kinetic_Unfinished_Train_Casing" -> "trainkits";
            case "Kinetic_Workshop_Cart", "Kinetic_Chest_Cart", "Kinetic_Furnace_Cart" -> "carttypes";
            case "Kinetic_Detector_Rail" -> "freighteye";
            case "Kinetic_Elevator_Post", "Kinetic_Elevator_Girder", "Kinetic_Elevator_Anchor" -> "roofing";
            case "Kinetic_Elevator_Contact", "Kinetic_Elevator_Indicator", "Kinetic_Elevator_Gate" -> "landings";
            case "Kinetic_Adhesive_Block", "Kinetic_Sticker", "Kinetic_Contact" -> "gripping";
            default -> construction(block);
        };
        Lesson first = null;
        for (var page : book) {
            if (page.key.equals(preferred)) return page;
            if (first == null) {
                for (var step : page.steps) {
                    if (block.equals(step.item)) first = page;
                }
            }
        }
        return first;
    }

    private static String construction(String id) {
        if (!id.startsWith("Kinetic_")) return "";
        String block = id.substring(8);
        if (block.startsWith("Zinc_Ore_")) return "zinc";
        if (block.startsWith("Copperwork_")) return "roof";
        if (block.startsWith("Cladding_")) return "cladding";
        if (block.startsWith("Masonry_")) return "stone";
        if (block.startsWith("Stained_")) return "glazing";
        if (block.endsWith("_Scaffold") || block.endsWith("_Ladder") || block.endsWith("_Bars")) return "access";
        return "";
    }

    // Use single-line labels so a line break never moves the buttons or the next illustration.
    public static List<String> lines(String text) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        int units = 0;
        for (String word : text.split(" ")) {
            int size = 0;
            for (int i = 0; i < word.length(); i++) {
                char c = word.charAt(i);
                size += "ilIjtfr.'!,()".indexOf(c) >= 0 ? 4 : "MWmw@".indexOf(c) >= 0 ? 12
                    : Character.isUpperCase(c) ? 10 : 8;
            }
            if (units > 0 && units + 4 + size > 287) {
                lines.add(line.toString());
                line.setLength(0);
                units = 0;
            }
            if (units > 0) {
                line.append(' ');
                units += 4;
            }
            line.append(word);
            units += size;
        }
        if (!line.isEmpty()) lines.add(line.toString());
        return lines;
    }

    public static final List<Lesson> LESSONS = List.of(
        lesson("drive", "Your first drive", Section.POWER, Scene.DRIVE,
            "starter beginner rpm gauge crank basics power",
            "Fit the crank to a free end. Its handle must face out.",
            step("Shaft", "Shaft",
                "Place a horizontal shaft on a low stand. Its two square ends are the axle. Leave room on both ends."),
            step("Speed_Gauge", "Speed gauge",
                "Place a Speed Gauge on one end, pointing along the axle. Stand to its side so you can see the dial."),
            step("Hand_Crank", "Crank",
                "Fit a Hand Crank to the other end. Hold F to turn the dial. Crouch to reverse. Rest to regain stamina.")),

        lesson("ratio", "Changing speed", Section.POWER, Scene.GEARS,
            "gear ratio torque overload slow stress",
            "A red stress dial means overload. Remove a load or add power.",
            step("Large_Cogwheel", "Large gear",
                "Fit a Large Cogwheel to a powered shaft. Leave space around the rim."),
            step("Cogwheel", "Small gear",
                "Fit a small cog one block up and one across with its shaft parallel. It spins twice as fast in the opposite direction."),
            step("Stress_Gauge", "Stress gauge",
                "Add a Stress Gauge on the driven axle. Watch the dial as you connect another machine.")),

        lesson("water", "Water wheel", Section.POWER, Scene.DRIVE,
            "flow river starter power",
            "A still pool gives no drive. Check that water crosses the rim.",
            step("Water_Wheel", "Wheel",
                "Lay a Water Wheel with its axle horizontal. Leave the paddles clear and keep the stream off the axle."),
            step("Shaft", "Axle",
                "Run a shaft out of the hub. Let water flow over the top of the wheel, across the shaft direction."),
            step("Speed_Gauge", "Read speed",
                "Add a dial in line. A running wheel gives 8 RPM. Use gears to speed up a light load.")),

        lesson("wind", "Raising a windmill", Section.POWER, Scene.WIND,
            "sail rotor glue wind",
            "Each eight sails add 1 RPM, up to 16. Wrench to reverse.",
            step("Windmill_Bearing", "Hub",
                "Fix a Windmill Bearing facing out of a tower. The back feeds the drive shaft inside."),
            step("Sail_Frame", "Frame",
                "Build the rotor out from the nose. Glue its sails and spokes to the block on the nose with Assembly Glue."),
            step("Sail", "Sails",
                "Fit at least eight sails. Press F on the bearing to run. Stop it with F before changing the rotor.")),

        lesson("controls", "Clutch and direction", Section.POWER, Scene.DRIVE,
            "reverse gearbox stop speed controller",
            "Two drives fighting each other can stall a whole line.",
            step("Clutch", "Clutch",
                "Put a Clutch in a straight shaft. Press F to disconnect the load while the motor keeps turning."),
            step("Gearshift", "Gearshift",
                "Fit a Gearshift in line. Press F to reverse the output at the same speed. Press again to return to straight drive."),
            step("Rotation_Speed_Controller", "Controller",
                "Place a Large Cogwheel directly above the controller, across its axle. Drive one side and set the other with F. Zero disconnects it.")),

        lesson("cross", "Split a drive", Section.POWER, Scene.GEARS,
            "gearbox lane branch torque channel distribution",
            "If the wheels fight, disconnect one branch before reconnecting.",
            step("Gearbox", "Corner",
                "Feed one side of a Gearbox and take power at a right angle. Running straight through reverses direction."),
            step("Chain_Drive", "Row",
                "Place Chain Drives side by side in a straight line. Keep every shaft parallel to share the input."),
            step("Valve_Handle", "One turn",
                "For one measured turn, fit a Valve Handle to a free axle. Wrench to choose an angle. Press F to turn or crouch to reverse.")),

        lesson("steam", "Steam engine", Section.POWER, Scene.PIPE,
            "boiler burner heat gauge tank steam",
            "A signal throttles the engine. Check heat and water first.",
            step("Burner", "Burner",
                "Put a Burner below your boiler. Press F with fuel to light it. Leave a side free for the crank."),
            step("Fluid_Tank", "Boiler",
                "Join at least four Fluid Tanks over the heat. Connect a water feed. Add a Boiler Gauge to watch the supply."),
            step("Steam_Engine", "Engine",
                "Mount the Steam Engine on a tank side. Fit a shaft to its crank and check rotation. Wrench the engine to reverse.")),

        lesson("plate", "Press an iron plate", Section.PRODUCTION, Scene.PRESS,
            "depot stamping plates metal iron",
            "Leave a full block of air above the Depot for the press head.",
            step("Depot", "Depot",
                "Set down a Depot. Press F with an iron bar to lay it on the tray."),
            step("Press", "Press",
                "Put a Press two blocks above the Depot. Connect a turning shaft to either side of the Press."),
            step("Plate_Iron", "Iron plate",
                "Watch the head drop. Wait for it to lift and use the Depot with an empty hand to collect your plate.")),

        lesson("zinc", "Find and refine zinc", Section.PRODUCTION, Scene.HEAT,
            "ore grit crush calcite stone limestone basalt slate shale sandstone volcanic brass billet",
            "On explored ground, mill calcite rubble for Zinc Grit.",
            step("Zinc_Ore_Stone", "Ore",
                "Look for pale blue crystals in fresh underground rock. By default, deposits form between heights 8 and 95."),
            step("Raw_Zinc", "Mine",
                "Break the ore for Raw Zinc and a piece of rock. A furnace smelts each chunk into a Zinc Bar."),
            step("Crushing_Wheel", "Bonus",
                "Drop Raw Zinc between two inward-turning wheels. Each chunk yields one Zinc Grit with a 50% chance of a second. Smelt the grit.")),

        lesson("brass", "From calcite to brass", Section.PRODUCTION, Scene.PRESS,
            "ferrule seed wheel sleeve copper valve fitting alloy crafter deployer filter tier",
            "Smelt Zinc Grit in a furnace or blast it in a fan stream.",
            step("Zinc_Grit", "Grit",
                "At the Workbench, sort four blocks of calcite or calcite cobble. Milling calcite rubble also gives Zinc Grit."),
            step("Brass_Billet", "Billets",
                "One Zinc Bar and one copper bar make a billet at a Workbench or two in a heated Mixer. Use a billet to craft three Mechanical Crafters."),
            step("Brass_Ferrule", "Ferrules",
                "Press a billet into a Brass Plate for filters and controls. Press the plate again for four Ferrules. Use two in a Deployer.")),

        lesson("mill", "Grinding and crushing", Section.PRODUCTION, Scene.GEARS,
            "mill flour stone ore crushing wheels",
            "Keep clear of the gap. Feed only materials the wheels accept.",
            step("Millstone", "Millstone",
                "Drive the Millstone from underneath, or mesh a small cog at its side. Feed wheat from above to make flour."),
            step("Crushing_Wheel", "Wheel pair",
                "For bulk work set two Crushing Wheels on parallel axles with one empty cell between them."),
            step("Chute", "Feed",
                "Make both rims move down into the gap. Use a Chute to drop ore from above. Collect below the wheels.")),

        lesson("mix", "Heated mixing", Section.PRODUCTION, Scene.PRESS,
            "basin liquid mixing recipe fire fierce",
            "Check for a pause signal and at least 30 RPM at the Mixer.",
            step("Basin", "Basin",
                "Set a Basin on a Burner. Supply the solids and liquid for one mixing recipe before adding another."),
            step("Mixer", "Mixer",
                "Mount the Mixer two blocks above the Basin. Drive its top shaft or side cog at 30 RPM or faster."),
            step("Burner", "Heat",
                "Press F on the Burner with fuel for a hot recipe. Fire essence gives a short burst of fiercer heat.")),

        lesson("fan", "Cook in an air stream", Section.PRODUCTION, Scene.HEAT,
            "washing cooking blasting furnace campfire food",
            "Check the direction first. A reversed fan draws air in.",
            step("Fan", "Airflow",
                "Fit a shaft behind a Fan. Turn it so air blows out of the front. Keep the path ahead clear."),
            step("Depot", "Tray",
                "Set a Depot in the stream. Leave a space for a lit campfire in the air before the tray."),
            step("Grain_Roll", "Bake",
                "Put a Raw Roll on the tray. The hot stream cooks it into a Grain Roll. Try a Filled Tart next.")),

        lesson("craft", "An automatic crafting grid", Section.PRODUCTION, Scene.BUILD,
            "mechanical crafter pulse empty pattern",
            "Follow the arrows. All occupied paths must reach one exit.",
            step("Mechanical_Crafter", "Grid",
                "Arrange Mechanical Crafters in the shape of your recipe with their fronts facing you. Leave a path to the output."),
            step("Gearbox", "Drive",
                "Connect turning shafts at the backs. Press F on each face to place or take one ingredient."),
            step("Pulse_Repeater", "Launch",
                "Wrench the arrows into a single output path. For a pattern with gaps, send a pulse to skip empty cells.")),

        lesson("saw", "The saw table", Section.PRODUCTION, Scene.PRESS,
            "planks sawmill filter cut logs trees",
            "Clear an unwanted saw filter with crouch + F, empty-handed.",
            step("Mechanical_Saw", "Saw table",
                "Look down when placing the saw to make a table. Give it a side drive. Stay clear of the blade."),
            step("Belt", "Feed logs",
                "Send a log across the table. Return the first cut for a second pass to make planks."),
            step("Funnel", "Sort cuts",
                "Collect at the exit. Crouch and press F with a desired product to set the saw filter.")),

        lesson("tools", "Stationary tools", Section.PRODUCTION, Scene.PRESS,
            "deploy tool harvest drill trees",
            "Check the working face before adding power. Keep people clear.",
            step("Drill", "Drill",
                "Mount the drill facing its target with the drive shaft at the back. Leave room at the front for drops."),
            step("Mechanical_Saw", "Saw",
                "Face the powered saw sideways into the base of a tree. Collect the logs clear of the blade."),
            step("Deployer", "Deployer",
                "For assembly, aim a Deployer at a Depot or Belt. Load its hand with F and turn its gear. A signal pauses it.")),

        lesson("seed", "Sow a wider row", Section.PRODUCTION, Scene.FARM,
            "seed meal dressing farming seed wheel fertilize",
            "Keep the seeds in the slot immediately after the Seed Wheel.",
            step("Seed_Wheel", "Sow",
                "Prepare five tilled beds across your path. Select the Seed Wheel with seeds in the next hotbar slot and right-click the centre bed."),
            step("Seed_Meal", "Mix",
                "Mill hay for four Seed Meals. Mix one with fibre, dirt and 500 mB of water in a Basin for four Field Dressings."),
            step("Field_Dressing", "Tend",
                "Right-click a living crop with Field Dressing. A supplied Deployer can also tend the row.")),

        lesson("lunch", "Pack a harvest lunch", Section.PRODUCTION, Scene.HEAT,
            "food harvest lunch grain roll tart root stew cooking",
            "Bake the rolls and tarts in a stove or a hot fan stream.",
            step("Grain_Mix", "Mix",
                "At a Cooking Bench, make Grain Mix from wheat and corn. Add dough to one batch for rolls and apple and red berries to another for a tart."),
            step("Root_Stew", "Stew",
                "Heat carrot, turnip, potato and salt together to make Root Stew. A heated Mixer also works."),
            step("Harvest_Box", "Pack",
                "Combine one Grain Roll, one Orchard Tart and one Root Stew for two Harvest Boxes. Hold right-click to eat.")),

        lesson("belt", "A working conveyor", Section.SUPPLY, Scene.BELT,
            "belt transport funnel slope",
            "For a slope, rise one block for each block along the run.",
            step("Shaft", "Shafts",
                "Place two parallel shafts at the same height, several blocks apart and side by side. Power one end."),
            step("Belt", "Belt",
                "Use one Belt on the first shaft, then on the second. Both shafts should turn together."),
            step("Funnel", "Feed",
                "Fit a Funnel to a container over the level belt. Press F to switch between sending and collecting.")),

        lesson("arm", "Route a mechanical arm", Section.SUPPLY, Scene.BELT,
            "routing wand stack transfer",
            "Keep two blocks above the arm empty. Both ports must be near.",
            step("Mechanical_Arm", "Arm",
                "Power an arm through its base. Put a source on the left and a destination on the right, one or two blocks away."),
            step("Routing_Wand", "Ports",
                "Left-click the source with the wand. Press F on the arm. Mark the destination next, then crouch and press F on the arm."),
            step("Item_Filter", "Filter",
                "Left-click storage with an Item Filter to sample types. Right-click for allow or deny. Press F to apply it to the arm.")),

        lesson("chutes", "Chutes and filters", Section.SUPPLY, Scene.BELT,
            "sorting suction chute attribute",
            "Check for a signal or a full exit before changing the filter.",
            step("Chute", "Drop",
                "Put one Chute below the source. For a bend, put another one block across and one or two down."),
            step("Smart_Chute", "Sort",
                "Wrench a Chute to join its neighbour. Press F on a Smart Chute to set a batch size. Exactly waits for the whole batch."),
            step("Attribute_Filter", "Attributes",
                "Right-click an Attribute Filter. Set a property and choose All or Any. Select the card in the Smart Chute.")),

        lesson("tunnels", "Split a belt", Section.SUPPLY, Scene.BELT,
            "tunnel split share divert filter brass branch sorting parallel",
            "Use a Wrench on one side for a window. Use it on top to open all four sides.",
            step("Belt", "Through",
                "Build a level belt and run it under the line of tunnels. Set any side branch at belt height."),
            step("Belt_Tunnel", "Branch",
                "Place a Belt Tunnel on top. It keeps one item moving forward and sends one to each available side branch while there is enough."),
            step("Sorting_Tunnel", "Sort",
                "Crouch and press F with an item to sample one side. Use F for filters and sharing. Neighbouring tunnels over parallel belts can work together.")),

        lesson("spring", "Aim a weighted ejector", Section.SUPPLY, Scene.TRAVEL,
            "launch jump arc spring weighted ejector catapult landing depot storage height destination throw",
            "Hold a Wrench to see the arc. Make sure cargo clears the ceiling and any wall on its way.",
            step("Depot", "Landing",
                "Crouch and try to place an ejector at the landing point first. Mark a Depot or another receiver. Keep the launch position in line."),
            step("Weighted_Ejector", "Launch",
                "Place the Weighted Ejector facing the landing within 32 blocks. Power the side shaft and feed the spring from above or behind."),
            step("Shaft", "Reload",
                "Keep the axle turning to reset the spring. Crouch and press F empty-handed to recover cargo, or adjust the empty spring.")),

        lesson("vaults", "Expand a vault", Section.SUPPLY, Scene.BELT,
            "item vault stock storage capacity row layer sections bulk width stack",
            "Stand at the square end with enough matching vault sections. Crouch to add only one.",
            step("Item_Vault", "Storage",
                "Each section holds 20 slots. Start with a line of up to three. A two by two end allows six in length. A three by three end allows nine."),
            step("Funnel", "Transfer",
                "Feed the end with a Funnel and a belt. A connected vault shares its available space. Each section keeps its own cargo when moved."),
            step("Threshold_Switch", "Measure",
                "Point a Threshold Switch at a vault section. Use F to choose when a loading line should start or stop.")),

        lesson("sensing", "Read a supply", Section.SIGNAL, Scene.PULSE,
            "observer filter watch sample threshold switch limit percent capacity level sensor lamp",
            "A Threshold Switch keeps its last output between its lower and upper limits.",
            step("Smart_Observer", "Watch",
                "Aim a Smart Observer at a neighbour. Press F with a sample to listen for that item, or with an empty hand to clear it."),
            step("Threshold_Switch", "Limits",
                "Attach a Threshold Switch to storage. By default the signal starts at 75% and ends at 25%. Press F to change the limits and units."),
            step("Indicator_Lamp", "Show",
                "Set an Indicator Lamp at the output. Fill the store, then drain it below halfway. The lamp stays lit until the low mark.")),

        lesson("parcel", "Packing and forwarding", Section.SUPPLY, Scene.BELT,
            "freight postbox shipping redirect address",
            "If packages stall, leave the output clear and check for a signal.",
            step("Address_Tag", "Address",
                "Right-click for 1 to 16 or crouch and right-click to name a tag. Press F on a Postbox to set it. Receivers can use * to match any text."),
            step("Packager", "Pack",
                "Put stock behind the Packager. Apply a tag. Press F to pack once or hold a signal for repeat shipments."),
            step("Repackager", "Forward",
                "Receive a parcel at a Repackager. Use a tag to send it on sealed. Crouch and press F empty-handed to restore unpacking.")),

        lesson("post", "Deliver a parcel", Section.SUPPLY, Scene.BELT,
            "packager address postbox sealed package parcel",
            "Stay within 64 blocks. A powered Postbox pauses deliveries.",
            step("Postbox", "Receive",
                "Press F with the matching Address Tag on a Postbox. Place storage in front to catch arriving packages."),
            step("Delivery_Port", "Send",
                "Supply a Delivery Port from behind, or press F with a sealed package. A tag on the port limits which address it will accept."),
            step("Parcel_Filter", "Sort",
                "Before the port, place a Parcel Filter with its front toward the port. Press F to allow or deny one address.")),

        lesson("pump", "Pump pressure", Section.SUPPLY, Scene.PIPE,
            "water liquid flow pump direction network",
            "A slow pump limits the line. Keep every arrow facing downstream.",
            step("Mechanical_Pump", "Pump",
                "Set the pump between a source and an empty tank. Mesh a small Cogwheel beside it on a parallel axle."),
            step("Glass_Fluid_Pipe", "Pipe",
                "Align the Glass Fluid Pipe with the outlet. Wrench the pump if its arrow points toward the source."),
            step("Fluid_Tank", "Reach",
                "Check the far tank with the Probe. Keep storage or the next driven pump within 16 blocks.")),

        lesson("valves", "Stop and filter a line", Section.SUPPLY, Scene.PIPE,
            "valve stop reverse wrench sample card steam oil water lava industrial filter pump head",
            "The valve holds its last setting when stopped. Let the wheel reach the other end to change the flow.",
            step("Fluid_Valve", "Valve",
                "Fit the valve across a pumped pipe. Positive rotation opens it and reverse closes it. At 16 RPM a full stroke takes one second."),
            step("Filtered_Fluid_Pipe", "Filter",
                "Press F with a filled container or a filter listing containers. Wrench the middle to clear the sample and choose another liquid."),
            step("Industrial_Filter", "Refinery",
                "For oil products or steam fit an Industrial Filter. Wrench its centre to choose a fluid. Wrench either end to cut or rejoin it.")),

        lesson("pour", "A bottling line", Section.SUPPLY, Scene.PIPE,
            "bottle fill bucket cauldron pour drain grate spout transfer honey drink spray",
            "Pump unwanted liquid out first. A cauldron holds a single liquid, up to 1,000 mB.",
            step("Spout", "Spout",
                "Put a Spout one or two blocks over a Depot or a Belt. Feed it from a pipe and bring empty containers under the nozzle."),
            step("Cauldron", "Pot",
                "Try a Copper Cauldron instead of a Depot. Each pour adds 250 mB. Four measures fill the cauldron."),
            step("Item_Drain", "Drain",
                "Use the grate with a filled container to empty it. Crouch and use to set the container down. Pump the liquid out again.")),

        lesson("hive", "From hive to jar", Section.PRODUCTION, Scene.FARM,
            "honey bee hive flowers pollinate apiary bottle apple fruit spout funnel",
            "Keep the area loaded. Empty the Apiary to start the next batch.",
            step("Apiary", "Hive",
                "Set a flower within two blocks of the Apiary, at most one level higher or lower. Wait 30 seconds for 250 mB of honey."),
            step("Honey_Bottle", "Bottle",
                "Use an empty bottle on the Apiary. Drink the honey, empty the bottle at an Item Drain or pump from the Apiary directly."),
            step("Honeyed_Apple", "Glaze",
                "Pump honey to a Spout above a Depot. Set down an apple and wait for a 100 mB glaze. Hold right-click to eat it.")),

        lesson("bakery", "Orchard bakery", Section.PRODUCTION, Scene.HEAT,
            "fruit berries apple dough roll bake pie tart grain stove smoking food oven",
            "Bake in smoky air or at a Chef’s Stove. A stream through lava is too hot for pastry.",
            step("Raw_Roll", "Roll",
                "At the Cooking Station put Grain Mix together with dough for two raw rolls. Bake them for your lunch."),
            step("Filled_Tart", "Pastry",
                "Prepare a tart at the Cooking Station with one Grain Mix, one apple and three red berries. Set it on a Depot."),
            step("Orchard_Tart", "Bake",
                "Aim a powered Fan through an Ember Screen at the Depot. Wait for the crust to brown. Pack the tart with a roll and stew for two lunches.")),

        lesson("sweets", "A chocolate kitchen", Section.PRODUCTION, Scene.HEAT,
            "cocoa barley spiral nibs chocolate bar milk honey sweet nib heated basin compact hot drink bottle",
            "A heated Mixer can melt a Chocolate Bar back into 250 mB of liquid chocolate.",
            step("Spiral_Nibs", "Nibs",
                "Put two Spiral Nibs in a Basin. Supply 250 mB of honey and 750 mB of milk. Run a heated Mixer overhead to make 1,000 mB of chocolate."),
            step("Chocolate_Bar", "Bar",
                "Pipe the liquid into a Basin under a Press. Compact 250 mB into one Chocolate Bar, then collect it from the Basin."),
            step("Hot_Chocolate", "Drink",
                "For a drink, send 250 mB to a Spout above a bottle instead. Drink the Hot Chocolate to restore stamina.")),

        lesson("whistles", "Tune a steam whistle", Section.POWER, Scene.PIPE,
            "boiler level gauge whistle extension brass pipe register pitch heat note",
            "Try passive heat for a whistle. A whistle needs heat even when the boiler has no water.",
            step("Boiler_Gauge", "Dial",
                "Fit the gauge to a heated tank. Wrench it to select pressure, water or heat. The front sends that reading as a signal."),
            step("Steam_Whistle", "Whistle",
                "Fit a Steam Whistle to the side or top and power it with a signal. Use to change register. Wrench the base to step through thirteen notes."),
            step("Whistle_Extension", "Length",
                "Add up to six extensions to the mouth. Each full tube lowers the top note by two semitones. Wrench the last one to halve its length.")),

        lesson("hose", "Lower a hose", Section.SUPPLY, Scene.HOIST,
            "pool fill drain lava hose water depth",
            "In Basin mode use an enclosed pool. Check the tip and flow.",
            step("Hose_Pulley", "Pulley",
                "Allow space below the hose. Put a shaft on one side and the fluid pipe on the other."),
            step("Gearshift", "Depth",
                "A positive speed lowers the hose and a negative one raises it. Stop at the depth you want."),
            step("Mechanical_Pump", "Transfer",
                "Wrench the hose to Basin mode. Pump away to drain connected sources at or above the tip. Reverse to fill from below.")),

        lesson("orders", "Multi-item orders", Section.SUPPLY, Scene.BELT,
            "stock sales shopping list packages",
            "Set a delivery address with a tag before ordering.",
            step("Stock_Link", "Stock",
                "Mount a Stock Link on any Packager face. F opens the ledger. Hold a Link, Requester or Gauge and press F to copy its network."),
            step("Shopping_List", "List",
                "At a Factory Gauge or Sale Table add up to nine lines and choose Copy. Right-click the list to check the quantities."),
            step("Stock_Requester", "Request",
                "Wrench a Stock Requester to match the network. Press F with the list to set the order. Empty F or a pulse sends it once.")),

        lesson("trade", "Price a bundle", Section.SUPPLY, Scene.BELT,
            "shopping list stock market shop sale trading buyer",
            "Choose a total price for the bundle. Leave room to take payment.",
            step("Factory_Gauge", "Stock",
                "Choose Rear for local top-ups, Network to count linked stock, or Recipe to request ingredients for a product."),
            step("Shopping_List", "Copy",
                "Make a list of the goods at the gauge or shop. Choose Copy. Right-click the written list to review it."),
            step("Sale_Table", "Shop",
                "Stock a Sale Table from behind. Read the list as a bundle. Set its price and open. Buyers can select payment and Buy.")),

        lesson("chain", "Chain deliveries", Section.SUPPLY, Scene.BELT,
            "spool station shipping overhead",
            "Each wheel has 20 hooks. A station holds 18 parcels. Use one spool per 2.5 blocks, rounded up.",
            step("Chain_Conveyor", "Wheels",
                "Run up to four lines per wheel, 2.5 to 32 blocks each. Climb up to 45°. Shaft power travels both ways."),
            step("Chain_Spool", "Join",
                "Right-click one wheel with a Chain Spool, then the other. Send both ways. Right-click a moving strand with a wrench to ride. Crouch to drop."),
            step("Chain_Station", "Stations",
                "Mount under a wheel or use a spool on a wheel then a station within 5 of its line. Wrench for Send or Both.")),

        lesson("gantry", "Build a moving workshop", Section.MOTION, Scene.TRAVEL,
            "travel gantry shaft mobile carriage glue",
            "A powered signal brakes the track. Clear the entire path.",
            step("Gantry_Shaft", "Track",
                "Lay six Gantry Shafts end to end. Leave one end for the power shaft. Keep the track stopped during assembly."),
            step("Work_Carriage", "Wheels",
                "Set a Work Carriage on the first section with the wheels against it. Mount a Mobile Chest on the red pads."),
            step("Mobile_Drill", "Head",
                "Mount the drill on the front of the chest facing along the track. Power the line. Wrench a shaft to reverse.")),

        lesson("garden", "Harvest a strip", Section.MOTION, Scene.FARM,
            "crop seeds planting moving deployer trees",
            "Feed the chest first. Leave space for the harvest and logs.",
            step("Mobile_Chest", "Supplies",
                "Fit a Mobile Chest on a Work Carriage. Press F with seeds to stow them. A teal latch means it holds cargo."),
            step("Mobile_Harvester", "Harvest",
                "Aim the comb down at ripe crops beside the track. Run the carriage along the row. It harvests and replants as it goes."),
            step("Mobile_Deployer", "Replant",
                "Aim the jaws down at empty tilled soil. Press F with a seed to select Plant and lock the sample. Stock the matching seed.")),

        lesson("tend", "Tend a moving farm", Section.MOTION, Scene.FARM,
            "mobile deployer water fertilize saw replant trees pruning supply",
            "Empty F changes a head's mode. Crouch + F sets jaw reach to one or two.",
            step("Mobile_Tank", "Water",
                "Fit a Mobile Tank to the workshop. Press F with a water canister to fill it. Budget 250 mB for each watering."),
            step("Mobile_Deployer", "Tend",
                "Aim the jaws down. Choose Water. For Fertilize, use a Field Dressing as a sample and stock more in the chest."),
            step("Mobile_Saw", "Wood",
                "Point the Saw at a living trunk. Stock matching saplings for replanting or select Prune to trim leaves.")),

        lesson("road", "Plough and pave", Section.MOTION, Scene.TRAVEL,
            "roller plow road level mobile paving",
            "Empty F cycles modes. Wrench a tool to turn its working face.",
            step("Mobile_Plough", "Plough",
                "Point the Plough along the route. Cultivate tills exposed soil below it. Sweep clears brush. Strip cuts natural soil ahead."),
            step("Mobile_Chest", "Load",
                "Store plain blocks in the Mobile Chest. Press F with one on the Roller to select it. Repeat to clear that sample."),
            step("Mobile_Roller", "Roller",
                "Point the Roller down. Pave covers natural ground. Fill gaps spans dry holes up to four deep. Level also cuts raised terrain.")),

        lesson("dock", "Transfer at a dock", Section.MOTION, Scene.TRAVEL,
            "portable interface socket sleeve fluid tank",
            "Both sockets must face across exactly one empty block.",
            step("Portable_Item_Interface", "Socket pair",
                "Fit an item socket on a carriage and another at a stop facing it. Put a chest behind the fixed one."),
            step("Mobile_Chest", "Cargo",
                "Load the moving chest with F. Wrench it to choose loading or unloading. Run the carriage and watch both sleeves meet."),
            step("Portable_Fluid_Interface", "Water",
                "Use a pair of fluid sockets with tanks instead of chests for liquid. A signal on the fixed socket reverses the transfer.")),

        lesson("bond", "Move a glued build", Section.MOTION, Scene.TRAVEL,
            "assembly glue chassis support disassemble",
            "Keep the glue selection clear of the track and the ground.",
            step("Cabin_Glue", "Join",
                "Right-click opposite corners of a touching group with Assembly Glue. Click the first block again to cancel."),
            step("Linear_Chassis", "Mount",
                "Fasten the joined body to a chassis on a stopped carriage. Check all corners of its route, including the way back."),
            step("Gantry_Carriage", "Release",
                "Drive one short run. Once stopped, crouch and right-click the group with the glue to release the joins.")),

        lesson("piston", "Extend and retract", Section.MOTION, Scene.TRAVEL,
            "mechanical piston poles sticky motion control",
            "Check the back of the piston for spare poles and clearance.",
            step("Extension_Pole", "Poles",
                "Run Extension Poles in a straight line behind the blue end. Keep the path in front open."),
            step("Mechanical_Piston", "Drive",
                "Put a loose load against the red end. Drive the side axle. Right-click the body with the Wrench to reverse."),
            step("Sticky_Mechanical_Piston", "Return",
                "Use the sticky version to bring a glued load back. It can carry a Mobile Chest or Mobile Tank.")),

        lesson("rope", "Hoist a platform", Section.MOTION, Scene.HOIST,
            "rope pulley stop control",
            "Allow space for the hook, the whole load and its return.",
            step("Rope_Pulley", "Anchor",
                "Mount a Rope Pulley over the centre of your work area. Connect a shaft to either side."),
            step("Cabin_Glue", "Platform",
                "Glue the platform. Lower the free hook to the load, chassis or Mobile Chest. Keep the walls outside the glued area."),
            step("Gearshift", "Stop",
                "Reverse the drive to lift. Wrench the rope to set a stop. Crouch and wrench the rope to leave the load behind once.")),

        lesson("pause", "Hold or release a load", Section.MOTION, Scene.HOIST,
            "motion control stop pulley piston gantry pause panel",
            "Pause before releasing a load. Check the supports under it.",
            step("Motion_Control", "Hold",
                "Fit a Motion Control to a drive or an attached load. Press F or use the Wrench on the panel to pause or resume."),
            step("Gantry_Carriage", "Gantry",
                "Put the panel on a Gantry Shaft to stop the whole track. Attach it to a carriage to stop just that load."),
            step("Rope_Pulley", "Release",
                "Pause a pulley or piston at its drive panel. Crouch and wrench that panel to remove the rope or arm without hauling the load back.")),

        lesson("lift", "Call an elevator", Section.MOTION, Scene.HOIST,
            "ride brake deck floor cabin controls",
            "Put contacts at foot height just outside the car, on its centre line.",
            step("Elevator_Pulley", "Top drive",
                "Set the pulley above the centre of the shaft. Leave three clear blocks above the highest stop. Power either axle end."),
            step("Elevator_Controls", "Deck",
                "Place Controls under the pulley. Surround them with Elevator Platforms or a solid floor joined with Assembly Glue."),
            step("Elevator_Contact", "Call",
                "Fit contacts at two floors. Press F at a contact to call. On board, crouch and press F to choose a floor, then press F to ride.")),

        lesson("bearing", "Turn a build", Section.MOTION, Scene.GEARS,
            "rotate mechanical bearing turntable clock hands",
            "Glue a Mobile Drill and Mobile Chest to the arm to work before each quarter turn. Crouch and press F to hold or resume.",
            step("Mechanical_Bearing", "Bearing",
                "Aim the spindle in any direction. Drive the back. Glue a build to the front and press F to attach it."),
            step("Radial_Chassis", "Turn",
                "Wrench the bearing to choose a fixed turn or continuous motion. For a clock, stack two Radial Chassis on a Clockwork Bearing."),
            step("Clockwork_Bearing", "Clock",
                "Point the hands up on a wall or north on a flat dial. Build one hand per layer. Press F to attach. Wrench for dial settings.")),

        lesson("ride", "Ride a turntable", Section.MOTION, Scene.GEARS,
            "turntable display orbit spin rider",
            "Keep the rim clear. Crouch to stand still while the table turns.",
            step("Turntable", "Deck",
                "Fit a Turntable to a slow drive from below. Stand off centre to ride around it. Step off before changing the setting."),
            step("Cogwheel", "Side gear",
                "With little room below, mesh a small Cogwheel with the deck instead. Keep the shafts parallel."),
            step("Shaft", "Display",
                "Stop the shaft. Press F on the Turntable with an item to display it. Wrench to select orbit or centre and restart.")),

        lesson("sequence", "Program a movement", Section.MOTION, Scene.PULSE,
            "sequenced gearshift pulse delay blocks",
            "A wait step needs another pulse. Check the active step with the Probe.",
            step("Sequenced_Gearshift", "Program",
                "Connect the input end of a Sequenced Gearshift to a drive. Press F to set a short sequence."),
            step("Mechanical_Piston", "Travel",
                "For a piston, start with travel by blocks. Add a delay and a return. For a rotating build use degrees instead."),
            step("Pulse_Repeater", "Trigger",
                "Feed a pulse into the control. Watch one complete cycle before adding another step or a wait.")),

        lesson("wagon", "Your first railway", Section.RAIL, Scene.TRAIN,
            "cargo rail tracks switch brake stop",
            "Check the wagon line, stop storage and any active brake signal.",
            step("Rail", "Track",
                "Join straight rails end to end. Leave room above the track and beside the stops for cargo."),
            step("Rail_Stop", "Stops",
                "Fit a stop with storage beside or below it. Press F on the empty stop to set loading or unloading. Wrench to set the line."),
            step("Cargo_Wagon", "Wagon",
                "Use a Cargo Wagon on the track. Crouch as you place it to park. Use an empty hand on the wagon to brake or resume.")),

        lesson("freeform", "Lay a sweeping curve", Section.RAIL, Scene.TRAIN,
            "track rail bend flexible freeform diagonal bridge ramp preview",
            "Use matching rails. Crouch and press F to cancel a selection.",
            step("Rail", "Start",
                "Place a straight rail. Walk eight blocks along it and three to the side. Place a parallel rail facing the same way."),
            step("Standard_Rail", "Preview",
                "Hold straight rails of that gauge. Press F on the first rail and aim at the second. Check the curve and clear any obstacles."),
            step("Wide_Rail", "Build",
                "Press F on the second rail to build. For an open end, select the first rail and right-click a clear spot on the ground.")),

        lesson("drawbar", "Couple parked cars", Section.RAIL, Scene.TRAIN,
            "coupler drawbar hook adjacent link join split",
            "For a long coach, glue one deck across two bogies. No drawbar is needed under the deck.",
            step("Cargo_Wagon", "Park",
                "Park on one level straight within five rails, centre to centre. A short bogie uses one rail and a long one uses three."),
            step("Train_Bogie", "Hook",
                "Crouch and right-click a parked car with the wrench. The other car rolls up until the hooks meet. Both keep their size."),
            step("Rail", "Split",
                "Stop and get off. Crouch and right-click the drawbar with the wrench. The two parked cars can now travel separately.")),

        lesson("drive_train", "Driver and passenger", Section.RAIL, Scene.TRAIN,
            "train controls seat ride manual",
            "Use the switches standing up. A seat is optional.",
            step("Train_Controls", "Driver",
                "Fit Train Controls on a parked wagon or glue them to the deck. Aim and press F. Green goes ahead, red reverses and gold brakes."),
            step("Seat", "Passenger",
                "Fit a Seat to a wagon or glue it to the deck. Aim at an empty Seat and press F, even in motion. Crouch to leave."),
            step("Rail_Signal", "Signals",
                "Green and amber let you pass. Red stops the train. Hold crouch and press F on red or green for speed. Press F on white to sound the horn.")),

        lesson("dispatch", "Scheduled trains", Section.RAIL, Scene.TRAIN,
            "rail timetable signal routes dispatch",
            "Name stops distinctly and leave one clear section ahead.",
            step("Rail_Stop", "Names",
                "Use a Rail Timetable on two empty stops to name them. Crouch to rename a stop with a train already there."),
            step("Rail_Timetable", "Route",
                "Use the timetable on a stationary train. Set the destination order and waits. Check the return path before departure."),
            step("Rail_Signal", "Sections",
                "Point the signal arrow along the route and the lamps toward arriving trains. Press F on an empty signal to hold or release.")),

        lesson("cart", "Build a custom car", Section.RAIL, Scene.TRAIN,
            "bogie bogey assembler cart coupling",
            "Stop first. Check the overhang on both sides of every corner.",
            step("Train_Bogie", "Bogie",
                "Match the rail width. Hold a bogie and crouch + F on the rail to park. Leave one clear rail at both ends of a long bogie."),
            step("Cabin_Glue", "Body",
                "Glue the deck together. Use glue on the rail under a bogie to lift it. The deck holds the bogies together across the gap."),
            step("Cart_Assembler", "Cart",
                "Use a Cart Assembler as straight track. Park a cart there and glue a body above. Use an empty hand or pulse to assemble and go.")),

        lesson("work_train", "Work from a train", Section.RAIL, Scene.TRAIN,
            "train mounted machine mining drill saw harvester plough roller deployer chest",
            "Use the Probe on the rail to check the load. Stop before you take the assembly apart.",
            step("Mobile_Chest", "Load",
                "Park a bogie on level track. Place a Mobile Chest above it. Put a Mobile Drill on the front and wrench the bit forward."),
            step("Mobile_Drill", "Attach",
                "Glue the chest and tool together. Use glue on the rail to lift them. Press F on the rail with an empty hand to start."),
            step("Mobile_Harvester", "Harvest",
                "For crops, fit a Mobile Harvester facing a ripe row beside the line. Leave space in a Mobile Chest for the harvest.")),

        lesson("train_dock", "Unload a train", Section.RAIL, Scene.TRAIN,
            "train automatic dock liquid tank portable interface unload cargo",
            "Align both ports at the same height on a straight, level section of track.",
            step("Portable_Item_Interface", "Items",
                "Glue a square socket and a Mobile Chest to your train. Aim the socket out to one side. Place a second socket facing it."),
            step("Mobile_Chest", "Unload",
                "Leave one air block between sockets. Place a chest behind the fixed one. The train pauses while items transfer."),
            step("Portable_Fluid_Interface", "Fluid",
                "For liquids, use two round sockets, a Mobile Tank on the train and a tank behind the fixed socket. Wrench the tank for loading.")),

        lesson("wrench", "Extend and adjust shafts", Section.POWER, Scene.DRIVE,
            "wrench setting pick up rotate turn case casing cover extend reach shaft cog cap",
            "Crouch to place a single shaft. Both bearings on an encased shaft stay connected.",
            step("Shaft", "Extend",
                "Aim a second Shaft at the nearer half of a straight run. Use it to keep laying along the axle, up to 16 blocks away."),
            step("Infinite_Wrench", "Wrench",
                "Left-click a compatible part to turn it. Crouch and left-click to recover it. Use Ability 1 to choose a direction."),
            step("Riveted_Casing", "Cover",
                "Fit a casing to a shaft or cog in place. Right-click a capped end of an encased cog with the Wrench to toggle its shaft socket.")),

        lesson("lens", "See inside a machine", Section.TOOLS, Scene.PRESS,
            "goggles engineer lens polish look inspect hud overlay crouch air speed",
            "Wear the goggles on your head. Crouch to see a second level of detail.",
            step("Polishing_Cloth", "Polish",
                "Put a Cyan Crystal on a Depot. Right-click it with a Polishing Cloth. A Deployer with the cloth can do this too."),
            step("Polished_Lens", "Lenses",
                "Repeat for two Polished Lenses. For loose crystals, hold left-click with the cloth for 1.6 seconds."),
            step("Engineer_Goggles", "Goggles",
                "Make Engineer Goggles and wear them. Look at a powered machine to read its speed and load. Check supplies and progress while it runs.")),

        lesson("paddles", "A larger water wheel", Section.POWER, Scene.DRIVE,
            "water wheel large paddles stream power 4 rpm 512 torque plank wood",
            "Keep the paddles clear. Water must flow past the outer rim. Use planks with F to change the wood.",
            step("Water_Wheel", "Small",
                "First check your flowing stream with a small wheel. The one-block wheel gives 256 SU at 8 RPM by default."),
            step("Large_Water_Wheel", "Large",
                "Combine a wheel with eight planks. Leave a three by three opening and run water across the rim for 512 SU at 4 RPM by default."),
            step("Shaft", "Hub",
                "Bring the shaft out from the centre. Connect more matching wheels along the axle if you need a larger supply.")),

        lesson("speed", "Check the output", Section.POWER, Scene.GEARS,
            "speed gauge quick threshold 32 rpm hand crank gear inspection rotate run stress",
            "Aim the Field Guide at the shaft itself while it runs. A halted or overloaded shaft gives no reading for the goal.",
            step("Large_Cogwheel", "Input",
                "Start with a 16 RPM drive on a Large Cogwheel. Leave room for a small gear one block up and one across."),
            step("Cogwheel", "Output",
                "Fit a small cog on the diagonal. Both axles must be parallel. The small wheel gives 32 RPM in the opposite direction."),
            step("Shaft", "Measure",
                "Extend the small axle with a Shaft and place a Speed Gauge on its end. Check the Shaft while it turns.")),

        lesson("precision", "Assemble a precision drive", Section.PRODUCTION, Scene.PRESS,
            "automation brass sequence drive precision steps pass toothed disc core cogwheel shaft unfinished loop",
            "Leave a gap below each working head. Return an Unfinished Drive to the first hand for another pass.",
            step("Toothed_Disc", "First hand",
                "Start with a Brass Plate. Power a Deployer two blocks over the work and load a Cogwheel with F. Let the hand fit the gear."),
            step("Drive_Core", "Next hand",
                "Send the Toothed Disc to a second Deployer holding a Shaft. The fitted assembly is a Drive Core."),
            step("Precision_Drive", "Press",
                "Press the core. By default you repeat the sequence five times. The last press gives an 80% chance of a Precision Drive or returns one part.")),

        lesson("nozzle", "Spread and gather", Section.PRODUCTION, Scene.HEAT,
            "nozzle radial fan loose gather spread items blast draw suction reverse",
            "Reverse rotation to gather a spill. Crouch to stand your ground in the current.",
            step("Fan", "Airflow",
                "Feed a shaft into the back of a Fan. Test the direction with a few dropped items in front."),
            step("Fan_Nozzle", "Spread",
                "Place a Fan Nozzle directly against the front. Outward airflow now scatters loose items in every direction."),
            step("Gearshift", "Gather",
                "Run the drive through a Gearshift. Give it a signal to reverse the flow and draw loose items together again.")),

        lesson("dive", "Store air for a dive", Section.TOOLS, Scene.HOIST,
            "copper helmet pressure diving boots air capacity backtank recharge oxygen weighted suit",
            "Base tank · " + KineticSettings.current().backtankMinutes() + " min. Fit up to three Capacity Runes to a placed tank for "
                + KineticSettings.current().capacityRuneMinutes() + " min each.",
            step("Copper_Backtank", "Tank",
                "Right-click to set down a Backtank. Drive it from above to store air. Break it to take the charge with you. Left-click to wear it."),
            step("Diving_Helmet", "Helmet",
                "Right-click a turning drive with the helmet for a " + KineticSettings.current().helmetMinutes()
                    + "-minute reserve. Wear the helmet and a filled Backtank to use the tank first."),
            step("Diving_Boots", "Boots",
                "Equip weighted boots to walk along the bottom and jump higher underwater. On a moving belt the boots help you stand still.")),

        lesson("plans", "Print a blueprint", Section.TOOLS, Scene.BUILD,
            "blueprint schematic copy mirror symmetry",
            "A signal pauses printing. Clear obstructions before trying again.",
            step("Blueprint", "Record",
                "Right-click opposite corners of a small build with a Blueprint. Use it again to check the plan."),
            step("Blueprint_Printer", "Preview",
                "Load the Blueprint Printer. Pull missing materials from your bag. Set the offset and turn. Preview, then print."),
            step("Symmetry_Mirror", "Mirror",
                "Pair your own placements with a Symmetry Mirror. Link about an offset block. Supply blocks for each reflected copy.")),

        lesson("copy", "Copy control settings", Section.TOOLS, Scene.BUILD,
            "work clipboard settings tools extension reach",
            "Aim at the same kind of control. Confirm its setting with the Probe.",
            step("Work_Clipboard", "Read",
                "Right-click a configured control with a Work Clipboard. Start with a Timer and note the original interval."),
            step("Timer", "Apply",
                "Crouch and right-click a second Timer with that clipboard. Compare both settings before connecting the second timer."),
            step("Extension_Grip", "Reach",
                "Reach " + KineticSettings.current().gripReach() + " blocks with one grip, " + KineticSettings.current().pairedGripReach()
                    + " with two. Right-click a control or aim at a face with blocks in the next slot.")),

        lesson("land", "Shape a small site", Section.TOOLS, Scene.BUILD,
            "terrain guide brush placement pickup",
            "Preview the outlined volume. Carry enough of the chosen material.",
            step("Terrain_Tool", "Sample",
                "Aim at a block. Left-click to cycle modes. Crouch and left-click to sample the material. Crouch and right-click to change size."),
            step("Building_Guide", "Place",
                "Left-click the Building Guide to choose a shape. Right-click for a preview and repeat within eight seconds to pay and build."),
            step("Pickup_Tool", "Tidy",
                "Select the Pickup Tool. Left-click to set a small radius and right-click near loose drops to gather them.")),

        lesson("toolbox", "Keep supplies close", Section.TOOLS, Scene.BUILD,
            "toolbox refills clipboard note grip remote build",
            "Bring the toolbox within " + KineticSettings.current().toolboxRange() + " blocks for automatic refills.",
            step("Toolbox_Brass", "Toolbox",
                "Wrench to select a drawer. Press F with a stack to store it. Crouch and press F to link that hotbar slot for refills."),
            step("Work_Clipboard", "Notes",
                "Right-click away from controls to write notes. At a Blueprint Printer, copy missing materials. Share to a blank clipboard in the next slot."),
            step("Extension_Grip", "Reach",
                "Right-click a distant Depot to collect. Crouch and right-click to send. For building, put blocks in the next hotbar slot.")),

        lesson("access", "Climb to the rafters", Section.TOOLS, Scene.BUILD,
            "ladder scaffold deck tower bars climbing riveted steel lacquer verdigris",
            "Keep your landing clear. Look at the end of the column to extend it.",
            step("Riveted_Ladder", "Ladder",
                "Make a ladder from a Riveted Casing and an iron bar. Place it against a wall and aim at the upper end with another ladder."),
            step("Riveted_Scaffold", "Scaffold",
                "A Scaffold takes a casing and two iron bars. Stack frames to climb the tower, then step out onto the deck."),
            step("Riveted_Bars", "Railings",
                "Use three iron bars with a casing. Place the new bars along a deck. Add a branch for a corner or junction.")),

        lesson("cladding", "Fit a surface", Section.TOOLS, Scene.BUILD,
            "frame mimic veneer copy surface material bars profile trim recover stone",
            "One full block covers one frame. Crouch and press F with an empty hand to take the material back.",
            step("Cladding_Block", "Frame",
                "Make a frame with brass plate and a Riveted Casing. Place it, hold a solid building block such as Basalt, then press F."),
            step("Cladding_Step", "Tread",
                "Try the same material on a Cladding Step. Its surface changes but you still get a half-height tread."),
            step("Cladding_Panel", "Lining",
                "Fit a thin panel or Cladding Bars the same way. Recover the finish before fitting another material.")),

        lesson("glazing", "Glass and panes", Section.TOOLS, Scene.BUILD,
            "stained clear coloured glass window pane join metal framing wool",
            "Use full glass for a continuous block wall. Make thin panes to connect a window to metal bars.",
            step("Clear_Glass", "Glass",
                "Combine four sand and a White Crystal at the Workbench for eight glass blocks. Lay blocks side by side or stack them. The frame follows the outer edges."),
            step("Stained_Blue_Glass", "Stain",
                "Combine one blue wool block with eight Clear Glass at the Workbench for eight Blue Stained Glass. Try other wool colours too."),
            step("Clear_Pane", "Pane",
                "Cut one glass block into two panes at the Workbench. Run them along a wall. Turn a corner by placing a pane to one side.")),

        lesson("stone", "Stonework", Section.TOOLS, Scene.BUILD,
            "stone rock builders bench fieldstone slab half stairs wall arch brick boss pillar carving",
            "Stack two matching slabs to fill a block. Keep the same cut and rock for both halves.",
            step("Masonry_Stone_Brick", "Brick",
                "Select stone on the building bench and cut Fieldstone Brick. Try brick stairs, half slabs and walls in the same family."),
            step("Masonry_Stone_Pillar", "Pillar",
                "Use pillars to frame an opening. Stack one at each end and leave room to walk between the two supports."),
            step("Masonry_Stone_Boss", "Carving",
                "Finish the lintel with Carved Fieldstone. Mix matching and contrasting cuts from the fourteen stone families.")),

        lesson("roof", "A copper roof", Section.TOOLS, Scene.BUILD,
            "shingle tile wax patina polish copper roof stair slab bright dull fleck green oxidation weathering",
            "Watch exposed copper change over time. A Deployer can also apply wax or polish a surface for you.",
            step("Copperwork_Bright_Shingle", "Shingles",
                "Turn two Copper Plates into four bright roof blocks at the Workbench. Use shingles or tiles. An open top lets the surface slowly turn green."),
            step("Sealing_Wax", "Wax",
                "Make Sealing Wax from a Honey Block and fibre. Right-click a roof block to keep its current colour."),
            step("Polishing_Cloth", "Polish",
                "Right-click with a Polishing Cloth to remove the wax first. Polish again to remove one layer of patina at a time.")),

        lesson("placard", "An item key", Section.SIGNAL, Scene.PULSE,
            "placard trigger indicator lamp pulse item card filter display matcher button",
            "Crouch and press F empty-handed to take the display back.",
            step("Item_Placard", "Placard",
                "Mount a placard on a wall. Hold the item you want to display and press F to leave one as the key."),
            step("Item_Filter", "Filter",
                "Try a set filter as the key instead. Offer a matching item with F to send a short pulse. The key stays on display."),
            step("Indicator_Lamp", "Lamp",
                "Read the pulse with an Indicator Lamp on the other side of the solid support. Try the wrong item, then the right one.")),

        lesson("batches", "Measured batches", Section.SUPPLY, Scene.BELT,
            "filtered funnel insert depot exact size grouped stacks signal pauses settings",
            "Empty-hand F opens settings. Choose Exactly to wait for a whole batch.",
            step("Depot", "Landing",
                "Put a Depot in front of a chest, one block lower. Leave the space above the Depot clear for the funnel."),
            step("Filtered_Funnel", "Sample",
                "Fit the funnel to the chest. Crouch and press F with two Zinc Bars to copy the item and a batch size of two."),
            step("Item_Filter", "Choose",
                "Crouch and press F with a filter card to accept more kinds. Stay crouched and scroll to adjust the count. A signal pauses the funnel.")),
        lesson("deposit", "Pack to chest", Section.SUPPLY, Scene.BELT,
            "deposit storage hotbar hatch one per slot flap crouching",
            "Try a recipe ingredient as a filter before unloading your pack.",
            step("Item_Hatch", "Fit",
                "Place a hatch against a chest. Approach from the free side and press F with a stack to send it through."),
            step("Item_Filter", "Rule",
                "Use a prepared filter card on the hatch. A bar on the allow list can pass. A different metal stays with you."),
            step("Zinc_Bar", "Unload",
                "Crouch and press F with an empty hand to deposit matching items from your pack. Your hotbar stays as it was.")),
        lesson("pinning", "A recipe wall", Section.TOOLS, Scene.BUILD,
            "crafting plan pin recipe wall sheet bookmark supplies stairs",
            "Use a Work Clipboard on the plan to change its recipe.",
            step("Crafting_Plan", "Pin",
                "Hang a sheet on the wall. Press F, search for Riveted Stairs, choose the result and press Pin."),
            step("Riveted_Casing", "Supplies",
                "Look at the sheet to check your supplies. One batch needs three Riveted Casings. Keep them in your bag."),
            step("Riveted_Stairs", "Make",
                "Press F once for four stairs. Crouch and press F for a stack. Group four or nine sheets into a square with a recipe on each.")),
        lesson("shelves", "Sharing drawings", Section.TOOLS, Scene.BUILD,
            "drafting table archive file pages shelf blueprint private shared export import copy duplicate",
            "Copy duplicates a carried drawing. Both Copy and Import use one blank Blueprint.",
            step("Drafting_Table", "Files",
                "Carry a saved Blueprint and press F at a Drafting Table. Choose your drawing and a file on your personal shelf."),
            step("Blueprint", "Export",
                "Export stores the drawing in that file. Use the page buttons to browse more than ten files. A shared shelf is read-only."),
            step("Blueprint_Printer", "Import",
                "Choose a saved file. Import it onto a blank Blueprint, then take the new scroll to a printer to check the supplies.")),
        lesson("outlets", "Basin outlets", Section.PRODUCTION, Scene.PIPE,
            "basin spout automatic hold route wrench product filter sorting liquid water soaked sponge smoke",
            "Wrench the top to hold the contents. Repeat the same choice to return to automatic routing.",
            step("Basin", "Cascade",
                "Put the next Basin beside the first and one block lower. Keep the space above it clear. Wrench the side of the upper bowl to aim its spout."),
            step("Item_Filter", "Product",
                "Crouch and press F with an item, a liquid sample or a card to choose which recipes can finish. Crouch and press F empty-handed to clear the rule."),
            step("Basin_Sponge", "Dry out",
                "A Basin Sponge destroys all liquid in the bowl and leaves the items. Pump out anything worth saving first. Smoke the Soaked Sponge to reuse it.")),
        lesson("fittings", "Fitting pipes", Section.SUPPLY, Scene.PIPE,
            "mechanical fluid pipe fitting wrench covered sight glass branch brace encased casing open end",
            "Use the wrench with primary attack to take a fitting off the pipe.",
            step("Fluid_Pipe", "Open end",
                "Connect a pipe to a pump. On a pipe with only one connection, wrench the opposite end to work with a world source. Wrench it again to close."),
            step("Glass_Fluid_Pipe", "Sight glass",
                "Use primary attack with a wrench on a straight run to add a window. Wrench one end to close it. Keep a plain pipe at each bend."),
            step("Encased_Fluid_Pipe", "Branches",
                "Fit a casing over a joint to keep its present branches. Wrench individual faces to reconnect or isolate them. A brace holds a pipe straight.")),
        lesson("screens", "Treating a stream", Section.PRODUCTION, Scene.HEAT,
            "fan air smelt smoke wash cloth ore flour water dough zinc grit mist kiln screen",
            "Put the screen between the blowing Fan and the Depot. Keep the path clear.",
            step("Mist_Screen", "Wash",
                "Set flour on the Depot in a stream that passes through a Mist Screen. The water turns the flour into dough."),
            step("Ember_Screen", "Bake",
                "Replace the screen with an Ember Screen and set down a Raw Roll. Take the Grain Roll off the Depot after baking."),
            step("Kiln_Screen", "Smelt",
                "Use a Kiln Screen for Zinc Grit. The hot stream makes a Zinc Bar and destroys items it cannot smelt. Keep unrelated goods away.")),
        lesson("haunting", "A cold flame", Section.PRODUCTION, Scene.HEAT,
            "veil brazier haunt convert workshop bell light spawning grounds cage charcoal void essence",
            "A placed bell scans ten blocks. Carry the bell for a three-block watch.",
            step("Ember_Cage", "Light",
                "Set an Ember Cage in the air from a Fan. Press F with Charcoal for smoke or Void Essence for a haunting flame. Press F empty-handed to put it out."),
            step("Veil_Brazier", "Haunt",
                "A Veil Brazier also gives the stream a cold flame. Leave a Workshop Bell on the Depot beyond it. Collect the Veil Bell."),
            step("Veil_Bell", "Ring",
                "Place and ring the Veil Bell to mark dim spawning grounds. Check the floor around each mark. The bell recharges in 3.25 seconds.")),
        lesson("junctions", "Choosing a route", Section.RAIL, Scene.TRAIN,
            "rail switch points crossing curves line bend fork branch standard wide compact left right",
            "Leave two matching plain rails on each side of a sweeping Standard or Wide bend.",
            step("Curved_Rail", "Bend",
                "Turn a Curved Rail to meet both tracks at a right angle. Use the same gauge on both sides."),
            step("Switch_Rail", "Branch",
                "Crouch and press F on a free switch to choose left or right. Press F to throw it. A signal or a matching line also selects the branch."),
            step("Crossing_Rail", "Cross",
                "Run two tracks through the crossing at one level. Trains run straight. Crouch and press F empty-handed to allow turns. Only one train can enter.")),
        lesson("grades", "Climb and brake", Section.RAIL, Scene.TRAIN,
            "standard wide compact freight rail ramp arrow direction uphill power speed controller strength",
            "With inputs at both ends, the Controller Rails between them blend the two strengths.",
            step("Ramp_Rail", "Grade",
                "Place the ramp at the lower level with its brass arrows pointing uphill. Continue the track one block higher. Trains can return downhill."),
            step("Powered_Rail", "Brake",
                "An unpowered rail of this kind holds a wagon. Send power to boost it. On an empty Powered Rail, press F to switch manual power."),
            step("Controller_Rail", "Speed",
                "A signal from 0 to 15 sets speed along a run of Controller Rails. Wrench one to reverse its arrows. By default, an input reaches eight rails each way.")),
        lesson("lineside", "Trackside posts", Section.RAIL, Scene.TRAIN,
            "rail trackside detector signal station post turn curve crossing ramp occupancy freight item filter canister",
            "Hold the post and press F on a free rail. Place it within 16 blocks. Each post needs its own rail.",
            step("Station_Post", "Station",
                "Select a plain rail, bend, crossing or ramp. Place the post beside the line and use a Rail Timetable on it to name the stop."),
            step("Signal_Post", "Signal",
                "Press F at the signal to hold or release a train. Crouch and press F to change mode. Crouch and wrench for a red output on the right."),
            step("Detector_Post", "Freight",
                "Press F with an item, filled canister or filter card. The post sends a signal when a train with matching freight reaches its linked rail.")),
        lesson("sections", "Protect a junction", Section.RAIL, Scene.TRAIN,
            "signal standard wide compact block chain one way exit free amber red section stop switch",
            "Red holds the train. Amber allows travel toward a stop, signal or track end.",
            step("Rail_Signal", "Block",
                "Face an arrow along the route. Place a second signal beyond the junction. The first protects the track between them. Power holds a signal red."),
            step("Standard_Rail_Signal", "Chain",
                "Crouch and press F to choose chain mode on the entry signal. It checks the exit as well. Keep an ordinary block signal after the junction."),
            step("Wide_Rail_Signal", "One way",
                "Cycle again for one-way mode or one-way chain. A train cannot pass against that arrow. Provide a second route for its return.")),
        lesson("bogies", "Fit the wheelbase", Section.RAIL, Scene.TRAIN,
            "standard wide long train bogie rail train casing compact gauge stop carriage frame park length",
            "Press F with a matching bogie to depart. Crouch and press F to park it.",
            step("Train_Casing", "Short",
                "Use a Train Casing on an empty Rail Stop or Cart Assembler. It fits a parked short bogie in that track gauge. One short bogie uses one rail."),
            step("Standard_Long_Bogie", "Long",
                "Lay three level Standard Freight Rails in line. Aim the Standard Long Bogie at the middle rail. The two ends must be free."),
            step("Wide_Long_Bogie", "Match",
                "Switch to Wide Freight Rail and a Wide Long Bogie. Allow room at both ends and beside the track before you add the deck.")),
        lesson("trainkits", "Box a bogie", Section.PRODUCTION, Scene.PRESS,
            "unfinished train casing assembly line train bogie brass plate press saw water cooler spout",
            "Check the next operation on the workpiece if the line stops.",
            step("Riveted_Casing", "Fit",
                "Put a Riveted Casing on the line. Use a Deployer to fit a Train Bogie and another to add a Brass Plate."),
            step("Unfinished_Train_Casing", "Cool",
                "Run the workpiece under a Press. Cool it under a Spout with 250 mB of water. Both machines go two blocks above the line."),
            step("Train_Casing", "Trim",
                "Feed the cooled workpiece to a Mechanical Saw. Use the finished Train Casing at an empty stop to fit the bogie to the track gauge.")),
        lesson("carttypes", "Working carts", Section.RAIL, Scene.TRAIN,
            "workshop cart assembler chest furnace charcoal fuel station slot cargo pack up",
            "Crouch and left-click the rail with a wrench to pack a parked cart. Uncouple it first.",
            step("Workshop_Cart", "Carry",
                "Park a Workshop Cart on a Cart Assembler. Glue the deck above it. Use the rail empty-handed. At the receiving assembler, the build sets down."),
            step("Chest_Cart", "Supply",
                "Press F with supplies to fill the cart for onboard tools. It holds 27 stacks. Crouch and press F to load the separate station slot."),
            step("Furnace_Cart", "Fuel",
                "Use burnable freight for the train. One Charcoal gives 512 blocks of boost by default. An empty Furnace Cart can draw fuel from onboard chests.")),
        lesson("freighteye", "Detect a load", Section.RAIL, Scene.TRAIN,
            "wide standard compact detector rail sensor train filter liquid freight carriage load signal",
            "Set the detector while the rail is free. Press F empty-handed to clear or change its mode.",
            step("Detector_Rail", "Occupancy",
                "A Detector Rail can signal when a wagon passes. Use an empty hand to switch between any wagon and a loaded one."),
            step("Item_Filter", "Match",
                "Press F with an item or prepared card on a free Detector Rail. A match anywhere on the train counts, even if that car is behind the detector."),
            step("Mobile_Tank", "Liquid",
                "Use a filled canister to select a liquid. Send a train carrying that liquid past the detector and check the signal.")),
        lesson("roofing", "Frame a lift", Section.MOTION, Scene.HOIST,
            "elevator controls platform cabin floor post girder anchor roof cable extra pulley",
            "For extra cables, add anchors to the roof with pulleys at the same height. The slowest sets the pace.",
            step("Elevator_Post", "Corner",
                "Surround the controls with eight platforms. Stack two posts on a corner panel. Keep the two spaces directly over the controls clear."),
            step("Elevator_Girder", "Roof",
                "Cap the posts with a girder. Extend the roof one block toward the centre along the edge. Leave the centre for an anchor."),
            step("Elevator_Anchor", "Anchor",
                "Place the anchor three blocks above the controls. Join the stopped cabin with Assembly Glue at the controls. Keep the cable clear to the pulley.")),
        lesson("landings", "Lift landings", Section.MOTION, Scene.HOIST,
            "elevator contact level floor lamp indicator gate doors opening sides rail timetable",
            "Use a Rail Timetable on a contact to name its floor, enter a short code and select the opening sides.",
            step("Elevator_Contact", "Call",
                "Put a contact just outside the cabin, in line with the controls and one block above the floor panels. Press F or send a signal to call the lift."),
            step("Elevator_Indicator", "Direction",
                "Stack an indicator directly on the contact. It shows which way the car travels. When the car docks, the front sends a full signal."),
            step("Elevator_Gate", "Doors",
                "Put a gate on an edge panel in line with the controls. Add a second gate just outside on the landing. Only the gate on the panel travels.")),
        lesson("gripping", "Carry and release", Section.MOTION, Scene.TRAVEL,
            "adhesive block frame sticker green toggle contact pair pulse invert signal moving builds",
            "A gripping Sticker on a fixed block can hold the load in place. Release it before moving.",
            step("Adhesive_Block", "Bind",
                "Put an Adhesive Block on a moving frame. It joins the blocks touching its six faces. Leave clearance between the adhesive and the wall."),
            step("Sticker", "Grip",
                "Mount the back of a Sticker on the frame with its green face toward the load. Use a wrench or a pulse to toggle its grip."),
            step("Contact", "Sense",
                "Aim at one Contact while holding a second to fit a facing pair. A match powers the other five sides. Wrench to invert, or crouch and wrench to sense solids.")),
        lesson("wire", "Light a signal lamp", Section.SIGNAL, Scene.PULSE,
            "red wire power lever support gate",
            "Check the support under each piece. Bridge gaps with solid blocks.",
            step("S.Lever", "Lever",
                "Place a Lever on a solid surface. Leave a straight path to a Lamp on the same surface."),
            step("S.Wire", "Wire",
                "Run Wire between the switch and lamp. Keep the support continuous around corners and on a wall."),
            step("S.Lamp", "Test",
                "Press F on the Lever. Check that the light changes both ways. Follow a dark section back toward the switch.")),

        lesson("timing", "Delay a pulse", Section.SIGNAL, Scene.PULSE,
            "repeater timing signal strength pulse wire observer",
            "The red trace runs toward the output. A powered side input can lock a repeater.",
            step("S.Button", "Button",
                "Fit a Button to a solid surface. Press it to power nearby wire for one second. Run a short line to a Repeater."),
            step("S.Repeater", "Delay",
                "Aim the output at a Lamp. Press F on the Repeater to change the wait. Each white mark adds a tenth of a second."),
            step("S.Observer", "Observe",
                "Replace the Button with an Observer against a changing block. Each change sends a short pulse out the opposite face.")),

        lesson("remote", "Wireless control", Section.SIGNAL, Scene.PULSE,
            "wireless remote link channel",
            "Check the receiver front and the sender back. Keep the pair in range.",
            step("Wireless_Link", "Pair",
                "Place a sender and receiver within 256 blocks. Press F to change roles. Feed the input into the sender's back."),
            step("Remote_Control", "Tune",
                "Crouch and press F to set the link channel. Use F with the Remote Control on a link to copy its channel."),
            step("Indicator_Lamp", "Pulse",
                "Left-click the remote to send a pulse. Collect it from the receiver's front. Right-click the remote to retune.")),

        lesson("door", "Open a double doorway", Section.SIGNAL, Scene.PULSE,
            "workshop door detector sliding motion trigger",
            "Leave two blocks of height for each door and space to walk through.",
            step("Workshop_Door", "Doors",
                "Place two matching Workshop Doors side by side. Press F on one and check that both leaves move."),
            step("Wireless_Link", "Receiver",
                "Place a receiver facing the doors. Use F to change its role. Crouch and press F to tune it."),
            step("Remote_Control", "Remote",
                "Press F on the link with a Remote Control. Left-click the remote to send a short pulse. A steady input holds the doors open.")),

        lesson("display", "Run a display board", Section.SIGNAL, Scene.PULSE,
            "text instrument message channel number bell",
            "Check the rear drive and the channel. Keep the reader within 64 blocks.",
            step("Display_Link", "Reader",
                "Put a source behind a Display Link. Press F to choose a reading and text. Use # for its value. Crouch and press F to tune."),
            step("Display_Board", "Board",
                "Line up the boards and drive their rear gears at 30 RPM or more. Press F to tune the row to the link."),
            step("Workshop_Bell", "Chime",
                "Add a Workshop Bell to announce a change. Press F to ring it or pulse its rear input. Wrench to select the tone.")),

        lesson("electric", "Power a workshop", Section.INDUSTRY, Scene.PULSE,
            "energy electricity fuel generator battery",
            "If energy stays put, check export and import sides with the Wrench.",
            step("C.Fuel_Generator", "Generator",
                "Feed a Fuel Generator the same fuel you would use in a furnace. Open its panel with F and watch the energy rise."),
            step("C.Cable", "Cable",
                "Lay a Cable between the generator and a Battery. Check the connections at each machine with the Wrench."),
            step("C.Battery", "Battery",
                "Wire a machine to the Battery output. Start one job and compare the charge before and after.")),

        lesson("modules", "Fit control modules", Section.INDUSTRY, Scene.BUILD,
            "assembly frames upgrade splicing pulse",
            "A direct signal can pause the processor. Feed the module instead.",
            step("C.Machine_Frame", "Assemble",
                "Press F on a controller to reveal the missing parts. Place the frames on the outlines. Let the machine finish unfolding."),
            step("C.Control_Module", "Control",
                "Fit one Control Module. Press F for a pulse gate or an outward slot meter. Wrench to cycle presets. Signal the module directly."),
            step("C.Throughput_Module", "Upgrade",
                "Try a Throughput Module on a processor. It adds Speed and Processing. Stock a second batch and leave room for both outputs.")),

        lesson("quarry", "Set mining bounds", Section.INDUSTRY, Scene.TRAVEL,
            "deep drill mining laser deposit marker quarry",
            "Check the beam path and depth. Starting the laser removes real blocks.",
            step("C.Deep_Drill", "Deep drill",
                "Build over a deposit, leaving it exposed one to three blocks below. Fill the 3 by 3 by 3 rig with 26 frames or cores around the controller."),
            step("C.Mining_Laser", "Laser",
                "Put a frame behind the laser. It mines straight ahead by default. Open Void list and click samples to destroy matching future drops."),
            step("C.Area_Marker", "Bounds",
                "Make a marker rectangle at laser height touching its front. Lock the border, check the depth, then press Start mining. Keep builds clear.")),

        lesson("refine", "Separate a batch", Section.INDUSTRY, Scene.PIPE,
            "refinery chambers oil fluid recipe",
            "A full secondary outlet can hold up a whole run. Drain every layer.",
            step("C.Refinery", "Base",
                "Supply nine frames to the Refinery. Use F to choose a recipe and check the feed before filling the pipe."),
            step("C.Refinery_Chamber", "Chamber",
                "Stack a Refinery Chamber directly above it. Fit five frames. A second chamber can sit above the first."),
            step("C.Fluid_Pipe", "Outlets",
                "Pipe each fraction into separate storage. Watch the tanks through a small batch before automating the feed.")),

        lesson("prism", "Make a Prism Wafer", Section.INDUSTRY, Scene.PIPE,
            "prism dust gel wafer matrix cascade refinery acceleration",
            "For a full cascade use two chambers, one dust and 2,000 mB water.",
            step("C.Prism_Dust", "Crush",
                "Pulverize one green crystal for two Prism Dust. Assemble a Refinery with one chamber above it."),
            step("C.Prism_Gel", "Gel",
                "Add one dust and 500 mB of water to the Refinery. Select the gel recipe and collect the Prism Gel."),
            step("C.Prism_Wafer", "Wafer",
                "Fit the second chamber. Supply gel and another 500 mB of water to make a Prism Wafer. Save it for the Field Accelerator.")),

        lesson("ducts", "Run an overhead duct", Section.INDUSTRY, Scene.BELT,
            "factory duct fan door shutter cladding",
            "F cycles fan modes. Check the shutter and the flow direction.",
            step("C.Duct_Fan", "Fan",
                "Mount a fan on a source. Wrench to choose items, fluid or energy. Crouch and wrench to reverse the flow."),
            step("C.Duct_Section", "Duct",
                "Align the ends of straight ducts. Use frames for corners. Fit a Duct Cover on the last section against a receiving container."),
            step("C.Duct_Cover", "Outlet",
                "Wrench the cover to close or reopen. Try moving a single item into a chest before adding a large batch.")),

        lesson("plant", "Crystal power tower", Section.INDUSTRY, Scene.PLANT,
            "reactor prism cell heat steam cooling energy",
            "A signal pauses the base. Empty the outlet and check the alarm.",
            step("C.Crystal_Reactor", "Controller",
                "Start a square three blocks across. Put the Crystal Reactor in the middle of the front edge and a Prism Rod in the centre."),
            step("C.Prism_Rod", "Ring",
                "Fit seven Machine Frames around the rod and controller. Add Water from the side and draw Steam below."),
            step("C.Prism_Cell", "Prism cell",
                "Press F, insert a Prism Cell and choose Run. Watch the heat and the outlet. Amber lights warn of rising heat.")),

        lesson("ring", "Expand the crystal tower", Section.INDUSTRY, Scene.PLANT,
            "reactor prism ring energy stack heat steam",
            "A ring sends a heat alarm from the front. Check it before adding a tier.",
            step("C.Prism_Ring", "Extra ring",
                "Stack a Prism Ring directly above the Crystal Reactor, facing the same way. Each new tier adds fuel space and power."),
            step("C.Prism_Rod", "Centre",
                "Use one Prism Rod at the centre of each new layer. Keep a spare for the repair slot on a cooled machine."),
            step("C.Machine_Frame", "Rim",
                "Fill seven frame sites on each tier. Open the base with F to check the new capacity. Fit up to three extra rings.")),

        lesson("reclaim", "Reuse a faded cell", Section.INDUSTRY, Scene.PLANT,
            "reclaimer faded cell resonant star flakes",
            "Remove finished products before loading the next cell.",
            step("C.Faded_Cell", "Spent cell",
                "Remove a Faded Cell from the Crystal Reactor output. Keep it separate from the fresh supply."),
            step("C.Cell_Reclaimer", "Reclaimer",
                "Supply the Cell Reclaimer with power. To make Star Flakes select Strip, then load a Faded Cell."),
            step("C.Resonant_Cell", "Product",
                "For three Resonant Cells, select Phase. Feed three Faded Cells with a Phase Crystal. Empty the output before changing jobs.")),

        lesson("field", "Field accelerator", Section.INDUSTRY, Scene.RING,
            "detector channel bend exotic matter crystal",
            "Trace both exits of each bend. A reversed corner breaks the loop.",
            step("C.Field_Accelerator", "Controller",
                "Set the controller midway along the front of a 5 by 4 rectangle. Its left and right ports lead around a level, hollow loop."),
            step("C.Field_Bend", "Bends",
                "Fit a bend at each corner with both ports on the outline. Join the gaps with straight Field Channels. Keep everything on one level."),
            step("C.Field_Detector", "Detector",
                "Replace a straight with a detector. Power the controller. Select the first job with F. One Prism Wafer makes two Exotic Matter.")),

        lesson("laps", "Read the field loop", Section.INDUSTRY, Scene.RING,
            "laps phase crystal signal detector channel ring",
            "For a Phase Crystal use at least 12 track blocks and two detectors.",
            step("C.Field_Channel", "Rails",
                "Keep each straight section on the same level. Count the controller as one track block. A five by four outline has 14 blocks."),
            step("C.Field_Detector", "Detector",
                "Fit detectors on opposite straight sides. A detector sends a signal from its display face. Wrench to select laps or speed."),
            step("C.Phase_Crystal", "Phase",
                "Feed one Exotic Matter and choose the Phase Crystal job. Watch the pulse make three laps. Take the crystal for research.")),

        lesson("quantum", "Quantum research", Section.INDUSTRY, Scene.PLANT,
            "exotic matter research recipe unlock wafer",
            "A high signal pauses research. Leave room for both Echo Shards.",
            step("C.Quantum_Research", "Station",
                "Place the station in the middle of a three-wide front row. Fit one frame on each side and a row of three directly behind."),
            step("C.Exotic_Matter", "Materials",
                "Supply energy. For the first project, load two Exotic Matter and one Prism Wafer. Collect two Echo Shards."),
            step("C.Quantum_Core", "Unlock",
                "Use one Echo Shard with a Phase Crystal to make a Quantum Core. The completed project unlocks three more choices.")),

        lesson("arcane", "Runes and habitats", Section.INDUSTRY, Scene.BUILD,
            "loom enchanting hatchery habitat rune repair",
            "For hatching, leave two cells above clear. Stay within 16 blocks.",
            step("C.Rune_Loom", "Rune loom",
                "Power a Rune Loom and press F. Choose repair, Renewal or an upgrade. Check the item and crystal costs."),
            step("C.Rune_Crystal", "Crystal",
                "Fit the item and the requested Rune Crystals before starting. Recover returns one crystal per rune rank."),
            step("C.Hatchery", "Habitat",
                "Press F at a Habitat Projector. Start with one friendly animal. Each needs a Rune Crystal and 12,000 energy.")),

        lesson("archive", "Store a pattern", Section.INDUSTRY, Scene.BUILD,
            "archive capture owner storage stone cores sharing",
            "Only the owner controls sharing and filters for pipes.",
            step("C.Machine_Frame", "Frame",
                "Build a wall three blocks wide and two high. Use the Archive as its top centre and five frames or cores around it."),
            step("C.Archive", "Claim",
                "Press F to claim the Pattern Archive. Place plain Stone on the lid and capture it within a minute."),
            step("C.Cable", "Charge",
                "Connect a power source with a Cable. Check the available energy before using the pattern. Better cores give more capacity."))
    );
}
