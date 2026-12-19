package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;

import static com.hytaleinfinite.api.world.Direction.*;

record TravellingPlantTests(SelfTest test, World world, int x, int y, int z) {
    private static final String[] PLANTS = {"Plant_Crop_Wheat_Block", "Plant_Sapling_Oak", "Plant_Flower_Common_White",
        "Plant_Grass_Lush"};

    void schedule() {
        test.step(5, () -> {
            for (int i = 0; i < PLANTS.length; i++) {
                test.place(x + i, y, z, i == 0 ? "Soil_Dirt_Tilled" : "Soil_Dirt", UP);
                test.place(x + i, y + 1, z, PLANTS[i], UP);
            }
        });
        test.step(10, this::move);
    }

    private void move() {
        long[] cells = new long[PLANTS.length * 2];
        for (int i = 0; i < PLANTS.length; i++) {
            long base = BlockPos.pack(x + i, y, z), top = BlockPos.offset(base, UP);
            test.expect(BlockMotion.carryable(world, base) && BlockMotion.carryable(world, top)
                && BlockMotion.attachedTo(world, top, base), "collect the plant on its moving soil " + PLANTS[i]);
            cells[2 * i] = base;
            cells[2 * i + 1] = top;
        }
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y, z);
        var crop = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y + 1, z);
        if (!test.expect(soil != null && crop != null, "the moving field is planted")) return;
        soil.setFertilized(true);
        soil.setPlanted(true);
        crop.setGrowthProgress(.375f);
        test.expect(!BlockMotion.carry(world, new long[]{cells[1]}, SOUTH), "keep roots on the moving soil");
        if (!test.expect(BlockMotion.carry(world, cells, SOUTH), "move four planted soil blocks together")) return;
        var saved = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y, z + 1);
        var growing = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y + 1, z + 1);
        test.expect(saved != null && saved.isPlanted() && saved.isFertilized() && growing != null
            && growing.getGrowthProgress() == .375f, "retain crop progress and soil treatment");
        test.later(10, () -> {
            for (int i = 0; i < PLANTS.length; i++) {
                test.expect(PLANTS[i].equals(Blocks.withoutState(Blocks.type(world, x + i, y + 1, z + 1)).getId())
                    && BlockMotion.clear(world, cells[2 * i + 1]), "the plant stays on its new soil " + PLANTS[i]);
            }
        });
    }
}
