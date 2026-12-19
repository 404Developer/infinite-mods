package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.recipe.MachineRecipes;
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

    // Keep the compact symbol API available to integrations. Runtime crafting reads the recipe assets directly.
    private static final Map<Character, String> KEY = Map.ofEntries(
        Map.entry('1', "Kinetic_Riveted_Casing"),
        Map.entry('2', "Kinetic_Verdigris_Casing"),
        Map.entry('3', "Kinetic_Steel_Casing"),
        Map.entry('4', "Kinetic_Lacquer_Casing"),
        Map.entry('5', "Kinetic_Gilt_Casing"),
        Map.entry('6', "Kinetic_Porcelain_Casing"),
        Map.entry('A', "Kinetic_Riveted_Window"),
        Map.entry('B', "Ingredient_Bar_Bronze"),
        Map.entry('C', "Ingredient_Bar_Copper"),
        Map.entry('D', "Kinetic_Verdigris_Window"),
        Map.entry('E', "Kinetic_Steel_Window"),
        Map.entry('F', "Ingredient_Fibre"),
        Map.entry('G', "Ingredient_Bar_Gold"),
        Map.entry('H', "Kinetic_Lacquer_Window"),
        Map.entry('I', "Ingredient_Bar_Iron"),
        Map.entry('J', "Kinetic_Gilt_Window"),
        Map.entry('K', "Rock_Stone_Cobble"),
        Map.entry('L', "Ingredient_Leather_Light"),
        Map.entry('M', "Kinetic_Porcelain_Window"),
        Map.entry('N', "Ingredient_Bolt_Linen"),
        Map.entry('O', "Kinetic_Riveted_Railing"),
        Map.entry('P', "Kinetic_Verdigris_Railing"),
        Map.entry('Q', "Kinetic_Steel_Railing"),
        Map.entry('R', "Ingredient_Crystal_Red"),
        Map.entry('S', "Kinetic_Lacquer_Railing"),
        Map.entry('T', "Ingredient_Stick"),
        Map.entry('U', "Kinetic_Gilt_Railing"),
        Map.entry('V', "Kinetic_Porcelain_Railing"),
        Map.entry('W', "Wood_Planks"),
        Map.entry('X', "Ingredient_Fire_Essence"),
        Map.entry('Y', "Ingredient_Crystal_Cyan"),
        Map.entry('Z', "Kinetic_Ember_Cage"),
        Map.entry('a', "Kinetic_Precision_Drive"),
        Map.entry('b', "Kinetic_Plate_Bronze"),
        Map.entry('c', "Kinetic_Plate_Copper"),
        Map.entry('d', "Kinetic_Chain_Drive"),
        Map.entry('e', "Kinetic_Control_Circuit"),
        Map.entry('f', "Kinetic_Sail_Frame"),
        Map.entry('g', "Kinetic_Cogwheel"),
        Map.entry('h', "Kinetic_Chute"),
        Map.entry('i', "Kinetic_Plate_Iron"),
        Map.entry('j', "Kinetic_Riveted_Girder"),
        Map.entry('k', "Kinetic_Verdigris_Girder"),
        Map.entry('l', "Kinetic_Large_Cogwheel"),
        Map.entry('m', "Kinetic_Steel_Girder"),
        Map.entry('n', "Kinetic_Lacquer_Girder"),
        Map.entry('o', "Kinetic_Gilt_Girder"),
        Map.entry('p', "Kinetic_Fluid_Pipe"),
        Map.entry('q', "Kinetic_Porcelain_Girder"),
        Map.entry('r', "Kinetic_Rugged_Frame"),
        Map.entry('s', "Kinetic_Shaft"),
        Map.entry('t', "Kinetic_Fluid_Tank"),
        Map.entry('u', "Kinetic_Brass_Billet"),
        Map.entry('v', "Kinetic_Speed_Gauge"),
        Map.entry('w', "Kinetic_Water_Wheel"),
        Map.entry('y', "Kinetic_Plate_Brass"),
        Map.entry('z', "Kinetic_Brass_Ferrule")
    );
    private static final Map<String, Character> SYMBOLS = new HashMap<>();
    static {
        KEY.forEach((symbol, id) -> SYMBOLS.put(id, symbol));
    }

    private record Catalog(long revision, List<Pattern> patterns, Map<String, Pattern> byShape) {}
    private static volatile Catalog current;

    private MechanicalRecipes() {}

    private static Catalog catalog() {
        var cached = current;
        long revision = MachineRecipes.revision();
        if (cached != null && cached.revision == revision) return cached;
        var all = new ArrayList<Pattern>();
        var byShape = new HashMap<String, Pattern>();
        recipes: for (var recipe : WallCrafts.recipes()) {
            if (!WallLayout.standard(recipe)) continue;
            var grid = WallLayout.rows(recipe);
            if (grid == null || grid.isEmpty()) continue;
            var inputs = MachineRecipes.ingredients(recipe);
            var symbols = new char[inputs.size()];
            for (int i = 0; i < symbols.length; i++) {
                var cost = inputs.get(i);
                Character key = SYMBOLS.get(cost.getItemId() == null ? cost.getResourceTypeId() : cost.getItemId());
                if (key == null) continue recipes;
                symbols[i] = key;
            }
            var rows = new ArrayList<String>();
            for (var line : grid) {
                var row = new StringBuilder();
                for (char c : line.toCharArray()) row.append(c == '0' ? '.' : symbols[c - 'A']);
                rows.add(row.toString());
            }
            var output = recipe.getOutputs()[0];
            var pattern = new Pattern(output.getItemId(), output.getQuantity(), List.copyOf(rows));
            all.add(pattern);
            byShape.putIfAbsent(String.join("/", rows), pattern);
            if (WallLayout.mirrors(recipe)) {
                var reversed = rows.stream().map(r -> new StringBuilder(r).reverse().toString()).toList();
                byShape.putIfAbsent(String.join("/", reversed), pattern);
            }
        }
        current = cached = new Catalog(revision, List.copyOf(all), Map.copyOf(byShape));
        return cached;
    }

    public static List<Pattern> patterns() { return catalog().patterns; }

    /** The stock name for a symbol. Wood_Planks accepts any matching plank resource. */
    @Nullable
    public static String ingredient(char symbol) {
        return KEY.get(symbol);
    }

    @Nullable
    public static Pattern find(String shape) {
        return catalog().byShape.get(shape);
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
