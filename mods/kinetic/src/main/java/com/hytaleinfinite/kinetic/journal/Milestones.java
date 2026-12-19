package com.hytaleinfinite.kinetic.journal;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.kinetic.KineticText;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Each requirement tracks a stable action or item ID. Titles and chapter ordering can change freely. */
public final class Milestones {
    private Milestones() {}

    public enum Chapter {
        START("First turns"),
        POWER("Rotary power"),
        WORK("Workshop"),
        HEAT("Heat and steam"),
        HARVEST("Farm and kitchen"),
        ROUTES("Item transport"),
        FLUID("Pipes and tanks"),
        ORDERS("Orders and delivery"),
        TRAVEL("Moving machines"),
        RAIL("Railways"),
        SIGNALS("Signals and displays"),
        BUILD("Building and tools");

        public String title(String language) { return KineticText.get(language, "journal.chapter." + name()); }
        public final String title;
        Chapter(String title) { this.title = title; }
    }

    public enum Action {
        READ("Field_Guide", "Open the Field Guide"),
        BOOKMARK("Field_Guide", "Save a bookmark in the Field Guide"),
        CRANK("Hand_Crank", "Turn a Hand Crank by hand"),
        REVERSE("Hand_Crank", "Crouch and crank in reverse"),
        BELT("Belt", "Join two shafts with a Belt"),
        LIST("Shopping_List", "Copy a recipe to a blank Shopping List");

        final String item;
        final String description;
        Action(String item, String description) {
            this.item = "Kinetic_" + item;
            this.description = description;
        }
    }

    public enum Kind { CARRY, PLACE, INSPECT, ACTION }

    public record Need(Kind kind, String item, int amount, Action action) {
        public String key() { return action == null ? kind.name() + "/" + item : "ACTION/" + action.name(); }

        public String description(String language) {
            if (action != null) return KineticText.get(language, "journal.action." + action.name());
            var asset = Item.getAssetMap().getAsset(item);
            String name = switch (item) {
                case "Kinetic_Toolbox_Brass" -> KineticText.get(language, "journal.toolbox");
                case "Kinetic_Seat" -> KineticText.get(language, "journal.seat");
                default -> asset == null ? item : Format.name(asset, language);
            };
            return switch (kind) {
                case CARRY -> KineticText.get(language, "journal.carry").replace("{item}", (amount == 1 ? "" : amount + " × ") + name);
                case PLACE -> KineticText.get(language, "journal.place").replace("{item}", name);
                case INSPECT -> KineticText.get(language, amount == 1 ? "journal.inspect" : "journal.speed")
                    .replace("{rpm}", Integer.toString(amount)).replace("{item}", name);
                case ACTION -> throw new IllegalStateException(key());
            };
        }
    }

    public record Goal(Chapter chapter, String key, String title, String lesson, List<Need> needs) {
        public String title(String language) { return KineticText.get(language, "journal.goal." + key); }
        public String icon() { return needs.getLast().item(); }
    }

    private static Goal goal(Chapter chapter, String key, String title, String lesson, Need... needs) {
        return new Goal(chapter, key, title, lesson, List.of(needs));
    }

    private static Need carry(String item) { return carry(item, 1); }
    private static Need carry(String item, int amount) {
        String id = item.startsWith("Infinite_") ? item : "Kinetic_" + item;
        return new Need(Kind.CARRY, id, amount, null);
    }

    private static Need place(String item) { return new Need(Kind.PLACE, "Kinetic_" + item, 1, null); }
    private static Need inspect(String item) { return inspect(item, 1); }
    private static Need inspect(String item, int rpm) { return new Need(Kind.INSPECT, "Kinetic_" + item, rpm, null); }
    private static Need action(Action action) { return new Need(Kind.ACTION, action.item, 1, action); }

    static String family(String item) {
        if (item.startsWith("Kinetic_Toolbox_")) return "Kinetic_Toolbox_Brass";
        if (item.startsWith("Kinetic_Seat_")) return "Kinetic_Seat";
        return item;
    }

    public static final List<Goal> ALL = List.of(
        goal(Chapter.START, "page", "Open the guide", "drive", action(Action.READ)),
        goal(Chapter.START, "mark", "Keep your place", "drive", action(Action.BOOKMARK)),
        goal(Chapter.START, "workbench", "Tools of the trade", "wrench", carry("Infinite_Wrench"), carry("Shaft")),
        goal(Chapter.START, "shafts", "Make a connection", "drive", place("Shaft")),
        goal(Chapter.START, "crank", "Hand power", "drive", action(Action.CRANK)),
        goal(Chapter.START, "reverse", "Back it up", "drive", action(Action.REVERSE)),
        goal(Chapter.START, "turn", "In motion", "drive", inspect("Shaft")),
        goal(Chapter.START, "meter", "Read the dial", "drive", place("Speed_Gauge"), inspect("Speed_Gauge")),
        goal(Chapter.START, "teeth", "Two sizes", "ratio", carry("Cogwheel"), carry("Large_Cogwheel")),
        goal(Chapter.START, "goggles", "A closer look", "lens", carry("Polished_Lens"), carry("Engineer_Goggles")),
        goal(Chapter.POWER, "river", "At the river", "water", inspect("Water_Wheel")),
        goal(Chapter.POWER, "paddles", "More paddles", "paddles", carry("Large_Water_Wheel")),
        goal(Chapter.POWER, "cloth", "Ready for wind", "wind", carry("Sail", 8), carry("Windmill_Bearing")),
        goal(Chapter.POWER, "wind", "Catch the wind", "wind", inspect("Windmill_Bearing")),
        goal(Chapter.POWER, "bend", "Turn a corner", "cross", place("Gearbox"), inspect("Gearbox")),
        goal(Chapter.POWER, "bank", "Shared drive", "cross", carry("Chain_Drive", 3)),
        goal(Chapter.POWER, "cut", "Cut the power", "controls", place("Clutch"), place("Gearshift")),
        goal(Chapter.POWER, "load", "Under load", "ratio", inspect("Stress_Gauge")),
        goal(Chapter.POWER, "quick", "Picking up speed", "speed", inspect("Shaft", 32)),
        goal(Chapter.POWER, "regulate", "Dial it in", "controls",
            carry("Rotation_Speed_Controller"), carry("Large_Cogwheel")),
        goal(Chapter.WORK, "platform", "A place for work", "plate", place("Depot"), place("Press")),
        goal(Chapter.WORK, "first_plate", "Under the press", "plate", carry("Plate_Iron")),
        goal(Chapter.WORK, "sheet", "Sheet metal", "plate",
            carry("Plate_Iron"), carry("Plate_Copper"), carry("Plate_Bronze")),
        goal(Chapter.WORK, "mill", "From the mill", "mill", inspect("Millstone")),
        goal(Chapter.WORK, "ore", "Pale blue seam", "zinc", carry("Raw_Zinc")),
        goal(Chapter.WORK, "powder", "Between the wheels", "zinc", place("Crushing_Wheel"), carry("Zinc_Grit")),
        goal(Chapter.WORK, "alloy", "A new alloy", "brass", carry("Zinc_Bar"), carry("Brass_Billet")),
        goal(Chapter.WORK, "rings", "Brass fittings", "brass", carry("Plate_Brass"), carry("Brass_Ferrule", 4)),
        goal(Chapter.WORK, "pattern", "Working in rows", "craft",
            carry("Mechanical_Crafter", 3), place("Mechanical_Crafter")),
        goal(Chapter.WORK, "precision", "Fine tolerances", "precision", carry("Precision_Drive")),
        goal(Chapter.HEAT, "draft", "In the stream", "fan", inspect("Fan")),
        goal(Chapter.HEAT, "nozzle", "Spread the stream", "nozzle", carry("Fan_Nozzle")),
        goal(Chapter.HEAT, "fire", "Stoke the fire", "steam", place("Burner")),
        goal(Chapter.HEAT, "basin", "Mixing station", "mix", place("Basin"), place("Mixer")),
        goal(Chapter.HEAT, "mix", "Up to speed", "mix", inspect("Mixer", 30)),
        goal(Chapter.HEAT, "boiler", "Boiler room", "steam", carry("Fluid_Tank", 4), carry("Boiler_Gauge")),
        goal(Chapter.HEAT, "steam", "Full steam", "steam", inspect("Steam_Engine")),
        goal(Chapter.HEAT, "whistle", "Sound the whistle", "whistles", carry("Steam_Whistle"), carry("Whistle_Extension")),
        goal(Chapter.HARVEST, "seed", "Prepare a row", "seed", carry("Seed_Wheel"), carry("Seed_Meal")),
        goal(Chapter.HARVEST, "dress", "Nourish the field", "seed", carry("Field_Dressing", 4)),
        goal(Chapter.HARVEST, "grain", "Gather the grain", "lunch", carry("Grain_Mix")),
        goal(Chapter.HARVEST, "dough", "Fresh from the oven", "fan", carry("Raw_Roll"), carry("Grain_Roll")),
        goal(Chapter.HARVEST, "tart", "From the orchard", "bakery", carry("Filled_Tart"), carry("Orchard_Tart")),
        goal(Chapter.HARVEST, "lunch", "Lunch for two", "lunch", carry("Root_Stew"), carry("Harvest_Box", 2)),
        goal(Chapter.HARVEST, "honey", "From the hive", "hive", place("Apiary"), carry("Honey_Bottle")),
        goal(Chapter.HARVEST, "treat", "Something sweet", "sweets", carry("Chocolate_Bar"), carry("Honeyed_Apple")),
        goal(Chapter.ROUTES, "conveyor", "Make a conveyor", "belt", action(Action.BELT)),
        goal(Chapter.ROUTES, "mouth", "Feed the line", "belt", place("Funnel"), carry("Filtered_Funnel")),
        goal(Chapter.ROUTES, "slope", "Down the chute", "chutes", place("Chute"), carry("Smart_Chute")),
        goal(Chapter.ROUTES, "card", "Choose a filter", "chutes", carry("Item_Filter"), carry("Attribute_Filter")),
        goal(Chapter.ROUTES, "tunnel", "Sort the line", "tunnels", carry("Belt_Tunnel"), carry("Sorting_Tunnel")),
        goal(Chapter.ROUTES, "arm", "Within reach", "arm", place("Mechanical_Arm"), carry("Routing_Wand")),
        goal(Chapter.ROUTES, "launch", "Across the gap", "spring", place("Weighted_Ejector")),
        goal(Chapter.ROUTES, "vault", "Room for more", "vaults", carry("Item_Vault", 4), place("Item_Vault")),
        goal(Chapter.FLUID, "glass", "Watch the flow", "pump", carry("Glass_Fluid_Pipe"), carry("Fluid_Pipe")),
        goal(Chapter.FLUID, "pump", "Move a liquid", "pump", inspect("Mechanical_Pump")),
        goal(Chapter.FLUID, "valve", "Close the line", "valves", place("Fluid_Valve")),
        goal(Chapter.FLUID, "filter", "Selective flow", "valves", carry("Filtered_Fluid_Pipe"), carry("Industrial_Filter")),
        goal(Chapter.FLUID, "fill", "Filling station", "pour", place("Spout"), place("Item_Drain")),
        goal(Chapter.FLUID, "hose", "Reach the pool", "hose", place("Hose_Pulley")),
        goal(Chapter.FLUID, "dive", "Under pressure", "dive",
            carry("Copper_Backtank"), carry("Diving_Helmet"), carry("Diving_Boots")),
        goal(Chapter.FLUID, "wet_dock", "Liquid cargo", "dock",
            carry("Mobile_Tank"), carry("Portable_Fluid_Interface", 2)),
        goal(Chapter.ORDERS, "wrap", "From the packing desk", "parcel", place("Packager"), carry("Address_Tag")),
        goal(Chapter.ORDERS, "sort", "Local deliveries", "post", place("Delivery_Port"), place("Postbox")),
        goal(Chapter.ORDERS, "route", "Change of address", "parcel", place("Repackager"), carry("Parcel_Filter")),
        goal(Chapter.ORDERS, "ledger", "Take inventory", "orders", carry("Stock_Link"), carry("Stock_Requester")),
        goal(Chapter.ORDERS, "write", "Write a shopping list", "orders", action(Action.LIST)),
        goal(Chapter.ORDERS, "trade", "Open for business", "trade", place("Sale_Table"), carry("Factory_Gauge")),
        goal(Chapter.ORDERS, "chain", "Connect two wheels", "chain", carry("Chain_Conveyor", 2), carry("Chain_Spool")),
        goal(Chapter.ORDERS, "station", "A stop on the chain", "chain", carry("Chain_Station"), carry("Chain_Junction")),
        goal(Chapter.TRAVEL, "glue", "Stick together", "bond", carry("Cabin_Glue"), carry("Linear_Chassis")),
        goal(Chapter.TRAVEL, "gantry", "Lay the gantry", "gantry", carry("Gantry_Shaft", 6), carry("Work_Carriage")),
        goal(Chapter.TRAVEL, "drill", "On the move", "gantry", carry("Mobile_Chest"), carry("Mobile_Drill")),
        goal(Chapter.TRAVEL, "garden", "Travelling gardener", "garden",
            carry("Mobile_Deployer"), carry("Mobile_Harvester")),
        goal(Chapter.TRAVEL, "road", "A smoother path", "road", carry("Mobile_Plough"), carry("Mobile_Roller")),
        goal(Chapter.TRAVEL, "piston", "Out and back", "piston",
            carry("Mechanical_Piston"), carry("Sticky_Mechanical_Piston"), carry("Extension_Pole", 2)),
        goal(Chapter.TRAVEL, "hoist", "Up and down", "rope", place("Rope_Pulley"), carry("Motion_Control")),
        goal(Chapter.TRAVEL, "lift", "Two floors", "lift",
            carry("Elevator_Pulley"), carry("Elevator_Controls"), carry("Elevator_Contact", 2)),
        goal(Chapter.RAIL, "rails", "Lay a line", "wagon", carry("Rail", 8), carry("Rail_Stop")),
        goal(Chapter.RAIL, "wagon", "Freight car", "wagon", carry("Cargo_Wagon")),
        goal(Chapter.RAIL, "width", "Three gauges", "freeform", carry("Rail"), carry("Standard_Rail"), carry("Wide_Rail")),
        goal(Chapter.RAIL, "bogie", "Room for a deck", "cart", carry("Train_Bogie", 2), carry("Cabin_Glue")),
        goal(Chapter.RAIL, "cart", "Mobile workshop", "cart", carry("Cart_Assembler"), carry("Workshop_Cart")),
        goal(Chapter.RAIL, "cab", "From the cab", "drive_train", carry("Train_Controls"), carry("Seat")),
        goal(Chapter.RAIL, "dispatch", "Clear to depart", "dispatch", carry("Rail_Signal"), carry("Rail_Timetable")),
        goal(Chapter.RAIL, "dock", "Filling time", "train_dock",
            carry("Portable_Item_Interface", 2), carry("Mobile_Chest")),
        goal(Chapter.SIGNALS, "pulse", "Hold a pulse", "sequence", carry("Pulse_Repeater"), carry("Pulse_Extender")),
        goal(Chapter.SIGNALS, "watch", "Read the stock", "sensing", carry("Smart_Observer"), carry("Threshold_Switch")),
        goal(Chapter.SIGNALS, "sequence", "Timed motion", "sequence", carry("Sequenced_Gearshift"), place("Timer")),
        goal(Chapter.SIGNALS, "radio", "Through the air", "remote", carry("Wireless_Link", 2), carry("Remote_Control")),
        goal(Chapter.SIGNALS, "lamp", "See the signal", "remote", place("Indicator_Lamp"), place("Number_Tube")),
        goal(Chapter.SIGNALS, "door", "Paired leaves", "door", carry("Workshop_Door", 2)),
        goal(Chapter.SIGNALS, "board", "Read the board", "display", carry("Display_Link"), place("Display_Board")),
        goal(Chapter.SIGNALS, "bell", "Ring the bell", "display", place("Workshop_Bell")),
        goal(Chapter.BUILD, "tools", "Take it with you", "toolbox",
            carry("Toolbox_Brass"), carry("Work_Clipboard"), carry("Extension_Grip")),
        goal(Chapter.BUILD, "print", "From a plan", "plans", carry("Blueprint"), place("Blueprint_Printer")),
        goal(Chapter.BUILD, "mirror", "Matching sides", "plans", carry("Symmetry_Mirror"), carry("Building_Guide")),
        goal(Chapter.BUILD, "terrain", "Shape the ground", "land", carry("Terrain_Tool"), carry("Pickup_Tool")),
        goal(Chapter.BUILD, "cladding", "Choose your finish", "cladding",
            carry("Cladding_Block"), carry("Cladding_Bars"), carry("Cladding_Panel"), carry("Cladding_Step")),
        goal(Chapter.BUILD, "window", "Light the workshop", "glazing", carry("Clear_Glass"), carry("Clear_Pane")),
        goal(Chapter.BUILD, "stone", "Cut stone", "stone",
            carry("Masonry_Stone_Brick"), carry("Masonry_Stone_Pillar"), carry("Masonry_Stone_Boss")),
        goal(Chapter.BUILD, "roof", "Seal the roof", "roof", carry("Copperwork_Bright_Shingle"), carry("Sealing_Wax"))
    );

    private static final Map<String, Integer> LIMITS;
    static {
        var limits = new HashMap<String, Integer>();
        for (var goal : ALL) for (var need : goal.needs()) limits.merge(need.key(), need.amount(), Math::max);
        LIMITS = Map.copyOf(limits);
    }

    static int limit(String key) { return LIMITS.getOrDefault(key, 0); }
}
