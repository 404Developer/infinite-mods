package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.machine.SawPlants;
import com.hytaleinfinite.kinetic.machine.TreeFelling;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;

record SawPlantTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BAMBOO = "Wood_Bamboo_Trunk";
    private static final String CACTUS = "Plant_Cactus_3";
    private static final String CAP = "Plant_Crop_Mushroom_Block_Red";
    private static final String WEED = "Plant_Seaweed_Grass_Stack";
    private static final String PUMPKIN = "Plant_Crop_Pumpkin_Block";
    private static final String REED = "Plant_Reeds_Arid";
    private static final String OAK = "Wood_Oak_Trunk";
    private static final String[] ROW = {BAMBOO, CACTUS, CAP + "_Trunk", WEED, PUMPKIN, PUMPKIN, REED};

    int schedule() {
        test.step(1, this::clear);
        test.step(10, this::build);
        test.step(14, this::start);
        test.step(114, this::check);
        test.step(118, this::clear);
        test.step(122, this::woods);
        test.step(126, this::sawWoods);
        test.step(169, () -> {
            var lines = Inspector.inspect(world, lane(0), y, z + 1);
            test.expect(is(0, 0, OAK) && is(0, 1, OAK) && lines.stream().anyMatch(s -> s.contains("Remove glue")),
                "a bound branch holds the complete tree and identifies the obstruction · " + lines);
            test.expect(Bonds.release(world, BlockPos.pack(lane(0), y + 1, z + 2)) == 1, "free the held branch");
        });
        test.step(213, this::checkWoods);
        test.step(218, this::clear);
        return 220;
    }

    private int lane(int i) { return x + 4 * i; }

    private void clear() {
        for (int i = 0; i < ROW.length; i++) for (int b = -1; b <= 1; b++) for (int a = 0; a <= 3; a++) {
            for (int h = 4; h >= -2; h--) {
                Blocks.place(world, lane(i) + b, y + h, z + a, "air", UP);
                Fluids.set(world, lane(i) + b, y + h, z + a, null, 0);
            }
        }
    }

    private boolean is(int i, int h, String id) {
        var type = Blocks.withoutState(Blocks.type(world, lane(i), y + h, z + 2));
        return type != null && id.equals(type.getId());
    }

    private void build() {
        for (int i = 0; i < ROW.length; i++) {
            int u = lane(i);
            test.place(u, y, z, "Kinetic_Creative_Motor", SOUTH);
            KineticSource.set(world, u, y, z, 0);
            test.place(u, y, z + 1, "Kinetic_Mechanical_Saw", SOUTH);
            test.place(u, y - 2, z + 2, "Soil_Dirt", UP);
            boolean tall = i == 0 || i == 1 || i == 3;
            test.place(u, y - 1, z + 2, tall ? ROW[i] : i == 4 || i == 5 ? "Soil_Dirt_Tilled" : "Soil_Dirt", UP);
            test.place(u, y, z + 2, ROW[i], UP);
            if (tall || i == 2) {
                test.place(u, y + 1, z + 2, ROW[i], UP);
                test.place(u, y + 2, z + 2, i == 2 ? CAP : ROW[i], UP);
            }
        }
        test.place(lane(2) + 1, y + 2, z + 2, CAP, UP);
        for (int h = -1; h <= 2; h++) Fluids.set(world, lane(3), y + h, z + 2, "Water_Source", 9);
        test.expect(Blocks.setState(world, lane(4), y, z + 2, "StageFinal"), "one pumpkin reaches harvest time");
    }

    private void start() {
        for (int i = 0; i < ROW.length; i++) {
            var plan = TreeFelling.plan(world, BlockPos.pack(lane(i), y, z + 2));
            int expected = i == 2 ? 4 : i == 5 ? 0 : i >= 4 ? 1 : 3;
            test.expect(plan.length == expected && is(i, 0, ROW[i]), "cut plan for " + ROW[i] + " · " + plan.length);
            KineticSource.set(world, lane(i), y, z, 256);
        }
    }

    private void woods() {
        int s = lane(4);
        test.place(s, y, z, "Kinetic_Creative_Motor", SOUTH);
        test.place(s, y, z + 1, "Kinetic_Mechanical_Saw", SOUTH);
        test.place(s, y - 1, z + 2, "Soil_Dirt", UP);
        test.place(s, y, z + 2, OAK, UP);
        test.place(s + 1, y + 1, z + 3, OAK, UP);
        test.place(s, y + 2, z + 2, OAK, UP);
        test.place(s, y + 3, z + 2, "Plant_Leaves_Oak", UP);
        test.place(s - 1, y - 1, z + 3, "Soil_Dirt", UP);
        for (int h = 0; h <= 2; h++) test.place(s - 1, y + h, z + 3, OAK, UP);
        test.place(s - 1, y + 3, z + 3, "Plant_Leaves_Oak", UP);
        for (int i : new int[]{0, 2}) {
            int u = lane(i);
            test.place(u, y, z, "Kinetic_Creative_Motor", SOUTH);
            test.place(u, y, z + 1, "Kinetic_Mechanical_Saw", SOUTH);
            test.place(u, y - 2, z + 2, "Rock_Slate", UP);
            test.place(u, y - 1, z + 2, i == 0 ? OAK : "Wood_Oak_Roots", UP);
            test.place(u, y, z + 2, OAK, UP);
            test.place(u, y + 1, z + 2, OAK, UP);
            test.place(u + 1, y + 1, z + 2, OAK, EAST);
            test.place(u + 1, y + 2, z + 2, "Plant_Leaves_Oak", UP);
        }
    }

    private void sawWoods() {
        long branch = BlockPos.pack(lane(0), y + 1, z + 2);
        test.expect(Bonds.join(world, branch, BlockPos.offset(branch, EAST)) == 1, "bond a branch above the saw");
        int s = lane(4);
        long base = BlockPos.pack(s, y, z + 2);
        var cut = TreeFelling.plan(world, base);
        test.expect(cut.length == 4 && cut[3] == base && cut[0] == BlockPos.offset(base, 0, 3, 0),
            "follow both upward diagonals and only their own leaves · " + cut.length);
        test.expect(KineticSource.set(world, s, y, z, 256), "start the saw beside the second oak");
        for (int i : new int[]{0, 2}) {
            var plan = TreeFelling.plan(world, BlockPos.pack(lane(i), y, z + 2));
            test.expect(plan.length == (i == 0 ? 4 : 5), "follow a sideways trunk and include only attached roots · " + plan.length);
            KineticSource.set(world, lane(i), y, z, 256);
        }
    }

    private void checkWoods() {
        int s = lane(4);
        test.expect(is(4, 0, BlockType.EMPTY_KEY) && is(4, 2, BlockType.EMPTY_KEY) && is(4, 3, BlockType.EMPTY_KEY)
                && Blocks.type(world, s + 1, y + 1, z + 3) == BlockType.EMPTY,
            "stepped trunk, branch, tip and crown after sawing · " + Blocks.type(world, s, y, z + 2).getId()
                + "/" + Blocks.type(world, s + 1, y + 1, z + 3).getId() + "/" + Blocks.type(world, s, y + 2, z + 2).getId()
                + "/" + Blocks.type(world, s, y + 3, z + 2).getId() + " @ "
                + com.hytaleinfinite.api.kinetic.KineticNetworks.of(world).speed(s, y, z + 1));
        test.expect(OAK.equals(Blocks.type(world, s - 1, y, z + 3).getId())
                && OAK.equals(Blocks.type(world, s - 1, y + 2, z + 3).getId())
                && "Plant_Leaves_Oak".equals(Blocks.type(world, s - 1, y + 3, z + 3).getId()),
            "a second tree rooted diagonally beside the cut retains its wood and leaves");
        test.expect(is(0, -1, OAK) && is(2, -1, BlockType.EMPTY_KEY),
            "a high cut leaves the stump and a low cut gathers connected root blocks");
        for (int i : new int[]{0, 2}) test.expect(is(i, 0, BlockType.EMPTY_KEY) && is(i, 1, BlockType.EMPTY_KEY)
                && Blocks.type(world, lane(i) + 1, y + 1, z + 2) == BlockType.EMPTY
                && Blocks.type(world, lane(i) + 1, y + 2, z + 2) == BlockType.EMPTY,
            "cut the overhanging trunk and leaf crown at lane " + i);
    }

    private void check() {
        for (int i : new int[]{0, 1, 3}) {
            test.expect(is(i, -1, ROW[i]) && is(i, 0, BlockType.EMPTY_KEY) && is(i, 1, BlockType.EMPTY_KEY)
                && is(i, 2, BlockType.EMPTY_KEY), "the blade leaves the foot of " + ROW[i]);
        }
        test.expect(is(2, 0, BlockType.EMPTY_KEY) && is(2, 1, BlockType.EMPTY_KEY) && is(2, 2, BlockType.EMPTY_KEY)
            && Blocks.type(world, lane(2) + 1, y + 2, z + 2) == BlockType.EMPTY, "a giant mushroom loses stem and cap");
        test.expect(Fluids.isWater(Fluids.fluid(world, lane(3), y, z + 2)), "a seaweed cut leaves water behind");
        test.expect(!SawPlants.pumpkin(Blocks.type(world, lane(4), y, z + 2)) && is(5, 0, PUMPKIN),
            "saw harvests a ripe pumpkin and leaves an immature one alone");
        test.expect(is(6, 0, BlockType.EMPTY_KEY) && is(6, 1, BlockType.EMPTY_KEY), "a saw cuts wild reeds and clears their upper filler");
    }
}
