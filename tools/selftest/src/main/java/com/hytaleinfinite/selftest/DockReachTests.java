package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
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

    private WorkshopStep.Result visit(int i) {
        long[] frame = {BlockPos.pack(x + i, y, z), BlockPos.pack(x + i, y, z - 1)};
        return WorkshopStep.prepare(world, frame, EAST, LongSet.of(), true, true, frame[0]);
    }

    private int count(int i, int row) {
        var hold = MobileHold.at(world, x + i, y, z + row);
        return hold == null ? -1 : hold.contents().stream().mapToInt(ItemStack::getQuantity).sum();
    }
}
