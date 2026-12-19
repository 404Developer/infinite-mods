package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Native filler cells move as part of one object with one set of slots. */
record TravellingFurnitureTests(SelfTest test, World world, int x, int y, int z) {
    void schedule() {
        String[] blocks = {"Furniture_Crude_Door", "Furniture_Crude_Bed", "Furniture_Crude_Table",
            "Furniture_Village_Chair", "Bench_WorkBench", "Bench_Furnace", "Bench_Tannery", "Bench_Salvage"};
        for (int i = 0; i < blocks.length; i++) {
            String name = blocks[i];
            int bx = x + 5 * (i % 4), by = y + 4 * (i / 4);
            test.step(5, () -> {
                if (by == y) test.place(bx, by - 1, z, Bearings.MECHANICAL, UP);
                test.place(bx, by, z, "Rock_Stone", UP);
                test.expect(Blocks.place(world, bx, by + 1, z, name, RotationTuple.NONE), "set up travelling " + name);
            });
            test.step(13, () -> carry(name, bx, by));
        }
    }

    private void carry(String name, int bx, int by) {
        long base = BlockPos.pack(bx, by, z), top = BlockPos.offset(base, UP);
        var spaces = Blocks.spaces(world, bx, by + 1, z);
        var load = new HashSet<Long>();
        load.add(base);
        load.add(top);
        if (!test.expect(BlockMotion.attachedTo(world, top, base)
                && BlockMotion.collectFurniture(world, top, name, load::add) && load.size() == spaces.length + 1,
                "collect the complete footprint of " + name + " · " + spaces.length)) return;
        test.expect(load.stream().allMatch(pos -> BlockMotion.carryable(world, pos)), "a carrier can select all of " + name);
        if (by == y) {
            test.expect(Bearings.toggle(world, bx, by - 1, z)
                && Bearing.at(world, bx, by - 1, z).size() == load.size()
                && Bearings.toggle(world, bx, by - 1, z), "a bearing takes every cell of " + name);
            test.place(bx, by - 1, z, "air", UP);
        }
        if (spaces.length > 1) test.expect(!BlockMotion.carry(world, new long[]{base, top}, EAST),
            "refuse to shear a filler from " + name);
        if (name.endsWith("_Door")) {
            var original = load.stream().mapToLong(Long::longValue).toArray();
            var raised = load.stream().mapToLong(cell -> BlockPos.offset(cell, UP)).toArray();
            test.expect(BlockMotion.carry(world, original, UP)
                && Blocks.origin(world, bx, by + 3, z) == BlockPos.offset(top, UP)
                && BlockMotion.carry(world, raised, DOWN) && Blocks.origin(world, bx, by + 2, z) == top,
                "a door crosses its own upper cell in both directions without losing its hinge");
        }
        var table = BlockEntities.get(BenchBlock.getComponentType(), world, bx, by + 1, z);
        var processor = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, bx, by + 1, z);
        var fuel = new ItemStack("Ingredient_Charcoal", 6);
        if (table != null) table.setUpgradeItems(new ItemStack[]{new ItemStack("Ingredient_Bar_Copper", 2)});
        if (processor != null && processor.getFuelContainer() != null) processor.getFuelContainer().addItemStack(fuel);
        var items = processor == null ? List.of() : Containers.stacks(processor.getItemContainer());
        var turn = new HashMap<Long, Long>();
        for (long pos : load) {
            long to = BlockPos.pack(bx + 1 + BlockPos.z(pos) - z, BlockPos.y(pos), z - (BlockPos.x(pos) - bx));
            turn.put(pos, to);
        }
        if (!test.expect(BlockMotion.carry(world, turn, UP, 1), "translate and turn " + name)) return;
        test.later(6, () -> {
            var landed = Blocks.withoutState(Blocks.type(world, bx + 1, by + 1, z));
            test.expect(landed != null && name.equals(landed.getId())
                && Blocks.spaces(world, bx + 1, by + 1, z).length == spaces.length
                && java.util.Arrays.stream(spaces).allMatch(p -> {
                    long cell = turn.get(p);
                    return Blocks.origin(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)) == turn.get(top);
                }), "all parts point to the new origin of " + name);
            if (table != null) {
                var next = BlockEntities.get(BenchBlock.getComponentType(), world, bx + 1, by + 1, z);
                test.expect(next != null && next.getUpgradeItems() != null && next.getUpgradeItems().length == 1
                    && next.getUpgradeItems()[0].getQuantity() == 2, "keep upgrades on " + name);
                if (next != null) next.setUpgradeItems(new ItemStack[0]);
            }
            if (processor != null) {
                var next = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, bx + 1, by + 1, z);
                test.expect(next != null && items.equals(Containers.stacks(next.getItemContainer())),
                    "retain the working slots of " + name);
                if (next != null) next.getItemContainer().clear();
            }
            test.place(bx + 1, by + 1, z, "air", UP);
            test.place(bx + 1, by, z, "air", UP);
        });
    }
}
