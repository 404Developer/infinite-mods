package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import it.unimi.dsi.fastutil.longs.LongSet;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

record DockReachTests(SelfTest test, World world, int x, int y, int z) {
    private static final String IRON = "Ingredient_Bar_Iron";

    void schedule() {
        test.step(31, this::automation);
        test.step(11, () -> {
            for (int i : new int[]{0, 3, 6, 9}) {
                test.place(x + i, y, z - 1, CHEST, UP);
                test.place(x + i, y, z, ITEMS, SOUTH);
                test.place(x + i, y, z + 3, ITEMS, NORTH);
                test.place(x + i, y, z + 4, CHEST, UP);
            }
            test.place(x + 3, y, z + 2, "Rock_Stone", UP);
            test.place(x + 7, y, z + 3, "Signals_Constant", UP);
            test.place(x + 9, y, z + 3, ITEMS, SOUTH);
        });
        test.step(28, () -> {
            for (int i : new int[]{0, 3, 6, 9}) {
                var hatch = ItemLookup.find(world, x + i, y, z - 1, UP);
                test.expect(hatch != null && hatch.insert(new ItemStack(IRON, 7), false) == 7, "stock a two-cell interface test");
            }
            test.expect(visit(3).finished() && count(3, -1) == 7, "a blocked second gap prevents extension");
            test.expect(visit(6).finished() && count(6, -1) == 7, "a powered station ignores the passing port");
            test.expect(visit(9).finished() && count(9, -1) == 7, "a backward station cannot pair");
            test.when(() -> {
                visit(0);
                return count(0, 4) == 7;
            }, 36, () -> {
                long moved = world.getTick();
                var signal = SignalReadings.read(world, x, y, z + 3, SignalReadings.Kind.AUTO);
                test.expect(count(0, -1) == 0 && count(0, 4) == 7 && signal != null && signal.level() == 15,
                    "a pair transfers seven bars across two gaps and drives the comparator");
                test.when(() -> visit(0).finished(), 92, () -> {
                    var after = SignalReadings.read(world, x, y, z + 3, SignalReadings.Kind.AUTO);
                    test.expect(world.getTick() - moved == 60 && after != null && after.level() == 0,
                        "the station releases sixty ticks after its last transfer · " + (world.getTick() - moved));
                });
            });
        });
        test.step(215, () -> {
            for (int i = 0; i <= 9; i++) for (int j = -1; j <= 4; j++)
                Blocks.place(world, x + i, y, z + j, "air", UP);
        });
    }

    /** Look up both couplings from the sides, without a storage block behind either socket. */
    private void automation() {
        int a = x + 12;
        long[] load = new long[6];
        for (int lane = 0; lane <= 1; lane++) {
            String socket = lane == 0 ? ITEMS : FLUID;
            test.place(a + lane, y, z, socket, SOUTH);
            test.place(a + lane, y, z + 2, socket, NORTH);
            load[lane] = BlockPos.pack(a + lane, y, z);
            for (int row = 1; row <= 2; row++) {
                test.place(a + lane, y, z - row, lane == 0 ? CHEST : TANK, UP);
                load[2 * row + lane] = BlockPos.pack(a + lane, y, z - row);
            }
        }
        test.later(5, () -> {
            var first = ItemLookup.find(world, a, y, z - 1, UP);
            var second = ItemLookup.find(world, a, y, z - 2, UP);
            String copper = "Ingredient_Bar_Copper";
            test.expect(first.insert(new ItemStack(IRON, 9), false) == 9 && second.insert(new ItemStack(copper, 7), false) == 7,
                "stock two different holds for a side connection");
            test.expect(ItemLookup.find(world, a, y, z + 2, WEST) == null
                && FluidLookup.find(world, a + 1, y, z + 2, EAST) == null, "a disconnected interface owns no cargo");
            test.when(() -> {
                service(load);
                return ItemLookup.find(world, a, y, z + 2, WEST) != null;
            }, 35, () -> {
                var box = ItemLookup.find(world, a, y, z + 2, WEST);
                var tanks = FluidLookup.findAll(world, a + 1, y, z + 2, EAST);
                if (!test.expect(box != null && tanks.size() == 2, "side connections expose both tanks and a shared item port")) return;
                var offer = box.extract(6, stack -> copper.equals(stack.getItemId()), true);
                test.expect(!ItemStack.isEmpty(offer) && offer.getQuantity() == 6 && count(12, -2) == 7,
                    "a simulated filtered pull reaches the second chest without taking anything");
                var taken = box.extract(5, stack -> copper.equals(stack.getItemId()), false);
                test.expect(!ItemStack.isEmpty(taken) && taken.getQuantity() == 5 && count(12, -2) == 2
                    && count(12, -1) == 9, "a filtered pull debits only the matching hold");
                var water = tanks.getFirst();
                var lava = tanks.getLast();
                test.expect(water.insert("Water", 750, true) == 750 && water.amount() == 0
                    && water.insert("Water", 750, false) == 750 && lava.insert("Lava", 1250, false) == 1250
                    && lava.insert("Water", 1, false) == 0, "separate carried fluid channels keep their contents apart");
                var level = SignalReadings.read(world, a + 1, y, z + 2, SignalReadings.Kind.AUTO);
                var fluid = SignalReadings.read(world, a + 1, y, z + 2, SignalReadings.Kind.FLUID);
                var items = SignalReadings.read(world, a, y, z + 2, SignalReadings.Kind.ITEMS);
                test.expect(level != null && level.level() == 15 && fluid != null && fluid.amount() == 2000
                    && fluid.capacity() == 16000 && items != null && items.capacity() == 54,
                    "automatic signal shows the link while explicit readings sum the live holds");
                long start = world.getTick();
                test.when(() -> {
                    service(load);
                    return world.getTick() >= start + 41;
                }, 50, () -> {
                    test.expect(box.insert(new ItemStack(IRON, 2), false) == 2 && count(12, -1) == 11
                        && water.extract("Water", 250, false) == 250, "a late transfer resets both idle timers");
                    long last = world.getTick();
                    test.when(() -> {
                        box.extract(1, stack -> true, true);
                        water.extract("Water", 1, true);
                        return service(load);
                    }, 80, () -> {
                        test.expect(world.getTick() == last + 60, "preview traffic cannot hold the build indefinitely");
                        test.expect(!box.canInsert() && box.insert(new ItemStack(IRON), false) == 0
                            && ItemStack.isEmpty(box.extract(2, stack -> true, false))
                            && !water.canExtract() && water.extract("Water", 250, false) == 0
                            && lava.insert("Lava", 100, false) == 0, "retired interface handles cannot touch departed cargo");
                        test.expect(count(12, -1) == 11 && count(12, -2) == 2 && MobileHold.at(world, a + 1, y, z - 1).amount() == 500
                            && MobileHold.at(world, a + 1, y, z - 2).amount() == 1250, "all four holds retain the exact final amount");
                        for (int i = 0; i <= 1; i++) for (int row = -2; row <= 2; row++)
                            Blocks.place(world, a + i, y, z + row, "air", UP);
                    });
                });
            });
        });
    }

    private boolean service(long[] load) {
        return WorkshopStep.prepare(world, load, EAST, LongSet.of(), true, true, load[0]).finished();
    }

    private WorkshopStep.Result visit(int i) {
        long[] frame = {BlockPos.pack(x + i, y, z), BlockPos.pack(x + i, y, z - 1)};
        return WorkshopStep.prepare(world, frame, EAST, LongSet.of(), true, true, frame[0]);
    }

    private int count(int i, int row) {
        var hold = MobileHold.at(world, x + i, y, z + row);
        return hold == null ? -1 : hold.contents().stream().mapToInt(ItemStack::getQuantity).sum();
    }
}
