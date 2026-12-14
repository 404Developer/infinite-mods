package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Objects;
import org.joml.Vector3i;

/** Flywheels on each axis, including a pair on one axle and one driven through a gear ratio. */
record FlywheelTests(SelfTest test, World world, int x, int y, int z) {
    private static final String WHEEL = "Kinetic_Flywheel";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SHAFT = "Kinetic_Shaft";

    int schedule() {
        test.step(0, this::clear);
        test.step(220, this::build);
        test.step(228, this::running);
        test.step(236, () -> drive(-64));
        test.step(244, () -> pair(-64));
        test.step(252, () -> drive(256));
        test.step(260, () -> pair(256));
        test.step(268, () -> test.place(x + 3, y, z + 17, "air", Direction.UP));
        test.step(276, this::stopped);
        test.step(284, this::clear);
        return 285;
    }

    private void clear() {
        clear(2, 8, 16, 19);
        clear(11, 13, 17, 19);
        clear(3, 6, 24, 29);
    }

    private void clear(int x0, int x1, int z0, int z1) {
        for (int dx = x0; dx <= x1; dx++) {
            for (int dz = z0; dz <= z1; dz++) {
                for (int dy = -2; dy <= 4; dy++) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                }
            }
        }
    }

    private void build() {
        int row = z + 17;
        test.place(x + 5, y + 1, row + 1, SHAFT, Direction.EAST);
        clearance(WHEEL, 0, 0, 0, KineticPlacement.NO_ROOM, "the rim needs its corner clear");
        test.place(x + 5, y + 1, row + 1, "air", Direction.UP);
        clearance(WHEEL, 0, 0, 0, null, "a clear sweep admits the flywheel");
        test.place(x + 5, y, row, WHEEL, Direction.EAST);
        clearance(SHAFT, 0, 1, 0, KineticPlacement.IN_THE_WAY, "nothing can be built through the rim");
        clearance(SHAFT, 0, -1, -1, KineticPlacement.IN_THE_WAY, "the spinning corners stay clear");
        clearance(WHEEL, 0, 2, 0, KineticPlacement.WHEELS_MEET, "parallel rims cannot overlap");
        clearance(WHEEL, 0, 3, 0, null, "separated rims clear each other");
        clearance(WHEEL, 1, 0, 0, null, "another wheel fits on the same shaft");
        test.place(x + 3, y, row, MOTOR, Direction.EAST);
        test.place(x + 4, y, row, SHAFT, Direction.EAST);
        test.place(x + 6, y, row, WHEEL, Direction.EAST);
        test.place(x + 7, y, row, SHAFT, Direction.EAST);

        // The same shaft runs through from the opposite end, vertically.
        test.place(x + 12, y + 2, z + 18, MOTOR, Direction.DOWN);
        test.place(x + 12, y + 1, z + 18, SHAFT, Direction.UP);
        test.place(x + 12, y, z + 18, WHEEL, Direction.UP);
        test.place(x + 12, y - 1, z + 18, SHAFT, Direction.UP);

        // A large cog drives a small cog, then the flywheel and the shaft beyond it.
        test.place(x + 4, y, z + 25, MOTOR, Direction.SOUTH);
        test.place(x + 4, y, z + 26, "Kinetic_Large_Cogwheel", Direction.SOUTH);
        test.place(x + 5, y + 1, z + 26, "Kinetic_Cogwheel", Direction.SOUTH);
        test.place(x + 5, y + 1, z + 27, WHEEL, Direction.SOUTH);
        test.place(x + 5, y + 1, z + 28, SHAFT, Direction.SOUTH);
    }

    private void clearance(String id, int dx, int dy, int dz, String expected, String label) {
        var block = BlockType.getAssetMap().getAsset(id);
        var at = new Vector3i(x + 5 + dx, y + dy, z + 17 + dz);
        var rotation = RotationTuple.get(Blocks.rotationFacing(Direction.EAST));
        var placement = KineticPlacement.decide(world, block, at, rotation, null, null, false);
        test.expect(Objects.equals(expected, placement.refusal()), label + " (" + placement.refusal() + ")");
    }

    private void drive(int rpm) {
        test.expect(KineticSource.set(world, x + 3, y, z + 17, rpm), "set flywheel drive to " + rpm + " RPM");
    }

    private void running() {
        pair(16);
        spinning(x + 12, y, z + 18, -16);
        test.expectSpeed(x + 12, y - 1, z + 18, -16, "a vertical wheel takes drive from above");
        spinning(x + 5, y + 1, z + 27, -32);
        test.expectSpeed(x + 5, y + 1, z + 28, -32, "the wheel passes the cog's doubled speed through");
        var block = KineticBlock.of(Blocks.type(world, x + 5, y, z + 17));
        test.expect(block != null && !block.shape().isGear() && !block.isSource()
                && block.capacity() == 0 && block.impact() == 0
                && KineticSource.get(world, x + 5, y, z + 17) == null,
            "the smooth rim has no gear teeth, drive, stress cost or capacity");
        test.expect(Inspector.inspect(world, x + 5, y + 1, z + 27).stream().anyMatch(s -> s.contains("32 RPM")),
            "the probe shows the speed at the flywheel after gearing");
    }

    private void spinning(int wx, int wy, int wz, int rpm) {
        test.expectSpeed(wx, wy, wz, rpm, "flywheel follows its shaft");
        test.expect(Math.abs(test.animationRate(wx, wy, wz) - Math.abs(rpm) / 60.0) < 0.001,
            "flywheel animation follows " + rpm + " RPM");
        String state = rpm < 0 ? KineticAnimation.REVERSE_STATE : Blocks.DEFAULT_STATE;
        test.expect(state.equals(Blocks.state(world, wx, wy, wz)), "flywheel animation has the right direction");
    }

    private void pair(int rpm) {
        int row = z + 17;
        spinning(x + 5, y, row, rpm);
        spinning(x + 6, y, row, rpm);
        test.expectSpeed(x + 7, y, row, rpm, "two flywheels pass the drive unchanged");
        var networks = KineticNetworks.of(world);
        var shaft = networks.node(x + 4, y, row);
        var wheel = networks.node(x + 6, y, row);
        var motor = KineticBlock.of(Blocks.type(world, x + 3, y, row));
        if (!test.expect(shaft != null && wheel != null && motor != null && shaft.network() == wheel.network(),
            "the flywheels and their shaft share a network")) {
            return;
        }
        var network = wheel.network();
        test.expect(network.stress() == 0 && network.capacity() == motor.capacity() * Math.abs(rpm),
            "only the motor contributes capacity");
        for (double elapsed : new double[]{0, .75, 83.25}) {
            double at = network.solvedAt() + elapsed;
            double difference = KineticAnimation.angle(shaft, Direction.EAST, at)
                - KineticAnimation.angle(wheel, Direction.EAST, at);
            test.expect(Math.abs(difference - Math.rint(difference)) < .0001,
                "the flywheel axle stays aligned with its shaft at " + rpm + " RPM");
        }
    }

    private void stopped() {
        int row = z + 17;
        spinning(x + 5, y, row, 0);
        test.expectSpeed(x + 7, y, row, 0, "removing the motor stops the whole axle");
        var node = KineticNetworks.of(world).node(x + 5, y, row);
        test.expect(node != null && node.network().status() == KineticNetworks.Status.IDLE
            && node.network().capacity() == 0 && node.network().stress() == 0, "the stationary pair supplies no drive");
    }
}
