package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.power.ShiftInteraction;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Straight and reversing drives from either end, including two sources and an overloaded line. */
final class TransmissionTests {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String CLUTCH = "Kinetic_Clutch";
    private static final String GEARSHIFT = "Kinetic_Gearshift";

    private final SelfTest test;
    private final World world;
    private final KineticNetworks networks;
    private final int x;
    private final int y;
    private final int z;

    TransmissionTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        networks = KineticNetworks.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule(int start) {
        test.step(0, this::clear);
        test.step(start, this::build);
        test.step(start + 5, this::straight);
        test.step(start + 9, this::reversed);
        test.step(start + 13, this::open);
        test.step(start + 17, this::changed);
        test.step(start + 21, this::reconnected);
        test.step(start + 25, this::restored);
        return start + 26;
    }

    private void clear() {
        for (int row = -1; row <= 8; row++) {
            for (int i = 0; i <= 4; i++) {
                Blocks.place(world, x + i, y, z + row, "air", Direction.UP);
            }
        }
        for (int i = 1; i <= 3; i++) {
            Blocks.place(world, x, y + i, z + 8, "air", Direction.UP);
        }
    }

    private void build() {
        test.place(x, y, z, MOTOR, Direction.EAST);
        test.place(x + 1, y, z, SHAFT, Direction.EAST);
        test.place(x + 3, y, z, GEARSHIFT, Direction.EAST);
        test.place(x + 4, y, z, "Kinetic_Speed_Gauge", Direction.EAST);
        Vector3i gap = new Vector3i(x + 2, y, z);
        for (String id : List.of(CLUTCH, GEARSHIFT)) {
            BlockType type = BlockType.getAssetMap().getAsset(id);
            var up = RotationTuple.get(Blocks.rotationFacing(Direction.UP));
            Vector3d look = new Vector3d(0, -1, 0);
            var placement = KineticPlacement.decide(world, type, gap, up, null, look, false);
            test.expect(placement.rotation() != null && Direction.of(Blocks.rotate(placement.rotation(), 0, 1, 0)).axis() == 0,
                id + " lines up in the gap between two shafts");
            test.expect(KineticPlacement.decide(world, type, gap, up, null, look, true).rotation() == null,
                "crouching keeps the chosen orientation");
            for (int band = 1; band <= 4; band++) {
                test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_" + id + "_" + band, -1) >= 0,
                    id + " has sound band " + band);
            }
        }
        test.place(x + 2, y, z, CLUTCH, Direction.EAST);
        test.place(x + 3, y, z - 1, SHAFT, Direction.SOUTH);
        test.place(x + 4, y, z + 2, MOTOR, Direction.WEST);
        test.place(x + 3, y, z + 2, GEARSHIFT, Direction.EAST);
        test.place(x + 2, y, z + 2, CLUTCH, Direction.EAST);
        test.place(x + 1, y, z + 2, SHAFT, Direction.EAST);
        test.place(x, y, z + 4, "SelfTest_Weak_Motor", Direction.EAST);
        test.place(x + 1, y, z + 4, CLUTCH, Direction.EAST);
        test.place(x + 2, y, z + 4, "Kinetic_Dynamo", Direction.WEST);
        test.place(x, y, z + 6, MOTOR, Direction.EAST);
        test.place(x + 1, y, z + 6, CLUTCH, Direction.EAST);
        test.place(x + 2, y, z + 6, MOTOR, Direction.WEST);
        test.place(x, y, z + 8, MOTOR, Direction.UP);
        test.place(x, y + 1, z + 8, GEARSHIFT, Direction.DOWN);
        test.place(x, y + 2, z + 8, GEARSHIFT, Direction.UP);
        test.place(x, y + 3, z + 8, SHAFT, Direction.UP);
        for (String sound : List.of("SFX_Kinetic_Engage", "SFX_Kinetic_Shift")) {
            test.expect(SoundEvent.getAssetMap().getIndexOrDefault(sound, -1) >= 0, "the lever has its sound " + sound);
        }
    }

    private void use(int i, int row) {
        test.expect(ShiftInteraction.use(world, x + i, y, z + row), "the lever moves on row " + row);
    }

    private void straight() {
        test.expectSpeed(x + 4, y, z, 16, "both pass rotation straight through");
        test.expectSpeed(x + 3, y, z - 1, 0, "a gear in the window is not a side output");
        test.expectSpeed(x + 1, y, z + 2, -16, "either end can be driven");
        test.expect(networks.node(x, y, z).network().stress() == 0, "neither control adds stress");
        test.expect(networks.node(x, y, z + 4).network().status() == KineticNetworks.Status.OVERSTRESSED, "the dynamo overloads its motor");
        test.expect(networks.node(x, y, z + 6).network().status() == KineticNetworks.Status.JAMMED, "opposing drives jam");
        test.expect(!ShiftInteraction.use(world, x + 1, y, z), "a plain shaft can't be switched");
        use(3, 0);
        use(3, 2);
        use(1, 4);
        use(1, 6);
        networks.setShifted(x, y + 1, z + 8, true);
    }

    private void reversed() {
        test.expectSpeed(x + 1, y, z, 16, "reversing leaves the input alone");
        test.expectSpeed(x + 4, y, z, -16, "the output turns the other way at the same speed");
        test.expectSpeed(x + 1, y, z + 2, 16, "the gearshift works with the drive on its front");
        test.expectSpeed(x, y + 3, z + 8, -16, "a downward facing gearshift reverses a vertical shaft");
        test.expect("ReverseShifted".equals(Blocks.state(world, x + 3, y, z)), "a reversed animation keeps its setting");
        test.expect(networks.node(x, y, z + 4).network().status() == KineticNetworks.Status.RUNNING
            && networks.node(x, y, z + 4).network().stress() == 0, "disconnecting takes the load off the motor");
        test.expectSpeed(x + 2, y, z + 4, 0, "the disconnected dynamo stays at rest");
        test.expectSpeed(x, y, z + 6, 16, "opening clears the jam on one side");
        test.expectSpeed(x + 2, y, z + 6, 16, "and the other motor runs independently");
        test.expect("ReverseShiftedOpposed".equals(Blocks.state(world, x + 1, y, z + 6)), "the plates turn in opposite directions");
        networks.setShifted(x, y + 2, z + 8, true);
        use(2, 0);
        use(2, 2);
    }

    private void open() {
        test.expectSpeed(x + 1, y, z, 16, "the input shaft stays live");
        test.expectSpeed(x + 4, y, z, 0, "the disconnected output stops");
        test.expectSpeed(x + 1, y, z + 2, 0, "the other line stops too");
        test.expectSpeed(x + 3, y, z + 2, -16, "the drive on the far side keeps turning");
        test.expectSpeed(x, y + 3, z + 8, 16, "two reversals cancel");
        test.expect("ShiftedBack".equals(Blocks.state(world, x + 2, y, z))
            && "Shifted".equals(Blocks.state(world, x + 2, y, z + 2)), "each driven plate moves on its own");
        List<String> lines = Inspector.inspect(world, x + 2, y, z);
        test.expect(lines.contains("Clutch: disconnected") && lines.contains("WEST: 16 RPM") && lines.contains("EAST: 0 RPM"),
            "the probe reads the two ends separately " + lines);
        test.expect(Inspector.inspect(world, x + 3, y, z).contains("Gearshift: reversing"), "the probe shows the setting while stopped");
        KineticSource.set(world, x, y, z, -64);
        KineticSource.set(world, x + 2, y, z + 6, -32);
        networks.markDirtyAround(x + 3, y, z);
        networks.refreshLater(x + 2, y, z);
    }

    private void changed() {
        test.expect("ReverseShiftedBack".equals(Blocks.state(world, x + 2, y, z))
            && Math.abs(test.animationRate(x + 2, y, z) - 64.0 / 60) < .001, "the open plate follows a remote speed change");
        test.expectSpeed(x + 4, y, z, 0, "a remote reversal doesn't cross the open clutch");
        test.expectSpeed(x, y, z + 6, 16, "the first drive stays independent at 16 RPM");
        test.expectSpeed(x + 2, y, z + 6, -32, "the second drive changes speed independently");
        test.expect(networks.setShifted(x + 3, y, z, true), "a repeated signal leaves the setting alone");
        use(2, 0);
        use(2, 2);
        use(1, 4);
        use(1, 6);
    }

    private void reconnected() {
        test.expectSpeed(x + 4, y, z, 64, "the gearshift kept its setting through the stop");
        test.expectSpeed(x + 1, y, z + 2, 16, "reconnecting from the opposite end works");
        test.expectSpeed(x, y, z + 6, 32, "reconnected drives share the faster motor's speed");
        test.expect(networks.node(x, y, z + 4).network().status() == KineticNetworks.Status.OVERSTRESSED, "reconnecting puts the load back");
        use(3, 0);
        use(3, 2);
        Blocks.place(world, x + 2, y, z, "air", Direction.UP);
    }

    private void restored() {
        test.expectSpeed(x + 1, y, z + 2, -16, "a second use restores straight drive");
        test.expectSpeed(x + 4, y, z, 0, "breaking a clutch separates the line");
        test.expect(!KineticNetworks.isShifted(Blocks.type(world, x + 3, y, z)), "the gearshift stays reset");
        clear();
    }
}
