package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import it.unimi.dsi.fastutil.longs.LongSet;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

record RollerBedTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BRICK = "Soil_Clay_Brick";

    void schedule() {
        test.step(11, () -> {
            for (int i : new int[]{0, 2, 4, 6}) {
                test.place(x + i, y, z, ROLLER, DOWN);
                test.place(x + i, y, z - 1, CHEST, UP);
                if (i < 4) test.place(x + i, y - (i == 0 ? 13 : 14), z, "Rock_Stone", UP);
                else for (int side = -3; side <= 3; side++) test.place(x + i, y - 4, z + side, "Rock_Stone", UP);
            }
        });
        test.step(18, () -> {
            for (int i : new int[]{0, 2, 4, 6}) {
                int supply = i == 6 ? 14 : 15;
                var hold = ItemLookup.find(world, x + i, y, z - 1, UP);
                test.expect(hold != null && hold.insert(new ItemStack(BRICK, supply), false) == supply, "supply clay bricks for a road");
                if (i >= 4) for (int n = 0; n < 3; n++) configure(world, x + i, y, z, null, false);
                configure(world, x + i, y, z, new ItemStack(BRICK), false);
            }
        });
        for (int tick = 26; tick < 144; tick += 3) test.step(tick, () -> {
            for (int i : new int[]{0, 2, 4, 6}) {
                var frame = new long[]{BlockPos.pack(x + i, y, z), BlockPos.pack(x + i, y, z - 1)};
                WorkshopStep.prepare(world, frame, EAST, LongSet.of(), true, true, frame[0]);
            }
        });
        test.step(149, () -> {
            test.expect(count(0) == 3 && column(0, 0, 12), "roller pays for all twelve clay blocks from bedrock to grade");
            test.expect(count(2) == 14 && BRICK.equals(Blocks.type(world, x + 2, y - 1, z).getId())
                    && Blocks.type(world, x + 2, y - 2, z) == BlockType.EMPTY,
                "a paver spends one road block across a dry gap beyond its foundation depth");
            for (int side = -3; side <= 3; side++) {
                int height = Math.min(3, 4 - Math.abs(side));
                test.expect(column(4, side, height), "a three-wide road has a sloped shoulder · " + side);
                test.expect(column(6, side, 0), "a short supply leaves the bank untouched · " + side);
            }
            test.expect(count(4) == 0 && count(6) == 14, "the complete bank costs fifteen blocks, no repeated charges");
        });
        test.step(218, () -> {
            for (int i : new int[]{0, 2, 4, 6}) for (int side = -3; side <= 3; side++) {
                for (int h = 0; h <= (i < 4 && side == 0 ? 14 : 4); h++)
                    if (Blocks.type(world, x + i, y - h, z + side) != BlockType.EMPTY)
                        Blocks.place(world, x + i, y - h, z + side, "air", UP);
            }
        });
    }

    private boolean column(int i, int side, int height) {
        int depth = i == 0 ? 12 : i == 2 ? 13 : 3;
        for (int j = 0; j < depth; j++) {
            var type = Blocks.type(world, x + i, y - depth + j, z + side);
            if (j < height ? !BRICK.equals(type.getId()) : type != BlockType.EMPTY) return false;
        }
        return true;
    }

    private int count(int i) {
        return MobileHold.at(world, x + i, y, z - 1).contents().stream().mapToInt(ItemStack::getQuantity).sum();
    }
}
