package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.BlueprintArchive;
import com.hytaleinfinite.kinetic.blueprint.DraftingTable;
import org.joml.Vector3i;

/** A second, partially filled page and a disabled shared shelf in a temporary world. */
record ArchiveSettingsTests(SelfTest test, World world, int x, int y, int z) {
    void run(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var owner = player.ref().getUuid();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var sheet = bar.getInventory().getItemStack(bar.getActiveSlot());
        test.expect(BlueprintArchive.slots(false) == 12 && BlueprintArchive.slots(true) == 0
            && BlueprintArchive.request(owner, 13, false, true, true, sheet).join().message().contains("Unavailable")
            && BlueprintArchive.request(owner, 1, true, false, false, null).join().message().contains("Unavailable")
            && BlueprintArchive.inspect(owner, 1, true).join().title().equals("Unavailable"),
            "file limits apply to inspection, reading and writing even without the page");
        test.place(x, y, z, DraftingTable.ITEM, Direction.UP);
        if (!test.expect(BlockScreen.open(DraftingTable.ITEM, ref, store, world, new Vector3i(x, y, z)),
            "open a drafting table with twelve private files")) {
            then.run();
            return;
        }
        test.when(() -> "Empty slot".equals(player.text("Name10")), 90, () -> {
            test.expect("Page 1 / 2".equals(player.text("ShelfPage")) && "10".equals(player.text("Index10"))
                && !player.seen().contains("#Shelf"), "show ten files and hide a disabled shared shelf");
            player.click("MorePage");
            test.when(() -> "11".equals(player.text("Index1")) && "Empty slot".equals(player.text("Name2")), 90, () -> {
                test.expect("Page 2 / 2".equals(player.text("ShelfPage")) && "12".equals(player.text("Index2"))
                    && !player.seen().contains("#File3") && !player.seen().contains("#File10"),
                    "the last page has only slots eleven and twelve · " + player.text("ShelfPage"));
                player.click("File2");
                test.later(4, () -> {
                    test.expect("File 12".equals(player.text("FileNumber")), "second row points to the last permitted file");
                    player.click("Export");
                });
                test.later(8, () -> test.when(() -> "Drawing 12".equals(player.text("Name2")), 90, () -> {
                    test.expect(player.text("Notice").startsWith("Saved in file 12")
                        && player.text("Detail2").contains("2 blocks"), "export to the second page · " + player.text("Notice"));
                    player.click("BackPage");
                    test.when(() -> "01".equals(player.text("Index1")) && "Empty slot".equals(player.text("Name2")), 90, () -> {
                        test.expect("File 1".equals(player.text("FileNumber")) && "Empty slot".equals(player.text("Name2")),
                            "the first page still has an empty second slot");
                        player.click("BackPage");
                        test.when(() -> "Drawing 12".equals(player.text("Name2")), 90, () -> {
                            test.expect("Drawing 12".equals(player.text("Name2")) && "Page 2 / 2".equals(player.text("ShelfPage")),
                                "wrap back to the saved file without crossing shelves");
                            player.click("Close");
                            test.later(5, then);
                        });
                    });
                }));
            });
        });
    }
}
