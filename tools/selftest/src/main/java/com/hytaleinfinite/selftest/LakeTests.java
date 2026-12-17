package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.fluid.HosePulley;
import com.hytaleinfinite.kinetic.fluid.HosePulleys;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;

import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Real 20 × 25 × 20 lakes in the upper section of the isolated test yard. */
record LakeTests(SelfTest test, World world, int x, int y, int z) {
    int schedule() {
        test.step(0, this::setup);
        test.step(5, () -> test.expect(KineticSource.set(world, x, y + 25, z - 1, 256), "lower the deep winch"));
        test.step(65, () -> test.expectSpeed(x, y + 25, z, 256, "deep winch winds down"));
        test.step(105, () -> test.expect(KineticSource.set(world, x, y + 25, z - 1, 0), "lock the deep winch"));
        test.step(125, () -> {
            endless("Water");
            for (int i = 1; i <= 6 * world.getTps(); i++) {
                test.later(i, () -> test.expect(hose().amount() >= 1_000, "endless supply holds through the survey"));
            }
        });
        test.step(130 + 6 * world.getTps(), () -> Fluids.set(world, x, y + 24, z + 1, null, 0));
        int refresh = 150 + 12 * world.getTps();
        test.step(refresh, () -> {
            var port = FluidLookup.find(world, x, y + 25, z, SOUTH);
            test.expect(port != null && !hose().endless() && port.extract("Water", 1_000, false) == 1_000
                && count("Water") == 9_998, "a lake reduced to 9,999 sources becomes finite on resurvey");
            fill("Lava");
        });
        test.step(refresh + 3, () -> test.expect(!hose().endless() && hose().amount() == 0,
            "the fresh lava survey is divided across ticks"));
        test.step(refresh + 17, () -> {
            endless("Lava");
            test.expect(HosePulleys.toggleBasin(world, x, y + 25, z), "switch a lake to finite drainage");
        });
        test.step(refresh + 34, () -> {
            test.expect(!hose().endless() && hose().extract("Lava", 1_000, false) == 1_000
                && count("Lava") == 9_999, "Basin mode consumes a real source even in a huge lake");
            fill("");
            test.expect(HosePulleys.toggleBasin(world, x, y + 25, z), "switch to nozzle transfers");
        });
        String[] liquids = {"Poison", "Slime", "Slime_Red", "Tar", "Tar_Void"};
        for (int i = 0; i < liquids.length; i++) {
            String id = liquids[i];
            int at = refresh + 38 + i * 6;
            test.step(at, () -> test.expect(hose().insert(id, 1_000, false) == 1_000,
                "place a source of " + id + " from a full bucket"));
            test.step(at + 3, () -> test.expect(id.equals(hose().fluid()) && !hose().endless()
                && hose().extract(id, 1_000, false) == 1_000 && Fluids.fluid(world, x, y, z) == null,
                "draw back exactly one source of " + id));
        }
        test.step(refresh + 70, () -> {
            test.expect(hose().insert("ImaginaryLiquid", 1_000, false) == 0, "ignore an unregistered liquid");
            test.place(x + 2, y - 1, z, "Soil_Grass", UP);
            test.place(x + 2, y, z, "Plant_Grass_Lush", UP);
            Fluids.set(world, x, y, z, "Water", 4);
            Fluids.set(world, x + 1, y, z, "Water", 6);
            Fluids.set(world, x + 2, y, z, "Water_Source", 1);
        });
        test.step(refresh + 76, () -> {
            test.expect(hose().extract("Water", 1_000, true) == 1_000 && Fluids.level(world, x, y, z) == 4,
                "a hose can preview a waterlogged source through a stream");
            test.expect(hose().extract("Water", 1_000, false) == 1_000 && hose().extract("Water", 1, false) == 0
                && Fluids.fluid(world, x, y, z) == null && Fluids.fluid(world, x + 1, y, z) == null
                && Fluids.fluid(world, x + 2, y, z) == null && "Plant_Grass_Lush".equals(Blocks.type(world, x + 2, y, z).getId()),
                "runoff clears without paying an extra bucket or removing the grass");
            Fluids.set(world, x, y, z, "Lava", 4);
        });
        test.step(refresh + 82, () -> {
            test.expect(hose().amount() == 0 && hose().extract("Lava", 1_000, false) == 0,
                "flow alone cannot produce a bucket");
            for (int i = 0; i <= 2; i++) Fluids.set(world, x + i, y, z, null, 0);
            Blocks.place(world, x + 2, y, z, "air", UP);
            Blocks.place(world, x + 2, y - 1, z, "air", UP);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                Blocks.place(world, x + dx, y - 1, z + dz, "air", UP);
                test.place(x + dx, y - 2, z + dz, "Rock_Stone", UP);
            }
            test.place(x, y - 2, z, "Soil_Grass", UP);
            test.place(x, y - 1, z, "Plant_Grass_Lush", UP);
            test.expect(HosePulleys.toggleSpread(world, x, y + 25, z) && hose().spread() && !hose().basin(),
                "crouching control selects open spreading");
        });
        test.step(refresh + 86, () -> {
            var copy = HosePulley.CODEC.decode(HosePulley.CODEC.encode(hose(), new ExtraInfo()), new ExtraInfo());
            test.expect(copy.spread() && copy.clone().spread(), "open fill mode persists");
            test.expect(hose().insert("Water", 1_000, true) == 1_000 && hose().buffered() == 0
                && Fluids.fluid(world, x, y - 1, z) == null && hose().insert("Water", 999, false) == 999,
                "open fill simulation and a partial bucket leave the floor dry");
            Fluids.set(world, x, y, z, "Lava_Source", 1);
            test.expect(hose().insert("Water", 1, false) == 0 && hose().buffered() == 999,
                "a different liquid arriving at the nozzle blocks payment, even after a preview");
            Fluids.set(world, x, y, z, null, 0);
            test.expect(hose().insert("Water", 1, false) == 1 && hose().buffered() == 0
                && Fluids.isSource(Fluids.fluid(world, x, y - 1, z))
                && "Plant_Grass_Lush".equals(Blocks.type(world, x, y - 1, z).getId()),
                "open fill descends to the floor without removing the plant");
            int buckets = 1;
            for (int i = 0; i < 4; i++) buckets += hose().insert("Water", 1_000, false) / 1_000;
            int placed = 0;
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                if (Fluids.isSource(Fluids.fluid(world, x + dx, y - 1, z + dz))) placed++;
                Fluids.set(world, x + dx, y - 1, z + dz, null, 0);
                Blocks.place(world, x + dx, y - 2, z + dz, "air", UP);
            }
            test.expect(buckets == 5 && placed == 5 && Fluids.fluid(world, x, y, z) == null,
                "five buckets spread across an open floor before raising the level");
            test.expect(HosePulleys.toggleSpread(world, x, y + 25, z) && !hose().spread() && !hose().basin(),
                "stop open filling and return to nozzle mode");
            Blocks.place(world, x, y + 25, z, "air", UP);
            Blocks.place(world, x, y + 25, z - 1, "air", UP);
            Blocks.place(world, x, y - 1, z, "air", UP);
        });
        return refresh + 90;
    }

    private void setup() {
        var limits = KineticSettings.CODEC.decode(new BsonDocument("HoseRange", new BsonInt32(999))
            .append("HoseScanRate", new BsonInt32(0)).append("HoseThreshold", new BsonInt32(1))
            .append("EndlessWater", BsonBoolean.FALSE).append("EndlessLava", BsonBoolean.FALSE)
            .append("PlaceFluidSources", BsonBoolean.FALSE).append("HoseDisposal", BsonBoolean.FALSE),
            new ExtraInfo());
        test.expect(limits.hoseRange() == 128 && limits.hoseThreshold() == 1 && limits.hoseScanRate() == 1
            && !limits.endlessWater() && !limits.endlessLava() && !limits.placeFluidSources() && !limits.hoseDisposal(),
            "hose limits and server permissions decode and clamp");
        for (int i = 0; i < 20; i++) for (int h = 0; h < 25; h++) for (int j = 0; j < 20; j++) {
            if (!Blocks.isClear(Blocks.type(world, x + i, y + h, z + j)))
                Blocks.place(world, x + i, y + h, z + j, "air", UP);
        }
        test.place(x, y - 1, z, "Rock_Stone", UP);
        test.place(x, y + 25, z - 1, "Kinetic_Creative_Motor", SOUTH);
        test.expect(Blocks.place(world, x, y + 25, z, HosePulley.BLOCK, RotationTuple.NONE), "place deep winch");
        fill("Water");
    }

    private HosePulley hose() {
        return HosePulley.at(world, x, y + 25, z);
    }

    private void fill(String liquid) {
        String id = liquid.isEmpty() ? null : liquid + "_Source";
        int cells = 0;
        for (int i = 0; i < 20; i++) for (int h = 0; h < 25; h++) for (int j = 0; j < 20; j++) {
            if (Fluids.set(world, x + i, y + h, z + j, id, id == null ? 0 : 1)) cells++;
        }
        test.expect(cells == 10_000, "set all 10,000 lake cells to " + (id == null ? "air" : id));
    }

    private int count(String liquid) {
        int sources = 0;
        String id = liquid + "_Source";
        for (int i = 0; i < 20; i++) for (int h = 0; h < 25; h++) for (int j = 0; j < 20; j++) {
            var cell = Fluids.fluid(world, x + i, y + h, z + j);
            if (cell != null && id.equals(cell.getId())) sources++;
        }
        return sources;
    }

    private void endless(String liquid) {
        var port = FluidLookup.find(world, x, y + 25, z, SOUTH);
        test.expect(hose().depth() == 25 && hose().endless(), "10,000 connected sources give endless " + liquid
            + " at " + hose().depth() + " with " + count(liquid) + " sources, "
            + Inspector.inspect(world, x, y + 25, z));
        test.expect(port != null && port.extract(liquid, 1_000, true) == 1_000
            && port.extract(liquid, 1_000, false) == 1_000 && port.extract(liquid, 1_000, false) == 1_000
            && port.insert(liquid, 100, true) == 100 && port.insert(liquid, 100, false) == 100
            && port.insert("Water".equals(liquid) ? "Lava" : "Water", 100, false) == 0
            && count(liquid) == 10_000 && hose().buffered() == 0,
            "renew and return only matching " + liquid + " without touching a source or retaining a bucket");
    }
}
