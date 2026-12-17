package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.power.Sequencer.Mode;
import com.hytaleinfinite.kinetic.power.Sequencer.Step;
import com.hytaleinfinite.kinetic.power.SpeedController;
import org.joml.Vector3i;

/** Programmed shafts, and controllers driven from the shaft or from the cog. */
final class ControlTests {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String SEQUENCE = "Kinetic_Sequenced_Gearshift";
    private static final String CONTROLLER = "Kinetic_Rotation_Speed_Controller";
    private static final String COG = "Kinetic_Large_Cogwheel";

    private final SelfTest test;
    private final World world;
    private final KineticNetworks networks;
    private final ScreenTests screens;
    private final int x;
    private final int y;
    private final int z;
    private KineticNetworks.Node previousOutput;
    private KineticNetworks.Node previousCog;

    ControlTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.screens = screens;
        networks = KineticNetworks.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule(int start) {
        test.step(0, () -> {
            for (int i = -1; i <= 6; i++) {
                for (int j = 0; j <= 2; j++) {
                    for (int k = -1; k <= 13; k++) {
                        Blocks.place(world, x + i, y + j, z + k, "air", Direction.UP);
                    }
                }
            }
        });
        test.step(start, this::build);
        test.step(start + 5, this::start);
        test.step(start + 9, this::moving);
        test.step(start + 14, this::changed);
        test.step(start + 21, this::delay);
        test.step(start + 31, this::waiting);
        test.step(start + 36, this::resumed);
        test.step(start + 62, this::finished);
        test.step(start + 67, this::interrupted);
        test.step(start + 72, this::ready);
        return start + 73;
    }

    private void build() {
        test.place(x, y, z, MOTOR, Direction.EAST);
        test.place(x + 1, y, z, SEQUENCE, Direction.EAST);
        test.place(x + 2, y, z, SHAFT, Direction.EAST);
        test.place(x, y, z + 2, SHAFT, Direction.EAST);
        test.place(x + 1, y, z + 2, SEQUENCE, Direction.EAST);
        test.place(x + 2, y, z + 2, MOTOR, Direction.WEST);

        test.place(x, y, z + 5, MOTOR, Direction.EAST);
        test.place(x + 1, y, z + 5, SHAFT, Direction.EAST);
        test.place(x + 2, y, z + 5, CONTROLLER, Direction.UP);
        test.place(x + 3, y, z + 5, SHAFT, Direction.EAST);
        Vector3i above = new Vector3i(x + 2, y + 1, z + 5);
        BlockType cog = BlockType.getAssetMap().getAsset(COG);
        RotationTuple along = RotationTuple.get(Blocks.rotationFacing(Direction.EAST));
        var place = KineticPlacement.decide(world, cog, above, along, null, null, false);
        test.expect(place.refusal() == null && place.rotation() != null
            && Direction.of(Blocks.rotate(place.rotation(), 0, 1, 0)).axis() == 2, "the large cog lines up across the controller");
        test.expect(KineticPlacement.decide(world, cog, above, along, null, null, true).refusal() != null,
            "a parallel cog would hit the controller");
        test.place(above.x, above.y, above.z, COG, Direction.SOUTH);
        test.place(x + 2, y + 1, z + 6, SHAFT, Direction.SOUTH);

        test.place(x + 2, y + 1, z + 9, COG, Direction.SOUTH);
        test.place(x + 2, y + 1, z + 8, MOTOR, Direction.SOUTH);
        Vector3i below = new Vector3i(x + 2, y, z + 9);
        BlockType controller = BlockType.getAssetMap().getAsset(CONTROLLER);
        var under = KineticPlacement.decide(world, controller, below, RotationTuple.get(RotationTuple.NONE_INDEX), null, null, false);
        test.expect(under.refusal() == null, "the controller fits when the large cog is there first");
        test.expect(KineticPlacement.decide(world, BlockType.getAssetMap().getAsset(MOTOR), below, along, null, null, false).refusal() == null,
            "a large cog permits ordinary machines against its rim");
        test.place(x + 2, y, z + 9, CONTROLLER, Direction.UP);
        test.place(x + 3, y, z + 9, SHAFT, Direction.EAST);
        test.place(x + 4, y, z + 9, CONTROLLER, Direction.UP);
        test.place(x + 4, y + 1, z + 9, COG, Direction.SOUTH);

        test.place(x + 2, y, z + 12, CONTROLLER, Direction.UP);
        test.place(x + 2, y + 1, z + 12, COG, Direction.SOUTH);
        test.place(x + 1, y, z + 12, SHAFT, Direction.EAST);
    }

    private Sequencer program() {
        return Sequencer.get(world, x + 1, y, z);
    }

    private void tune(int row, int rpm) {
        test.expect(SpeedController.set(world, x + 2, y, z + row, rpm), "set target on row " + row + " to " + rpm);
    }

    private void start() {
        test.expect(program().step(0).equals(new Step(Mode.TURN, 90, 1)) && program().step(1).mode() == Mode.END,
            "the factory program is one quarter turn");
        test.expectSpeed(x + 2, y, z, 0, "the output stays still before the first pulse");
        test.expectSpeed(x, y, z, 16, "the input keeps turning");
        test.expectSpeed(x + 2, y + 1, z + 6, 16, "a controller starts at 16 RPM");
        test.expectSpeed(x + 2, y + 1, z + 12, 0, "setting a speed supplies no power");
        screens.controls(new Vector3i(x + 1, y, z), new Vector3i(x + 2, y, z + 5));
        previousOutput = networks.node(x + 2, y, z);
        previousCog = networks.node(x + 2, y + 1, z + 5);
        SpeedController.set(world, x + 4, y, z + 9, -12);
        KineticSource.set(world, x, y, z, 30);
        Step[] instructions = {new Step(Mode.TURN, 144, -2), new Step(Mode.DELAY, 8, 0),
            new Step(Mode.WAIT), new Step(Mode.MOVE, 1, 1), new Step(Mode.TURN, 12, -1)};
        for (int i = 0; i < instructions.length; i++) {
            test.expect(Sequencer.set(world, x + 1, y, z, i, instructions[i]), "edit step " + i);
        }
        test.expect(Sequencer.pulse(world, x + 1, y, z), "a pulse starts the sequence");
        Sequencer.set(world, x + 1, y, z + 2, 0, new Step(Mode.TURN, 90, 2));
        test.expect(Sequencer.pulse(world, x + 1, y, z + 2), "a drive at the other end works too");
        tune(5, -37);
        tune(9, 93);
        tune(12, 700);
    }

    private void continuous(KineticNetworks.Node before, KineticNetworks.Node after, Direction front, String what) {
        double at = after.network().solvedAt();
        double delta = KineticAnimation.angle(after, front, at) - KineticAnimation.angle(before, front, at);
        test.expect(Math.abs(delta) < 1e-5, what + " keeps its angle through a change (" + delta + ")");
    }

    @SuppressWarnings("deprecation")
    private void moving() {
        test.expectSpeed(x + 2, y, z, -60, "reverse double drive from the back");
        continuous(previousOutput, networks.node(x + 2, y, z), Direction.EAST, "a started shaft");
        continuous(previousCog, networks.node(x + 2, y + 1, z + 5), Direction.SOUTH, "the reversed cog");
        test.expect(Inspector.inspect(world, x + 2, y, z + 5).contains("Target: -37 RPM"), "the probe shows the signed set point");
        test.expectSpeed(x + 4, y + 1, z + 9, -12, "a second controller sets its own output");
        test.expectSpeed(x, y, z + 2, -32, "double drive from the front");
        test.expect(!Sequencer.pulse(world, x + 1, y, z), "a second pulse doesn't skip a motion");
        test.expect(!Sequencer.set(world, x + 1, y, z, 0, new Step(Mode.END)), "a running program can't be overwritten");
        Sequencer saved = Sequencer.CODEC.decode(Sequencer.CODEC.encode(program()));
        test.expect(saved.playing() == 0 && saved.current().factor() == -2 && saved.fraction() == program().fraction()
            && saved.fraction() > 0 && saved.step(4).factor() == -1, "program, direction and progress survive saving");
        test.expectSpeed(x + 3, y, z + 5, 16, "the parallel shaft passes through unchanged");
        test.expectSpeed(x + 2, y + 1, z + 6, -37, "signed absolute speed on the cog");
        test.expectSpeed(x + 3, y, z + 9, 93, "a powered cog drives the horizontal shaft");
        test.expectSpeed(x + 2, y + 1, z + 9, 16, "the cog supplying rotation keeps its own speed");
        SpeedController c = SpeedController.get(world, x + 2, y, z + 5);
        test.expect(SpeedController.CODEC.decode(SpeedController.CODEC.encode(c)).target() == -37, "the controller remembers a negative setting");
        test.expect(SpeedController.get(world, x + 2, y, z + 12).target() == 256, "the set point is limited");
        test.expect(networks.node(x, y, z + 5).network().stress() == 0, "the controls have no load of their own");
        KineticSource.set(world, x, y, z + 5, -48);
        tune(9, 0);
        test.place(x, y, z + 12, "SelfTest_Weak_Motor", Direction.EAST);
        test.place(x + 2, y + 1, z + 13, "Kinetic_Dynamo", Direction.NORTH);
    }

    private void changed() {
        test.expectSpeed(x + 2, y + 1, z + 6, -37, "the target holds after the source reverses and speeds up");
        test.expectSpeed(x + 3, y, z + 5, -48, "the shaft tracks its source");
        test.expectSpeed(x + 4, y + 1, z + 9, 0, "a chain loses power when its driving side opens");
        test.expectSpeed(x + 3, y, z + 9, 0, "zero uncouples the two sides");
        test.expectSpeed(x + 2, y + 1, z + 9, 16, "zero leaves the driving cog alone");
        test.expect(networks.node(x, y, z + 12).network().status() == KineticNetworks.Status.OVERSTRESSED,
            "output speed contributes to the load on the actual source");
        test.expect(program().fraction() > 0.5, "a turn has advanced before changing speed");
        KineticSource.set(world, x, y, z, 60);
        tune(5, 0);
        tune(12, 0);
    }

    private void checkStep(int step) {
        var meter = SignalReadings.read(world, x + 1, y, z, SignalReadings.Kind.AUTO);
        test.expect(meter != null && meter.level() == step, "sequenced gearshift reports step " + step);
    }

    private void delay() {
        checkStep(2);
        test.expect(program().playing() == 1, "a faster drive finishes the remaining turn and begins the delay");
        test.expectSpeed(x + 2, y, z, 0, "a delay holds the output still");
        test.expectSpeed(x, y, z, 60, "a delay leaves the input running");
        test.expectSpeed(x + 2, y + 1, z + 6, 0, "a cog also stops when uncoupled from a powered shaft");
        test.expect(networks.node(x, y, z + 12).isTurning(), "uncoupling sheds the extra load");
        test.place(x + 2, y + 1, z + 5, "air", Direction.UP);
        tune(5, 40);
    }

    private void waiting() {
        checkStep(3);
        test.expect(program().playing() == 2, "the timed delay leads to a wait");
        test.expectSpeed(x + 2, y, z, 0, "waiting for a pulse holds still");
        test.expect(Inspector.inspect(world, x + 1, y, z).contains("Drive: 60 RPM"), "the probe sees the driving shaft during a wait");
        tune(9, -93);
        test.expectSpeed(x, y, z + 2, 0, "the other program reached its End");
        test.expect(Sequencer.pulse(world, x + 1, y, z), "a later pulse advances the wait");
        test.expectSpeed(x + 2, y + 1, z + 6, 0, "a missing cog cannot transmit power");
        test.place(x + 2, y + 1, z + 5, COG, Direction.SOUTH);
    }

    private void resumed() {
        checkStep(4);
        test.expect(program().playing() == 3 && program().fraction() > 0, "the distance step is in progress");
        test.expectSpeed(x + 2, y, z, 60, "the output runs forward again");
        test.expectSpeed(x + 3, y, z + 9, -93, "the middle shaft is reversed");
        test.expectSpeed(x + 4, y + 1, z + 9, -12, "the far cog still keeps its own setting");
        test.expectSpeed(x + 2, y + 1, z + 6, 40, "a new cog picks up the saved setting");
    }

    private void finished() {
        checkStep(0);
        test.expect(program().playing() < 0, "the fifth step ends a full program without a sixth step");
        test.expectSpeed(x + 2, y, z, 0, "the finished program releases its output");
        Sequencer.set(world, x + 1, y, z, 0, new Step(Mode.WAIT));
        Sequencer.pulse(world, x + 1, y, z);
        KineticSource.set(world, x, y, z, 0);
    }

    private void interrupted() {
        test.expect(program().playing() < 0, "loss of power cancels a wait");
        test.expect(!Sequencer.pulse(world, x + 1, y, z), "the program won't run unpowered");
        KineticSource.set(world, x, y, z, 16);
        KineticSource.set(world, x, y, z + 5, 16);
        tune(5, 16);
        Sequencer.set(world, x + 1, y, z, 0, new Step(Mode.TURN));
        Sequencer.set(world, x + 1, y, z, 1, new Step(Mode.END));
    }

    private void ready() {
        test.expectSpeed(x + 2, y, z, 0, "restoring power doesn't start the program by itself");
        test.expectSpeed(x + 2, y + 1, z + 6, 16, "the controller is ready for its screen test");
    }
}
