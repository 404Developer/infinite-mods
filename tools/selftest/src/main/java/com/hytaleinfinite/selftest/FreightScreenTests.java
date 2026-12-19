package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hytaleinfinite.api.item.ItemLookup;
import org.joml.Vector3d;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.ui.FreightScreen;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import java.util.List;
import java.util.Set;

/** An independent reader and a stocked Packager in the east end of the shipping yard. */
record FreightScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    private static final List<String> GOODS = List.of("Ingredient_Stick", "Ingredient_Bar_Iron", "Ingredient_Bar_Copper",
        "Ingredient_Fibre", "Kinetic_Cogwheel", "Kinetic_Shaft", "Kinetic_Packing_Bale");

    private ItemVault vault() {
        return ItemVault.at(world, x + 24, y, z + 7);
    }

    private FreightScreen open(PlayerRef player) {
        return FreightScreen.open(player, BlockModule.getBlockEntity(world, x + 21, y, z + 6));
    }

    private void clear() {
        var stock = vault();
        if (stock != null) {
            for (int i = 0; i < ItemVault.SLOTS && stock.extract(Integer.MAX_VALUE, s -> true, false) != null; i++) {
                // Drain the fixture before removing the vault so no items scatter into another test.
            }
        }
        for (int[] cell : new int[][] {{21, 0, 7}, {21, 0, 6}, {24, 1, 6}, {24, 0, 6}, {24, 0, 7}}) {
            Blocks.place(world, x + cell[0], y + cell[1], z + cell[2], "air", RotationTuple.NONE);
        }
    }

    private void build() {
        test.expect(Blocks.place(world, x + 24, y, z + 7, ItemVault.BLOCK, RotationTuple.NONE)
            && Blocks.place(world, x + 24, y, z + 6, "Kinetic_Packager", RotationTuple.NONE)
            && Blocks.place(world, x + 24, y + 1, z + 6, "Kinetic_Stock_Link", RotationTuple.NONE)
            && Blocks.place(world, x + 21, y, z + 6, "Kinetic_Stock_Link", RotationTuple.NONE),
            "place a standalone stock reader in reach of a linked vault");
    }

    private void fill(java.util.UUID owner) {
        var reader = Freight.at(world, x + 21, y, z + 6);
        var supply = Freight.at(world, x + 24, y + 1, z + 6);
        test.expect(reader.pair(owner) && supply.pair(owner), "join both stations to public channel one");
        ItemVault stock = vault();
        if (!test.expect(stock != null, "the stock ledger fixture has its vault")) {
            return;
        }
        for (int i = 0; i < GOODS.size(); i++) {
            int quantity = 13 - 2 * i;
            test.expect(stock.insert(new ItemStack(GOODS.get(i), quantity), false) == quantity,
                "supply the stock ledger with " + GOODS.get(i));
        }
    }

    private void workbench() {
        var recipes = CraftingPlugin.getBenchRecipes(BenchType.Crafting, "Workbench", "Workbench_Tinkering");
        var outputs = recipes.stream().filter(r -> r.getPrimaryOutput() != null)
            .map(r -> r.getPrimaryOutput().getItemId()).toList();
        test.expect(outputs.containsAll(FreightSystem.BLOCKS) && outputs.contains("Kinetic_Packing_Bale")
            && outputs.contains(Parcel.TAG), "the Workbench can make all six shipping stations, packing board and tags");
        test.expect(!outputs.contains(Parcel.SMALL) && !outputs.contains(Parcel.LARGE),
            "sealed packages have no Workbench recipe");
        for (String press : List.of("Kinetic_Packager", "Kinetic_Repackager")) {
            String other = press.equals("Kinetic_Packager") ? "Kinetic_Repackager" : "Kinetic_Packager";
            test.expect(recipes.stream().anyMatch(r -> r.getPrimaryOutput() != null
                && press.equals(r.getPrimaryOutput().getItemId()) && r.getPrimaryOutput().getQuantity() == 1
                && r.getInput().length == 1 && r.getInput()[0].getQuantity() == 1 && other.equals(r.getInput()[0].getItemId())),
                "the Workbench converts one " + other + " into one " + press);
        }
    }

    int schedule() {
        test.step(31, this::workbench);
        test.step(32, this::clear);
        test.step(36, this::build);
        test.step(45, () -> {
            var viewer = InstrumentSnapshot.viewer();
            screens.checkFeed("empty stock ledger", open(viewer), false);
            test.expect(FreightScreen.open(viewer, BlockModule.getBlockEntity(world, x + 24, y, z + 6)) == null
                && FreightScreen.open(viewer, null) == null, "the ledger rejects a Packager and a missing block");
            fill(viewer.getUuid());
        });
        test.step(55, () -> {
            var page = open(InstrumentSnapshot.viewer());
            if (test.expect(page != null, "a nearby Stock Link opens the ledger")) {
                screens.checkFeed("linked stock ledger", page, true);
                var view = InstrumentSnapshot.read(open(InstrumentSnapshot.viewer()));
                test.expect(view.header(true) && "49".equals(view.labels().get("#Total"))
                    && "1 / 2".equals(view.labels().get("#Page")) && view.visible().contains("#Row5")
                    && view.visible().contains("#ByName") && !view.visible().contains("#Empty"),
                    "the network shows a live header, total and six rows in name order");
                test.expect(view.controls().containsAll(Set.of("#Plus", "#Minus", "#SortName", "#SortCount",
                    "#Previous", "#Next", "#Close", "#Catalogue", "#Offers", "#Search", "#Destination", "#Pick5", "#Add0", "#Less0", "#Send", "#Write", "#Partial"))
                    && view.controls().stream().noneMatch(key -> key.startsWith("#Icon") || key.startsWith("#Product")),
                    "the ledger accepts text and row choices but never binds item pictures as storage");
            }
            test.expect(Blocks.place(world, x + 21, y, z + 7, "Signals_Constant", RotationTuple.NONE),
                "pause the stock reader");
        });
        test.step(70, () -> {
            var page = open(InstrumentSnapshot.viewer());
            if (test.expect(page != null, "a paused link still opens its ledger")) {
                var view = InstrumentSnapshot.read(page);
                test.expect(view.header(false) && view.visible().contains("#Paused") && !view.visible().contains("#Online"),
                    "a steady signal parks the ledger and explains the pause");
            }
        });
        test.step(80, this::clear);
        return 81;
    }

    /** Runs on the same connected viewer as the other screen tests, after the freight routing tests. */
    void use(PretendPlayer player, Runnable then) {
        clear();
        var entity = player.ref().getReference();
        var origin = new Vector3d(entity.getStore().getComponent(entity, TransformComponent.getComponentType()).getPosition());
        player.stand(x + 21.5, y + 1, z + 4.5);
        test.later(3, this::build);
        test.later(10, () -> {
            fill(player.ref().getUuid());
            var page = open(player.ref());
            if (!test.expect(page != null && vault() != null, "the player can open the freight ledger")) {
                clear();
                then.run();
                return;
            }
            player.keepUp(true);
            player.open(page);
            exercise(player, () -> {
                player.stand(origin.x, origin.y, origin.z);
                then.run();
            });
        });
    }

    private void exercise(PretendPlayer player, Runnable then) {
        test.later(3, () -> player.click("SortCount"));
        test.later(7, () -> {
            test.expect(player.seen().contains("#ByCount") && player.slots("Icon0").equals(List.of("1 Ingredient_Stick"))
                && "13".equals(player.text("Count0")) && "49".equals(player.text("Total")),
                "most first shows the largest stock beside one preview item");
            player.click("Icon0", 0, false);
            player.click("Next");
        });
        test.later(11, () -> {
            test.expect("2 / 2".equals(player.text("Page")) && !player.seen().contains("#Row1")
                && player.slots("Icon0").equals(List.of("1 Kinetic_Packing_Bale")),
                "the last page hides stale results and shows just the least stocked item");
            var second = InstrumentSnapshot.read(open(InstrumentSnapshot.viewer()));
            test.expect("1 / 2".equals(second.labels().get("#Page")) && second.visible().contains("#ByName"),
                "a second viewer starts on the first page with an independent sort");
            player.click("Previous");
        });
        test.later(15, () -> {
            test.expect("1 / 2".equals(player.text("Page")) && vault().contents().stream()
                .mapToInt(ItemStack::getQuantity).sum() == 49, "a preview click cannot take a stack");
            test.expect(vault().insert(new ItemStack(GOODS.getFirst(), 2), false) == 2, "fresh stock reaches the vault");
        });
        test.later(34, () -> {
            test.expect("15".equals(player.text("Count0")) && "51".equals(player.text("Total")),
                "the open ledger updates the row and total without a click");
            player.click("Minus");
        });
        test.later(38, () -> {
            test.expect("16".equals(player.text("Network")) && player.seen().contains("#Empty")
                && !player.seen().contains("#Row0") && player.seen().contains("#TopIdle"),
                "changing to an empty network wraps to sixteen and parks the header");
            player.click("Plus");
            player.click("SortName");
        });
        test.later(42, () -> {
            var reader = Freight.at(world, x + 21, y, z + 6);
            test.expect("1".equals(player.text("Network")) && reader != null && reader.network() == 1
                && player.seen().contains("#ByName") && "51".equals(player.text("Total")),
                "the plus key restores the link and the full ledger");
            player.keepUp(false);
            player.type("Search", "@kinetic SHAFT");
        });
        test.later(46, () -> {
            test.expect(player.slots("Icon0").equals(List.of("1 Kinetic_Shaft")) && "3".equals(player.text("Total"))
                && !player.seen().contains("#Row1"), "ledger search combines the pack and a case-insensitive item name");
            player.click("Pick0"); // The changed view has not been acknowledged yet.
            player.type("Search", "ingredient_stick");
            player.type("Destination", "Test yard");
        });
        test.later(49, () -> {
            test.expect("0 / 9".equals(player.text("LineTotal")), "a stale row cannot add the wrong variant to the order");
            player.keepUp(true);
        });
        test.later(50, () -> player.click("Pick0"));
        test.later(54, () -> {
            test.expect("1 / 9".equals(player.text("LineTotal")) && "1".equals(player.text("Amount0")),
                "select a stock row without holding an item");
            player.click("Step");
            player.click("Add0");
            player.click("Add0");
        });
        test.later(58, () -> player.click("Send"));
        test.later(62, () -> {
            test.expect("21".equals(player.text("Amount0")) && "Stock short or busy".equals(player.text("Notice"))
                && "15".equals(player.text("Total")), "a shortage leaves the stock and the whole draft in place");
            player.click("Less0");
        });
        test.later(66, () -> player.click("Send"));
        test.later(70, () -> {
            var press = Freight.at(world, x + 24, y, z + 6);
            var packed = press.contents().isEmpty() ? null : press.contents().getFirst();
            test.expect("0 / 9".equals(player.text("LineTotal")) && "4".equals(player.text("Total"))
                && "Test yard".equals(Parcel.destination(packed)) && Parcel.contents(packed).equals(List.of(new ItemStack(GOODS.getFirst(), 11))),
                "ledger dispatch takes only confirmed quantities and addresses the paid order once");
            player.click("Access");
        });
        test.later(74, () -> {
            var reader = Freight.at(world, x + 21, y, z + 6);
            var source = Freight.at(world, x + 24, y + 1, z + 6);
            var guest = InstrumentSnapshot.viewer();
            test.expect(reader.locked() && reader.clone().locked() && open(guest) == null
                && !reader.togglePrivate(guest.getUuid()) && reader.ledger(world, x + 21, y, z + 6).isEmpty(),
                "a private ledger excludes public stores and denies another player read and unlock access");
            test.expect(source.togglePrivate(player.ref().getUuid())
                && reader.offers(world, x + 21, y, z + 6, player.ref().getUuid()).size() == GOODS.size()
                && reader.offers(world, x + 21, y, z + 6, guest.getUuid()).isEmpty(),
                "matching private stations share stock only with their owner");
            player.type("Search", "Ingredient_Stick");
            player.click("Catalogue");
        });
        test.later(79, () -> {
            test.expect(player.seen().contains("#Offers") && !player.seen().contains("#Row0")
                && "1 / 1".equals(player.text("Page")) && player.slots("Offers").equals(List.of("4 " + GOODS.getFirst())),
                "grid mode keeps the active search and shows genuine stock without exposing metadata");
            player.click("Offers", 53, false);
            player.click("Offers", 0, true);
        });
        test.later(84, () -> {
            int stack = new ItemStack(GOODS.getFirst()).getItem().getMaxStack();
            test.expect(Integer.toString(stack).equals(player.text("Amount0")) && "1 / 9".equals(player.text("LineTotal")),
                "right-click adds the actual item stack limit and ignores empty grid slots");
            player.click("Offers", 0, false);
        });
        test.later(89, () -> {
            int stack = new ItemStack(GOODS.getFirst()).getItem().getMaxStack();
            test.expect(Integer.toString(stack + 10).equals(player.text("Amount0")) && "4".equals(player.text("Total")),
                "primary grid clicks use the ten-item step without withdrawing goods");
            player.click(BlockScreen.CLOSE);
        });
        test.later(98, () -> {
            var press = ItemLookup.find(world, x + 24, y, z + 6, null);
            test.expect(press != null && press.extract(1, Parcel::box, false) != null, "recover the single paid ledger order");
            test.expect(!player.hasPage(), "the stock ledger closes by its own button");
            new SearchSyncTests(test, world, player, () -> open(player.ref())).run(() ->
                new StockCategoryTests(test, world, x + 21, y, z + 6).use(player, () ->
                    new StockOrderTests(test, world, x + 24, y, z + 6).use(player, () -> {
                        clear();
                        then.run();
                    })));
        });
    }
}
