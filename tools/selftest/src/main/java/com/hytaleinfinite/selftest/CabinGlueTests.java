package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.elevator.CabinGlue;
import com.hytaleinfinite.kinetic.elevator.Elevators;

/** A narrow cabin made of ordinary blocks. No adhesive blocks assist the glue. */
record CabinGlueTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone";
    private static final String ANCHOR = "Kinetic_Elevator_Anchor";
    private static final int WALL = (1 << 1) | (1 << 10) | (1 << 19) | (1 << 22);

    int schedule() {
        test.step(0, () -> {
            for (int h = 10; h >= 0; --h) {
                for (int i = -2; i <= 2; i++) for (int j = -2; j <= 2; j++) {
                    if (Blocks.type(world, x + i, y + h, z + j) != BlockType.EMPTY) {
                        test.place(x + i, y + h, z + j, "air", Direction.UP);
                    }
                }
            }
        });
        test.step(10, () -> {
            test.place(x, y, z, Elevators.CONTROLS, Direction.UP);
            test.place(x, y, z - 1, Elevators.PLATFORM, Direction.UP);
            test.place(x + 2, y + 1, z, Elevators.CONTACT, Direction.UP);
            test.place(x + 2, y + 5, z, Elevators.CONTACT, Direction.UP);
            test.place(x, y + 9, z, Elevators.PULLEY, Direction.UP);
            test.place(x - 1, y + 9, z, "Kinetic_Creative_Motor", Direction.EAST);
            test.place(x, y + 3, z, ANCHOR, Direction.UP);
            test.place(x, y + 3, z - 1, STONE, Direction.UP);
            test.place(x + 1, y + 1, z, STONE, Direction.UP);
        });
        test.step(24, () -> {
            long panel = BlockPos.pack(x, y, z);
            test.expect(CabinGlue.apply(world, panel, false) < 0, "glue cannot attach a floating roof");
            for (int h = 1; h <= 2; h++) test.place(x, y + h, z - 1, STONE, Direction.UP);
            test.expect(CabinGlue.apply(world, panel, false) == 4 && CabinGlue.glued(world, panel) == WALL,
                "glue follows faces from the two panels and ignores the landing");
            test.place(x, y + 1, z, STONE, Direction.UP);
            test.expect(CabinGlue.apply(world, panel, false) < 0 && CabinGlue.glued(world, panel) == WALL,
                "refuse to seal the boarding space and preserve the previous glue");
            test.place(x, y + 1, z, "air", Direction.UP);
            test.expect(KineticSource.set(world, x - 1, y + 9, z, 64), "drive for glued walls");
        });
        test.step(42, () -> Elevators.use(world, x + 2, y + 5, z, false));
        int stop = 42 + Math.round(4 * world.getTps());
        test.step(stop, () -> {
            verify(4);
            Elevators.use(world, x + 2, y + 1, z, false);
        });
        int back = stop + Math.round(4 * world.getTps());
        test.step(back, () -> {
            verify(0);
            long panel = BlockPos.pack(x, y, z);
            test.expect(CabinGlue.apply(world, panel, true) == 0 && CabinGlue.glued(world, panel) == 0
                && STONE.equals(id(0, 1, -1)), "release glue at a stop without deleting the wall");
        });
        return back;
    }

    private String id(int dx, int h, int dz) {
        return Blocks.withoutState(Blocks.type(world, x + dx, y + h, z + dz)).getId();
    }

    private void verify(int h) {
        test.expect(Elevators.CONTROLS.equals(id(0, h, 0)) && CabinGlue.glued(world, BlockPos.pack(x, y + h, z)) == WALL,
            "all four bonds travel with the cabin to " + h);
        test.expect(ANCHOR.equals(id(0, h + 3, 0)) && STONE.equals(id(0, h + 1, -1))
            && STONE.equals(id(0, h + 2, -1)) && STONE.equals(id(0, h + 3, -1))
            && STONE.equals(id(1, 1, 0)) && Blocks.type(world, x, y + 7 - h, z) == BlockType.EMPTY,
            "glued post holds the roof, leaving the landing in place at " + h);
    }
}
