package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.fluid.FluidPump;
import com.hytaleinfinite.signals.LeverInteraction;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Two deep shafts. Change the vertical route while the pump still knows part of a lava pool. */
record IntakeTests(SelfTest test, World world, int x, int y, int z) {
    private static final String PUMP = "Circuitry_Fluid_Pump";
    private static final String LAVA = "Lava_Source";
    private static final String WATER = "Water_Source";
    private static final int HEIGHT = 8;

    int schedule() {
        test.step(0, this::clear);
        test.step(270, this::place);
        test.step(276, this::stop);
        test.step(283, () -> { charge(0); charge(3); });
        test.step(305, this::release);
        test.step(332, this::shorten);
        test.step(352, this::restore);
        test.step(377, this::flow);
        test.step(405, this::finish);
        test.step(420, this::removed);
        test.step(425, this::clear);
        return 426;
    }

    private void clear() {
        Blocks.place(world, x, y + HEIGHT, z + 2, "air", UP);
        for (int i = 0; i <= 6; i++) {
            for (int h = HEIGHT; h >= 0; h--) {
                Blocks.place(world, x + i, y + h, z + 1, "air", UP);
                Fluids.set(world, x + i, y + h, z + 1, null, 0);
            }
        }
    }

    private void fluid(int i, int h, String id) {
        test.expect(Fluids.set(world, x + i, y + h, z + 1, id, id == null ? 0 : 1), "set intake fluid at " + i + ", " + h);
    }

    private boolean source(int i) {
        return Fluids.isSource(Fluids.fluid(world, x + i, y, z + 1));
    }

    private FluidPump pump(int i) {
        return FluidPump.at(world, x + i, y + HEIGHT, z + 1);
    }

    private void charge(int i) {
        test.expect(pump(i).insert(512, false) == 512, "charge one stroke at " + i);
    }

    private boolean stored(int i, String id, int amount, long energy) {
        var p = pump(i);
        var out = p.fluidPort(null);
        return p.getAmount() == energy && out.amount() == amount && out.fluid().equals(id);
    }

    private boolean reports(int i, String text) {
        return Inspector.inspect(world, x + i, y + HEIGHT, z + 1).stream().anyMatch(line -> line.contains(text));
    }

    private void place() {
        for (String section : new String[]{"1", "2", "4", "8", "Tip"}) {
            test.expect(ParticleSystem.getAssetMap().getAsset("Circuitry_Intake_" + section) != null, "intake sleeve " + section);
        }
        for (String id : new String[]{"Infinite_Canister", "Infinite_Canister_Water", "Infinite_Canister_Lava"}) {
            Item item = Item.getAssetMap().getAsset(id);
            test.expect(item != null && item.getMaxStack() == 16 && !item.hasBlockType(), "hand-held stack of 16 " + id);
        }
        test.place(x, y + HEIGHT, z + 1, PUMP, UP);
        test.place(x, y + HEIGHT, z + 2, "Signals_Lever", UP);
        test.place(x + 3, y + HEIGHT, z + 1, PUMP, UP);
        test.place(x + 3, y + 4, z + 1, "Rock_Stone", UP);
        test.place(x + 5, y, z + 1, "Rock_Stone", UP);
        fluid(0, 0, WATER);
        // Even a fluid cell sharing space with a solid wall cannot connect two pools.
        for (int i = 3; i <= 6; i++) {
            fluid(i, 0, LAVA);
        }
    }

    private void stop() {
        test.expect(LeverInteraction.use(world, x, y + HEIGHT, z + 2), "stop the reel with a signal");
    }

    private void release() {
        test.expect(stored(0, "", 0, 512) && pump(0).intakeLength() == 0 && reports(0, "Paused by a signal"),
            "a stopped reel holds its position and charge");
        test.expect(stored(3, "", 0, 512) && pump(3).intakeLength() == 3 && reports(3, "blocked") && source(4),
            "the intake stops above a wall without spending energy");
        test.expect(LeverInteraction.use(world, x, y + HEIGHT, z + 2), "release the stopped reel");
        test.place(x + 3, y + 4, z + 1, "air", UP);
    }

    private void shorten() {
        test.expect(stored(0, "Water", 1_000, 0) && source(0) && pump(0).intakeLength() == 7 && reports(0, "8 blocks below"),
            "the deployed reel draws a bucket from a renewable source");
        test.expect(stored(3, "Lava", 1_000, 0) && source(3) && !source(4) && source(6),
            "the lowered intake cannot drain through a submerged wall");
        test.place(x, y + 4, z + 1, "Rock_Stone", UP);
        fluid(3, 5, LAVA);
        charge(0);
        charge(3);
    }

    private void restore() {
        test.expect(stored(0, "Water", 1_000, 512) && pump(0).intakeLength() == 3 && source(0),
            "a wall placed across the extended hose cuts it off");
        test.expect(stored(3, "Lava", 2_000, 0) && source(3) && !Fluids.isSource(Fluids.fluid(world, x + 3, y + 5, z + 1)),
            "a closer pool replaces the old route immediately");
        test.place(x, y + 4, z + 1, "air", UP);
        fluid(3, 5, "Lava");
        charge(3);
    }

    private void flow() {
        test.expect(stored(0, "Water", 2_000, 0) && source(0), "reopening the shaft resumes renewable collection");
        test.expect(stored(3, "Lava", 2_000, 512) && source(3), "flowing fluid stops the reel and costs no energy");
        fluid(3, 5, null);
    }

    private void finish() {
        test.expect(stored(3, "Lava", 3_000, 0) && !source(3) && source(6), "only three reachable lava buckets were spent");
        var saved = FluidPump.CODEC.decode(FluidPump.CODEC.encode(pump(0), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.intakeLength() == 0 && saved.fluidPort(null).amount() == 2_000,
            "a reloaded pump keeps its fluid and must check its shaft anew");
        test.place(x, y + HEIGHT, z + 1, "air", UP);
        test.place(x + 3, y + HEIGHT, z + 1, "air", UP);
    }

    private void removed() {
        boolean empty = true;
        for (int h = 1; h < HEIGHT; h++) {
            for (int i : new int[]{0, 3}) {
                empty &= Blocks.isClear(Blocks.type(world, x + i, y + h, z + 1))
                    && Fluids.fluid(world, x + i, y + h, z + 1) == null;
            }
        }
        test.expect(empty && source(0) && source(6), "no pipe blocks or spilled fluid survive the pumps");
    }
}
