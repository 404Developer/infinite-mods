package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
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
                visit.finish();
            });
        });
    }
}
