package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.control.Controls;
import org.joml.Vector3i;

/** A row driven from either end, two neighbouring vertical runs and a drive across the row. */
final class ChainDriveTests {
    private static final String CHAIN = "Kinetic_Chain_Drive";
    private static final String ADJUSTABLE = "Kinetic_Adjustable_Chain_Drive";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SHAFT = "Kinetic_Shaft";
    private final SelfTest test;
    private final World world;
    private final KineticNetworks networks;
    private final int x, y, z;
    private KineticNetworks.Node previous;

    ChainDriveTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x + 18;
        this.y = y;
        this.z = z + 18;
        networks = KineticNetworks.of(world);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(222, this::build);
        test.step(228, this::start);
        test.step(233, this::beside);
        for (int i = 0; i <= 15; i++) {
            int level = i;
            test.step(240 + 8 * i, () -> level(level));
        }
        test.step(370, this::both);
        // SignalTests measures the whole world's idle solve count from tick 380 through 389.
        test.step(392, this::otherEnd);
        test.step(398, this::fraction);
        test.step(406, this::stopped);
        test.step(414, this::overspeed);
        test.step(426, this::broken);
        test.step(438, this::rejoined);
        test.step(442, this::clear);
        return 446;
    }

    private void clear() {
        for (int i = -1; i <= 5; i++) {
            for (int j = 0; j <= 7; j++) {
                for (int h = 0; h <= 2; h++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", Direction.UP);
                }
            }
        }
    }

    private void build() {
        for (int j = 0; j < 4; j++) {
            test.place(x, y, z + j, j % 2 == 0 ? ADJUSTABLE : CHAIN, j == 3 ? Direction.WEST : Direction.EAST);
            test.place(x + 1, y, z + j, SHAFT, Direction.EAST);
            if (j % 2 == 0) {
                test.place(x, y + 1, z + j, "Kinetic_Analog_Lever", Direction.UP);
            }
        }
        test.place(x - 1, y, z, MOTOR, Direction.EAST);
        test.place(x - 1, y, z + 3, MOTOR, Direction.EAST);
        column(6);
    }

    private void column(int j) {
        for (int h = 0; h <= 2; h++) {
            test.place(x + 4, y + h, z + j, CHAIN, Direction.EAST);
        }
        test.place(x + 3, y, z + j, MOTOR, Direction.EAST);
        test.place(x + 5, y + 2, z + j, SHAFT, Direction.EAST);
    }

    private void start() {
        KineticSource.set(world, x - 1, y, z, 16);
        KineticSource.set(world, x - 1, y, z + 3, 0);
        Controls.configure(world, x, y + 1, z, 0);
        Controls.configure(world, x, y + 1, z + 2, 0);
        KineticSource.set(world, x + 3, y, z + 6, 24);
        var at = new Vector3i(x, y, z + 4);
        BlockType block = BlockType.getAssetMap().getAsset(CHAIN);
        var point = RotationTuple.get(Blocks.rotationFacing(Direction.UP));
        var place = KineticPlacement.decide(world, block, at, point, null, null, false);
        test.expect(place.refusal() == null && place.rotation() != null
            && Direction.of(Blocks.rotate(place.rotation(), 0, 1, 0)).axis() == 0, "chain placement copies the adjacent shaft axis");
        test.expect(KineticPlacement.decide(world, block, at, point, null, null, true).rotation() == null,
            "crouching keeps the chosen chain shaft orientation");
    }

    private void beside() {
        column(7);
        test.place(x, y, z + 4, CHAIN, Direction.SOUTH);
        test.place(x, y + 1, z + 1, CHAIN, Direction.EAST);
    }

    private void level(int level) {
        int target = level == 0 ? 16 : 17 + level;
        test.expect(SignalInputs.level(world, x, y, z) == level, "chain input has level " + level);
        test.expectSpeed(x + 1, y, z, 16, "a signal does not gear the through shaft");
        test.expectSpeed(x + 1, y, z + 1, target, "chain output for level " + level);
        test.expectSpeed(x + 1, y, z + 3, target, "a reversed housing preserves world rotation");
        if (level == 0) {
            KineticSource.set(world, x + 3, y, z + 7, -12);
        } else {
            KineticNetworks.Node now = networks.node(x + 1, y, z + 1);
            if (previous != null && now != null) {
                double at = now.network().solvedAt();
                double change = KineticAnimation.angle(now, Direction.EAST, at) - KineticAnimation.angle(previous, Direction.EAST, at);
                test.expect(Math.abs(change) < 1e-5, "chain shaft keeps its angle on level " + level + " (" + change + ")");
            }
        }
        previous = networks.node(x + 1, y, z + 1);
        if (level < 15) {
            Controls.configure(world, x, y + 1, z, level + 1);
        } else {
            var lines = Inspector.inspect(world, x, y, z);
            test.expect(lines.contains("Chain axis: Z") && lines.contains("Chain to shaft ratio: 32 / 16"),
                "the Probe shows the active chain run and ratio " + lines);
            test.expect(Blocks.state(world, x, y, z).endsWith("Shifted"), "the powered sprocket lights");
            Controls.configure(world, x, y + 1, z + 2, 15);
        }
    }

    private void both() {
        test.expectSpeed(x + 1, y, z + 2, 16, "two equally adjusted sprockets cancel");
        test.expectSpeed(x + 1, y, z + 3, 32, "the intermediate sprocket leaves the next normal drive alone");
        test.expectSpeed(x, y, z + 4, 0, "a perpendicular housing stays independent");
        test.expectSpeed(x, y + 1, z + 1, 0, "a side branch cannot steal a straight chain");
        test.expectSpeed(x + 5, y + 2, z + 6, 24, "the first vertical run stays separate");
        test.expectSpeed(x + 5, y + 2, z + 7, -12, "the adjacent vertical run can turn the other way");
        KineticSource.set(world, x - 1, y, z, 0);
        KineticSource.set(world, x - 1, y, z + 3, -24);
    }

    private void otherEnd() {
        test.expectSpeed(x + 1, y, z, -12, "driving a full adjustable sprocket from a normal one halves speed");
        test.expectSpeed(x + 1, y, z + 1, -24, "the rest of the chain follows the reversed source");
        test.expect(Blocks.state(world, x, y, z).startsWith("Reverse"), "the adjustable shaft reverses visually");
        Controls.configure(world, x, y + 1, z + 2, 7);
    }

    private void fraction() {
        test.expectSpeed(x + 1, y, z + 2, -16, "level seven divides the 24 RPM chain by 1.5 at the driven shaft");
        test.expectSpeed(x + 1, y, z, -12, "a different setting on the middle drive leaves the far shaft unchanged");
        KineticSource.set(world, x - 1, y, z + 3, 0);
        Controls.configure(world, x, y + 1, z, 0);
        Controls.configure(world, x, y + 1, z + 2, 0);
    }

    private void stopped() {
        test.expectSpeed(x + 1, y, z + 1, 0, "no source means no motion");
        test.expect(!Blocks.state(world, x, y, z).endsWith("Shifted"), "the idle drive clears its light");
        KineticSource.set(world, x - 1, y, z, 160);
        Controls.configure(world, x, y + 1, z, 15);
    }

    private void overspeed() {
        var node = networks.node(x, y, z);
        test.expect(node != null && node.network().status() == KineticNetworks.Status.TOO_FAST,
            "a chain obeys the speed limit of its network");
        KineticSource.set(world, x - 1, y, z, 20);
        test.place(x, y, z + 1, "air", Direction.UP);
    }

    private void broken() {
        test.expectSpeed(x + 1, y, z, 20, "the input shaft still turns with a gap");
        test.expectSpeed(x + 1, y, z + 3, 0, "breaking the middle disconnects the far end");
        test.place(x, y, z + 1, CHAIN, Direction.EAST);
    }

    private void rejoined() {
        test.expectSpeed(x + 1, y, z + 3, 40, "replacing the missing drive reconnects the chain");
    }
}
