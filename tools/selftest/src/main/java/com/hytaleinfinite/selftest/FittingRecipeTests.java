package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.kinetic.crafting.MechanicalRecipes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Check both factories' catalogues, then run an automated line behind the crafting walls. */
record FittingRecipeTests(SelfTest test, World world, int x, int y, int z) {
    private static final String ASSEMBLER = "Circuitry_Assembler";
    private static final String ENAMEL = "Circuitry_Enamel_";
    private static final List<String> PARTS = List.of("Casing", "Slab", "Stairs", "Pillar", "Girder", "Railing",
        "Walkway", "Vent", "Pane", "Window", "Corner_Rail", "Brace", "Grate", "Strip_Light", "Service_Shutter", "Floor_Hatch");

    int schedule() {
        test.step(0, this::clear);
        test.step(6, () -> test.place(x, y, z, ASSEMBLER, UP));
        test.step(15, () -> {
            for (var spot : Assemblies.of(world).missing(x, y, z)) {
                long p = spot.pos();
                test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), spot.part(), UP);
            }
        });
        test.step(180, this::catalogues);
        test.step(202, () -> {
            PoweredMachines.at(world, x, y, z).setEnergy(50_000);
            feed("Circuitry_Plastic", 1);
            feed("Circuitry_Dust_Iron", 2);
        });
        test.step(286, () -> {
            collect("Casing", 8);
            feed(ENAMEL + "Casing", 8);
        });
        test.step(296, () -> {
            test.expect(PoweredMachines.at(world, x, y, z).progressShare() == 0,
                "even a full batch of casings waits for the second ingredient");
            feed("Ingredient_Fibre", 1);
        });
        test.step(380, () -> {
            collect("Slab", 16);
            feed(ENAMEL + "Slab", 8);
            feed("Ingredient_Bar_Iron", 2);
        });
        test.step(465, () -> {
            collect("Pillar", 8);
            feed("Ingredient_Bar_Copper", 1);
            feed(ENAMEL + "Pillar", 4);
        });
        test.step(550, () -> {
            collect("Service_Shutter", 2);
            feed(ENAMEL + "Pillar", 4);
            feed("Circuitry_Dust_Copper", 1);
        });
        test.step(635, () -> collect("Floor_Hatch", 2));
        test.step(641, this::clear);
        return 642;
    }

    private void clear() {
        for (int a = x - 1; a <= x + 1; a++) {
            for (int b = z - 1; b <= z + 1; b++) {
                Blocks.place(world, a, y + 1, b, "air", UP);
                Blocks.place(world, a, y, b, "air", UP);
            }
        }
    }

    private void feed(String id, int count) {
        var inlet = ItemLookup.find(world, x, y + 1, z, UP);
        var stack = new ItemStack(id, count);
        test.expect(inlet != null && inlet.insert(stack, true) == count && inlet.insert(stack, false) == count,
            "fitting line takes " + count + " " + id + " through the upper port");
    }

    private void collect(String part, int count) {
        var port = ItemLookup.find(world, x, y, z, UP);
        var item = port == null ? null : port.extract(64, stack -> true, false);
        test.expect(!ItemStack.isEmpty(item) && (ENAMEL + part).equals(item.getItemId()) && item.getQuantity() == count
            && PoweredMachines.at(world, x, y, z).contents().isEmpty(), "fitting line makes exactly " + count + " " + part);
    }

    private static Set<String> products(String mod, String... themes) {
        Set<String> products = new HashSet<>();
        for (String theme : themes) {
            for (String part : PARTS) {
                products.add(mod + "_" + theme + "_" + part);
            }
        }
        return products;
    }

    private void catalogues() {
        var wall = products("Kinetic", "Riveted", "Verdigris", "Steel", "Lacquer", "Gilt", "Porcelain");
        var bench = new HashMap<String, CraftingRecipe>();
        for (var job : MachineRecipes.crafted("Workbench")) {
            if (job.getPrimaryOutput() != null && wall.contains(job.getPrimaryOutput().getItemId())) {
                bench.put(job.getPrimaryOutput().getItemId(), job);
            }
        }
        for (var pattern : MechanicalRecipes.patterns()) {
            if (!wall.contains(pattern.output())) {
                continue;
            }
            var job = bench.get(pattern.output());
            var mirror = new ArrayList<String>();
            var stock = new ArrayList<ItemStack>();
            for (String row : pattern.rows()) {
                mirror.add(new StringBuilder(row).reverse().toString());
                for (char symbol : row.toCharArray()) {
                    if (symbol != '.') {
                        stock.add(new ItemStack(MechanicalRecipes.ingredient(symbol), 1));
                    }
                }
            }
            if (job != null && job.getPrimaryOutput().getQuantity() == pattern.count()
                && MachineRecipes.ingredients(job).stream().mapToInt(i -> i.getQuantity()).sum() == stock.size()
                && MachineRecipes.take(MachineRecipes.ingredients(job), stock) != null
                && MechanicalRecipes.find(String.join("/", mirror)) == pattern) {
                wall.remove(pattern.output());
            }
        }
        test.expect(wall.isEmpty(), "all 96 fittings mirror and match their Workbench costs and yields " + wall);
        test.expect(MechanicalRecipes.find("1C2") == null && MechanicalRecipes.find("13/IC") == null,
            "mixed colours cannot become a railing or a hatch");

        var factory = products("Circuitry", "Enamel", "Graphite", "Hazard", "Marine", "Violet", "Jade");
        var inputs = new HashMap<String, Set<String>>();
        for (var job : MachineRecipes.of(ASSEMBLER)) {
            var kinds = new HashSet<String>();
            for (var input : MachineRecipes.ingredients(job)) {
                kinds.add(input.getItemId() == null ? input.getResourceTypeId() : input.getItemId());
            }
            inputs.put(job.getId(), kinds);
        }
        for (var job : MachineRecipes.of(ASSEMBLER)) {
            if (!job.getId().startsWith("Circuitry_Assembling_Fitting_")) {
                continue;
            }
            var kinds = inputs.get(job.getId());
            // Quantity cannot protect a job from a competing recipe when a pipe fills a slot.
            boolean overlaps = inputs.entrySet().stream().anyMatch(other -> !job.getId().equals(other.getKey())
                && (kinds.containsAll(other.getValue()) || other.getValue().containsAll(kinds)));
            var product = job.getPrimaryOutput();
            var item = Item.getAssetMap().getAsset(product.getItemId());
            if (!overlaps && kinds.size() <= 4 && item != null && item.getMaxStack() >= product.getQuantity()
                && kinds.stream().allMatch(id -> Item.getAssetMap().getAsset(id) != null)) {
                factory.remove(product.getItemId());
            }
        }
        test.expect(factory.isEmpty(), "all 96 fittings take distinct Assembler feeds even with full stacks " + factory);
    }
}
