package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Run every separation on its own machine, then test the handoff across mods. */
record SeparationTests(SelfTest test, World world, int x, int y, int z) {
    private record Run(String material, int count, String solid, int qty, String fluid, int amount) {}
    private static final List<Run> RUNS = List.of(
        new Run("Rock_Shale", 1, "Soil_Gravel", 1, "CrudeOil", 250),
        new Run("Rock_Shale_Cobble", 1, "Soil_Gravel", 1, "CrudeOil", 250),
        new Run("Plant_Crop_Corn_Item", 3, "Ingredient_Fibre", 1, "Biofuel", 250),
        new Run("Ingredient_Hay", 1, "Ingredient_Fibre", 3, "Biofuel", 750),
        new Run("Ingredient_Dough", 1, "Ingredient_Fibre", 2, "Biofuel", 1000),
        new Run("Infinite_Canister_CrudeOil", 1, "Circuitry_Carbon_Dust", 1, "HeavyOil", 750),
        new Run("Infinite_Canister_Naphtha", 1, "Circuitry_Plastic", 1, "Diesel", 500),
        new Run("Infinite_Canister_HeavyOil", 1, "Circuitry_Carbon_Dust", 2, "Naphtha", 500),
        new Run("Infinite_Canister_Biofuel", 1, "Circuitry_Plastic", 1, "Water", 500),
        new Run("Infinite_Canister_Steam", 1, "Ingredient_Salt", 1, "Water", 1000),
        // This recipe lives in a different pack, with its own name and a distinctive volume.
        new Run("SelfTest_Large_Load", 1, "Ingredient_Fibre", 1, "Water", 137)
    );
    private static final String[] LIQUIDS = {"CrudeOil", "HeavyOil", "Naphtha", "Diesel", "Biofuel", "Steam"};

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::place);
        test.step(12, this::build);
        test.step(211, this::load);
        test.step(326, this::drained);
        test.step(376, this::separate);
        test.step(394, this::blocked);
        test.step(552, this::finish);
        return 553;
    }

    private void clear() {
        for (int i = 0; i <= 20; i++) {
            for (int j = 0; j <= 11; j++) {
                for (int h = 2; h >= 0; h--) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void place() {
        for (int i = 0; i < RUNS.size(); i++) {
            test.place(x + 2 * i, y, z, PoweredMachine.CENTRIFUGE, UP);
        }
        for (int i = 0; i < LIQUIDS.length; i++) {
            int a = x + 3 * i;
            test.place(a, y + 1, z + 4, "Kinetic_Item_Drain", UP);
            test.place(a, y + 1, z + 5, "Circuitry_Fluid_Pipe", UP);
            test.place(a, y + 1, z + 6, "Kinetic_Spout", UP);
            test.place(a, y, z + 6, "Kinetic_Depot", UP);
            test.place(a, y, z + 10, "Kinetic_Industrial_Filter", UP);
        }
    }

    private void build() {
        for (int i = 0; i < RUNS.size(); i++) {
            test.place(x + 2 * i, y + 1, z, "Circuitry_Piston", UP);
        }
    }

    private void load() {
        for (int i = 0; i < RUNS.size(); i++) {
            int a = x + i * 2;
            Run run = RUNS.get(i);
            PoweredMachines.at(world, a, y, z).setEnergy(10_000);
            var port = ItemLookup.find(world, a, y + 1, z, UP);
            test.expect(port != null && port.insert(new ItemStack(run.material(), run.count()), false) == run.count(),
                "load " + run.material() + " via the assembled centrifuge");
        }
        for (int i = 0; i < LIQUIDS.length; i++) {
            int a = x + 3 * i;
            String liquid = LIQUIDS[i];
            var empty = new ItemStack(FluidContainers.EMPTY, 1);
            var full = FluidContainers.fill(empty, liquid);
            test.expect(full != null && liquid.equals(FluidContainers.fluid(full))
                && FluidContainers.empty(FluidContainers.drain(full)), "reversible " + liquid + " canister");
            var pipe = FluidPipe.at(world, a, y, z + 10);
            for (int click = 0; click < i; click++) {
                MechanicalPumps.adjust(world, a, y, z + 10, pipe, new BlockHit(UP, 0, .25, 0));
            }
            test.expect(pipe.filter().label.equals(liquid) && pipe.clone().filter() == pipe.filter(),
                "industrial filter dial selects " + liquid);
            var drain = ItemLookup.find(world, a, y + 1, z + 4, UP);
            var depot = ItemLookup.find(world, a, y, z + 6, UP);
            test.expect(drain.insert(full, false) == 1 && depot.insert(empty, false) == 1,
                "prime return and supply for " + liquid);
            com.hytaleinfinite.circuitry.transport.PipeInteraction.adjust(world, a, y + 1, z + 5,
                new BlockHit(NORTH, 0, 0, -.46));
        }
    }

    private void drained() {
        for (int i = 0; i < LIQUIDS.length; i++) {
            int a = x + 3 * i;
            var drain = ItemLookup.find(world, a, y + 1, z + 4, DOWN);
            var depot = ItemLookup.find(world, a, y, z + 6, DOWN);
            var returned = drain.extract(1, item -> true, false);
            var delivered = depot.extract(1, item -> true, false);
            test.expect(FluidContainers.empty(returned) && FluidContainers.fluid(delivered).equals(LIQUIDS[i])
                && FluidLookup.find(world, a, y + 1, z + 4, DOWN).amount() == 0
                && FluidLookup.find(world, a, y + 1, z + 6, UP).amount() == 0,
                LIQUIDS[i] + " transfers exactly once from drain through pipe into spout");
        }
    }

    private void separate() {
        for (int i = 0; i < RUNS.size(); i++) {
            int a = x + 2 * i;
            Run run = RUNS.get(i);
            var machine = PoweredMachines.at(world, a, y, z);
            var copies = PoweredMachine.CODEC.decode(PoweredMachine.CODEC.encode(machine, new ExtraInfo()), new ExtraInfo());
            var port = FluidLookup.find(world, a, y + 1, z, EAST);
            var result = ItemLookup.find(world, a, y, z, DOWN);
            var solid = result.extract(64, item -> run.solid().equals(item.getItemId()), false);
            test.expect(solid != null && solid.equals(new ItemStack(run.solid(), run.qty())) && port != null && !port.canInsert()
                && port.amount() == run.amount() && port.fluid().equals(run.fluid())
                && copies.outlet().equals(machine.outlet()), "separation of " + run.material() + " gives " + run.fluid()
                + " and " + run.solid() + " with saved output, got " + machine.outlet());
            if (run.material().startsWith("Infinite_Canister")) {
                test.expect(FluidContainers.empty(result.extract(1, item -> true, false)),
                    "return the container after separating " + run.material());
            }
        }
        var machine = PoweredMachines.at(world, x, y, z);
        machine.setEnergy(10_000);
        ItemLookup.find(world, x, y, z, UP).insert(new ItemStack("Ingredient_Dough", 1), false);
    }

    private void blocked() {
        var machine = PoweredMachines.at(world, x, y, z);
        test.expect(machine.status() == PoweredMachine.Status.DRAIN_OUTPUT && machine.getAmount() == 10_000,
            "no energy or feed lost while another liquid occupies the outlet");
        FluidPort port = FluidLookup.find(world, x, y, z, SOUTH);
        test.expect(port.extract("CrudeOil", 1000, true) == 250 && port.extract("CrudeOil", 1000, false) == 250
            && port.extract("CrudeOil", 1, false) == 0, "two pulls spend the same oil only once");
    }

    private void finish() {
        FluidPort port = FluidLookup.find(world, x, y, z, SOUTH);
        test.expect(port.amount() == 1000 && port.fluid().equals("Biofuel"),
            "a centrifuge resumes once its last product is collected");
        var rotor = PoweredMachines.at(world, x, y, z);
        var bag = new SimpleItemContainer((short) 2);
        var water = new ItemStack(FluidContainers.WATER);
        bag.setItemStackForSlot((short) 0, water);
        test.expect(rotor.exchange(bag, (short) 0, water, false)
            && rotor.feed(world, x, y, z).inlet().amount() == 1000 && port.amount() == 1000,
            "a hand-filled wash inlet accepts water without a module or a change to the biofuel outlet");
        GaugeRecoveryTests.centrifuge(test, rotor, rotor.feed(world, x, y, z).inlet(), port);
        var empty = bag.getItemStack((short) 0);
        test.expect(FluidContainers.empty(empty) && rotor.exchange(bag, (short) 0, empty, true)
            && "Biofuel".equals(FluidContainers.fluid(bag.getItemStack((short) 0))) && port.amount() == 0
            && !rotor.exchange(bag, (short) 0, empty, true), "a returned canister collects a full bucket of product once");
    }
}
