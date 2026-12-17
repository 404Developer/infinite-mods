package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

record WorkshopChestTests(SelfTest test, World world, int x, int y, int z) {
    private static final String WOOD = "Furniture_Crude_Chest_Small";

    void schedule() {
        test.step(11, () -> {
            test.place(x, y - 1, z, "Rock_Stone", UP);
            test.place(x, y, z, WOOD, UP);
            test.place(x, y, z + 1, DRILL, SOUTH);
            test.place(x, y, z + 2, "Rock_Stone", UP);
        });
        test.step(24, this::cut);
        test.step(130, this::depot);
        test.step(232, () -> {
            for (int i = x; i <= x + 1; i++) for (int j = z - 3; j <= z + 2; j++)
                for (int h = y; h >= y - 1; h--) Blocks.place(world, i, h, j, "air", UP);
        });
    }

    private void depot() {
        long at = BlockPos.pack(x, y, z + 2);
        test.place(x, y, z + 2, "Kinetic_Depot", UP);
        var depot = Depots.at(world, x, y, z + 2);
        var copper = new ItemStack("Ingredient_Bar_Copper", 7).withMetadata("Order", Codec.INTEGER, 45);
        var result = new ItemStack("Ingredient_Stick", 4);
        if (!test.expect(depot != null && depot.port(UP).insert(copper, false) == 7 && depot.make(2, java.util.List.of(result), false),
                "prepare a depot with a marked workpiece and finished goods")) return;
        var slots = BlockMotion.storage(world, at);
        depot.claim(true);
        test.expect(slots != null && slots.getCapacity() == 5 && !BlockMotion.carryable(world, at)
            && !WorkshopStep.run(world, new long[]{at}, EAST, new LongOpenHashSet(), false, true).moved(),
            "a claimed workpiece stays under the machine");
        test.later(7, () -> {
            boolean moved = WorkshopStep.run(world, new long[]{at}, EAST, new LongOpenHashSet(), false, true).moved();
            var landed = Depots.at(world, x + 1, y, z + 2);
            test.expect(moved && landed != null && slots != null && slots.isEmpty()
                && copper.withQuantity(5).equals(landed.held()) && landed.contents().equals(java.util.List.of(result, copper.withQuantity(5))),
                "a workshop lifts the central stack and results once into their correct slots");
            if (landed != null) {
                test.expect(result.equals(landed.port(UP).extract(64, s -> true, false))
                    && copper.withQuantity(5).equals(landed.port(UP).extract(64, s -> true, false)),
                    "the landed depot still serves its results first");
            }
        });
    }

    private void cut() {
        long chest = BlockPos.pack(x, y, z);
        var frame = new long[]{chest, BlockPos.offset(chest, DOWN), BlockPos.offset(chest, SOUTH)};
        var source = BlockMotion.storage(world, chest);
        if (!test.expect(source != null, "a closed one-cell chest has usable work slots")) return;
        var parcel = new ItemStack("Ingredient_Bar_Iron", 3).withMetadata("Batch", Codec.INTEGER, 710);
        short last = (short) (source.getCapacity() - 1);
        source.setItemStackForSlot(last, parcel);
        var component = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x, y, z);
        component.setDroplist("Pending");
        test.expect(WorkshopStep.run(world, frame, EAST, new LongOpenHashSet(), false, true).blocked()
            && parcel.equals(source.getItemStack(last)), "unresolved loot cannot become working storage");
        component.setDroplist(null);
        test.when(() -> WorkshopStep.run(world, frame, EAST, new LongOpenHashSet(), false, true).moved(), 55, () -> {
            long landed = BlockPos.offset(chest, EAST);
            var slots = BlockMotion.storage(world, landed);
            if (!test.expect(slots != null && parcel.equals(slots.getItemStack(last)) && source.isEmpty(),
                    "a moving drill preserves the ordinary chest's last slot through departure")) return;
            test.expect(slots.countItemStacks(s -> "Rock_Stone_Cobble".equals(s.getItemId())) == 1,
                "a moving drill deposits the cut in the ordinary chest");
            test.place(x + 1, y, z - 1, ITEMS, NORTH);
            test.place(x + 1, y, z - 3, ITEMS, SOUTH);
            var parked = new long[]{landed, BlockPos.offset(landed, DOWN), BlockPos.offset(landed, NORTH)};
            test.later(4, () -> test.when(() -> {
                WorkshopStep.prepare(world, parked, EAST, new LongOpenHashSet(), true, true, parked[0]);
                return ItemLookup.find(world, x + 1, y, z - 3, WEST) != null;
            }, 24, () -> {
                var dock = ItemLookup.find(world, x + 1, y, z - 3, WEST);
                if (!test.expect(dock != null, "dock discovers an ordinary chest")) return;
                WorkshopStep.prepare(world, parked, EAST, new LongOpenHashSet(), true, true, parked[0]);
                test.expect(parcel.equals(dock.extract(3, parcel::isStackableWith, false))
                    && slots.getItemStack(last) == null, "a live dock can select the original tagged stack");
                var now = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x + 1, y, z);
                now.setDroplist("Pending");
                test.expect(dock.insert(parcel, false) == 0 && slots.getItemStack(last) == null,
                    "a cached dock refuses an ordinary chest after it becomes unavailable");
                now.setDroplist(null);
            }));
        });
    }
}
