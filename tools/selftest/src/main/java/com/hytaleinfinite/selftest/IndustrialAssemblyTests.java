package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Feed each industrial recipe backwards through a frame and collect the finished goods below. */
record IndustrialAssemblyTests(SelfTest test, World world, int x, int y, int z) {
    private record Job(String part, int count) {}
    private static final String ASSEMBLER = "Circuitry_Assembler";
    private static final List<Job> JOBS = List.of(
        new Job("Advanced_Cable", 12),
        new Job("Ultimate_Cable", 12),
        new Job("Solar_Cell", 3),
        new Job("Battery_Cell", 2),
        new Job("Speed_Module", 1),
        new Job("Efficiency_Module", 1),
        new Job("Capacitor", 1),
        new Job("Pipe_Booster", 2),
        new Job("Item_Filter", 2),
        new Job("Item_Splitter", 2),
        new Job("Machine_Reader", 2),
        new Job("Fluid_Attachment", 2));

    int schedule() {
        for (int i = 0; i < JOBS.size(); i++) {
            int a = x + 4 * (i % 6);
            int b = z + 4 * (i / 6);
            Job job = JOBS.get(i);
            test.step(0, () -> {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int h = 1; h >= 0; h--) {
                            Blocks.place(world, a + dx, y + h, b + dz, "air", UP);
                        }
                    }
                }
            });
            test.step(6, () -> test.place(a, y, b, ASSEMBLER, UP));
            test.step(15, () -> {
                for (var spot : Assemblies.of(world).missing(a, y, b)) {
                    test.place(BlockPos.x(spot.pos()), BlockPos.y(spot.pos()), BlockPos.z(spot.pos()), spot.part(), UP);
                }
            });
            test.step(212, () -> stock(a, b, job));
            test.step(358, () -> collect(a, b, job));
        }
        return 359;
    }

    private void stock(int a, int b, Job job) {
        PoweredMachines.at(world, a, y, b).setEnergy(50_000);
        var feed = ItemLookup.find(world, a, y + 1, b, UP);
        var recipe = MachineRecipes.of(ASSEMBLER).stream()
            .filter(r -> r.getId().equals("Circuitry_Assembling_" + job.part())).findFirst();
        if (!test.expect(feed != null && recipe.isPresent(), "assembler recipe and feed for " + job.part())) {
            return;
        }
        for (var input : MachineRecipes.ingredients(recipe.get()).reversed()) {
            var stack = new ItemStack(input.getItemId(), input.getQuantity());
            test.expect(feed.insert(stack, false) == stack.getQuantity(), "supply " + stack.getItemId() + " for " + job.part());
        }
    }

    private void collect(int a, int b, Job job) {
        var outlet = ItemLookup.find(world, a, y, b, UP);
        var product = outlet == null ? null : outlet.extract(64, stack -> true, false);
        test.expect(product != null && ("Circuitry_" + job.part()).equals(product.getItemId())
            && product.getQuantity() == job.count() && PoweredMachines.at(world, a, y, b).contents().isEmpty(),
            "one exact batch makes " + job.count() + " " + job.part() + " with no leftovers");
    }
}
