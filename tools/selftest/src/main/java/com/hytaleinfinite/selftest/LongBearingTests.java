package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.glue.Bonds;

import static com.hytaleinfinite.api.world.Direction.*;

/** A glued wall arm spanning three chunks, with a single obstruction in the middle of its arc. */
record LongBearingTests(SelfTest test, World world, int x, int y, int z) {
    private static final int REACH = 70;
    private static final String STONE = "Rock_Stone";
    private long pos(int dx, int dy) { return BlockPos.pack(x + dx, y + dy, z + 1); }

    int schedule() {
        test.step(1, () -> {
            for (int dx = -1; dx <= REACH + 1; dx++) for (int dy = -1; dy <= REACH + 1; dy++)
                if (!Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + 1))) test.place(x + dx, y + dy, z + 1, "air", UP);
            test.place(x, y, z, Bearings.MECHANICAL, SOUTH);
            test.place(x, y, z - 1, "Kinetic_Creative_Motor", SOUTH);
            for (int i = 0; i <= REACH; i++) test.place(x + i, y, z + 1, i == REACH ? "Rock_Basalt" : STONE, UP);
        });
        test.step(10, () -> {
            int joined = Bonds.join(world, pos(0, 0), pos(REACH, 0));
            test.expect(joined == REACH && KineticSource.set(world, x, y, z - 1, 15),
                "join the seventy-block wall arm and power its spindle · " + joined);
        });
        test.step(18, () -> {
            test.expect("Quarter turn".equals(Bearings.cycle(world, x, y, z)) && Bearings.toggle(world, x, y, z),
                "capture a glued arm beyond the radial chassis limit");
            test.place(x + 42, y + 42, z + 1, STONE, UP);
        });
        test.step(34, () -> {
            var bearing = Bearing.at(world, x, y, z);
            var saved = Bearing.CODEC.encode(bearing, new ExtraInfo());
            var copy = Bearing.CODEC.decode(saved, new ExtraInfo());
            test.expect(copy != null && copy.size() == REACH + 1 && bearing.state() == Bearing.State.BLOCKED
                    && saved.equals(Bearing.CODEC.encode(copy, new ExtraInfo())),
                "the full selection survives save while a distant middle cell stops the sweep · " + bearing.state());
            test.place(x + 42, y + 42, z + 1, "air", UP);
        });
        test.step(100, () -> {
            var bearing = Bearing.at(world, x, y, z);
            test.expect(!bearing.attached() && Bonds.group(world, pos(0, 0)).length == REACH + 1
                    && "Rock_Basalt".equals(Blocks.type(world, x, y + REACH, z + 1).getId())
                    && Blocks.isClear(Blocks.type(world, x + REACH, y, z + 1)),
                "the distant tip lands upright with all bonds preserved · " + bearing.state());
            Bonds.release(world, pos(0, 0));
        });
        return 100;
    }
}
