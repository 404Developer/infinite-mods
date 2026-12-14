package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.KineticTanks;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Check shared ports, volume conservation, layering and creative supply in the loaded world. */
record KineticTankTests(SelfTest test, World world, int x, int y, int z) {
    private static final String TANK = "Kinetic_Fluid_Tank";

    int schedule(int start) {
        test.step(0, this::clear);
        test.step(start, this::build);
        test.step(start + 3, this::fill);
        test.step(start + 6, this::inspect);
        test.step(start + 9, this::shutter);
        test.step(start + 12, this::square);
        test.step(start + 15, this::wide);
        test.step(start + 18, this::split);
        test.step(start + 21, this::drain);
        test.step(start + 24, this::refill);
        test.step(start + 27, this::finalLevel);
        return start + 31;
    }

    private void clear() {
        for (int i = 0; i < 5; i++) {
            for (int j = 0; j < 5; j++) {
                for (int h = 0; h < 3; h++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private FluidPort at(int i, int h, int j) {
        return FluidLookup.find(world, x + i, y + h, z + j, UP);
    }

    private FluidPort source() {
        return at(4, 0, 0);
    }

    private void build() {
        test.place(x, y, z, TANK, UP);
        test.place(x, y + 1, z, TANK, UP);
        test.place(x + 4, y, z, "Kinetic_Creative_Fluid_Tank", UP);
        test.place(x + 4, y, z + 4, TANK, UP);
        test.place(x + 4, y + 2, z + 4, TANK, UP);
    }

    private void fill() {
        FluidPort top = at(0, 1, 0);
        test.expect(top != null && top.capacity() == 16_000 && top.amount() == 0, "two tank sections hold 16 buckets");
        test.expect(top.insert("Water", 20_000, true) == 16_000 && top.amount() == 0,
            "tank insert simulation checks combined space without filling");
        test.expect(source().canExtract() && !source().canInsert() && "Water".equals(source().fluid()),
            "creative fluid supply starts on water");
        int full = source().amount();
        test.expect(FluidLookup.move(source(), top, 8_000) == 8_000 && FluidLookup.move(source(), top, 4_000) == 4_000
            && source().amount() == full, "a creative supply remains full");
        for (Direction face : Direction.ALL) {
            FluidPort side = FluidLookup.find(world, x, y, z, face);
            test.expect(side != null && side.amount() == 12_000 && side.extract("Water", 12_000, true) == 12_000
                && FluidLookup.move(top, side, 1_000) == 0, "tank shares one reservoir on " + face);
        }
        test.expect(at(4, 0, 4).insert("Water", 2_000, false) == 2_000 && at(4, 2, 4).insert("Lava", 3_000, false) == 3_000,
            "separate stores can hold different liquids");
        test.place(x + 4, y + 1, z + 4, TANK, UP);
    }

    private void inspect() {
        test.expect("Fill8".equals(Blocks.state(world, x, y, z)) && "Fill4".equals(Blocks.state(world, x, y + 1, z)),
            "water reaches the second window after filling the first");
        KineticTank top = KineticTank.at(world, x, y + 1, z);
        KineticTank reload = KineticTank.CODEC.decode(KineticTank.CODEC.encode(top, new ExtraInfo()), new ExtraInfo());
        test.expect(reload.storedAmount() == 4_000 && top.clone().storedAmount() == 4_000,
            "saving or cloning a section keeps exactly its share");
        test.expect(Inspector.inspect(world, x, y, z).stream().anyMatch(s -> s.contains("Water")),
            "the probe sees the fluid through the window");
        test.expect(at(4, 2, 4).amount() == 3_000 && at(4, 0, 4).amount() == 2_000,
            "a new section between water and lava cannot merge incompatible liquids");
        test.expect(at(4, 2, 4).extract("Lava", 4_000, false) == 3_000, "drain the incompatible section");
        test.expect(KineticTanks.wrench(world, x, y + 1, z), "wrench the upper tank shutter");
        test.expect(KineticTanks.wrench(world, x + 4, y, z), "cycle the creative supply to lava");
    }

    private void shutter() {
        test.expect("Covered".equals(Blocks.state(world, x, y, z)) && "Covered".equals(Blocks.state(world, x, y + 1, z)),
            "both shutters close together");
        test.expect(at(4, 2, 4).capacity() == 24_000 && at(4, 2, 4).amount() == 2_000, "empty sections can rejoin");
        test.expect("Lava".equals(source().fluid()) && FluidLookup.move(source(), at(0, 0, 0), 8_000) == 0,
            "a water tank rejects the lava supply");
        KineticTanks.wrench(world, x, y, z);
        expand(1);
    }

    private void expand(int edge) {
        for (int i = 0; i <= edge; i++) {
            for (int j = 0; j <= edge; j++) {
                if (i == edge || j == edge) {
                    test.place(x + i, y, z + j, TANK, UP);
                    test.place(x + i, y + 1, z + j, TANK, UP);
                }
            }
        }
    }

    private void square() {
        test.expect(at(1, 1, 1).capacity() == 64_000 && at(1, 0, 1).amount() == 12_000, "two square layers combine");
        test.expect("Fill3".equals(Blocks.state(world, x + 1, y, z + 1))
            && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y + 1, z)),
            "a wider base spreads liquid evenly across the bottom");
        expand(2);
    }

    private void wide() {
        test.expect(at(2, 1, 2).capacity() == 144_000 && at(2, 0, 2).amount() == 12_000, "three-wide tower capacity");
        test.expect(at(2, 1, 2).insert("Water", 60_001, false) == 60_001, "fill one drop above the first layer");
        Blocks.place(world, x, y, z, "air", UP);
    }

    private void split() {
        int total = 0;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                for (int h = 0; h < 2; h++) {
                    KineticTank cell = KineticTank.at(world, x + i, y + h, z + j);
                    if (cell != null) {
                        total += cell.storedAmount();
                    }
                }
            }
        }
        test.expect(total == 72_001, "breaking one section keeps the liquid that still fits in the others");
        test.place(x, y, z, TANK, UP);
        KineticTanks.wrench(world, x + 4, y, z);
    }

    private void drain() {
        test.expect("Fill1".equals(Blocks.state(world, x, y + 1, z))
            && "Fill1".equals(Blocks.state(world, x + 2, y + 1, z + 2)),
            "the last millibucket shows the same level across the whole upper layer");
        test.expect(source().canInsert() && !source().canExtract() && source().amount() == 0, "creative drain is input only");
        test.expect(at(2, 1, 2).amount() == 72_001 && FluidLookup.move(at(2, 1, 2), source(), 100_000) == 72_001
            && at(0, 0, 0).fluid().isEmpty() && source().amount() == 0, "drain through the opposite corner");
        KineticTanks.wrench(world, x + 4, y, z);
    }

    private void refill() {
        test.expect("Water".equals(source().fluid()), "the creative drain cycles back to water");
        test.expect(at(1, 1, 1).insert("Lava", 150_000, false) == 144_000, "a drained tank can switch fluids");
    }

    private void finalLevel() {
        test.expect("Lava8".equals(Blocks.state(world, x + 1, y + 1, z + 1)) && at(0, 0, 0).amount() == 144_000,
            "full lava lights the top window");
    }
}
