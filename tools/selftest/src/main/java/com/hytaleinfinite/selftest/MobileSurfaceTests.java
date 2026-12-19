package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.farm.FarmSupplies;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** A driven road and seedbed, plus individual end-of-line strokes with separate cargo. */
final class MobileSurfaceTests {
    private static final String DIRT = "Soil_Dirt", TILLED = "Soil_Dirt_Tilled";
    private static final String ROCK = "Rock_Stone", BRICK = "Rock_Stone_Brick";
    private static final String SEED = "Plant_Seeds_Wheat", WHEAT = "Plant_Crop_Wheat_Block";
    private static final String SAPLING = "Plant_Sapling_Oak", OAK = "Wood_Oak_Trunk";
    private static final String BAR = "Ingredient_Bar_Iron";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private boolean graded;
    private boolean mounted;
    private String young;

    MobileSurfaceTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        new RollerBedTests(test, world, x + 19, y + 13, z + 14).schedule();
        new DockReachTests(test, world, x + 2, y + 12, z + 9).schedule();
        new WorkshopChestTests(test, world, x + 14, y + 10, z + 15).schedule();
        new MovingFunnelTests(test, world, x + 8, y + 11, z + 21).schedule();
        new MovingDispenserTests(test, world, x + 3, y + 10, z + 3).schedule();
        test.step(10, this::build);
        test.step(18, this::stock);
        test.step(25, this::start);
        for (int tick = 27; tick <= 123; tick += 3) test.step(tick, this::visit);
        test.step(127, this::checkStops);
        test.step(133, this::tunnels);
        test.step(260, this::finish);
        return 270;
    }

    private long pos(int i, int h, int j) {
        return BlockPos.pack(x + i, y + h, z + j);
    }

    private boolean is(int i, int h, int j, String name) {
        var type = Blocks.withoutState(Blocks.type(world, x + i, y + h, z + j));
        return type != null && name.equals(type.getId());
    }

    private void put(int i, int h, int j, String name, Direction dir) {
        test.place(x + i, y + h, z + j, name, dir);
    }

    private void clear() {
        for (int i = 0; i < 27; i++) {
            for (int j = 0; j < 27; j++) {
                for (int h = 8; h >= 1; h--) {
                    if (Blocks.type(world, x + i, y + h, z + j) != BlockType.EMPTY) {
                        Blocks.place(world, x + i, y + h, z + j, "air", UP);
                    }
                    if (Fluids.fluid(world, x + i, y + h, z + j) != null) {
                        Fluids.set(world, x + i, y + h, z + j, null, 0);
                    }
                }
            }
        }
    }

    private void station(int i, int j, String head, Direction dir) {
        put(i, 4, j, CHEST, UP);
        put(i, 4, j + 1, head, dir);
    }

    private void build() {
        put(1, 2, 3, "Kinetic_Creative_Motor", EAST);
        for (int i = 2; i <= 8; i++) {
            put(i, 2, 3, LinearMotion.GANTRY, EAST);
            put(i, 2, 2, ROCK, UP);
            put(i, 3, 2, DIRT, UP);
            put(i, 1, 4, ROCK, UP);
            if (i != 5) {
                put(i, 2, 4, ROCK, UP);
                put(i, 3, 4, DIRT, UP);
            }
        }
        put(2, 3, 3, CAR, UP);
        put(2, 4, 3, CHEST, UP);
        put(2, 4, 2, PLOUGH, EAST);
        put(2, 4, 4, ROLLER, DOWN);

        station(12, 3, SAW, SOUTH);
        put(12, 3, 5, DIRT, UP);
        for (int h = 4; h <= 6; h++) put(12, h, 5, OAK, UP);
        put(12, 7, 5, "Plant_Leaves_Oak", UP);
        station(16, 3, DEPLOYER, SOUTH);
        put(16, 3, 5, ROCK, UP);
        station(20, 3, PLOUGH, SOUTH);
        put(20, 4, 5, DIRT, UP);
        station(24, 3, ROLLER, DOWN);
        put(24, 3, 4, "Wood_Hardwood_Planks", UP);

        station(3, 9, SAW, SOUTH);
        put(3, 3, 11, DIRT, UP);
        for (int h = 4; h <= 6; h++) put(3, h, 11, OAK, UP);
        put(4, 6, 11, OAK, UP);
        put(4, 7, 11, "Plant_Leaves_Oak", UP);
        station(9, 9, DEPLOYER, SOUTH);
        put(9, 3, 12, TILLED, UP);
        station(15, 9, DEPLOYER, SOUTH);
        put(15, 4, 11, CHEST, UP);
        station(21, 9, DEPLOYER, SOUTH);
        put(21, 5, 9, TANK, UP);
        put(21, 4, 11, TILLED, UP);

        station(3, 15, ROLLER, DOWN);
        put(3, 1, 16, ROCK, UP);
        station(9, 15, ROLLER, DOWN);
        put(9, 3, 16, ROCK, UP);
        put(10, 3, 16, ROCK, UP);
        station(15, 15, DEPLOYER, SOUTH);
        put(15, 4, 17, ROCK, UP);
        put(15, 3, 18, ROCK, UP);
        station(21, 15, DEPLOYER, SOUTH);
        put(21, 3, 17, TILLED, UP);
        put(21, 4, 17, WHEAT, UP);

        station(3, 21, ROLLER, DOWN);
        put(3, 3, 22, DIRT, UP);
        put(4, 3, 22, DIRT, UP);
        put(4, 4, 22, "Rock_Calcite", UP);
        station(9, 21, PLOUGH, WEST);
        put(9, 3, 22, DIRT, UP);
        station(15, 21, DEPLOYER, SOUTH);
        put(15, 3, 23, ROCK, UP);
        put(21, 4, 22, DEPLOYER, SOUTH);
        put(22, 4, 22, DEPLOYER, SOUTH);
    }

    private void insert(int i, int j, String item, int count) {
        var box = ItemLookup.find(world, x + i, y + 4, z + j, UP);
        test.expect(box != null && box.insert(new ItemStack(item, count), false) == count,
            "surface workshop loads " + item + " at " + i + ", " + j);
    }

    private int count(int i, int j, String item) {
        var hold = MobileHold.at(world, x + i, y + 4, z + j);
        return hold == null ? -1 : hold.contents().stream().filter(s -> item.equals(s.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private void cycle(int i, int j, int turns) {
        for (int t = 0; t < turns; t++) configure(world, x + i, y + 4, z + j, null, false);
    }

    private void sample(int i, int j, String item) {
        configure(world, x + i, y + 4, z + j, new ItemStack(item), false);
    }

    private void stock() {
        insert(2, 3, ROCK, 5);
        insert(2, 3, BRICK, 9);
        sample(2, 4, BRICK);
        sample(2, 4, BAR);
        var drum = MobileTool.at(world, pos(2, 4, 4));
        test.expect(drum != null && BRICK.equals(drum.sample()), "drum rejects an invalid sample without losing its filter");

        test.expect(adjust(world, x + 12, y + 4, z + 3, true) != null
            && MobileHold.at(world, x + 12, y + 4, z + 3).waitForSpace(), "reserve room for an entire tree");
        var full = ItemLookup.find(world, x + 12, y + 4, z + 3, UP);
        int taken = 0;
        for (int slot = 0; full != null && slot < MobileHold.SLOTS; slot++) {
            taken += full.insert(new ItemStack(TANK), false);
        }
        test.expect(taken == MobileHold.SLOTS && full.insert(new ItemStack(OAK), true) == 0,
            "saw cargo filled before a felling stroke");
        insert(16, 3, BRICK, 1);
        sample(16, 4, BRICK);
        cycle(20, 4, 2);
        insert(24, 3, BRICK, 2);

        cycle(3, 10, 1);
        insert(3, 9, SAPLING, 2);
        insert(9, 9, SEED, 2);
        sample(9, 10, SEED);
        configure(world, x + 9, y + 4, z + 10, null, true);
        cycle(15, 10, 5);
        sample(15, 10, BAR);
        insert(15, 9, ROCK, 1);
        insert(15, 9, BAR, 2);
        cycle(21, 10, 4);
        var tank = FluidLookup.find(world, x + 21, y + 5, z + 9, DOWN);
        test.expect(tank != null && tank.insert("Water", 1000, false) == 1000, "stock water for four plots");

        insert(3, 15, BRICK, 1);
        insert(9, 15, BRICK, 1);
        test.expect(Bonds.join(world, pos(9, 3, 16), pos(10, 3, 16)) > 0, "bond surface to a neighbouring block");
        insert(15, 15, BRICK, 1);
        sample(15, 16, BRICK);
        configure(world, x + 15, y + 4, z + 16, null, true);
        insert(21, 15, FarmSupplies.DRESSING, 2);
        sample(21, 16, FarmSupplies.DRESSING);
        young = Blocks.state(world, x + 21, y + 4, z + 17);

        cycle(3, 22, 2);
        insert(15, 21, ROCK, 2);
        insert(15, 21, BRICK, 2);
        sample(15, 22, BRICK);
        sample(21, 22, SEED);
        configure(world, x + 21, y + 4, z + 22, null, true);
        sample(22, 22, BRICK);
    }

    private void start() {
        test.expect(KineticSource.set(world, x + 1, y + 2, z + 3, 128), "power road and seedbed carriage");
        var windup = parked(16);
        var stock = ItemLookup.find(world, x + 16, y + 4, z + 3, UP);
        test.expect("Working".equals(windup.status()) && stock != null
            && !ItemStack.isEmpty(stock.extract(1, s -> BRICK.equals(s.getItemId()), false)),
            "withdraw a reserved brick while the deployer is reaching out");
        test.expect(translate(world, new long[]{pos(21, 4, 22), pos(22, 4, 22)}, EAST),
            "move adjacent identical deployers across a shared cell");
        var rear = MobileTool.at(world, pos(22, 4, 22));
        var front = MobileTool.at(world, pos(23, 4, 22));
        if (test.expect(rear != null && front != null, "both translated deployers retain components")) {
            var copy = MobileTool.CODEC.decode(MobileTool.CODEC.encode(rear, new ExtraInfo()), new ExtraInfo()).clone();
            test.expect("PLANT".equals(copy.operation(DEPLOYER)) && copy.extended() && SEED.equals(copy.sample())
                && "BUILD".equals(front.operation(DEPLOYER)) && !front.extended() && BRICK.equals(front.sample()),
                "filters, modes and reach follow their own head through overlap, save and clone");
        }
    }

    private WorkshopStep.Result parked(int i) {
        return WorkshopStep.run(world, new long[]{pos(i, 4, 3), pos(i, 4, 4)}, EAST, new LongOpenHashSet(), true, true);
    }

    private void visit() {
        for (int i = 12; i <= 24; i += 4) parked(i);
        for (int i = 3; i <= 21; i += 6) {
            for (int j = 9; j <= 21; j += 6) {
                if (j == 21 && (i == 21 || i == 3 && graded)) continue;
                boolean level = i == 3 && j == 21;
                long chest = pos(i, 4, j), head = pos(i, 4, j + 1);
                long[] payload = i == 21 && j == 9
                    ? new long[]{chest, head, pos(i, 5, j)} : new long[]{chest, head};
                var result = WorkshopStep.run(world, payload, EAST, new LongOpenHashSet(), !level, true);
                if (level) graded = result.moved();
            }
        }
        for (int i = 2; i <= 8; i++) {
            mounted |= GantryDisplays.mounted(world, pos(i, 4, 2)) && GantryDisplays.mounted(world, pos(i, 4, 4));
        }
    }

    private void checkStops() {
        test.expect(is(12, 4, 5, OAK) && is(12, 5, 5, OAK) && is(12, 6, 5, OAK)
            && count(12, 3, TANK) == MobileHold.SLOTS, "a full saw cannot start a partial tree harvest");
        var saw = MobileTool.at(world, pos(12, 4, 4));
        test.expect(saw != null && "Make room for the whole tree".equals(saw.status()),
            "a full saw reports the complete harvest storage requirement");
        test.expect(is(16, 4, 5, BlockType.EMPTY_KEY) && count(16, 3, BRICK) == 0,
            "removing supplies during windup cancels placement without a phantom block or refund");
        test.expect(is(20, 4, 5, BlockType.EMPTY_KEY) && count(20, 3, DIRT) == 1,
            "strip mode cuts side-facing soil into its own chest");
        test.expect(is(24, 3, 4, "Wood_Hardwood_Planks") && count(24, 3, BRICK) == 2,
            "paving leaves a finished wooden floor in place");
        test.expect(count(3, 9, OAK) == 4 && is(4, 6, 11, BlockType.EMPTY_KEY)
            && count(3, 9, SAPLING) == 1 && is(3, 4, 11, SAPLING),
            "side saw follows a branched crown and replants one matching sapling");
        test.expect(count(9, 9, SEED) == 1 && is(9, 4, 12, WHEAT) && is(9, 4, 11, BlockType.EMPTY_KEY),
            "extended deployer sows a single packet across open air");
        test.expect(count(15, 9, ROCK) == 1 && count(15, 9, BAR) == 1 && count(15, 11, BAR) == 1,
            "one matching delivery per completed stop, even with repeated visits");
        var tank = MobileHold.at(world, x + 21, y + 5, z + 9);
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x + 21, y + 4, z + 11);
        test.expect(tank != null && tank.amount() == 750 && soil != null && soil.getWateredUntil() != null,
            "a dry plot receives exactly one quarter bucket from its own tank");
        test.expect(count(3, 15, BRICK) == 1 && is(3, 2, 16, BlockType.EMPTY_KEY) && is(3, 3, 16, BlockType.EMPTY_KEY),
            "insufficient paving stock leaves the whole column untouched");
        test.expect(count(9, 15, BRICK) == 1 && is(9, 3, 16, ROCK) && Bonds.group(world, pos(9, 3, 16)).length == 2,
            "drum protects glued foundations");
        test.expect(count(15, 15, BRICK) == 1 && is(15, 4, 17, ROCK) && is(15, 4, 18, BlockType.EMPTY_KEY),
            "extended placement cannot reach through an obstruction");
        test.expect(count(21, 15, FarmSupplies.DRESSING) == 1 && !young.equals(Blocks.state(world, x + 21, y + 4, z + 17)),
            "one field dressing advances a growing crop");
        test.expect(graded && is(4, 4, 22, ROLLER) && is(4, 3, 22, DIRT), "levelling drum cuts a raised calcite step to grade");
        test.expect(is(9, 3, 22, DIRT), "trailing plough leaves soil undisturbed");
        test.expect(count(15, 21, ROCK) == 2 && count(15, 21, BRICK) == 1 && is(15, 4, 23, BRICK),
            "deployer places the selected block from the second stack");
    }

    private void tunnels() {
        for (int i : new int[]{4, 11, 18}) {
            put(i, 4, 25, ROLLER, DOWN);
            put(i, 5, 25, CHEST, UP);
            put(i + 1, 3, 25, DIRT, UP);
            put(i + 1, 4, 25, ROCK, UP);
            put(i, 3, 25, DIRT, UP);
            put(i + 1, 5, 25, i == 11 ? CHEST : ROCK, UP);
            put(i + 1, 6, 25, ROCK, UP);
        }
        test.later(5, () -> {
            for (int i : new int[]{4, 11}) cycle(i, 25, 4);
            var paver = MobileHold.at(world, x + 18, y + 5, z + 25);
            paver.port(null).insert(new ItemStack(BRICK, 2), false);
            sample(18, 25, BRICK);
            long[] road = {pos(18, 4, 25), pos(18, 5, 25)};
            test.when(() -> WorkshopStep.prepare(world, road, EAST, new LongOpenHashSet(), false, true, road[0]).ready(),
                100, () -> test.expect(is(18, 3, 25, BRICK) && is(19, 4, 25, BlockType.EMPTY_KEY)
                        && is(19, 5, 25, BlockType.EMPTY_KEY) && is(19, 6, 25, ROCK)
                        && paver.contents().contains(new ItemStack(BRICK)),
                    "the default roller clears two blocks ahead and spends one matching brick under its drum"));
            long[] good = {pos(4, 4, 25), pos(4, 5, 25)};
            long[] blocked = {pos(11, 4, 25), pos(11, 5, 25)};
            test.expect(WorkshopStep.prepare(world, blocked, EAST, new LongOpenHashSet(), false, true, blocked[0]).blocked()
                && is(12, 4, 25, ROCK) && is(12, 5, 25, CHEST), "a protected tunnel ceiling also stops the lower cut");
            test.when(() -> WorkshopStep.prepare(world, good, EAST, new LongOpenHashSet(), false, true, good[0]).ready(),
                100, () -> {
                    test.expect(is(5, 4, 25, BlockType.EMPTY_KEY) && is(5, 5, 25, BlockType.EMPTY_KEY)
                        && is(5, 3, 25, DIRT) && is(5, 6, 25, ROCK), "tunnel cuts exactly two cells above road grade");
                    var chest = MobileHold.at(world, x + 4, y + 5, z + 25);
                    test.expect(!chest.contents().isEmpty(), "tunnel cuttings arrive in the carried chest");
                });
        });
    }

    private void finish() {
        KineticSource.set(world, x + 1, y + 2, z + 3, 0);
        var drum = MobileTool.at(world, pos(8, 4, 4));
        test.expect(mounted && is(8, 3, 3, CAR) && drum != null && BRICK.equals(drum.sample()),
            "mounted plough and roller travel together and retain the paving filter");
        boolean road = is(5, 2, 4, BRICK);
        boolean field = true;
        for (int i = 2; i <= 8; i++) {
            field &= BlockEntities.get(TilledSoilBlock.getComponentType(), world, x + i, y + 3, z + 2) != null;
            road &= is(i, 3, 4, BRICK);
        }
        test.expect(road && count(8, 3, BRICK) == 1 && count(8, 3, ROCK) == 5,
            "roller paves seven cells including a two-deep gap and charges eight matching blocks");
        test.expect(field, "forward plough cultivates the entire bed including the last stop");
    }
}
