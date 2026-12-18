package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.KineticTanks;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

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
        test.place(x + 4, y, z + 2, TANK, UP);
        restoreLargeSection(ChunkStore.REGISTRY.getData().getComponentType("KineticTank"));
    }

    private <T extends Component<ChunkStore>> void restoreLargeSection(ComponentType<ChunkStore, T> type) {
        var settings = KineticSettings.CODEC.decode(new BsonDocument("TankCapacity", new BsonInt32(1_000_000))
            .append("TankHeight", new BsonInt32(0)), new ExtraInfo());
        test.expect(settings.tankCapacity() == 64_000 && settings.tankHeight() == 1,
            "server bounds tank size to safe values");
        var entity = BlockModule.getBlockEntity(world, x + 4, y, z + 2);
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var contents = new BsonDocument("Capacity", new BsonInt32(32_000))
            .append("Fluid", new BsonString("Water")).append("Amount", new BsonInt32(22_000));
        var section = codec.decode(new BsonDocument("Contents", contents), new ExtraInfo());
        entity.getStore().removeComponent(entity, type);
        entity.getStore().addComponent(entity, type, section);
    }

    private void fill() {
        var legacy = at(4, 0, 2);
        test.expect(legacy != null && legacy.amount() == 22_000 && legacy.capacity() == 22_000
            && legacy.insert("Water", 1, false) == 0 && KineticTank.sections(legacy) == 1,
            "a saved tank that was larger keeps its water and counts as one section");
        if (legacy != null) {
            test.expect(legacy.extract("Water", 12_000, false) == 12_000 && legacy.capacity() == 10_000
                && KineticTank.at(world, x + 4, y, z + 2).clone().storedAmount() == 10_000
                && legacy.extract("Water", 3_000, false) == 3_000 && legacy.capacity() == 8_000
                && legacy.insert("Water", 5_000, false) == 1_000,
                "withdrawing old excess restores the configured capacity without losing a drop");
        }
        test.expect(legacy != null && legacy.extract("Water", 8_000, false) == 8_000
                && legacy.insert("SelfTest_Coolant", 3_750, false) == 3_750,
            "switch an emptied tank from water to a registered liquid without a dedicated skin");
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
        test.expect(Blocks.type(world, x, y, z).getLight() == null, "water emits no light");
        test.expect("Fill8".equals(Blocks.state(world, x, y, z)) && "Fill4".equals(Blocks.state(world, x, y + 1, z)),
            "water reaches the second window after filling the first");
        var sample = at(4, 0, 2);
        test.expect("Sample4".equals(Blocks.state(world, x + 4, y, z + 2)) && sample.amount() == 3_750
                && Inspector.inspect(world, x + 4, y, z + 2).stream().anyMatch(s -> s.contains("Test Coolant")),
            "a registered liquid uses the neutral window at its own level and the probe names it");
        test.expect(sample.insert("SelfTest_Sap", 1000, false) == 0 && sample.extract("SelfTest_Sap", 1000, false) == 0
                && sample.extract("SelfTest_Coolant", 3_750, false) == 3_750 && sample.insert("SelfTest_Sap", 8_000, false) == 8_000,
            "liquids sharing the neutral window cannot mix or be withdrawn under another name");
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
        test.expect("Sample8".equals(Blocks.state(world, x + 4, y, z + 2)) && "SelfTest_Sap".equals(at(4, 0, 2).fluid())
                && Inspector.inspect(world, x + 4, y, z + 2).stream().anyMatch(s -> s.contains("Test Sap")),
            "switch between neutral liquids without a stale height or label");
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
        test.expect("Lava8".equals(Blocks.state(world, x + 1, y + 1, z + 1)) && at(0, 0, 0).amount() == 144_000
            && Blocks.type(world, x + 1, y + 1, z + 1).getLight() != null,
            "full lava lights the top window");
    }
}
