package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.kinetic.fluid.FluidValves;
import com.hytaleinfinite.kinetic.fluid.KineticTanks;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;

import static com.hytaleinfinite.api.world.Direction.*;

/** Feed a lava tower from either a single extraction pipe or a driven mechanical line. */
record FuelLineTests(SelfTest test, World world, int x, int y, int z) {
    int schedule() {
        test.step(0, () -> {
            for (int i = 0; i <= 2; i++) {
                Blocks.place(world, x + i, y, z + 3, "air", UP);
                Blocks.place(world, x + i, y + 1, z + 3, "air", UP);
            }
            for (int i = 0; i <= 6; i++) {
                for (int j = 0; j <= 1; j++) {
                    for (int h = -1; h <= 1; h++) {
                        Blocks.place(world, x + i, y + h, z + j, "air", UP);
                    }
                }
            }
        });
        test.step(5, () -> {
            test.place(x + 2, y, z + 3, CompactGenerators.LAVA, UP);
            test.place(x + 2, y + 1, z + 3, "Circuitry_Machine_Frame", UP);
            test.place(x + 6, y, z, CompactGenerators.LAVA, UP);
            test.place(x + 6, y + 1, z, "Circuitry_Machine_Frame", UP);
            test.place(x + 5, y, z, "Kinetic_Fluid_Pipe", UP);
        });
        // Add the drives after the tests that measure a quiet world's rotation changes.
        test.step(117, this::build);
        test.step(117, this::directPipe);
        test.step(123, () -> {
            KineticSource.set(world, x + 1, y, z + 1, 64);
            KineticSource.set(world, x + 4, y - 1, z, 16);
            if (FluidValves.axis(world, x + 4, y, z).axis() != 0) {
                FluidValves.turn(world, x + 4, y, z);
            }
            MechanicalPumps.reverse(world, x + 2, y, z);
        });
        test.step(241, this::water);
        test.step(266, this::light);
        test.step(310, this::shut);
        return 329;
    }

    private void directPipe() {
        int row = z + 3;
        test.place(x, y, row, "Kinetic_Creative_Fluid_Tank", UP);
        test.place(x + 1, y, row, "Circuitry_Fluid_Pipe", UP);
        test.later(6, () -> {
            test.expect(KineticTanks.wrench(world, x, y, row), "one wrench click selects lava on a new creative tank");
            String mode = PipeInteraction.adjust(world, x + 1, y, row, new BlockHit(WEST, -.45, 0, 0));
            test.expect("circuitry.fluidRouting.pull".equals(mode), "one wrench click on the supply end sets extraction");
        });
        test.later(36, () -> {
            var tower = CompactGenerators.at(world, x + 2, y, row);
            test.expect(tower.generating() && tower.fluidAmount() > 0 && tower.getAmount() > 0,
                "one Circuitry fluid pipe from a creative tank starts the lava tower without a pump");
        });
    }

    private void build() {
        test.place(x, y, z, "Kinetic_Creative_Fluid_Tank", UP);
        for (int i : new int[]{1, 3}) {
            test.place(x + i, y, z, "Kinetic_Fluid_Pipe", UP);
        }
        test.place(x + 2, y, z, "Kinetic_Mechanical_Pump", EAST);
        test.place(x + 2, y, z + 1, "Kinetic_Cogwheel", EAST);
        test.place(x + 1, y, z + 1, "Kinetic_Creative_Motor", EAST);
        test.place(x + 4, y, z, "Kinetic_Fluid_Valve", UP);
        test.place(x + 4, y - 1, z, "Kinetic_Creative_Motor", UP);
    }

    private CompactGenerator generator() {
        return CompactGenerators.at(world, x + 6, y, z);
    }

    private void water() {
        test.expect(Assemblies.isReady(world, x + 6, y, z), "the generator finishes assembly with its pipe in place");
        test.expectSpeed(x + 2, y, z, -64, "the neighbouring cog drives the fuel pump");
        test.expect(FluidValves.open(world, x + 4, y, z), "the second drive opens the fuel valve");
        test.expect(generator().fluidAmount() == 0 && generator().getAmount() == 0, "the generator refuses the water supply");
        test.expect(KineticTanks.wrench(world, x, y, z), "switch the connected supply to lava");
    }

    private void light() {
        test.expect(generator().generating() && generator().fluidAmount() > 0, "pumped lava starts a working generator");
        KineticSource.set(world, x + 4, y - 1, z, -64);
    }

    private void shut() {
        int amount = generator().fluidAmount();
        test.expect(!FluidValves.open(world, x + 4, y, z) && amount > 0 && amount < generator().fluidCapacity(),
            "reverse drive shuts the valve before the fuel tank fills");
        test.later(18, () -> test.expect(generator().fluidAmount() == amount && generator().generating(),
            "closing the valve cuts delivery while the paid burn continues"));
    }
}
