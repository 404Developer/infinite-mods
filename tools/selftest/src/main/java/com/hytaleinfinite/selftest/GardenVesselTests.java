package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.fluid.GardenVessel;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.Spout;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;

record GardenVesselTests(SelfTest test, World world, int x, int y, int z) {
    void schedule() {
        test.step(16, this::build);
        test.step(22, this::prime);
        test.step(228, this::pots);
        test.step(950, this::honey);
        test.step(990, this::finish);
    }

    private void build() {
        test.place(x, y, z, GardenVessel.HIVE, UP);
        test.place(x, y - 1, z + 2, "Soil_Grass", UP);
        test.place(x, y, z + 2, "Plant_Flower_Bushy_Red", UP);
        test.place(x + 1, y, z, MechanicalPump.BLOCK, EAST);
        test.place(x + 1, y, z - 1, "Kinetic_Cogwheel", EAST);
        test.place(x, y, z - 1, "Kinetic_Creative_Motor", EAST);
        KineticSource.set(world, x, y, z - 1, 0);
        test.place(x + 2, y, z, GardenVessel.POT, UP);
        test.place(x + 4, y, z, GardenVessel.POT, UP);
        test.place(x + 4, y + 2, z, "Kinetic_Spout", UP);
        test.place(x + 6, y, z, GardenVessel.HIVE, UP);
    }

    private FluidPort at(int i) { return FluidLookup.find(world, x + i, y, z, UP); }

    private void prime() {
        test.expect(!at(0).canInsert() && at(0).capacity() == 250 && at(0).insert("Honey", 250, false) == 0,
            "a hive is a one-bottle source only");
        test.expect(at(2).capacity() == 1_000 && at(2).insert("Lava", 2_000, false) == 1_000
            && at(2).insert("Water", 10, false) == 0, "a copper pot holds one bucket of a single liquid");
        var nozzle = Spout.at(world, x + 4, y + 2, z);
        test.expect(nozzle.insert("Water", 1_000, false) == 1_000, "supply a cauldron from above");
    }

    private void pots() {
        test.expect(at(4).amount() == 1_000 && "Water4".equals(Blocks.state(world, x + 4, y, z))
            && Spout.at(world, x + 4, y + 2, z).amount() == 0, "four spout strokes fill an open cauldron · " + at(4).amount());
        var pot = GardenVessel.at(world, x + 2, y, z);
        var data = GardenVessel.CODEC.encode(pot, new ExtraInfo());
        var copy = GardenVessel.CODEC.decode(data, new ExtraInfo()).clone();
        test.expect("Lava4".equals(Blocks.state(world, x + 2, y, z))
            && copy.fluidPort(UP).extract("Lava", 1_000, false) == 1_000 && at(2).amount() == 1_000,
            "a glowing cauldron saves and copies its own liquid");
        test.expect(at(2).extract("Lava", 1_000, false) == 1_000, "empty the receiving pot");
    }

    private void honey() {
        test.expect(at(0).amount() == 250 && "Ready".equals(Blocks.state(world, x, y, z)) && at(6).amount() == 0,
            "only the hive near a flower fills after 30 seconds · " + at(0).amount() + " / " + at(6).amount());
        var saved = GardenVessel.CODEC.decode(GardenVessel.CODEC.encode(GardenVessel.at(world, x, y, z), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.fluidPort(UP).amount() == 250 && !saved.fluidPort(UP).canInsert(), "honey and extraction mode survive a save");
        KineticSource.set(world, x, y, z - 1, -256);
    }

    private void finish() {
        var level = SignalReadings.read(world, x + 2, y, z, SignalReadings.Kind.FLUID);
        test.expect(at(0).amount() == 0 && "Honey".equals(at(2).fluid()) && at(2).amount() == 250
            && level != null && level.percent() == 25 && "Honey1".equals(Blocks.state(world, x + 2, y, z)),
            "pump one bottle into a cauldron with a readable level");
        for (int i = 0; i <= 6; i++) for (int h = 2; h >= -1; h--) for (int j = -1; j <= 2; j++)
            Blocks.place(world, x + i, y + h, z + j, "air", UP);
    }
}
