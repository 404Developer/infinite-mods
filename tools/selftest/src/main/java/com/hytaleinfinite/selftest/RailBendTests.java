package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.Railways;

import static com.hytaleinfinite.api.world.Direction.*;

/** Two ordinary approaches automatically form one broad turn on the larger gauge. */
record RailBendTests(SelfTest test, World world, int x, int y, int z) {
    private static final Direction[] CARDINAL = {NORTH, EAST, SOUTH, WEST};

    int schedule() {
        test.step(0, () -> turns(true, false));
        test.step(5, () -> turns(false, false));
        test.step(15, () -> {
            check(true);
            turns(true, true);
        });
        test.step(25, () -> {
            check(false);
            turns(false, true);
        });
        test.step(35, () -> check(true));
        test.step(40, () -> turns(true, false));
        return 42;
    }

    private static RotationTuple facing(Direction face) {
        for (var turn : RotationTuple.VALUES) {
            if (Direction.of(Blocks.rotate(turn, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(turn, 0, 0, -1)) == face) return turn;
        }
        throw new IllegalArgumentException(face.name());
    }

    private void turns(boolean remove, boolean one) {
        for (int i = 0; i < 8; i++) {
            int cx = x + 4 + 7 * (i % 4);
            int cz = z + 5 + 9 * (i / 4);
            var ids = i < 4 ? Railways.WIDE_TRACK : Railways.TRACK;
            for (int j = 0; j < 2; j++) {
                Direction arm = CARDINAL[(i + j) % 4];
                for (int d = j; d <= 2; d++) {
                    if (one && !(j == 1 && d == 2)) continue;
                    String id = remove ? "air" : ids.get(d == 0 ? Rail.CURVE : Rail.STRAIGHT);
                    var turn = facing(d == 0 || d == 1 ? arm : arm.opposite());
                    boolean placed = Blocks.place(world, cx + d * arm.dx, y, cz + d * arm.dz, id, turn);
                    if (!remove) test.expect(placed, "placed " + id + " at turn " + i);
                }
            }
        }
    }

    private void check(boolean intact) {
        for (int i = 0; i < 8; i++) {
            int cx = x + 4 + 7 * (i % 4);
            int cz = z + 5 + 9 * (i / 4);
            for (int j = 0; j < 2; j++) {
                Direction arm = CARDINAL[(i + j) % 4];
                for (int d = j; d <= 2; d++) {
                    if (!intact && j == 1 && d == 2) continue;
                    String expect = Blocks.DEFAULT_STATE;
                    if (intact && i < 4) {
                        expect = "Sweep";
                        if (d == 1) expect += j == 0 ? "NE1" : "NW1";
                        if (d == 2) expect += j == 0 ? "SW2" : "SE2";
                    }
                    String actual = Blocks.state(world, cx + d * arm.dx, y, cz + d * arm.dz);
                    test.expect(expect.equals(actual), "rail bend " + i + " " + arm + " " + d + " expected "
                        + expect + " got " + actual);
                }
            }
        }
    }
}
