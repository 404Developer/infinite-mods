package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSounds;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.power.WaterWheels;
import java.util.Objects;
import org.joml.Vector3i;

/** A three-block water wheel, the space it occupies, and two driving the same shaft. */
final class LargeWheelTests {
    private static final String LARGE = "Kinetic_Large_Water_Wheel";
    private static final String SMALL = "Kinetic_Water_Wheel";
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String SOUND = "SFX_Kinetic_Water_Wheel";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    LargeWheelTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x + 7;
        this.y = y;
        this.z = z + 7;
    }

    int schedule() {
        test.step(240, this::build);
        test.step(245, () -> stream(x, true));
        test.step(272, this::turning);
        test.step(299, this::backwards);
        test.step(326, this::balanced);
        test.step(353, this::still);
        test.step(382, this::pair);
        return 385;
    }

    private void build() {
        test.place(x, y - 1, z + 1, SHAFT, Direction.EAST);
        placement(LARGE, 0, 0, 0, Direction.EAST, KineticPlacement.NO_ROOM, "the three-block wheel needs its corner");
        placement(SMALL, 0, 0, 0, Direction.EAST, null, "a one-block wheel fits beside a corner");
        test.place(x, y - 1, z + 1, "air", Direction.UP);
        test.place(x, y - 2, z + 2, SHAFT, Direction.EAST);
        placement(LARGE, 0, 0, 0, Direction.EAST, null, "a shaft beyond the three by three is clear");
        test.place(x, y - 2, z + 2, "air", Direction.UP);
        test.place(x, y, z, SMALL, Direction.EAST);
        placement(SHAFT, 0, 1, 0, Direction.UP, null, "a small wheel does not occupy a neighbouring cell");
        placement(SMALL, 0, 0, 1, Direction.EAST, KineticPlacement.WHEELS_MEET, "side by side paddles cannot touch");
        placement(SMALL, 0, 1, 0, Direction.EAST, KineticPlacement.WHEELS_MEET, "stacked paddles cannot touch");
        placement(SMALL, 1, 0, 0, Direction.SOUTH, KineticPlacement.WHEELS_MEET, "wheels must share the axle");
        placement(SMALL, -1, 0, 0, Direction.WEST, null, "small wheels can share an axle");
        placement(SMALL, 0, 0, 2, Direction.EAST, null, "two wheels can share one stream");
        test.place(x, y, z, "air", Direction.UP);
        test.place(x, y, z, LARGE, Direction.EAST);
        placement(SHAFT, 0, -1, 1, Direction.EAST, KineticPlacement.IN_THE_WAY, "no shaft in the outer corner");
        placement(SHAFT, 0, 1, 0, Direction.EAST, KineticPlacement.IN_THE_WAY, "no shaft in the outer rim");
        placement(SHAFT, -1, 0, 0, Direction.EAST, null, "a shaft can join the axle");
        placement(SMALL, 0, 0, 1, Direction.EAST, KineticPlacement.WHEELS_MEET, "the small wheel would overlap");
        placement(SMALL, 0, 0, 2, Direction.EAST, null, "the small wheel runs clear");
        placement(LARGE, 0, 0, 2, Direction.EAST, KineticPlacement.WHEELS_MEET, "two outer rims would overlap");
        placement(LARGE, 0, 0, 3, Direction.EAST, null, "three blocks apart runs clear");
        placement(LARGE, 1, 0, 1, Direction.SOUTH, KineticPlacement.WHEELS_MEET, "crossed wheels meet at their tips");
        placement(LARGE, 1, 0, 0, Direction.EAST, null, "matching wheels may share an axle");
        test.place(x - 1, y, z, SHAFT, Direction.EAST);

        // Each side samples three positions. The corners and inner neighbours do not drive it.
        for (int offset = -1; offset <= 1; offset++) {
            sample(2, offset, 2, offset - 1, 4);
            sample(-2, offset, -2, offset - 1, -4);
            sample(offset, 2, offset + 1, 2, 4);
            sample(offset, -2, offset + 1, -2, -4);
        }
        sample(2, 2, 2, 1, 0);
        sample(1, 0, 1, -1, 0);
        sample(2, 0, 1, 0, 0);

        for (String liquid : new String[]{"Lava", "Tar", "Tar_Void", "Poison", "Slime", "Slime_Red"}) {
            water(x, 1, 2, liquid + "_Source");
            water(x, 0, 2, liquid);
            test.expect(WaterWheels.speed(world, x, y, z, 4) == 4, liquid + " falls over the large wheel");
            water(x, 0, 2, null);
            water(x, 1, 2, null);
        }
        water(x, 1, 2, "Slime_Red_Source");
        water(x, 0, 2, "Slime");
        test.expect(Fluids.flow(world, x, y, z + 2).y == 0, "red slime does not create a falling column of green slime");
        water(x, 0, 2, null);
        water(x, 1, 2, null);
        test.place(x + 4, y, z, SMALL, Direction.EAST);
        water(x + 4, 1, 1, "Lava_Source");
        water(x + 4, 0, 1, "Lava");
        test.expect(WaterWheels.speed(world, x + 4, y, z, 8) == 8, "the small wheel also accepts flowing lava");
        water(x + 4, 0, 1, "Lava_Source");
        test.expect(WaterWheels.speed(world, x + 4, y, z, 8) == 0, "standing lava is still");
        water(x + 4, 0, 1, null);
        water(x + 4, 1, 1, null);
        test.place(x + 4, y, z, "air", Direction.UP);
        test.place(x + 4, y, z, LARGE, Direction.UP);
        water(x + 6, 0, 1, "Water_Source");
        water(x + 6, 0, 0, "Water");
        test.expect(WaterWheels.speed(world, x + 4, y, z, 4) == 4, "a stream also drives a horizontal large wheel");
        water(x + 6, 0, 0, null);
        water(x + 6, 0, 1, null);
        test.place(x + 4, y, z, "air", Direction.UP);

        // Moving toward the axle's end contributes nothing in the plane of the wheel.
        water(x - 1, 2, 0, "Water_Source");
        water(x, 2, 0, "Water");
        test.expect(WaterWheels.speed(world, x, y, z, 4) == 0, "a stream parallel to the axle does not drive the rim");
        water(x, 2, 0, null);
        water(x - 1, 2, 0, null);
    }

    private void placement(String id, int dx, int dy, int dz, Direction front, String expected, String what) {
        BlockType block = BlockType.getAssetMap().getAsset(id);
        RotationTuple rotation = RotationTuple.get(Blocks.rotationFacing(front));
        var at = new Vector3i(x + dx, y + dy, z + dz);
        var result = KineticPlacement.decide(world, block, at, rotation, null, null, false);
        test.expect(Objects.equals(expected, result.refusal()), "large wheel, " + what + " (" + result.refusal() + ")");
    }

    private void water(int at, int dy, int dz, String fluid) {
        int level = fluid == null ? 0 : fluid.equals("Water_Source") ? 1 : 8;
        if (!Fluids.set(world, at, y + dy, z + dz, fluid, level)) {
            test.fail("could not set large wheel water at " + at + ", " + (y + dy) + ", " + (z + dz));
        }
    }

    private void sample(int dy, int dz, int fromY, int fromZ, float expected) {
        water(x, fromY, fromZ, "Water_Source");
        water(x, dy, dz, "Water");
        float actual = WaterWheels.speed(world, x, y, z, 4);
        test.expect(actual == expected, "large wheel at " + dy + ", " + dz + " gives " + expected + " RPM (" + actual + ")");
        water(x, dy, dz, null);
        water(x, fromY, fromZ, null);
    }

    private void stream(int at, boolean on) {
        water(at, 2, 0, on ? "Water_Source" : null);
        water(at, 2, 1, on ? "Water" : null);
    }

    private void fall(int side, boolean on) {
        water(x, 1, side, on ? "Water_Source" : null);
        water(x, 0, side, on ? "Water" : null);
    }

    private void capacity(float expected) {
        KineticNetworks.Node node = KineticNetworks.of(world).node(x - 1, y, z);
        test.expect(node != null && node.network().capacity() == expected, "large wheel network supplies " + expected + " SU");
    }

    private void turning() {
        test.expectSpeed(x - 1, y, z, 4, "flow over the outer rim turns the large wheel's shaft");
        capacity(512);
        var lines = Inspector.inspect(world, x, y, z);
        test.expect(lines.contains("Stress: 0 / 512 SU") && lines.stream().anyMatch(s -> s.startsWith("Speed: 4 RPM")),
            "the Probe reports the large wheel's speed and capacity " + lines);
        test.expect(Math.abs(test.animationRate(x, y, z) - 4.0 / 60) < .001, "the large wheel animates at 4 RPM");
        var heard = test.heardAt(x, y, z, SOUND);
        test.expect(heard != null && heard.pitch() == KineticSounds.pitch(4)
            && Math.abs(heard.everyNanos() - 1_400_000_000L) < 1_000, "the large wheel uses the existing water sound at 4 RPM");
        stream(x, false);
        fall(-2, true);
    }

    private void backwards() {
        test.expectSpeed(x - 1, y, z, -4, "falling water reverses the large wheel");
        test.expect("Reverse".equals(Blocks.state(world, x, y, z)), "the large wheel shows its reverse animation");
        fall(2, true);
    }

    private void balanced() {
        test.expectSpeed(x - 1, y, z, 0, "opposing falls balance");
        test.expect(test.heardAt(x, y, z, SOUND) == null, "the balanced large wheel is quiet");
        fall(-2, false);
        fall(2, false);
        water(x, 2, 0, "Water_Source");
        water(x, 1, 0, "Water");
    }

    private void still() {
        test.expectSpeed(x - 1, y, z, 0, "still water at the rim and flowing water inside leave the large wheel idle");
        water(x, 1, 0, null);
        water(x, 2, 0, null);
        test.place(x + 1, y, z, LARGE, Direction.EAST);
        stream(x, true);
        stream(x + 1, true);
    }

    private void pair() {
        test.expectSpeed(x - 1, y, z, 4, "a pair of large wheels keeps the same shaft speed");
        capacity(1024);
        stream(x, false);
        stream(x + 1, false);
        for (int dx = -1; dx <= 1; dx++) {
            test.place(x + dx, y, z, "air", Direction.UP);
        }
    }
}
