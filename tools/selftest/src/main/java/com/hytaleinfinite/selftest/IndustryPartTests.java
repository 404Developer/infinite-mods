package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.circuitry.ui.WorkshopPage.ASSEMBLER;
import static com.hytaleinfinite.circuitry.ui.WorkshopPage.CENTRIFUGE;
import static com.hytaleinfinite.circuitry.ui.WorkshopPage.FOUNDRY;
import static com.hytaleinfinite.circuitry.ui.WorkshopPage.GRINDER;

/** Exercise the new products and their uses through real machines, including both centrifuge modes. */
record IndustryPartTests(SelfTest test, World world, int x, int y, int z) {
    private static final String PULVERIZER = "Circuitry_Pulverizer";
    private static final String MASS = "Circuitry_Biomass";
    private static final String BRIQUETTE = "Circuitry_Bio_Briquette";
    private static final String RESIN = "Circuitry_Plant_Resin";

    private record Job(String product, int count) {}

    private static final List<Job> PARTS = List.of(
        new Job("Bio_Briquette", 1), new Job("Field_Winding", 6), new Job("Servo_Motor", 2),
        new Job("Logic_Board", 1), new Job("Power_Switch", 1), new Job("Processor", 1),
        new Job("Logic_Array", 1), new Job("Optic_Lens", 1), new Job("Power_Pack", 1),
        new Job("Insulated_Sleeve", 1), new Job("Machine_Frame", 4), new Job("Piston", 4),
        new Job("Advanced_Cable", 24), new Job("Ultimate_Cable", 24), new Job("Steam_Boiler", 2),
        new Job("Block_Placer", 1), new Job("Fertilizer", 1));
    private static final List<Job> BATCHES = List.of(
        new Job("Superconductor", 4), new Job("Solar_Cell", 8), new Job("Speed_Module", 4),
        new Job("Efficiency_Module", 4), new Job("Capacitor", 4), new Job("Pipe_Booster", 6),
        new Job("Item_Filter", 6), new Job("Item_Splitter", 6), new Job("Machine_Reader", 6),
        new Job("Battery", 3), new Job("High_Capacity_Battery", 1), new Job("Fluid_Pump", 2),
        new Job("Bio_Generator", 1), new Job("Steam_Turbine", 1), new Job("Block_Breaker", 1),
        new Job("Tree_Cutter", 1));

    int schedule() {
        test.step(2, this::materials);
        for (int i = 0; i < PARTS.size(); i++) {
            Station bench = build(i, ASSEMBLER);
            bench.batch(PARTS.get(i), 205, 325);
            if (i < BATCHES.size()) {
                bench.batch(BATCHES.get(i), 335, 490);
            }
        }
        int next = PARTS.size();
        for (String metal : List.of("Spring_Steel", "Carbide", "Arc_Alloy", "Silvered_Adamantite")) {
            build(next++, FOUNDRY).batch(new Job("Ingot_" + metal, 1), 205, 295);
        }
        build(next++, PULVERIZER).mill("Ingredient_Hay", 16);
        build(next++, GRINDER).mill("Plant_Crop_Corn_Item", 1);
        build(next++, CENTRIFUGE).wash(MASS, 4, "Ingredient_Fibre", 1, false);
        build(next++, CENTRIFUGE).wash(BRIQUETTE, 4, RESIN, 4, false);
        build(next, CENTRIFUGE).wash(RESIN, 2, "Circuitry_Plastic", 4, true);
        return 491;
    }

    private void materials() {
        for (String bench : List.of(PULVERIZER, GRINDER)) {
            var recipes = MachineRecipes.of(bench).stream().filter(r -> r.getId().startsWith("Circuitry_Industry_")).toList();
            int plantFeeds = PULVERIZER.equals(bench) ? 341 : 342;
            test.expect(recipes.size() == 15 + plantFeeds, bench + " grinds all thirteen crops, fibre, hay and "
                + plantFeeds + " other plant and food inputs");
            for (var recipe : recipes) {
                String input = recipe.getInput()[0].getItemId();
                var result = recipe.getPrimaryOutput();
                test.expect(recipe.equals(MachineRecipes.find(bench, new ItemStack(input, 1)))
                    && MASS.equals(result.getItemId()) && result.getQuantity() == (input.equals("Ingredient_Hay") || input.equals("Plant_Hay_Bundle") ? 16 : 1),
                    bench + " selects the biomass recipe for " + input);
            }
            var wheat = MachineRecipes.find(bench, new ItemStack("Plant_Crop_Wheat_Item", 5));
            test.expect(wheat != null && "Ingredient_Flour".equals(wheat.getPrimaryOutput().getItemId()),
                bench + " still makes flour from wheat");
        }
        test.expect(CompactGenerator.burnTime(new ItemStack(MASS, 1)) == 25
            && CompactGenerator.burnTime(new ItemStack(BRIQUETTE, 1)) == 160
            && CompactGenerator.burnTime(new ItemStack(RESIN, 1)) == 300, "each stage of plant fuel lasts longer");
    }

    private Station build(int index, String machine) {
        int a = x + 1 + 4 * (index % 6), b = z + 1 + 4 * (index / 6);
        test.step(0, () -> {
            for (int i = -1; i <= 1; i++) {
                for (int j = -1; j <= 1; j++) {
                    for (int h = 1; h >= 0; h--) {
                        Blocks.place(world, a + i, y + h, b + j, "air", UP);
                    }
                }
            }
        });
        test.step(7, () -> test.place(a, y, b, machine, UP));
        test.step(15, () -> {
            if (!PULVERIZER.equals(machine)) {
                for (var spot : Assemblies.of(world).missing(a, y, b)) {
                    test.place(BlockPos.x(spot.pos()), BlockPos.y(spot.pos()), BlockPos.z(spot.pos()), spot.part(), UP);
                }
            }
            if (CENTRIFUGE.equals(machine)) {
                test.place(a + 1, y, b, "Circuitry_Fluid_Attachment", UP);
            }
        });
        return new Station(a, b, machine);
    }

    private final class Station {
        private final int a, b;
        private final String machine;

        Station(int a, int b, String machine) {
            this.a = a;
            this.b = b;
            this.machine = machine;
        }

        PoweredMachine at() {
            return PoweredMachines.at(world, a, y, b);
        }

        void feed(String id, int n) {
            var inlet = ItemLookup.find(world, a, PULVERIZER.equals(machine) ? y : y + 1, b, UP);
            var item = new ItemStack(id, n);
            test.expect(inlet != null && inlet.insert(item, true) == n && inlet.insert(item, false) == n,
                machine + " takes " + n + " " + id + " through the top");
        }

        void collect(String id, int n) {
            var outlet = ItemLookup.find(world, a, y, b, UP);
            var stack = outlet == null ? null : outlet.extract(64, item -> true, false);
            test.expect(stack != null && id.equals(stack.getItemId()) && stack.getQuantity() == n && at().contents().isEmpty(),
                machine + " delivers " + n + " " + id + " with empty inputs and no surplus");
        }

        void mill(String material, int count) {
            test.step(250, () -> {
                at().setEnergy(at().getCapacity());
                feed(material, 1);
            });
            test.step(250 + world.getTps() * 3 + 12, () -> collect(MASS, count));
        }

        void batch(Job job, int start, int end) {
            String label = job.product().replace("Ingot_", "");
            var recipe = MachineRecipes.of(machine).stream()
                .filter(r -> r.getId().equals("Circuitry_Industry_" + label)).findFirst();
            if (!test.expect(recipe.isPresent(), machine + " knows the recipe for " + job.product())) {
                return;
            }
            test.step(start, () -> {
                at().setEnergy(50_000);
                for (var input : MachineRecipes.ingredients(recipe.get()).reversed()) {
                    String id = input.getItemId();
                    if (WorkshopBatchTests.STEEL.equals(input.getResourceTypeId())) id = WorkshopBatchTests.BARS.getFirst();
                    if ("Wood_Planks".equals(input.getResourceTypeId())) id = "Wood_Softwood_Planks";
                    feed(id, input.getQuantity());
                }
            });
            test.step(end, () -> {
                collect("Circuitry_" + job.product(), job.count());
                long ticks = Math.round(recipe.get().getTimeSeconds() * world.getTps());
                test.expect(at().getAmount() == 50_000 - ticks * 128 * 20 / world.getTps(), "one cycle of energy for " + job.product());
            });
        }

        void wash(String material, int count, String product, int made, boolean washOnly) {
            test.step(250, () -> {
                if (washOnly) {
                    at().toggleWashOnly();
                }
                at().setEnergy(10_000);
                feed(material, count);
                var inlet = FluidLookup.find(world, a + 1, y, b, UP);
                test.expect(inlet != null && inlet.insert("Water", 999, false) == 999, "prime the water inlet for " + material);
            });
            test.step(260, () -> {
                test.expect(at().worksOn() == count && at().getAmount() == 10_000 && at().status() == PoweredMachine.Status.NO_WATER,
                    "a short bucket holds " + material + " without spending energy");
                FluidLookup.find(world, a + 1, y, b, UP).insert("Water", 1, false);
            });
            test.step(300, () -> test.expect(at().washing() && at().progressShare() > 0
                && FluidLookup.find(world, a + 1, y, b, UP).amount() == 1000, "reserve a full bucket until " + product + " is ready"));
            test.step(455, () -> {
                collect(product, made);
                test.expect(FluidLookup.find(world, a + 1, y, b, UP).amount() == 0, "spend exactly one bucket for " + product);
                if (material.equals(RESIN) || material.equals(BRIQUETTE)) {
                    long budget = material.equals(RESIN) ? 4 * 1280 : 3200;
                    test.expect(at().input().isEmpty() && at().getAmount() == 10_000 - budget,
                        "the bulk " + product + " wash produces four without exceeding the energy of individual doses");
                }
                if (material.equals(MASS)) {
                    var outlet = FluidLookup.find(world, a, y, b, UP);
                    test.expect(outlet != null && outlet.amount() == 400 && outlet.extract("Biofuel", 400, false) == 400
                        && outlet.amount() == 0, "four biomass yield exactly 400 mB of biofuel alongside the fibre");
                }
            });
        }
    }
}
