package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** A window follows the carried box. A player cannot keep using a removed or distant box. */
record CargoPageTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BAR = "Ingredient_Bar_Iron";
    private static final String STICK = "Ingredient_Stick";

    void use(PretendPlayer player, Runnable then) {
        var visit = new StorageScreenTests.Visit(player, then);
        test.place(x, y, z, MobileWorkshop.CHEST, UP);
        test.later(4, () -> {
            var box = MobileHold.at(world, x, y, z);
            if (!test.expect(box != null && box.port(null).insert(new ItemStack(BAR, 7), false) == 7
                    && visit.open(world, MobileWorkshop.CHEST, new Vector3i(x, y, z)), "open mobile cargo with a live player")) {
                visit.finish();
                return;
            }
            visit.give(2, new ItemStack(STICK, 5));
            test.later(5, () -> {
                test.expect(player.slots("Cargo0").equals(List.of("7 " + BAR))
                    && player.slots("Cargo26").equals(List.of("")) && "1 / 27".equals(player.text("Used")),
                    "mobile cargo sends all twenty-seven slots and the occupied count");
                test.expect(MobileWorkshop.translate(world, new long[]{BlockPos.pack(x, y, z)}, EAST),
                    "a chest can travel while its page is open");
                test.place(x, y, z, MobileWorkshop.CHEST, UP);
                player.click("Cargo0", 0, true);
                player.click("Storage", 2, false);
            });
            test.later(13, () -> {
                var old = MobileHold.at(world, x, y, z);
                var live = MobileHold.at(world, x + 1, y, z);
                test.expect(old != null && old.contents().isEmpty() && live != null
                    && live.contents().equals(List.of(new ItemStack(BAR, 6), new ItemStack(STICK, 5)))
                    && visit.count(BAR) == 1 && visit.count(STICK) == 0, "item clicks follow the real chest through a step");
                test.expect(BlockPos.toString(BlockPos.pack(x + 1, y, z)).equals(player.text("Position"))
                    && "2 / 27".equals(player.text("Used")), "the page updates the position and stack count");
                player.stand(x + 14.5, y + 2, z + .5);
                player.click("Cargo0", 0, false);
            });
            test.later(23, () -> {
                test.expect(!player.hasPage() && visit.count(BAR) == 1, "moving beyond twelve blocks closes cargo and rejects a stale click");
                test.place(x, y, z, "air", UP);
                test.place(x + 1, y, z, "air", UP);
                shared(player, visit);
            });
        });
    }

    private void shared(PretendPlayer player, StorageScreenTests.Visit visit) {
        String wood = "Furniture_Crude_Chest_Small";
        long anchor = BlockPos.pack(x, y, z), box = BlockPos.offset(anchor, EAST), to = BlockPos.offset(box, EAST);
        for (int i = 0; i < 3; i++) {
            if (!Blocks.isClear(Blocks.type(world, x + i, y, z))) test.place(x + i, y, z, "air", UP);
            if (Blocks.isClear(Blocks.type(world, x + i, y - 1, z))) test.place(x + i, y - 1, z, "Rock_Stone", UP);
        }
        test.place(x, y, z, MobileWorkshop.CHEST, UP);
        test.place(x + 1, y, z, wood, UP);
        test.later(5, () -> {
            var slots = BlockMotion.storage(world, box);
            if (!test.expect(slots != null && ItemStack.isEmpty(slots.addItemStack(new ItemStack(STICK, 9)).getRemainder())
                && Bonds.join(world, anchor, box) == 1 && visit.open(world, MobileWorkshop.CHEST, new Vector3i(x, y, z)),
                "open a mobile chest attached to an ordinary wooden box")) {
                visit.finish();
                return;
            }
            test.later(4, () -> {
                test.expect("1 / 2".equals(player.text("PageNumber")), "the cargo window includes the glued wooden chest");
                player.click("Next");
                player.click("Cargo0", 0, false);
            });
            test.later(10, () -> {
                test.expect(visit.count(STICK) == 0 && player.slots("Cargo0").equals(List.of("9 " + STICK)),
                    "a click queued with the page turn cannot take items from the next chest");
                long[] from = {anchor, box};
                boolean moved = MobileWorkshop.translate(world, from, EAST);
                if (moved) Bonds.relocate(world, from, new long[]{box, to});
                test.expect(moved, "move the open wooden inventory and its mobile neighbour together");
                player.click("Cargo0", 0, true);
            });
            test.later(16, () -> {
                var live = BlockMotion.storage(world, to);
                test.expect(player.hasPage() && BlockPos.toString(to).equals(player.text("Position"))
                    && visit.count(STICK) == 1 && live != null && new ItemStack(STICK, 8).equals(live.getItemStack((short) 0)),
                    "the original window follows the wooden chest through overlapping carrier cells");
                if (live != null) live.clear();
                Bonds.release(world, box);
                test.place(x + 2, y, z, "air", UP);
                test.place(x + 2, y, z, wood, UP);
                var replacement = BlockMotion.storage(world, to);
                test.expect(replacement != null && replacement != live
                    && ItemStack.isEmpty(replacement.addItemStack(new ItemStack(STICK, 3)).getRemainder())
                    && Bonds.join(world, box, to) == 1, "replace and reglue a different wooden chest at the same position");
                player.click("Cargo0", 0, false);
            });
            test.later(23, () -> {
                var replacement = BlockMotion.storage(world, to);
                test.expect(!player.hasPage() && visit.count(STICK) == 1 && replacement != null
                    && new ItemStack(STICK, 3).equals(replacement.getItemStack((short) 0)), "the replacement cannot inherit the stale page");
                if (replacement != null) replacement.clear();
                Bonds.release(world, box);
                test.place(x + 1, y, z, "air", UP);
                test.place(x + 2, y, z, "air", UP);
                visit.finish();
            });
        });
    }
}
