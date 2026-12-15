package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.kinetic.fluid.PumpPlacement;

import static com.hytaleinfinite.api.world.Direction.*;

/** Exercise all six casing faces and observe a real transfer through two opposite sight glasses. */
record CasedPipeTests(SelfTest test, World world, int x, int y, int z) {
    int schedule() {
        test.step(0, this::clear);
        test.step(6, this::junction);
        for (int mask = 0; mask < 64; mask++) {
            int wanted = mask;
            test.step(12 + mask * 3, () -> adjustCase(wanted));
            test.step(14 + mask * 3, () -> test.expect(("Pipe" + wanted).equals(Blocks.state(world, x + 11, y + 2, z + 7)),
                "encased pipe displays connection mask " + wanted));
        }
        test.step(230, this::build);
        test.step(233, this::finishBend);
        test.step(237, this::prime);
        test.step(264, this::forward);
        test.step(273, this::paused);
        test.step(289, this::backward);
        test.step(296, this::capped);
        test.step(309, this::reopened);
        test.step(317, this::stopped);
        return 318;
    }

    private void clear() {
        for (int i = 0; i <= 13; i++) {
            for (int h = 0; h <= 4; h++) {
                for (int j = 0; j <= 10; j++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void junction() {
        test.place(x + 11, y + 2, z + 7, FluidPipe.ENCASED, UP);
        for (Direction d : Direction.ALL) {
            test.place(x + 11 + d.dx, y + 2 + d.dy, z + 7 + d.dz, FluidPipe.BLOCK, UP);
        }
    }

    private static BlockHit hit(Direction d) {
        return new BlockHit(d, d.dx * .47, d.dy * .47, d.dz * .47);
    }

    private void adjustCase(int mask) {
        var joint = FluidPipe.at(world, x + 11, y + 2, z + 7);
        for (Direction d : Direction.ALL) {
            if (joint.open(d) != ((mask & 1 << d.ordinal()) != 0)) {
                MechanicalPumps.adjust(world, x + 11, y + 2, z + 7, joint, hit(d));
            }
        }
        if (mask == 21) {
            var saved = FluidPipe.CODEC.decode(FluidPipe.CODEC.encode(joint, new ExtraInfo()), new ExtraInfo());
            test.expect(saved != null && saved.encased() && saved.open(DOWN) && saved.open(WEST) && !saved.open(EAST),
                "the casing retains each independent wrench setting through a save");
        }
    }

    private void build() {
        test.place(x + 1, y + 1, z + 2, "Kinetic_Fluid_Tank", UP);
        test.place(x + 2, y + 1, z + 2, FluidPipe.GLASS, EAST);
        test.place(x + 2, y + 1, z + 1, FluidPipe.BLOCK, UP);
        test.place(x + 3, y + 1, z + 2, MechanicalPump.BLOCK, EAST);
        test.place(x + 3, y + 1, z + 3, "Kinetic_Cogwheel", EAST);
        test.place(x + 2, y + 1, z + 3, "Kinetic_Creative_Motor", EAST);
        test.place(x + 4, y + 1, z + 2, FluidPipe.GLASS, WEST);
        test.place(x + 5, y + 1, z + 2, FluidPipe.ENCASED, UP);
        test.place(x + 6, y + 1, z + 2, "Kinetic_Fluid_Tank", UP);

        test.place(x + 1, y + 1, z + 6, "Kinetic_Fluid_Tank", UP);
        test.place(x + 2, y + 1, z + 6, MechanicalPump.BLOCK, EAST);
        test.place(x + 2, y + 1, z + 7, "Kinetic_Cogwheel", EAST);
        test.place(x + 1, y + 1, z + 7, "Kinetic_Creative_Motor", EAST);
        test.place(x + 3, y + 1, z + 6, FluidPipe.GLASS, EAST);
        test.place(x + 5, y + 1, z + 8, "Kinetic_Fluid_Tank", UP);
    }

    private void finishBend() {
        Direction straight = PumpPlacement.align(world, x + 4, y + 1, z + 6, UP);
        Direction across = PumpPlacement.align(world, x + 5, y + 1, z + 7, UP);
        test.expect(straight.axis() == EAST.axis() && across.axis() == SOUTH.axis(),
            "glass lines up with another window or a tank on its axis");
        test.place(x + 4, y + 1, z + 6, FluidPipe.GLASS, straight);
        test.place(x + 5, y + 1, z + 7, FluidPipe.GLASS, across);
        test.place(x + 5, y + 1, z + 6, FluidPipe.BLOCK, UP);
    }

    private FluidPort tank(int i) {
        return FluidLookup.find(world, x + i, y + 1, z + 2, UP);
    }

    private String state(int i) {
        return Blocks.state(world, x + i, y + 1, z + 2);
    }

    private boolean wrench(int i) {
        return MechanicalPumps.adjust(world, x + i, y + 1, z + 2, FluidPipe.at(world, x + i, y + 1, z + 2), hit(EAST));
    }

    private void prime() {
        test.expect(FluidLookup.find(world, x + 1, y + 1, z + 6, UP).insert("Water", 2_000, false) == 2_000
            && KineticSource.set(world, x + 1, y + 1, z + 7, -64), "prime the glass line with a copper bend");
        var glass = FluidPipe.at(world, x + 2, y + 1, z + 2);
        test.expect(glass.glass() && glass.open(EAST) && glass.open(WEST) && !glass.open(NORTH)
            && !MechanicalPumps.toggle(world, x + 2, y + 1, z + 2, NORTH)
            && "Pipe0".equals(Blocks.state(world, x + 2, y + 1, z + 1)), "glass keeps perpendicular pipes isolated");
        test.expect(PumpPlacement.align(world, x + 2, y + 1, z + 2, UP).axis() == EAST.axis(),
            "the glass placement axis follows an existing line");
        test.expect(tank(1).insert("Diesel", 5_000, false) == 5_000
            && KineticSource.set(world, x + 2, y + 1, z + 3, -64), "prime the diesel line");
    }

    private void forward() {
        int bend = (1 << WEST.ordinal()) | (1 << SOUTH.ordinal());
        var source = FluidLookup.find(world, x + 1, y + 1, z + 6, UP);
        var sink = FluidLookup.find(world, x + 5, y + 1, z + 8, UP);
        test.expect(("Pipe" + bend).equals(Blocks.state(world, x + 5, y + 1, z + 6))
            && sink.amount() > 0 && source.amount() + sink.amount() == 2_000,
            "two glass sections in line feed a third around an ordinary pipe elbow");
        KineticSource.set(world, x + 1, y + 1, z + 7, 0);
        test.expect(tank(6).amount() > 0 && "DieselForward".equals(state(2)) && "DieselReverse".equals(state(4))
            && "Pipe48".equals(state(5)), "inlet and outlet windows both point east across the pump");
        test.expect(Inspector.inspect(world, x + 2, y + 1, z + 2).stream().anyMatch(s -> s.contains("Diesel toward EAST")),
            "the Probe identifies the moving fluid and direction");
        test.expect(wrench(5), "close the encased pipe's east face");
    }

    private void paused() {
        test.expect("Pipe16".equals(state(5)) && Blocks.DEFAULT_STATE.equals(state(2)) && Blocks.DEFAULT_STATE.equals(state(4)),
            "a blocked outlet clears both windows even though the pump is spinning");
        int before = tank(6).amount();
        test.later(5, () -> test.expect(tank(6).amount() == before && wrench(5)
            && KineticSource.set(world, x + 2, y + 1, z + 3, -32)
            && MechanicalPumps.reverse(world, x + 3, y + 1, z + 2), "reopen the casing and reverse the pump"));
    }

    private void backward() {
        test.expect("DieselReverse".equals(state(2)) && "DieselForward".equals(state(4)),
            "reversing the pump switches both glass animations");
        test.expect(wrench(2), "close the east end of the glass");
    }

    private void capped() {
        test.expect("FrontClosed".equals(state(2)) && Blocks.DEFAULT_STATE.equals(state(4))
            && wrench(2), "the glass marks the correct closed end and accepts a second wrench hit");
    }

    private void reopened() {
        test.expect("DieselReverse".equals(state(2)) && "DieselForward".equals(state(4)),
            "reopening the sight glass resumes the flow");
        KineticSource.set(world, x + 2, y + 1, z + 3, 0);
    }

    private void stopped() {
        test.expect(Blocks.DEFAULT_STATE.equals(state(2)) && Blocks.DEFAULT_STATE.equals(state(4))
            && tank(1).amount() + tank(6).amount() == 5_000, "idle glass is transparent and every drop remains in a tank");
    }
}
