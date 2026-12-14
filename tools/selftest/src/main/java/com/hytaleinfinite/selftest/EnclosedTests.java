package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.GearAxles;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.power.EnclosedDrives;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Capped sockets keep their own setting through changes of drive, speed and direction. */
record EnclosedTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SHAFT = "Kinetic_Encased_Shaft";
    private static final String SMALL = "Kinetic_Encased_Cogwheel";
    private static final String LARGE = "Kinetic_Encased_Large_Cogwheel";

    int schedule() {
        test.step(225, this::clear);
        test.step(229, this::build);
        test.step(234, this::closed);
        test.step(239, this::meshing);
        test.step(244, this::loaded);
        test.step(249, this::reversed);
        test.step(254, this::isolated);
        return 255;
    }

    private void clear() {
        clear(6, 10, 16, 21);
        clear(2, 5, 26, 28);
        clear(11, 13, 27, 29);
    }

    private void clear(int minX, int maxX, int minZ, int maxZ) {
        for (int dx = minX; dx <= maxX; dx++) {
            for (int dz = minZ; dz <= maxZ; dz++) {
                for (int dy = -1; dy <= 3; dy++) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                }
            }
        }
    }

    private void build() {
        test.place(x + 6, y, z + 17, "Kinetic_Creative_Motor", Direction.EAST);
        test.place(x + 7, y, z + 17, SHAFT, Direction.EAST);
        test.place(x + 8, y, z + 17, SMALL, Direction.EAST);
        test.place(x + 9, y, z + 17, "Kinetic_Shaft", Direction.EAST);
        test.place(x + 8, y, z + 18, SMALL, Direction.EAST);
        test.place(x + 9, y, z + 18, SHAFT, Direction.EAST);
        test.place(x + 8, y + 1, z + 19, LARGE, Direction.EAST);
        test.place(x + 8, y + 2, z + 20, "Kinetic_Cogwheel", Direction.EAST);
        test.place(x + 9, y + 2, z + 19, LARGE, Direction.UP);

        test.place(x + 2, y, z + 27, "SelfTest_Weak_Motor", Direction.EAST);
        test.place(x + 3, y, z + 27, SHAFT, Direction.EAST);
        test.place(x + 4, y, z + 27, LARGE, Direction.WEST);
        test.place(x + 5, y, z + 27, "Kinetic_Dynamo", Direction.WEST);
        test.place(x + 12, y, z + 28, LARGE, Direction.UP);
    }

    private void toggle(int dx, int dz, Direction face) {
        test.expect(EnclosedDrives.toggle(world, x + dx, y, z + dz, face), "wrench toggles " + face + " on row " + dz);
    }

    private void closed() {
        test.expectSpeed(x + 7, y, z + 17, 16, "encased shaft passes rotation");
        test.expectSpeed(x + 8, y, z + 17, 0, "small gear starts capped");
        test.expectSpeed(x + 4, y, z + 27, 0, "large gear starts capped");
        test.expect(!EnclosedDrives.toggle(world, x + 7, y, z + 17, Direction.WEST), "shaft always passes drive");
        test.expect(!EnclosedDrives.toggle(world, x + 8, y, z + 17, Direction.UP), "teeth cannot be disconnected");
        test.expect(!EnclosedDrives.toggle(world, x + 8, y + 2, z + 20, Direction.EAST), "plain cog stays unchanged");
        toggle(8, 17, Direction.WEST);
        toggle(4, 27, Direction.WEST);
        placement();
    }

    private void placement() {
        Vector3i above = new Vector3i(x + 12, y + 1, z + 28);
        var eye = new Vector3d(x + 12.8, y + 3, z + 28.8);
        var down = new Vector3d(0, -1, 0);
        var cog = KineticPlacement.decide(world, BlockType.getAssetMap().getAsset(SMALL), above,
            RotationTuple.NONE, eye, down, false);
        test.expect(cog.refusal() == null && new Vector3i(x + 13, y, z + 29).equals(cog.target()),
            "an encased cog goes to the pointed corner of a large gear");
        var motor = BlockType.getAssetMap().getAsset("Kinetic_Creative_Motor");
        var off = KineticPlacement.decide(world, motor, above, RotationTuple.NONE, eye, down, false);
        test.expect(facing(off) == Direction.UP, "a motor ignores a closed socket");
        toggle(12, 28, Direction.UP);
        var on = KineticPlacement.decide(world, motor, above, RotationTuple.NONE, eye, down, false);
        test.expect(facing(on) == Direction.DOWN, "a motor follows the exposed socket");
    }

    private static Direction facing(KineticPlacement.Placement placement) {
        return placement.rotation() == null ? null : Direction.of(Blocks.rotate(placement.rotation(), 0, 1, 0));
    }

    private void meshing() {
        test.expectSpeed(x + 8, y, z + 17, 16, "back socket drives the wheel");
        test.expectSpeed(x + 9, y, z + 17, 0, "front socket is still shut");
        test.expectSpeed(x + 8, y, z + 18, -16, "capped gears still mesh side by side");
        test.expectSpeed(x + 8, y + 1, z + 19, 8, "large gear halves speed on a diagonal");
        test.expectSpeed(x + 8, y + 2, z + 20, -16, "ordinary small gear doubles speed again");
        test.expectSpeed(x + 9, y + 2, z + 19, 8, "large enclosed gears drive round a corner");
        test.expect(Math.abs(test.animationRate(x + 8, y + 1, z + 19) - 8.0 / 60) < 0.001, "large gear animated at 8 RPM");
        test.expectSpeed(x + 4, y, z + 27, -16, "west-facing gear takes drive on the front");
        var drive = KineticNetworks.of(world).node(x + 6, y, z + 17);
        test.expect(drive != null && drive.network().stress() == 0, "enclosing drive parts adds no stress");
        checkTeeth();
        toggle(8, 17, Direction.EAST);
        toggle(8, 18, Direction.EAST);
        toggle(4, 27, Direction.EAST);
    }

    private void checkTeeth() {
        KineticNetworks nets = KineticNetworks.of(world);
        var first = nets.node(x + 8, y, z + 17);
        var second = nets.node(x + 8, y, z + 18);
        var large = nets.node(x + 8, y + 1, z + 19);
        if (first == null || second == null || large == null) {
            return; // Missing wheels fail the speed checks above.
        }
        for (double elapsed : new double[]{0, 1.375, 90.125}) {
            double at = first.network().solvedAt() + elapsed;
            double a = KineticAnimation.angle(first, Direction.EAST, at) * 8;
            double b = KineticAnimation.angle(second, Direction.EAST, at) * 8;
            double c = KineticAnimation.angle(large, Direction.EAST, at) * 16;
            test.expect(Math.abs(a + b - Math.floor(a + b) - 0.5) < 0.0001, "small gears stay half a tooth apart");
            // The large gear's teeth are built with their half-tooth offset.
            test.expect(Math.abs(b + c - Math.rint(b + c)) < 0.0001, "diagonal teeth stay in phase");
        }
    }

    private void loaded() {
        test.expectSpeed(x + 9, y, z + 17, 16, "two exposed ends pass rotation through");
        test.expectSpeed(x + 9, y, z + 18, -16, "a meshed wheel drives an encased shaft");
        test.expect("ReverseAxleFront".equals(Blocks.state(world, x + 8, y, z + 18)), "reverse spin keeps front socket");
        var source = KineticNetworks.of(world).node(x + 2, y, z + 27);
        test.expect(source != null && source.network().status() == KineticNetworks.Status.OVERSTRESSED,
            "connecting the dynamo overloads a weak motor");
        toggle(4, 27, Direction.EAST);
        test.expect(KineticSource.set(world, x + 6, y, z + 17, -32), "drive reverses at the motor");
    }

    private void reversed() {
        test.expectSpeed(x + 3, y, z + 27, 16, "capping the load frees the weak motor");
        test.expectSpeed(x + 9, y, z + 18, 32, "reversal keeps the output open");
        test.expectSpeed(x + 8, y + 1, z + 19, -16, "reversal keeps the ratio");
        test.expect(GearAxles.of(Blocks.type(world, x + 8, y, z + 17)) == GearAxles.BOTH, "both sockets survive reversal");
        toggle(8, 17, Direction.EAST);
    }

    private void isolated() {
        test.expectSpeed(x + 9, y, z + 17, 0, "capping one face stops only its shaft");
        test.expectSpeed(x + 9, y, z + 18, 32, "tooth drive continues after capping");
        test.expect(Inspector.inspect(world, x + 8, y, z + 17).contains("Axle EAST capped · WEST open"),
            "probe shows both socket settings");
    }
}
