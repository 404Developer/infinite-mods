package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.HosePlacement;
import com.hytaleinfinite.kinetic.fluid.HosePulley;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Drive a hose and a pump separately, then check the world side of the socket a bucket at a time. */
record HosePulleyTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String STONE = "Rock_Stone";

    int schedule(int start) {
        test.step(0, this::clear);
        test.step(start, this::build);
        test.step(start + 4, this::lower);
        test.step(start + 8, this::moving);
        test.step(start + 20, this::bottom);
        test.step(start + 25, this::pump);
        test.step(start + 40, this::stop);
        test.step(start + 46, this::lava);
        test.step(start + 52, this::bucket);
        test.step(start + 59, this::cut);
        test.step(start + 64, this::fill);
        test.step(start + 69, this::obstruction);
        test.step(start + 75, this::raise);
        test.step(start + 87, this::retracted);
        test.step(start + 95, this::remove);
        test.step(start + 102, this::gone);
        test.step(start + 110, this::clear);
        return start + 115;
    }

    private void clear() {
        for (int dx = 0; dx <= 4; dx++) {
            for (int dy = 0; dy <= 5; dy++) {
                for (int dz = 0; dz <= 6; dz++) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                }
            }
            Fluids.set(world, x + dx, y + 1, z + 2, null, 0);
        }
        Fluids.set(world, x + 4, y, z + 2, null, 0);
    }

    private void liquid(int dx, String id) {
        test.expect(Fluids.set(world, x + dx, y + 1, z + 2, id, id == null ? 0 : 1), "prepare pulley pool " + dx + " " + id);
    }

    private boolean source(int dx, String id) {
        var fluid = Fluids.fluid(world, x + dx, y + 1, z + 2);
        return id == null ? fluid == null : fluid != null && id.equals(fluid.getId());
    }

    private void drive(int speed) {
        test.expect(KineticSource.set(world, x + 2, y + 4, z + 1, speed), "set winch drive to " + speed + " RPM");
    }

    private HosePulley hose() {
        return HosePulley.at(world, x + 2, y + 4, z + 2);
    }

    private FluidPort port() {
        return FluidLookup.find(world, x + 2, y + 4, z + 2, SOUTH);
    }

    private float frame() {
        return BlockFrames.of(world).frame(x + 2, y + 4, z + 2);
    }

    private void build() {
        test.place(x + 2, y, z + 2, STONE, UP);
        liquid(2, "Water_Source");
        test.place(x + 2, y + 4, z + 1, MOTOR, SOUTH);
        test.expect(Blocks.place(world, x + 2, y + 4, z + 2, HosePulley.BLOCK, RotationTuple.NONE),
            "place a hose over water");
        test.place(x + 2, y + 4, z + 3, FluidPipe.BLOCK, UP);
        test.place(x + 2, y + 4, z + 4, MechanicalPump.BLOCK, SOUTH);
        test.place(x + 2, y + 4, z + 5, "Kinetic_Fluid_Tank", UP);
    }

    private void lower() {
        var turn = HosePlacement.align(world, new Vector3i(x + 2, y + 4, z + 2));
        test.expect(turn != null && Blocks.rotate(turn, 0, 0, 1).z == 1, "the shaft leaves the hose coupling facing the pipe");
        for (Direction side : Direction.ALL) {
            boolean found = FluidLookup.find(world, x + 2, y + 4, z + 2, side) != null;
            test.expect(found == (side == SOUTH), "the hose socket is directional on " + side);
        }
        drive(256);
    }

    private void moving() {
        test.expectSpeed(x + 2, y + 4, z + 2, 256, "the horizontal shaft drives the drum");
        test.expect(hose().depth() > 0 && hose().depth() < 3 && frame() > 0, "the hose extends while the drum winds");
        test.expect(port().insert("Water", 1_000, false) == 0 && port().extract("Water", 1_000, false) == 0,
            "a moving hose cannot modify the pool");
    }

    private void bottom() {
        test.expect(hose().depth() == 3 && frame() == 24, "the nozzle stops in the pool directly above the floor");
        test.expect("Water".equals(port().fluid()) && port().extract("Water", 1_000, true) == 1_000
            && hose().buffered() == 0 && source(2, "Water_Source"), "a preview leaves the nozzle and pool alone");
        drive(0);
    }

    private void pump() {
        test.expect(hose().depth() == 3 && frame() == 24, "stopping the shaft holds the nozzle in place");
        test.place(x + 3, y + 4, z + 4, "Kinetic_Cogwheel", SOUTH);
        test.place(x + 3, y + 4, z + 3, MOTOR, SOUTH);
        test.expect(Inspector.inspect(world, x + 2, y + 4, z + 2).stream().anyMatch(line -> line.contains("Water")),
            "the Probe reports the source at the hose");
        test.later(3, () -> KineticSource.set(world, x + 3, y + 4, z + 3, -64));
    }

    private void stop() {
        var tank = FluidLookup.find(world, x + 2, y + 4, z + 5, null);
        test.expect(tank.amount() > 0 && tank.amount() + hose().buffered() == 1_000 && source(2, null) && !hose().endless(),
            "a single water source pays one bucket split between the tank and hose");
        Blocks.place(world, x + 2, y + 4, z + 3, "air", UP);
    }

    private void lava() {
        int left = hose().buffered();
        test.expect(port().extract("Water", left, false) == left && hose().buffered() == 0, "collect the remaining water");
        for (int dx = 2; dx <= 4; dx++) {
            liquid(dx, "Lava_Source");
        }
        test.expect(Fluids.set(world, x + 4, y, z + 2, "Lava_Source", 1), "place lava below the nozzle level");
    }

    private void bucket() {
        test.expect(port().extract("Lava", 375, true) == 375 && source(4, "Lava_Source"),
            "a simulated draw leaves finite lava untouched");
        test.expect(port().extract("Lava", 375, false) == 375 && source(4, null)
            && source(2, "Lava_Source") && hose().buffered() == 625, "only one far source is consumed for a partial draw");
        var deeper = Fluids.fluid(world, x + 4, y, z + 2);
        test.expect(deeper != null && "Lava_Source".equals(deeper.getId()), "the nozzle sets the lower limit of a draw");
        HosePulley copy = HosePulley.CODEC.decode(HosePulley.CODEC.encode(hose(), new ExtraInfo()), new ExtraInfo());
        test.expect(copy.depth() == 3 && copy.buffered() == 625 && "Lava".equals(copy.fluid()),
            "saved hose retains its physical depth and partial bucket");
        test.expect(port().extract("Lava", 625, false) == 625 && source(3, "Lava_Source"),
            "the remaining fraction does not consume another source");
        liquid(3, null);
        liquid(4, "Lava_Source");
    }

    private void cut() {
        test.expect(port().extract("Lava", 1_000, false) == 1_000 && source(2, null) && source(4, "Lava_Source"),
            "a broken connection prevents pulling isolated lava across a gap");
        test.expect(port().extract("Lava", 1, false) == 0, "a dry nozzle cannot duplicate a source");
        liquid(2, "Lava");
    }

    private void fill() {
        test.expect(port().extract("Lava", 1, false) == 0 && port().insert("Water", 1_000, false) == 0,
            "flowing lava stays untouched");
        liquid(2, null);
        test.expect(port().insert("Water", 1_000, true) == 1_000 && source(2, null) && hose().buffered() == 0,
            "the deposit preview leaves the world dry");
        test.expect(port().insert("Water", 400, false) == 400 && port().insert("Lava", 600, false) == 0 && source(2, null),
            "a partial bucket remains in the hose and cannot mix");
        test.expect(port().insert("Water", 600, false) == 600 && source(2, "Water_Source") && hose().buffered() == 0,
            "the final fraction places exactly one supported source");
        test.expect(port().insert("Water", 1_000, false) == 0, "a full cell accepts no second deposit");
    }

    private void obstruction() {
        liquid(2, null);
        test.place(x + 2, y + 1, z + 2, STONE, UP);
        test.expect(port().insert("Water", 1_000, false) == 0 && source(2, null), "a solid block at the tip is protected immediately");
    }

    private void raise() {
        test.expect(hose().depth() == 2, "an obstruction shortens the displayed hose");
        drive(-256);
    }

    private void retracted() {
        test.expect(hose().depth() == 0 && frame() == 0 && port().insert("Water", 1_000, false) == 0,
            "reverse rotation reels in the whole hose and closes the nozzle");
        drive(256);
    }

    private void remove() {
        test.expect(hose().depth() > 0, "lower the hose before breaking it");
        Blocks.place(world, x + 2, y + 4, z + 2, "air", UP);
    }

    private void gone() {
        test.expect(frame() < 0 && port() == null && Blocks.isClear(Blocks.type(world, x + 2, y + 3, z + 2))
            && STONE.equals(Blocks.type(world, x + 2, y + 1, z + 2).getId()), "breaking a winch leaves no hanging blocks or held pose");
    }
}
