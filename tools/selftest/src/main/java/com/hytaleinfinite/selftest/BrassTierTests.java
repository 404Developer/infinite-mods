package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.crafting.MechanicalRecipes;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Check the loaded bench, assembly and wall recipes together, including shorter alternate layouts. */
record BrassTierTests(SelfTest test) {
    private static final String BILLET = "Kinetic_Brass_Billet", PLATE = "Kinetic_Plate_Brass";
    private static final String FERRULE = "Kinetic_Brass_Ferrule", PRECISION = "Kinetic_Precision_Drive";

    void check() {
        for (String item : List.of("Filtered_Funnel", "Sorting_Tunnel", "Smart_Chute", "Smart_Observer",
                "Filtered_Fluid_Pipe", "Industrial_Filter", "Attribute_Filter", "Display_Link", "Train_Casing",
                "Sequenced_Gearshift", "Threshold_Switch", "Factory_Gauge", "Mechanical_Crafter", "Stock_Link",
                "Deployer", "Packager", "Rotation_Speed_Controller")) {
            String id = "Kinetic_" + item;
            String part = switch (item) {
                case "Mechanical_Crafter", "Stock_Link" -> BILLET;
                case "Deployer", "Packager" -> FERRULE;
                case "Rotation_Speed_Controller" -> PRECISION;
                default -> PLATE;
            };
            int count = switch (item) {
                case "Deployer", "Packager", "Factory_Gauge" -> 2;
                default -> 1;
            };
            var recipes = MachineRecipes.crafted("Workbench").stream()
                .filter(r -> r.getPrimaryOutput() != null && id.equals(r.getPrimaryOutput().getItemId()))
                .filter(r -> units(r, "Kinetic_Repackager") == 0).toList();
            test.expect(!recipes.isEmpty() && recipes.stream().allMatch(r -> units(r, part) == count),
                "bench costs " + count + " " + part + " · " + item);
            for (var pattern : MechanicalRecipes.patterns()) {
                if (!id.equals(pattern.output())) continue;
                String expected = item.equals("Sequenced_Gearshift") && pattern.width() == 2 ? FERRULE : part;
                long paid = String.join("", pattern.rows()).chars()
                    .filter(c -> expected.equals(MechanicalRecipes.ingredient((char) c))).count();
                test.expect(paid == count, "wall costs " + count + " " + expected + " · " + item + " " + pattern.rows());
            }
        }
        // Start with gathered materials. Unlock a machine only after its own ingredients are
        // reachable. This checks for circular prerequisites, independently of production speed.
        var basic = accessible(false);
        for (String part : List.of("Shaft", "Cogwheel", "Hand_Crank", "Depot", "Press", "Millstone", "Mixer", "Basin",
                "Belt", "Chute", "Funnel", "Fluid_Pipe", "Mechanical_Pump", "Speed_Gauge")) {
            test.expect(basic.contains("Kinetic_" + part), "first workshop needs no brass · " + part);
        }
        var complete = accessible(true);
        for (String id : List.of(BILLET, PLATE, FERRULE, "Kinetic_Mechanical_Crafter", "Kinetic_Deployer",
                PRECISION, "Kinetic_Rotation_Speed_Controller")) {
            test.expect(!basic.contains(id) && complete.contains(id), "unlock with zinc and copper · " + id);
        }
    }

    private static int units(CraftingRecipe recipe, String item) {
        return MachineRecipes.ingredients(recipe).stream().filter(q -> item.equals(q.getItemId()))
            .mapToInt(q -> q.getQuantity()).sum();
    }

    private static Set<String> accessible(boolean zinc) {
        var open = new HashSet<String>();
        var stocks = Map.of("Workbench", MachineRecipes.crafted("Workbench"), "Furnace", MachineRecipes.of("Furnace"),
            "Kinetic_Press", MachineRecipes.of("Kinetic_Press"), "Kinetic_Deployer", MachineRecipes.of("Kinetic_Deployer"));
        int size;
        do {
            size = open.size();
            for (var bench : stocks.entrySet()) {
                if (bench.getKey().startsWith("Kinetic_") && !open.contains(bench.getKey())) continue;
                for (var recipe : bench.getValue()) {
                    var out = recipe.getPrimaryOutput();
                    String id = out == null ? null : out.getItemId();
                    if (id == null || !id.startsWith("Kinetic_") || open.contains(id)
                        || !zinc && id.equals("Kinetic_Zinc_Bar")) continue;
                    if (MachineRecipes.ingredients(recipe).stream().allMatch(q -> q.getItemId() == null
                            || !q.getItemId().startsWith("Kinetic_") || open.contains(q.getItemId()))) open.add(id);
                }
            }
        } while (size != open.size());
        return open;
    }
}
