package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.prefab.config.SelectionPrefabSerializer;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.prefab.selection.standard.BlockSelection;
import org.bson.BsonDocument;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.DraftingTable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Library file 10 contains a named drawing from the survey page. */
record DraftingTableTests(SelfTest test, World world, int x, int y, int z) {
    void run(PretendPlayer player, ItemStack pinned, ItemStack clean, ItemStack named, Runnable done) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var old = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var bag = InventoryComponent.getCombined(store, ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var saved = new SimpleItemContainer(bag.getCapacity());
        Containers.copy(bag, saved);
        bag.clear();
        bag.setItemStackForSlot((short) 0, pinned);
        var blank = new ItemStack("Kinetic_Blueprint");
        bag.setItemStackForSlot((short) 1, blank);
        bag.setItemStackForSlot((short) 2, blank);
        player.stand(x + .5, y, z - 2.5);
        test.place(x, y, z, DraftingTable.ITEM, Direction.UP);
        test.expect(BlockScreen.open(DraftingTable.ITEM, ref, store, world, new Vector3i(x, y, z)),
            "open the drafting table from the placed block");
        test.later(10, () -> test.when(() -> "East tower".equals(player.text("Name10")), 90, () -> {
            test.expect("East tower".equals(player.text("Name10")) && player.text("Detail10").contains("2 × 2 × 3")
                && player.text("Position").equals("1 / 1") && player.text("Blanks").equals("2 blank Blueprints"),
                "browse ten slots while one pinned drawing and two blank sheets remain in inventory · " + player.text("Notice"));
            player.click("Copy");
            test.later(4, () -> {
                test.expect(pinned.equals(bag.getItemStack((short) 0)) && clean.equals(bag.getItemStack((short) 1))
                    && blank.equals(bag.getItemStack((short) 2)), "copy to exactly one blank without sharing a private build position");
                player.click("File10");
            });
            test.later(8, () -> player.click("Import"));
            test.later(12, () -> test.when(() -> named.equals(bag.getItemStack((short) 2)), 90, () -> {
                test.expect(named.equals(bag.getItemStack((short) 2)), "import a named library file onto the second blank");
                player.click("Previous");
                test.later(4, () -> {
                    test.expect("East tower".equals(player.text("Chosen")) && "3 / 3".equals(player.text("Position")),
                        "choose another carried drawing without moving items · " + player.text("Chosen"));
                    player.click("File8");
                });
                test.later(8, () -> player.click("Export"));
                test.later(12, () -> test.when(() -> "East tower".equals(player.text("Name8")), 90, () -> {
                    test.expect("East tower".equals(player.text("Name8")) && player.text("Notice").startsWith("Saved in file 8"),
                        "export the chosen drawing to a second private slot · " + player.text("Notice"));
                    player.click("Export");
                    test.when(() -> "Replace".equals(player.text("ExportText")), 90, () -> {
                        test.expect("Replace".equals(player.text("ExportText")), "replacing from the table requires a second click");
                        player.click("Shelf");
                        test.later(10, () -> {
                            test.expect("Shared drawings".equals(player.text("Heading")) && player.seen().contains("#ReadOnly")
                                && !player.seen().contains("#Export") && "Empty slot".equals(player.text("Name8")),
                                "the shared shelf clears private names and replacement approval");
                            player.click("Import");
                        });
                        test.later(15, () -> {
                            test.expect(player.text("Notice").contains("blank Blueprint"), "importing needs a blank sheet");
                            player.click("Codes");
                        });
                        test.later(20, () -> player.click("MakeCode"));
                        var transfer = new String[1];
                        test.later(25, () -> {
                            transfer[0] = player.text("Code");
                            test.expect(transfer[0] != null && transfer[0].startsWith("S0JQ") && player.seen().contains("#Transfer"),
                                "the table exports the carried drawing as a portable file code · " + player.text("Notice"));
                            bag.setItemStackForSlot((short) 3, blank);
                            player.type("Code", "S0JQAA==");
                        });
                        test.later(29, () -> player.click("ReadCode"));
                        test.later(34, () -> {
                            test.expect(blank.equals(bag.getItemStack((short) 3)) && player.text("Notice").startsWith("Invalid"),
                                "an invalid file cannot consume a blank or change the shelf · " + player.text("Notice"));
                            player.type("Code", String.valueOf(transfer[0]));
                        });
                        test.later(38, () -> player.click("ReadCode"));
                        test.later(43, () -> {
                            test.expect(named.equals(bag.getItemStack((short) 3)) && player.text("Notice").startsWith("Copied"),
                                "a pasted drawing reproduces the named scroll on one blank · " + player.text("Notice"));
                            bag.setItemStackForSlot((short) 3, blank);
                            player.type("Code", """
                                {"version":8,"blocks":[{"x":0,"y":1,"z":2,"name":"Rock_Stone"},
                                {"x":0,"y":1,"z":2,"name":"Rock_Basalt"}]}""");
                        });
                        test.later(47, () -> player.click("ReadCode"));
                        test.later(52, () -> {
                            test.expect(blank.equals(bag.getItemStack((short) 3)) && player.text("Notice").startsWith("Check prefab"),
                                "an overlapping prefab keeps the blank · " + player.text("Notice"));
                            var selection = new BlockSelection();
                            selection.setAnchor(7, 1, 3);
                            selection.addBlockAtLocalPos(-7, 3, 5, BlockType.getAssetMap().getIndex("Rock_Basalt"), 1, 0, 15);
                            selection.addBlockAtLocalPos(-9, 2, 4, BlockType.getAssetMap().getIndex("Rock_Stone"), 0, 0, 15);
                            selection.addFluidAtLocalPos(-8, 2, 4, Fluid.getAssetMap().getIndex("Water_Source"), (byte) 1);
                            selection.addFluidAtLocalPos(-8, 2, 5, Fluid.getAssetMap().getIndex("Water"), (byte) 3);
                            var document = SelectionPrefabSerializer.serialize(selection);
                            document.getArray("blocks").get(0).asDocument().put("components", BsonDocument.parse("{Private:'no-copy'}"));
                            player.type("Code", document.toJson());
                        });
                        test.later(56, () -> player.click("ReadCode"));
                        test.later(61, () -> {
                            test.expect(!blank.equals(bag.getItemStack((short) 3)) && player.text("Notice").startsWith("Copied 3"),
                                "import native prefab geometry onto a single blank · " + player.text("Notice"));
                            player.click("Next");
                        });
                        test.later(66, () -> player.click("MakePrefabCode"));
                        test.later(71, () -> {
                            String result = player.text("Code");
                            try {
                                var selection = SelectionPrefabSerializer.deserialize(BsonDocument.parse(result));
                                test.expect(selection.getBlockCount() == 2 && selection.getAnchorX() == 0
                                    && selection.getBlockAtWorldPos(0, 0, 0) == BlockType.getAssetMap().getIndex("Rock_Stone")
                                    && selection.getBlockAtWorldPos(2, 1, 1) == BlockType.getAssetMap().getIndex("Rock_Basalt")
                                    && selection.getBlockHolderAtWorldPos(2, 1, 1).rotation() == 1
                                    && selection.getFluidCount() == 1 && selection.getFluidLevelAtWorldPos(1, 0, 0) == 1
                                    && selection.getFluidAtWorldPos(1, 0, 0) == Fluid.getAssetMap().getIndex("Water_Source")
                                    && !result.contains("no-copy"), "a native reader gets the source and both blocks without flowing water or pasted components");
                            } catch (RuntimeException invalid) {
                                test.expect(false, "native prefab export failed · " + invalid + " · " + player.text("Notice"));
                            }
                            player.stand(x + 18, y, z);
                            player.click("Copy");
                        });
                        test.later(77, () -> {
                            test.expect(!player.hasPage() && named.equals(bag.getItemStack((short) 2)),
                                "walking away closes the library and rejects late actions");
                            Containers.copy(saved, bag);
                            Blocks.place(world, x, y, z, "air", Direction.UP);
                            player.stand(old.x, old.y, old.z);
                            done.run();
                        });
                    });
                }));
            }));
        }));
    }
}
