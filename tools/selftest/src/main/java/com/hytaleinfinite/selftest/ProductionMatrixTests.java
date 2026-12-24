package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.arcane.MobContainer;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Pay for and collect one real automated batch of every bundled processing recipe. */
record ProductionMatrixTests(SelfTest test, World world, int x, int z) {
    private record Plan(String machine, int lanes, int rating, int minimum, String... benches) {}
    private static final List<Plan> PLANS = List.of(
        new Plan("Pulverizer", 54, 32, 1011, "Circuitry_Pulverizer", PoweredMachine.POWDERING, PoweredMachine.DEALLOYING),
        new Plan("Grinder", 24, 256, 792, "Circuitry_Grinder", PoweredMachine.GRADING),
        new Plan("Assembler", 48, 128, 332, "Circuitry_Assembler"),
        new Plan("Foundry", 5, 128, 30, "Circuitry_Foundry"),
        new Plan("Powered_Furnace", 18, 32, 79, "Furnace"),
        new Plan("Centrifuge", 13, 64, 86, "Circuitry_Centrifuge", "Circuitry_Washing", "Circuitry_Reaction",
            PoweredMachine.SEPARATING, PoweredMachine.LEACHING));

    private static final List<String> SANDS = List.of("Soil_Sand", "Soil_Sand_White", "Soil_Sand_Red", "Soil_Sand_Ashen");

    private record Dose(String fluid, int amount) {
        static Dose read(CraftingRecipe recipe, String key) {
            var primary = recipe.getPrimaryOutput();
            var meta = primary == null ? null : primary.getMetadata();
            if (meta == null || !meta.containsKey(key)) return null;
            var dose = meta.getDocument(key);
            return new Dose(dose.getString("Id").getValue(), dose.getNumber("Amount").intValue());
        }
    }

    private record Job(CraftingRecipe recipe, Dose feed, Dose product, double seconds, boolean powder, boolean dealloying,
                       boolean selective, int variant) {
        boolean liquidOnly() {
            var primary = recipe.getPrimaryOutput();
            var data = primary == null ? null : primary.getMetadata();
            return data != null && data.isBoolean("CircuitryLiquidOnly") && data.getBoolean("CircuitryLiquidOnly").getValue();
        }

        static Job of(String bench, CraftingRecipe recipe) {
            var feed = "Circuitry_Washing".equals(bench) ? new Dose("Water", 1000) : Dose.read(recipe, "CircuitryInlet");
            double time = recipe.getTimeSeconds();
            if ("Furnace".equals(bench)) {
                time = Math.max(0.25, time / 2);
                String raw = recipe.getInput()[0].getItemId();
                if ("Ore_Silver".equals(raw) || "Ore_Cobalt".equals(raw)) time = 5;
            }
            return new Job(recipe, feed, Dose.read(recipe, "CircuitryFluid"), Math.round(time * 1e6) / 1e6,
                PoweredMachine.POWDERING.equals(bench) || PoweredMachine.DEALLOYING.equals(bench),
                PoweredMachine.DEALLOYING.equals(bench), PoweredMachine.GRADING.equals(bench)
                    || PoweredMachine.SEPARATING.equals(bench) || PoweredMachine.LEACHING.equals(bench)
                    || "Furnace".equals(bench) && "Rock_Kenolite".equals(recipe.getPrimaryOutput().getItemId()), 0);
        }
    }

    private static List<String> alternatives(String group) {
        if (WorkshopBatchTests.STEEL.equals(group)) return WorkshopBatchTests.BARS;
        if ("Circuitry_Casing".equals(group)) return WorkshopBatchTests.CASINGS;
        if ("Flowers".equals(group)) return List.of("Plant_Flower_Orchid_Poisoned", "Plant_Flower_Common_White",
            "Plant_Flower_Common_Blue");
        if ("Wood_Trunk".equals(group)) return List.of("Wood_Oak_Trunk", "Wood_Aspen_Trunk", "Wood_Birch_Trunk");
        return List.of();
    }

    int schedule() {
        test.step(1, () -> WorkshopBatchTests.verify(test));
        int first = 8 * world.getTps() + 30;
        int position = 0;
        int last = new WorkshopProgramTests(test, world, x, 131, z + 9).schedule();
        last = Math.max(last, new RotatedProductionTests(test, world, x, z).schedule());
        last = Math.max(last, new FlightRefitTests(test, world, x, 139, z + 11).schedule());
        last = Math.max(last, new WorkbenchRouteTests(test, world, x + 16, 144, z + 23).schedule());
        for (var plan : PLANS) {
            List<Job> jobs = new ArrayList<>();
            for (String bench : plan.benches) {
                for (var recipe : MachineRecipes.of(bench)) {
                    if ("Furnace".equals(bench) || recipe.getId().startsWith("Circuitry_")) jobs.add(Job.of(bench, recipe));
                }
            }
            int registered = jobs.size();
            test.step(1, () -> test.expect(registered >= plan.minimum, plan.machine + " live production list has " + registered + " recipes"));
            for (var order : List.copyOf(jobs)) {
                int count = 1;
                for (var need : MachineRecipes.ingredients(order.recipe)) {
                    if ("Sands".equals(need.getResourceTypeId())) count *= SANDS.size();
                    var choices = alternatives(need.getResourceTypeId());
                    if (!choices.isEmpty()) {
                        for (int slot = 0; slot < need.getQuantity(); slot++) count *= choices.size();
                    }
                }
                for (int i = 1; i < count; i++) {
                    jobs.add(new Job(order.recipe, order.feed, order.product, order.seconds, order.powder, order.dealloying, order.selective, i));
                }
            }
            // Balance by duration so the sweep runs alongside the normal industry tests.
            jobs.sort(Comparator.comparingDouble(Job::seconds).reversed());
            List<Lane> lanes = new ArrayList<>();
            for (int i = 0; i < plan.lanes; i++, position++) {
                var lane = new Lane(plan, x + 3 + position % 6 * 5, 148 + position / 36 * 16, z + 3 + position / 6 % 6 * 5, first);
                lanes.add(lane);
                test.step(0, lane::clear);
                test.step(4, lane::build);
                test.step(12, lane::assemble);
                if ("Centrifuge".equals(plan.machine)) test.step(first - 10, lane::inlet);
            }
            for (var job : jobs) {
                var lane = lanes.stream().min(Comparator.comparingInt(a -> a.next)).orElseThrow();
                int ticks = (int) Math.ceil(job.seconds * world.getTps() - 1e-6);
                test.step(lane.next, () -> lane.start(job));
                // Feed longer jobs through the ordinary energy port. Leave short jobs on a single charge.
                if (job.seconds * plan.rating * 20 > 10_000) {
                    for (int dt = 1; dt < ticks; dt += 3) test.step(lane.next + dt, lane::topUp);
                }
                test.step(lane.next + ticks - 1, () -> lane.before(job));
                test.step(lane.next + ticks + 1, () -> lane.collect(job));
                lane.next += ticks + 4;
                last = Math.max(last, lane.next);
            }
            for (var lane : lanes) test.step(lane.next, lane::clear);
        }
        return last + 5;
    }

    private final class Lane {
        final Plan plan;
        final int a, y, b;
        int next;
        boolean started;
        long supplied;
        PoweredMachine machine;

        Lane(Plan plan, int a, int y, int b, int next) {
            this.plan = plan;
            this.a = a;
            this.y = y;
            this.b = b;
            this.next = next;
        }

        void clear() {
            for (int height = y + 2; height >= y; height--) {
                for (int i = a - 1; i <= a + 1; i++) {
                    for (int j = b - 1; j <= b + 1; j++) {
                        if (Blocks.type(world, i, height, j) != BlockType.EMPTY) test.place(i, height, j, "air", UP);
                    }
                }
            }
        }

        void build() { test.place(a, y, b, "Circuitry_" + plan.machine, UP); }

        void assemble() {
            for (var part : Assemblies.of(world).missing(a, y, b)) {
                long p = part.pos();
                test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), part.part(), UP);
            }
        }

        void inlet() {
            test.expect(Blocks.place(world, a - 1, y, b, "Circuitry_Fluid_Module", ModulePlacement.rotation(EAST)),
                "supply a metered Centrifuge inlet at " + a + "," + y + "," + b);
        }

        void start(Job job) {
            machine = PoweredMachines.at(world, a, y, b);
            var port = ItemLookup.find(world, a, y, b, UP);
            started = false;
            if (machine == null || port == null || !Assemblies.isReady(world, a, y, b) || !machine.contents().isEmpty()) {
                test.fail("production lane not ready for " + job.recipe.getId() + " at " + a + "," + y + "," + b);
                return;
            }
            for (int i = 0; machine.powderAlloys() != job.powder || machine.dealloying() != job.dealloying; i++) {
                if (i >= 2 || !machine.cycleAlloys()) {
                    test.fail("cannot set alloy recovery before " + job.recipe.getId());
                    return;
                }
            }
            if (machine.selective() != job.selective && !machine.cycleProgram()) {
                test.fail("cannot select the product for " + job.recipe.getId());
                return;
            }
            if (MachineRecipes.ingredients(job.recipe).stream().anyMatch(m -> MobContainer.ITEM.equals(m.getItemId()))) {
                var imprint = new MobContainer.Imprint("Cow", 2, 2, 3).item();
                var damaged = imprint.withQuantity(2);
                test.expect(port.insert(imprint, true) == 0 && port.insert(imprint, false) == 0
                        && port.insert(damaged, true) == 0 && !machine.takes(damaged) && machine.input().isEmpty()
                        && port.insert(new ItemStack(MobContainer.ITEM, 16), true) == 16,
                    "only unused carriers are bulk materials for " + job.recipe.getId());
            }
            if (job.recipe.getId().startsWith("Circuitry_Reclaim_")) {
                String id = job.recipe.getInput()[0].getItemId();
                if (List.of("Furniture_Temple_Wind_Chest_Small", "Container_Bucket", "Bench_Furnace",
                        "Bench_Campfire", "Alchemy_Cauldron").contains(id)) {
                    var saved = new ItemStack(id).withMetadata("StoredItems", com.hypixel.hytale.codec.Codec.STRING, "keep");
                    test.expect(!machine.takes(saved) && port.insert(saved, true) == 0 && port.insert(saved, false) == 0
                            && machine.input().isEmpty(), job.recipe.getId() + " protects used storage and workstations");
                }
            }
            if (job.liquidOnly()) {
                for (short slot = 0; slot < machine.outputSlots(); slot++) {
                    machine.output().setItemStackForSlot(slot, new ItemStack("Rock_Stone", 100));
                }
            }
            supplied = machine.getCapacity();
            machine.setEnergy(supplied);
            // Feed the last ingredient first to expose order-dependent matches.
            int variant = job.variant;
            for (var need : MachineRecipes.ingredients(job.recipe).reversed()) {
                String id = need.getItemId();
                if (id == null && "Powered_Furnace".equals(plan.machine) && need.getResourceTypeId().startsWith("Rock_")) {
                    id = need.getResourceTypeId() + "_Cobble";
                }
                if (id == null && "Wood_Planks".equals(need.getResourceTypeId())) id = "Wood_Hardwood_Planks";
                if (id == null && "Sands".equals(need.getResourceTypeId())) {
                    id = SANDS.get(variant % SANDS.size());
                    variant /= SANDS.size();
                    var path = new ItemStack("Soil_Sand_White_Path_Half");
                    test.expect(port.insert(path, true) == 0 && port.insert(path, false) == 0,
                        "reject a half path before accepting " + id + " for " + job.recipe.getId());
                }
                var choices = alternatives(need.getResourceTypeId());
                if (id == null && !choices.isEmpty()) {
                    for (int i = 0; i < need.getQuantity(); i++, variant /= choices.size()) {
                        var part = new ItemStack(choices.get(variant % choices.size()));
                        if (port.insert(part, true) != 1 || port.insert(part, false) != 1) {
                            test.fail(job.recipe.getId() + " refused " + part.getItemId() + " for choice " + job.variant);
                            return;
                        }
                    }
                    continue;
                }
                int count = Math.max(1, need.getQuantity());
                var stack = new ItemStack(id, count);
                if (port.insert(stack, true) != count || port.insert(stack, false) != count) {
                    test.fail(job.recipe.getId() + " refused " + count + " " + id);
                    return;
                }
            }
            if (job.feed != null) {
                var inlet = FluidLookup.find(world, a - 1, y, b, WEST);
                var d = job.feed;
                if (inlet == null || inlet.insert(d.fluid, d.amount, true) != d.amount || inlet.amount() != 0
                        || inlet.insert(d.fluid, d.amount, false) != d.amount) {
                    test.fail(job.recipe.getId() + " refused " + d);
                    return;
                }
            }
            if (job.powder && (machine.cycleAlloys() || machine.toggleAlloys())) test.fail("a queued alloy may not switch programs");
            if (job.selective && machine.cycleProgram()) test.fail("a queued batch may not switch programs");
            started = true;
        }

        void topUp() {
            if (started) supplied += machine.insert(10_000, false);
        }

        void before(Job job) {
            if (started && (machine.progressShare() <= 0 || (!job.liquidOnly() && !machine.output().isEmpty()) || machine.input().isEmpty())) {
                test.fail(job.recipe.getId() + " one tick before completion, " + machine.status() + " " + machine.contents());
            }
        }

        void collect(Job job) {
            if (!started) return;
            var port = ItemLookup.find(world, a, y, b, DOWN);
            long paid = supplied - machine.getAmount();
            double due = job.seconds * plan.rating * 20;
            boolean ok = port != null && machine.input().isEmpty() && Math.abs(paid - due) < 1;
            String actual = machine.contents().toString();
            // Collect the last byproduct first. Neither its preview nor removal may take the primary output.
            if (job.liquidOnly()) {
                for (short slot = 0; slot < machine.outputSlots(); slot++) {
                    ok &= new ItemStack("Rock_Stone", 100).equals(machine.output().getItemStack(slot));
                    machine.output().removeItemStackFromSlot(slot);
                }
            }
            var outputs = job.liquidOnly() ? List.<ItemStack>of() : MachineRecipes.possible(job.recipe);
            for (var output : outputs.reversed()) {
                if (port == null) break;
                for (boolean simulate : new boolean[]{true, false}) {
                    var got = port.outputsOnly().extract(1000, s -> output.getItemId().equals(s.getItemId()), simulate);
                    ok &= !ItemStack.isEmpty(got) && got.getQuantity() == output.getQuantity() && got.isStackableWith(output);
                }
            }
            if (machine.isCentrifuge()) {
                var inlet = FluidLookup.find(world, a - 1, y, b, WEST);
                var outlet = machine.fluidPort(DOWN);
                var d = job.product;
                ok &= inlet != null && inlet.amount() == 0;
                if (d != null) ok &= outlet.extract(d.fluid, 16_000, true) == d.amount
                    && outlet.extract(d.fluid, 16_000, false) == d.amount;
                ok &= outlet.amount() == 0;
            }
            test.expect(ok && machine.contents().isEmpty(), "automated " + job.recipe.getId() + " measured " + paid + " E"
                + (job.variant == 0 ? "" : " variant " + job.variant)
                + (ok ? "" : " instead of " + due + " E or incorrect products " + actual + " " + machine.status()));
        }
    }
}
