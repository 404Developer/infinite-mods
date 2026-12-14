package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.FluidValve;
import com.hytaleinfinite.kinetic.fluid.FluidValvePlacement;
import com.hytaleinfinite.kinetic.fluid.FluidValves;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;

/** A running pump supplies a valve with an independent drive. */
final class FluidValveTests {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String TANK = "Kinetic_Fluid_Tank";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private int held;
    private double stopped;

    FluidValveTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(225, this::clear);
        test.step(227, this::build);
        test.step(231, this::fit);
        test.step(236, this::shut);
        test.step(247, this::partway);
        test.step(250, () -> stopped = valve().travel());
        test.step(256, this::resume);
        test.step(271, this::flowing);
        test.step(277, this::across);
        test.step(283, this::reverse);
        test.step(294, this::closing);
        test.step(319, this::closed);
        test.step(326, this::settled);
        test.step(332, this::clear);
        return 333;
    }

    private void clear() {
        for (int dx = 0; dx <= 4; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                Blocks.place(world, x + dx, y + dy, z, "air", UP);
            }
        }
    }

    private void build() {
        test.place(x, y, z, TANK, UP);
        test.place(x + 1, y, z, MechanicalPump.BLOCK, EAST);
        test.place(x + 1, y + 1, z, "Kinetic_Cogwheel", EAST);
        test.place(x, y + 1, z, MOTOR, EAST);
        test.place(x + 2, y, z, FluidPipe.BLOCK, UP);
        test.place(x + 3, y - 1, z, MOTOR, UP);
        test.place(x + 3, y + 1, z, "Kinetic_Shaft", UP);
        test.place(x + 4, y, z, TANK, UP);
    }

    private void fit() {
        KineticSource.set(world, x, y + 1, z, -32);
        speed(0);
        var turn = FluidValvePlacement.align(world, new Vector3i(x + 3, y, z), 2);
        test.expect(Direction.of(Blocks.rotate(turn, 0, 1, 0)) == UP && Blocks.rotate(turn, 1, 0, 0).x != 0,
            "valve placement lines up with two shafts, a pipe and a tank");
        test.expect(Blocks.place(world, x + 3, y, z, FluidValves.BLOCK, turn), "fit the valve between the shafts");
        test.expect(tank(0).insert("Water", 4_000, false) == 4_000, "supply four buckets upstream");
    }

    private FluidPort tank(int dx) {
        return FluidLookup.find(world, x + dx, y, z, null);
    }

    private FluidValve valve() {
        return FluidValve.at(world, x + 3, y, z);
    }

    private void speed(float rpm) {
        test.expect(KineticSource.set(world, x + 3, y - 1, z, rpm), "set valve drive to " + rpm);
    }

    private void shut() {
        test.expectSpeed(x + 1, y, z, 32, "the pump runs throughout the valve test");
        test.expect(!FluidValves.open(world, x + 3, y, z) && valve().travel() == 0 && tank(4).amount() == 0,
            "a new valve blocks the pump");
        test.expect("Pipe48".equals(Blocks.state(world, x + 2, y, z)), "a closed valve keeps the pipe connected");
        speed(16);
    }

    private void partway() {
        test.expectSpeed(x + 3, y + 1, z, 16, "the valve transmits shaft speed");
        test.expect(Math.abs(test.animationRate(x + 3, y, z) - 16.0 / 60) < .001,
            "the shaft animation keeps running as the pointer moves");
        test.expect(valve().travel() > .2 && valve().travel() < .5 && !valve().open() && tank(4).amount() == 0,
            "the line stays closed until the pointer reaches the open stop");
        speed(0);
    }

    private void resume() {
        test.expect(stopped == valve().travel() && tank(0).amount() == 4_000,
            "stopping the drive holds a partial turn without drawing fluid");
        speed(64);
    }

    private void flowing() {
        held = tank(4).amount();
        test.expect(FluidValves.open(world, x + 3, y, z) && valve().travel() == 1 && held > 0,
            "a full turn of the bar lets the pump fill the far tank");
        test.expect(Inspector.inspect(world, x + 3, y, z).contains("Valve open · pointer 90°"),
            "the Probe shows the valve opening");
        test.expect(FluidValves.turn(world, x + 3, y, z), "the wrench turns the sockets about the shaft");
    }

    private void across() {
        test.expect(FluidValves.axis(world, x + 3, y, z).axis() == 2 && valve().open() && tank(4).amount() == held,
            "a turned valve stops the old route without changing its open setting");
        test.expect("Pipe16".equals(Blocks.state(world, x + 2, y, z)), "the old pipe leg retracts");
        test.expect(FluidValves.turn(world, x + 3, y, z), "return the valve to the original line");
    }

    private void reverse() {
        test.expect(tank(4).amount() > held, "reconnecting restores the route");
        held = tank(4).amount();
        speed(-16);
    }

    private void closing() {
        FluidValve valve = valve();
        test.expect(valve.travel() < 1 && valve.travel() > .5 && valve.open() && tank(4).amount() > held,
            "reverse rotation still passes water until the shut stop");
        FluidValve copy = FluidValve.CODEC.decode(FluidValve.CODEC.encode(valve, new ExtraInfo()), new ExtraInfo());
        test.expect(copy.travel() == valve.travel() && copy.open() && valve.clone().open(),
            "the saved valve remembers both the angle and which end it last reached");
    }

    private void closed() {
        held = tank(4).amount();
        test.expect(!valve().open() && valve().travel() == 0 && "Reverse".equals(Blocks.state(world, x + 3, y, z)),
            "the negative drive closes the valve in one second at 16 RPM");
        test.expectSpeed(x + 3, y + 1, z, -16, "a shut valve leaves the far shaft running");
    }

    private void settled() {
        test.expect(tank(4).amount() == held && tank(0).amount() + held == 4_000,
            "no water leaks, duplicates or stays trapped in a closed line");
        test.place(x + 3, y, z, "air", UP);
        test.expect(FluidValves.axis(world, x + 3, y, z) == null && !FluidValves.turn(world, x + 3, y, z),
            "a removed valve offers no connection and rejects late wrench clicks");
    }
}
