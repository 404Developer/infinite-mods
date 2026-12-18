package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** Rows read from the top left as seen from the front. A dot is a deliberate gap. */
public final class MechanicalRecipes {
    public record Pattern(String output, int count, List<String> rows) {
        public int width() { return rows.getFirst().length(); }
        public int height() { return rows.size(); }
    }

    private static final Map<Character, String> MATERIALS = Map.ofEntries(
        Map.entry('I', "Ingredient_Bar_Iron"),
        Map.entry('B', "Ingredient_Bar_Bronze"),
        Map.entry('C', "Ingredient_Bar_Copper"),
        Map.entry('G', "Ingredient_Bar_Gold"),
        Map.entry('R', "Ingredient_Crystal_Red"),
        Map.entry('Y', "Ingredient_Crystal_Cyan"),
        Map.entry('F', "Ingredient_Fibre"),
        Map.entry('L', "Ingredient_Leather_Light"),
        Map.entry('T', "Ingredient_Stick"),
        Map.entry('N', "Ingredient_Bolt_Linen"),
        Map.entry('K', "Rock_Stone_Cobble"),
        Map.entry('W', "Wood_Planks"),
        Map.entry('Z', "Kinetic_Ember_Cage"),
        Map.entry('X', "Ingredient_Fire_Essence"),
        Map.entry('s', "Kinetic_Shaft"),
        Map.entry('g', "Kinetic_Cogwheel"),
        Map.entry('l', "Kinetic_Large_Cogwheel"),
        Map.entry('i', "Kinetic_Plate_Iron"),
        Map.entry('b', "Kinetic_Plate_Bronze"),
        Map.entry('c', "Kinetic_Plate_Copper"),
        Map.entry('p', "Kinetic_Fluid_Pipe"),
        Map.entry('t', "Kinetic_Fluid_Tank"),
        Map.entry('h', "Kinetic_Chute"),
        Map.entry('f', "Kinetic_Sail_Frame"),
        Map.entry('w', "Kinetic_Water_Wheel"),
        Map.entry('d', "Kinetic_Chain_Drive"),
        Map.entry('v', "Kinetic_Speed_Gauge"),
        Map.entry('a', "Kinetic_Precision_Drive"),
        Map.entry('e', "Kinetic_Control_Circuit"),
        Map.entry('r', "Kinetic_Rugged_Frame"),
        Map.entry('u', "Kinetic_Brass_Billet"),
        Map.entry('y', "Kinetic_Plate_Brass"),
        Map.entry('z', "Kinetic_Brass_Ferrule")
    );

    private static final List<Pattern> MACHINERY = List.of(
        // Transmission and controls.
        recipe("Shaft", 4, "I"),
        recipe("Cogwheel", 1, "B", "s"),
        recipe("Cogwheel", 1, "Bs"),
        recipe("Large_Cogwheel", 1, "BgB"),
        recipe("Gearbox", 1, "IgI"),
        recipe("Chain_Drive", 1, "igi"),
        recipe("Adjustable_Chain_Drive", 1, "bdR"),
        recipe("Encased_Cogwheel", 1, ".b.", "igi"),
        recipe("Encased_Large_Cogwheel", 1, ".b.", "ili"),
        recipe("Encased_Shaft", 1, ".b.", "isi"),
        recipe("Clutch", 1, "IsR"),
        recipe("Gearshift", 1, "IgR"),
        recipe("Sequenced_Gearshift", 1, "ygR"),
        recipe("Rotation_Speed_Controller", 1, "avg"),
        recipe("Speed_Gauge", 1, "CsI"),
        recipe("Stress_Gauge", 1, "BsI"),
        recipe("Hand_Crank", 1, "TsB"),
        recipe("Analog_Lever", 1, "bRs"),
        recipe("Pulse_Repeater", 1, "CR", "Cb"),
        recipe("Pulse_Extender", 1, "CCC", "bR."),
        recipe("Powered_Latch", 1, "IR", "Ib"),
        recipe("Toggle_Latch", 1, "IR", "sb"),
        recipe("Threshold_Switch", 1, "yCR"),
        recipe("Timer", 1, "GR", "gb"),
        // Conveyors, inventories and pipes.
        recipe("Belt", 1, "LIL"),
        recipe("Belt_Tunnel", 2, "II", "FF"),
        recipe("Sorting_Tunnel", 2, "CyC", "FYF"),
        recipe("Chute", 4, "I", "I"),
        recipe("Smart_Chute", 1, "yhY"),
        recipe("Funnel", 2, "I", "F"),
        recipe("Filtered_Funnel", 2, "Cy", "FY"),
        recipe("Depot", 1, "III"),
        recipe("Basin", 1, "I.I", ".I."),
        recipe("Fluid_Pipe", 4, "cCc"),
        recipe("Filtered_Fluid_Pipe", 1, "ypY"),
        recipe("Fluid_Valve", 1, "i", "p"),
        recipe("Valve_Handle", 1, "ccc", ".B."),
        recipe("Fluid_Tank", 1, "WcW", "W.W", "WcW"),
        recipe("Mechanical_Pump", 1, "g", "p"),
        recipe("Spout", 1, "t", "L"),
        recipe("Item_Drain", 1, "ItI"),
        recipe("Hose_Pulley", 1, "cs", "cp"),
        // Machinery.
        recipe("Flywheel", 1, "BBB", "BsB", "BBB"),
        recipe("Sail_Frame", 2, ".T.", "TBT", ".T."),
        recipe("Sail", 1, "f", "N"),
        recipe("Water_Wheel", 1, "CIC", ".s.", "CIC"),
        recipe("Large_Water_Wheel", 1, "WWW", "WwW", "WWW"),
        recipe("Windmill_Bearing", 1, "BsB", "III"),
        recipe("Ember_Cage", 1, "IKI", "K.K", "IKI"),
        recipe("Burner", 1, "ZX"),
        recipe("Fan", 1, "iIi", "BsI"),
        recipe("Harvester", 1, "CsC", "i.i"),
        recipe("Mechanical_Saw", 1, ".s.", "iBi", ".i."),
        recipe("Drill", 1, ".s.", "IBI", "i.I"),
        recipe("Press", 1, "BsB", "III", "III"),
        recipe("Mechanical_Crafter", 3, "WcW", ".gu", "WcW"),
        recipe("Deployer", 1, "igi", "zsz"),
        recipe("Mixer", 1, "IgI", "i.i", "I.I"),
        recipe("Dynamo", 1, "CIC", ".I.", "CIC"),
        recipe("Millstone", 1, "KKK", "Ig.", "KKK"),
        // Larger layouts, with clear openings around the hub.
        recipe("Crushing_Wheel", 2, ".KKK.", ".BsB.", "K...K", ".BsB.", ".KKK."),
        recipe("Flywheel", 1, "..B..", ".B.B.", "B.s.B", ".B.B.", "..B.."),
        // Preassembled parts shorten the wall or make a pair in one operation.
        recipe("Rotation_Speed_Controller", 1, "ae"),
        recipe("Sequenced_Gearshift", 1, "ez"),
        recipe("Flywheel", 1, "BrB", ".a."),
        recipe("Mechanical_Pump", 2, "pap")
    );

    private static final Map<Character, String> KEY = new HashMap<>(MATERIALS);
    private static final List<Pattern> PATTERNS;
    private static final Map<String, Character> SYMBOLS = new HashMap<>();
    private static final Map<String, Pattern> BY_SHAPE = new HashMap<>();

    static {
        var all = new ArrayList<>(MACHINERY);
        // Finish, casing, window, railing, girder. Each finish has its own stock
        // so a feeder can't quietly change the colour halfway through a job.
        fittings(all, "Riveted",   'b', '1', 'A', 'O', 'j');
        fittings(all, "Verdigris", 'c', '2', 'D', 'P', 'k');
        fittings(all, "Steel",     'i', '3', 'E', 'Q', 'm');
        fittings(all, "Lacquer",   'R', '4', 'H', 'S', 'n');
        fittings(all, "Gilt",      'G', '5', 'J', 'U', 'o');
        fittings(all, "Porcelain", 'Y', '6', 'M', 'V', 'q');
        PATTERNS = List.copyOf(all);
        KEY.forEach((symbol, id) -> SYMBOLS.put(id, symbol));
        for (Pattern pattern : PATTERNS) {
            StringBuilder flipped = new StringBuilder();
            for (String row : pattern.rows) {
                if (row.length() != pattern.width() || row.chars().anyMatch(c -> c != '.' && !KEY.containsKey((char) c))) {
                    throw new IllegalArgumentException("Invalid mechanical recipe " + pattern.output);
                }
                if (!flipped.isEmpty()) {
                    flipped.append('/');
                }
                flipped.append(new StringBuilder(row).reverse());
            }
            register(String.join("/", pattern.rows), pattern);
            register(flipped.toString(), pattern);
        }
    }

    private MechanicalRecipes() {}

    private static void stock(char symbol, String part) {
        String id = "Kinetic_" + part;
        if (KEY.containsValue(id) || KEY.putIfAbsent(symbol, id) != null) {
            throw new IllegalArgumentException("Ambiguous mechanical ingredient " + symbol + " for " + id);
        }
    }

    /** The same material costs as the Workbench. Orienting the stock chooses the cut. */
    private static void fittings(List<Pattern> all, String theme, char finish, char casing,
                                 char window, char railing, char girder) {
        String line = theme + "_", panel = String.valueOf(casing);
        stock(casing, line + "Casing");
        stock(window, line + "Window");
        stock(railing, line + "Railing");
        stock(girder, line + "Girder");
        all.add(recipe(line + "Casing", 8, "I" + finish + "I"));
        all.add(recipe(line + "Slab", 2, panel));
        all.add(recipe(line + "Stairs", 4, panel + ".", panel + panel));
        all.add(recipe(line + "Pillar", 4, panel, "I", panel));
        all.add(recipe(line + "Girder", 3, panel, "I"));
        all.add(recipe(line + "Railing", 6, panel + "C" + panel));
        all.add(recipe(line + "Walkway", 4, panel + "C"));
        // Porcelain's vent and window both take cyan crystal. Keep their layouts perpendicular.
        all.add(recipe(line + "Vent", 2, panel, String.valueOf(finish)));
        all.add(recipe(line + "Pane", 2, String.valueOf(window)));
        all.add(recipe(line + "Window", 4, panel + "Y"));
        all.add(recipe(line + "Corner_Rail", 1, String.valueOf(railing)));
        all.add(recipe(line + "Brace", 2, String.valueOf(girder)));
        all.add(recipe(line + "Grate", 3, panel + "I"));
        all.add(recipe(line + "Strip_Light", 4, "C" + panel + "Y"));
        all.add(recipe(line + "Service_Shutter", 2, panel + "I", panel + "C"));
        all.add(recipe(line + "Floor_Hatch", 2, panel + panel, "IC"));
    }

    private static Pattern recipe(String output, int count, String... rows) {
        return new Pattern("Kinetic_" + output, count, List.of(rows));
    }

    private static void register(String key, Pattern pattern) {
        Pattern was = BY_SHAPE.putIfAbsent(key, pattern);
        if (was != null && was != pattern) {
            throw new IllegalArgumentException("Ambiguous mechanical recipes for " + key);
        }
    }

    public static List<Pattern> patterns() { return PATTERNS; }

    /** The stock name for a symbol. Wood_Planks accepts any matching plank resource. */
    @Nullable
    public static String ingredient(char symbol) {
        return KEY.get(symbol);
    }

    @Nullable
    public static Pattern find(String shape) {
        return BY_SHAPE.get(shape);
    }

    static char symbol(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) {
            return '.';
        }
        Character exact = SYMBOLS.get(stack.getItemId());
        if (exact != null) {
            return exact;
        }
        var resources = stack.getItem().getResourceTypes();
        if (resources != null) {
            for (var resource : resources) {
                if ("Wood_Planks".equals(resource.id)) {
                    return 'W';
                }
            }
        }
        return '?';
    }
}
