package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import org.joml.Vector3d;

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
        test.step(6, () -> {
            for (int i = 9; i <= 14; i++) test.place(x + i, y, z, i == 11 ? "Soil_Dirt_Tilled" : "Soil_Dirt", UP);
            test.place(x + 9, y + 1, z, "Rock_Stone", UP);
            test.place(x + 10, y + 1, z, "Plant_Sapling_Oak", UP);
            test.place(x + 11, y + 1, z, "Plant_Crop_Wheat_Block", UP);
            test.place(x + 12, y + 1, z, "Soil_Snow_Half", UP);
        });
        test.step(14, this::passage);
    }

    private void passage() {
        long pos = BlockPos.pack(x + 9, y + 1, z);
        for (var name : new String[]{"sapling", "crop", "snow layer"}) {
            if (!test.expect(BlockMotion.carry(world, new long[]{pos}, EAST), "a moving block can clear a " + name)) return;
            pos = BlockPos.offset(pos, EAST);
        }
        test.later(8, () -> {
            var catchment = new SimpleItemContainer((short) 12);
            DroppedItems.collect(world, new Vector3d(x + 8, y - 2, z - 2), new Vector3d(x + 15, y + 5, z + 3),
                ContainerPort.of(catchment));
            var drops = Containers.stacks(catchment);
            test.expect(drops.stream().noneMatch(s -> "Rock_Stone".equals(s.getItemId()))
                && drops.stream().filter(s -> "Soil_Snow_Half".equals(s.getItemId())).mapToInt(s -> s.getQuantity()).sum() == 1,
                "only the displaced cover drops, including a single layer of snow · " + drops);
        });
        int lx = x + 13, ly = y + 1;
        long liquid = BlockPos.offset(pos, EAST);
        try {
            test.expect(Fluids.set(world, lx, ly, z, "Lava_Source", 9) && BlockMotion.path(world, liquid)
                && !BlockMotion.openWater(world, liquid) && BlockMotion.surface(world, liquid) == null
                && BlockMotion.carry(world, new long[]{pos}, EAST) && BlockMotion.carry(world, new long[]{liquid}, EAST)
                && "Lava_Source".equals(Fluids.fluid(world, lx, ly, z).getId()) && Fluids.level(world, lx, ly, z) == 9,
                "cross a lava source without consuming it or treating it as water for track placement");
        } finally {
            Fluids.set(world, lx, ly, z, null, 0);
        }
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
