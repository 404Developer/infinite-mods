package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.AxialRotation;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.bearing.Bearings;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Turn an identical rig in all six mounting directions. A wall arm meets a block only mid-sweep. */
record AxialBearingTests(SelfTest test, World world, int ox, int oy, int oz) {
    private static final String STONE = "Rock_Stone";

    int schedule() {
        test.step(0, this::rotations);
        for (Direction axis : Direction.ALL) rig(axis);
        return 102;
    }

    private void rotations() {
        for (Direction axis : Direction.ALL) {
            var frame = AxialRotation.about(axis);
            boolean valid = true;
            for (RotationTuple rotation : RotationTuple.VALUES) {
                for (int turns = -3; turns <= 3; turns++) {
                    var result = frame.turn(rotation, turns);
                    for (var d : Direction.ALL) {
                        var start = Direction.of(Blocks.rotate(rotation, d.dx, d.dy, d.dz));
                        var end = Direction.of(Blocks.rotate(result, d.dx, d.dy, d.dz));
                        valid &= frame.turn(start, turns) == end;
                    }
                }
            }
            test.expect(valid, "all saved block orientations turn exactly about " + axis);
        }
    }

    private void put(long pos, String id, Direction facing) {
        test.place(x(pos), y(pos), z(pos), id, facing);
    }

    private boolean at(long pos, String id) {
        var type = Blocks.type(world, x(pos), y(pos), z(pos));
        return type != null && id.equals(type.getId());
    }

    private void clear(long pivot) {
        for (int a = -3; a <= 3; a++) for (int b = -3; b <= 3; b++) for (int c = -3; c <= 3; c++) {
            long p = BlockPos.offset(pivot, a, b, c);
            if (!Blocks.isClear(Blocks.type(world, x(p), y(p), z(p)))) put(p, "air", Direction.UP);
        }
    }

    private void rig(Direction axis) {
        var frame = AxialRotation.about(axis);
        long pivot = pack(ox + 5 + 9 * (axis.ordinal() % 3), oy, oz + 6 + 12 * (axis.ordinal() / 3));
        int x = x(pivot), y = y(pivot), z = z(pivot);
        long motor = offset(pivot, axis.opposite());
        long hub = offset(pivot, axis);
        long middle = frame.offset(pivot, 1, 1, 0);
        long tip = frame.offset(pivot, 2, 1, 0);
        long obstacle = frame.offset(pivot, 1, 1, -1);
        test.step(9, () -> {
            clear(pivot);
            put(motor, "Kinetic_Creative_Motor", axis);
            put(pivot, Bearings.MECHANICAL, axis);
            put(hub, Bearings.CHASSIS, axis);
            put(middle, STONE, Direction.UP);
            put(tip, "Soil_Dirt", frame.right());
        });
        test.step(15, () -> test.expect(KineticSource.set(world, x(motor), y(motor), z(motor), 30),
            "power the shaft behind the " + axis + " spindle"));
        test.step(23, () -> {
            test.expect(Math.abs(KineticNetworks.of(world).speed(x, y, z) - 30) < .01
                && "Quarter turn".equals(Bearings.cycle(world, x, y, z))
                && Bearings.toggle(world, x, y, z) && Bearing.at(world, x, y, z).size() == 3,
                "the " + axis + " bearing captures its plane and connects to a rear motor");
            if (axis == Direction.EAST) put(obstacle, STONE, Direction.UP);
        });
        test.step(29, () -> {
            var bearing = Bearing.at(world, x, y, z);
            if (bearing == null) {
                test.fail("missing bearing " + axis);
                return;
            }
            var data = Bearing.CODEC.encode(bearing, new ExtraInfo());
            var restored = Bearing.CODEC.decode(data, new ExtraInfo());
            test.expect(restored != null && restored.size() == 3 && data.equals(Bearing.CODEC.encode(restored, new ExtraInfo())),
                "the " + axis + " selection survives saving in local spindle coordinates");
            if (axis == Direction.EAST) {
                test.expect(bearing.state() == Bearing.State.BLOCKED && at(tip, "Soil_Dirt") && at(obstacle, STONE),
                    "a wall spindle checks the middle of its arc without cutting a corner");
                put(obstacle, "air", Direction.UP);
            }
        });
        test.step(68, () -> {
            long landed = frame.offset(pivot, 0, 1, -2);
            var turned = Blocks.rotation(world, x(landed), y(landed), z(landed));
            test.expect(at(hub, Bearings.CHASSIS) && at(frame.offset(pivot, 0, 1, -1), STONE)
                && at(landed, "Soil_Dirt") && Blocks.isClear(Blocks.type(world, x(tip), y(tip), z(tip)))
                && Direction.of(Blocks.rotate(turned, 0, 1, 0)) == frame.forward().opposite()
                && !Bearing.at(world, x, y, z).attached(), "the " + axis + " arm lands with matching block orientation");
        });
        test.step(100, () -> clear(pivot));
    }
}
