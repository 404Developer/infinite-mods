package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.storage.BulkStore;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.transport.ItemSplitter;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.ItemDrain;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.kinetic.fluid.Spout;
import com.hytaleinfinite.kinetic.machine.Millstones;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burners;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** A powered mill, a charged burner and a full basin move as one load. */
record TravellingMachineTests(SelfTest test, World world, int x, int y, int z) {
    private static final String[] ROW = {"Millstone", "Basin", "Burner", "Press", "Mixer", "Fan", "Crushing_Wheel",
        "Mechanical_Crafter", "Sequenced_Gearshift", "Rotation_Speed_Controller", "Chute", "Smart_Chute"};

    void schedule() {
        tanks();
        test.step(5, this::power);
        test.step(5, this::storage);
        test.step(5, () -> {
            for (int i = 0; i < ROW.length; i++) test.place(x + i, y, z, "Kinetic_" + ROW[i], UP);
            test.place(x, y - 1, z, "Kinetic_Creative_Motor", UP);
        });
        test.step(9, () -> {
            test.expect(KineticSource.set(world, x, y - 1, z, 256)
                && Millstones.at(world, x, y, z).port(null).insert(new ItemStack("Plant_Crop_Wheat_Item", 5), false) == 5
                && Basins.at(world, x + 1, y, z).insert(new ItemStack("Ingredient_Bar_Iron", 3), false) == 3
                && Burners.use(world, x + 2, y, z, new ItemStack("Ingredient_Charcoal")) == 1,
                "load the moving mill, basin and burner");
            for (int i = 0; i < ROW.length; i++) test.expect(BlockMotion.carryable(world, BlockPos.pack(x + i, y, z)),
                "allow a travelling " + ROW[i]);
        });
        test.step(12, () -> move(0));
        test.step(16, () -> move(1));
        test.step(20, () -> move(0));
        test.step(24, () -> move(1));
        test.step(32, this::finish);
    }

    private void storage() {
        int h = y + 2;
        String[] row = {"Carry_Case", "Bulk_Store", "Portable_Tank", "Item_Splitter", "Item_Filter", "Item_Pipe",
            "Fluid_Pipe", "Pipe_Booster", "Fluid_Tank", "Portable_Tank_Large", "Bulk_Store_Large"};
        long[] cells = new long[row.length];
        for (int i = 0; i < row.length; i++) {
            test.place(x + i, h, z, "Circuitry_" + row[i], UP);
            cells[i] = BlockPos.pack(x + i, h, z);
        }
        test.later(5, () -> {
            var stack = new ItemStack("Ingredient_Bar_Copper", 13);
            var splitter = ItemSplitter.at(world, x + 3, h, z);
            splitter.setOutput(NORTH, true);
            test.expect(CarryCase.at(world, x, h, z).insert(stack, false) == 13
                && BulkStore.at(world, x + 1, h, z).insert(stack, false) == 13
                && PortableTank.at(world, x + 2, h, z).insert("Water", 717, false) == 717
                && splitter.port(UP).insert(stack, false) == 13, "load all four moving stores");
            for (int i = 0; i < row.length; i++) test.expect(BlockMotion.carryable(world, cells[i]), "carry " + row[i]);
            if (!test.expect(BlockMotion.carry(world, cells, SOUTH), "move cases, stores, splitter and pipes")) return;
            test.expect(CarryCase.at(world, x, h, z + 1).used() == 1
                && BulkStore.at(world, x + 1, h, z + 1).count() == 13
                && PortableTank.at(world, x + 2, h, z + 1).amount() == 717, "move the exact cargo without dropping a packed store");
            long at = BlockPos.offset(cells[3], SOUTH);
            test.expect(BlockMotion.carry(world, java.util.Map.of(at, at), UP, 1), "turn the loaded splitter in place");
            var turned = ItemSplitter.at(world, x + 3, h, z + 1);
            test.expect(turned.count() == 13 && !turned.output(NORTH) && turned.reserved(EAST) + turned.reserved(WEST) == 13,
                "turn the reserved quantities together with the output");
        });
    }

    private void power() {
        int h = y + 7;
        String[] row = {"Battery", "High_Capacity_Battery", "Fuel_Generator", "Steam_Boiler", "Charge_Station",
            "Advanced_Cable", "Pulverizer", "Block_Placer", "Tree_Cutter", "Fertilizer", "Cell_Reclaimer",
            "Rune_Loom", "Cable", "Fluid_Pump"};
        long[] cells = new long[row.length];
        for (int i = 0; i < row.length; i++) {
            test.place(x + i, h, z, "Circuitry_" + row[i], i == 3 ? EAST : UP);
            cells[i] = BlockPos.pack(x + i, h, z);
        }
        test.later(5, () -> {
            test.expect(BlockMotion.attachedTo(world, cells[3], cells[2])
                && !BlockMotion.carry(world, new long[]{cells[3]}, SOUTH), "a steam jacket must move with its host");
            for (int i = 0; i < row.length; i++) test.expect(BlockMotion.carryable(world, cells[i]), "carry " + row[i]);
            var fuel = new ItemStack("Ingredient_Charcoal", 4);
            test.expect(EnergyLookup.find(world, x, h, z, null).insert(231, false) == 231
                && BlockSides.setEnergy(world, x, h, z, NORTH, SideMode.OFF)
                && Generators.at(world, x + 2, h, z).port(UP).insert(fuel, false) == 4, "charge the battery and fuel the generator");
            if (!test.expect(BlockMotion.carry(world, cells, SOUTH), "move the electrical workshop")) return;
            var generator = Generators.at(world, x + 2, h, z + 1);
            test.expect(generator.contents().equals(List.of(fuel)) && BlockSides.energy(world, x, h, z + 1, NORTH) == SideMode.OFF
                && EnergyLookup.find(world, x, h, z + 1, null).getAmount() == 231, "keep fuel, charge and socket settings");
            generator.fuel().clear();
            long next = BlockPos.offset(cells[0], SOUTH);
            test.expect(BlockMotion.carry(world, java.util.Map.of(next, next), UP, 1)
                && BlockSides.energy(world, x, h, z + 1, NORTH) != SideMode.OFF
                && (BlockSides.energy(world, x, h, z + 1, EAST) == SideMode.OFF
                    || BlockSides.energy(world, x, h, z + 1, WEST) == SideMode.OFF),
                "a disabled energy port follows the battery's rotation");
            for (int i = 0; i < row.length; i++) test.place(x + i, h, z + 1, "air", UP);
        });
    }

    private void tanks() {
        int h = y + 4;
        String[] line = {"Fluid_Pipe", "Filtered_Fluid_Pipe", "Glass_Fluid_Pipe", "Encased_Fluid_Pipe",
            "Industrial_Filter", "Mechanical_Pump", "Fluid_Valve", "Spout", "Item_Drain"};
        test.step(5, () -> {
            test.place(x, h, z, "Kinetic_Fluid_Tank", UP);
            test.place(x, h + 1, z, "Kinetic_Fluid_Tank", UP);
            for (int i = 0; i < line.length; i++) test.place(x + 3 + i, h, z, "Kinetic_" + line[i], UP);
        });
        test.step(10, () -> {
            var port = KineticTank.at(world, x, h, z).fluidPort(null);
            int cap = KineticTank.capacityPerSection();
            test.expect(KineticTank.sections(port) == 2 && port.insert("Water", cap + 251, false) == cap + 251,
                "load a full tank and part of the next section");
            test.expect(BlockMotion.carry(world, new long[]{BlockPos.pack(x, h, z), BlockPos.pack(x, h + 1, z)}, UP)
                && !port.canExtract(), "overlap two moving tank sections and retire the former port");
            var bar = new ItemStack("Ingredient_Bar_Copper");
            test.expect(Spout.at(world, x + 10, h, z).insert("Water", 375, false) == 375
                && ItemDrain.at(world, x + 11, h, z).port(WEST).insert(bar, false) == 1
                && MechanicalPumps.toggle(world, x + 3, h, z, NORTH), "fill the spout, load the drain and close a pipe end");
            long[] array = new long[line.length];
            for (int i = 0; i < line.length; i++) {
                array[i] = BlockPos.pack(x + i + 3, h, z);
                test.expect(BlockMotion.carryable(world, array[i]), "carry a " + line[i]);
            }
            if (test.expect(BlockMotion.carry(world, array, SOUTH), "move a complete row of fluid equipment")) {
                var pipe = FluidPipe.at(world, x + 3, h, z + 1);
                test.expect(!pipe.open(NORTH) && pipe.open(SOUTH) && Spout.at(world, x + 10, h, z + 1).amount() == 375
                    && bar.equals(ItemDrain.at(world, x + 11, h, z + 1).port(DOWN).extract(1, i -> true, false)),
                    "preserve closed sockets, fluid and the single item riding the drain");
                long origin = BlockPos.offset(array[0], SOUTH);
                test.expect(BlockMotion.carry(world, java.util.Map.of(origin, origin), UP, 1)
                    && FluidPipe.at(world, x + 3, h, z + 1).open(NORTH)
                    && FluidPipe.at(world, x + 3, h, z + 1).open(WEST) != FluidPipe.at(world, x + 3, h, z + 1).open(EAST),
                    "a plugged pipe end rotates with the build");
            }
        });
        test.step(15, () -> {
            var tank = KineticTank.at(world, x, h + 1, z);
            var port = tank.fluidPort(null);
            test.expect(KineticTank.sections(port) == 2 && port.amount() == KineticTank.capacityPerSection() + 251
                && tank.storedAmount() == KineticTank.capacityPerSection(), "rejoin one tank with exactly the original water");
            test.expect(BlockMotion.carry(world, new long[]{BlockPos.pack(x, h + 1, z)}, EAST),
                "carry just the lower section away");
        });
        test.step(20, () -> {
            var lower = KineticTank.at(world, x + 1, h + 1, z).fluidPort(null);
            var upper = KineticTank.at(world, x, h + 2, z).fluidPort(null);
            test.expect(lower != upper && lower.amount() == KineticTank.capacityPerSection() && upper.amount() == 251,
                "a partial move does not also pay the carried water to the remaining section");
            test.place(x + 1, h + 1, z, "air", UP);
            test.place(x, h + 2, z, "air", UP);
            for (int i = 0; i < line.length; i++) test.place(x + i + 3, h, z + 1, "air", UP);
        });
    }

    private void move(int dz) {
        var cells = new long[ROW.length + 1];
        for (int i = 0; i < ROW.length; i++) cells[i] = BlockPos.pack(x + i, y, z + dz);
        cells[ROW.length] = BlockPos.pack(x, y - 1, z + dz);
        int next = z + 1 - dz;
        if (!test.expect(BlockMotion.carry(world, cells, dz == 0 ? SOUTH : NORTH), "shift the working machine row")) return;
        test.expect(BlockMotion.clear(world, cells[0]) && Float.valueOf(256).equals(KineticSource.get(world, x, y - 1, next))
            && Basins.at(world, x + 1, y, next).contents().equals(List.of(new ItemStack("Ingredient_Bar_Iron", 3)))
            && Burners.at(world, x + 2, y, next).left() > 0,
            "keep speed, inventory and fuel during a working move");
    }

    private void finish() {
        test.expectSpeed(x, y, z, 256, "a travelling mill keeps its own motor");
        var flour = new ArrayList<ItemStack>();
        var bars = new ArrayList<ItemStack>();
        Millstones.use(world, x, y, z, null, flour);
        Basins.use(world, x + 1, y, z, null, bars);
        test.expect(flour.equals(List.of(new ItemStack("Ingredient_Flour"))) && bars.equals(List.of(new ItemStack("Ingredient_Bar_Iron", 3))),
            "the travelling mill completes one batch and the basin returns the same bars · " + flour + " " + bars);
        test.expect(DroppedItems.within(world, new Vector3d(x - 1, y - 7, z - 1), new Vector3d(x + ROW.length, y + 2, z + 3)).isEmpty(),
            "no ingredient drops at old machine positions");
        for (int i = 0; i < ROW.length; i++) test.place(x + i, y, z, "air", UP);
        test.place(x, y - 1, z, "air", UP);
    }
}
