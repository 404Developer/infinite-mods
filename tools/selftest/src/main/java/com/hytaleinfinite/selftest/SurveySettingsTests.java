package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.blueprint.ScrollPage;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** The tuning server has a 12-block survey, 64 cells per survey pass and an eight-block mirror. */
record SurveySettingsTests(SelfTest test, World world, int x, int y, int z) {
    void run(PretendPlayer player, Runnable then) {
        var centre = new Vector3i(x + 3, y + 4, z + 1);
        test.place(centre.x, centre.y, centre.z, "Kinetic_Symmetry_Mirror", UP);
        var first = new Vector3i(x + 1, y + 8, z + 1);
        var last = new Vector3i(x + 8, y + 13, z + 8);
        test.place(first.x, first.y, first.z, "Rock_Stone", UP);
        test.place(last.x, last.y, last.z, "Rock_Basalt", UP);
        var actor = player.ref().getReference();
        var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), new ItemStack(ScrollPage.ITEM));
        player.keepUp(true);
        test.later(5, () -> {
            var mirror = BlueprintStation.at(world, centre.x, centre.y, centre.z);
            if (test.expect(mirror != null, "build a live mirror with a short radius")) {
                mirror.configure(world, centre, new int[]{0, 1, 9, 0, 0});
                mirror.click(world, centre.x, centre.y, centre.z, player.ref(), "Link");
                test.expect(!LiveMirror.linked(world, player.ref(), mirror, false), "nine blocks is too far for this mirror");
                mirror.configure(world, centre, new int[]{0, 1, 8, 0, 0});
                mirror.click(world, centre.x, centre.y, centre.z, player.ref(), "Link");
                test.expect(LiveMirror.linked(world, player.ref(), mirror, false), "the eighth block is in range");
                mirror.click(world, centre.x, centre.y, centre.z, player.ref(), "Link");
            }
            test.expect(WorkshopUse.primary(world, player.ref()), "open a blank survey to check the reach setting");
        });
        test.later(9, () -> player.type("Point", "13"));
        test.later(13, () -> player.click("First"));
        test.later(17, () -> {
            test.expect(player.text("ReachTip").contains("within 12 blocks"),
                "the drawing panel gives the actual survey reach · " + player.text("ReachTip"));
            test.expect(player.text("Notice").contains("1–12"), "air selections use the configured reach · " + player.text("Notice"));
            player.type("Point", first.x + " " + first.y + " " + first.z);
        });
        test.later(21, () -> player.click("First"));
        test.later(25, () -> player.type("Point", last.x + " " + last.y + " " + last.z));
        test.later(29, () -> player.click("Last"));
        test.later(33, () -> {
            test.expect(player.text("Selection").contains("8 × 6 × 8"), "choose 384 loaded cells · " + player.text("Selection"));
            player.click("Save");
        });
        test.later(36, () -> test.expect(player.seen().contains("#Survey") && player.text("Notice").contains("Surveying"),
            "a 64-cell budget keeps the selection pending after three ticks · " + player.text("Notice")));
        test.later(48, () -> {
            test.expect(player.seen().contains("#Place") && player.text("Notice").equals("Drawing saved")
                    && player.text("Size").contains("2 blocks"),
                "queued survey reaches the last cell before writing a drawing · " + player.text("Notice") + " / " + player.text("Size"));
            player.click("Close");
        });
        test.later(52, () -> new ArchiveSettingsTests(test, world, x + 5, y + 4, z + 1).run(player, then));
    }
}
