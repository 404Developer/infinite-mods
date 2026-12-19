package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.freight.StockMarketSystem;
import com.hytaleinfinite.kinetic.instruments.GaugePanels;
import com.hytaleinfinite.kinetic.ui.StockMarketPage;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;

/** An independent stockroom and shop with a customer who can visit all three counters. */
record StockMarketScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    private static final int GAUGE = 4;
    private static final int SHOP = 8;
    private static final int FILTER = 12;
    private static final String GOODS = "Ingredient_Stick";
    private static final String COIN = "Ingredient_Bar_Copper";

    private StockMarketPage open(PlayerRef viewer, int station) {
        return StockMarketPage.open(viewer, BlockModule.getBlockEntity(world, x + station, y, z + 6));
    }

    private ItemVault vault(int station) {
        return ItemVault.at(world, x + station, y, z + 7);
    }

    private void clear() {
        for (int station : new int[] {GAUGE, SHOP, FILTER}) {
            Blocks.place(world, x + station, y, z + 6, "air", RotationTuple.NONE);
            if (station != FILTER) {
                var stock = vault(station);
                if (stock != null) {
                    stock.extract(Integer.MAX_VALUE, stack -> true, false);
                }
                Blocks.place(world, x + station, y, z + 7, "air", RotationTuple.NONE);
            }
        }
    }

    private void build() {
        test.expect(Blocks.place(world, x + GAUGE, y, z + 7, ItemVault.BLOCK, RotationTuple.NONE)
            && Blocks.place(world, x + SHOP, y, z + 7, ItemVault.BLOCK, RotationTuple.NONE)
            && Blocks.place(world, x + GAUGE, y, z + 6, "Kinetic_Factory_Gauge", RotationTuple.NONE)
            && Blocks.place(world, x + SHOP, y, z + 6, "Kinetic_Sale_Table", RotationTuple.NONE)
            && Blocks.place(world, x + FILTER, y, z + 6, "Kinetic_Parcel_Filter", RotationTuple.NONE),
            "place all three stock panels with separate stores behind the gauge and counter");
    }

    private void checkPages() {
        var recipes = CraftingPlugin.getBenchRecipes(BenchType.Crafting, "Workbench", "Workbench_Tinkering");
        var outputs = recipes.stream().filter(r -> r.getPrimaryOutput() != null && r.getPrimaryOutput().getQuantity() == 1)
            .map(r -> r.getPrimaryOutput().getItemId()).toList();
        test.expect(outputs.containsAll(StockMarketSystem.BLOCKS) && outputs.contains(ShoppingListUse.ITEM),
            "all stock stations and the shopping list are made singly at the Workbench");
        var viewer = InstrumentSnapshot.viewer();
        test.expect(StockMarketPage.open(viewer, null) == null
            && StockMarketPage.open(viewer, BlockModule.getBlockEntity(world, x + SHOP, y, z + 7)) == null,
            "a missing block and a storage vault cannot open a stock market page");
        for (int station : new int[] {GAUGE, SHOP, FILTER}) {
            var page = open(viewer, station);
            if (!test.expect(page != null, "the stock panel opens at station " + station)) {
                continue;
            }
            screens.checkFeed("stock panel " + station, page, false);
            var snapshot = InstrumentSnapshot.read(open(viewer, station));
            var buttons = snapshot.controls();
            if (station == FILTER) {
                test.expect(buttons.equals(Set.of("#Mode", "#NextAddress", "#PrevAddress", "#Enable", "#Close"))
                    && "Allow".equals(snapshot.labels().get("#ModeText")), "the address gate starts in Allow mode");
            } else {
                test.expect(buttons.containsAll(Set.of("#Sample", "#Add", "#Read", "#Copy", "#Clear", "#Pick0", "#Pick8"))
                    && buttons.stream().noneMatch(Set.of("#Product", "#Cost", "#Bar", "#Lines")::contains)
                    && buttons.contains("#Buy") == (station == SHOP) && buttons.contains("#Order") == (station == GAUGE)
                    && buttons.containsAll(Set.of("#Scope", "#Expiry")) == (station == GAUGE),
                    "the panel binds only its own actions and keeps all inventory previews read-only");
            }
        }
    }

    int schedule() {
        test.step(12, this::clear);
        test.step(16, this::build);
        test.step(27, this::checkPages);
        test.step(31, this::clear);
        return 32;
    }

    void use(PretendPlayer player, Runnable then) {
        clear();
        test.later(3, this::build);
        test.later(10, () -> visit(player, then));
    }

    private void visit(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var origin = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var hand = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
        var gauge = open(player.ref(), GAUGE);
        var shop = open(player.ref(), SHOP);
        var filter = open(player.ref(), FILTER);
        if (!test.expect(gauge != null && shop != null && filter != null && vault(SHOP) != null && vault(GAUGE) != null,
                "the visitor can inspect all three stocked devices")) {
            clear();
            then.run();
            return;
        }
        var saved = new SimpleItemContainer(hand.getCapacity());
        Containers.copy(hand, saved);
        hand.clear();
        var lot = new ItemStack(GOODS, 3);
        var coins = new ItemStack(COIN, 2);
        hand.setItemStackForSlot((short) 0, lot);
        hand.setItemStackForSlot((short) 1, coins);
        hand.setItemStackForSlot((short) 2, new ItemStack(ShoppingListUse.ITEM, 1));
        test.expect(vault(SHOP).insert(new ItemStack(GOODS, 6), false) == 6
            && vault(GAUGE).insert(new ItemStack(GOODS, 9), false) == 9, "supply two real lots and a separate gauge sample");
        player.keepUp(true);
        player.stand(x + SHOP + .5, y + 1, z + 4.5);
        player.open(gauge);
        test.later(3, () -> {
            player.click("Pick0");
            player.click("Sample");
            player.click("More");
            player.click("Higher");
            player.click("Mode");
            player.click("PrevNetwork");
            player.click("NextAddress");
            player.click("Add");
        });
        test.later(8, () -> {
            test.expect("81".equals(player.text("Target")) && "K16".equals(player.text("Network"))
                && "2".equals(player.text("Address")) && "Pulse".equals(player.text("ModeText"))
                && player.slots("Product").equals(List.of("3 " + GOODS)) && player.seen().contains("#Selected0"),
                "the owner sets a template, raises the target by seventeen and selects the route and trigger");
            var visitor = InstrumentSnapshot.viewer();
            var station = StockMarket.at(world, x + GAUGE, y, z + 6);
            var shared = InstrumentSnapshot.read(open(visitor, GAUGE));
            test.expect(shared.visible().contains("#Sample") && shared.visible().contains("#Enable")
                && !shared.visible().contains("#AccessNetwork"), "teammates can configure a public gauge without its privacy switch");
            station.act(world, x + GAUGE, y, z + 6, hand, (short) 0, visitor.getUuid(), "Lower", station.quote());
            test.expect(station.target() == 80 && "Owner controls only".equals(station.act(world, x + GAUGE, y, z + 6,
                hand, (short) 0, visitor.getUuid(), "AccessNetwork", station.quote())) && !station.locked(),
                "a shared target edit never transfers the lock");
            station.act(world, x + GAUGE, y, z + 6, hand, (short) 0, player.ref().getUuid(), "AccessNetwork", station.quote());
            visitor.setLanguage("pt-BR");
            var localized = InstrumentSnapshot.read(open(visitor, GAUGE));
            test.expect("Pulso".equals(localized.labels().get("#ReadMode")) && "Traseira ›".equals(localized.labels().get("#ScopeText"))
                && !localized.visible().contains("#Enable"), "a Portuguese visitor sees the gauge mode and scope without edit controls");
            visitor.setLanguage("en-US");
            var guest = InstrumentSnapshot.read(open(visitor, GAUGE));
            test.expect("Pulse".equals(guest.labels().get("#ReadMode")) && !guest.visible().contains("#Sample")
                && !guest.visible().contains("#Enable") && guest.controls().contains("#Copy"),
                "a visitor can read the mode and copy the list while configuration is locked");
            test.expect(station.locked() && "Owner controls only".equals(station.act(world, x + GAUGE, y, z + 6,
                hand, (short) 0, visitor.getUuid(), "Higher", station.quote())) && station.target() == 80,
                "the live privacy check also rejects stale public buttons");
            station.act(world, x + GAUGE, y, z + 6, hand, (short) 0, player.ref().getUuid(), "AccessNetwork", station.quote());
            player.click("Bar", 0, true);
            player.click("Lines", 0, false);
            player.click("Pick2");
            player.click("Copy");
            player.click("Clear");
        });
        test.later(12, () -> {
            test.expect("0 / 9".equals(player.text("LineCount")) && player.seen().contains("#Selected2")
                && !player.seen().contains("#Selected0") && lot.equals(hand.getItemStack((short) 0))
                && List.of(lot).equals(ShoppingListUse.read(hand.getItemStack((short) 2))),
                "writing the list stores the quantity on paper and preview clicks cannot move the sample");
            player.click("Read");
        });
        test.later(16, () -> {
            test.expect("1 / 9".equals(player.text("LineCount")) && player.slots("Lines").contains("3 " + GOODS),
                "the selected shopping list restores the cleared order");
            player.click(BlockScreen.CLOSE);
        });
        test.later(19, () -> player.open(shop));
        test.later(22, () -> {
            player.click("Pick0");
            player.click("Sample");
            player.click("Pick1");
            player.click("Price");
            player.click("Enable");
        });
        test.later(26, () -> {
            test.expect("Open".equals(player.text("State")) && player.slots("Product").equals(List.of("3 " + GOODS))
                && player.slots("Cost").equals(List.of("2 " + COIN)) && coins.equals(hand.getItemStack((short) 1)),
                "setting an offer and price consumes neither template");
            var guest = InstrumentSnapshot.read(open(InstrumentSnapshot.viewer(), SHOP));
            test.expect(!guest.visible().contains("#Price") && !guest.visible().contains("#Outlet") && !guest.visible().contains("#Collect")
                && guest.controls().contains("#Buy"), "a buyer sees the offer without access to the till");
            var storage = store.getComponent(ref, InventoryComponent.Storage.getComponentType());
            if (test.expect(storage != null, "the buyer has bag storage beyond the hotbar")) {
                var bag = storage.getInventory();
                short free = -1;
                for (short i = 0; i < bag.getCapacity(); i++) if (ItemStack.isEmpty(bag.getItemStack(i))) {
                    free = i;
                    break;
                }
                if (test.expect(free >= 0, "split the two coins between the selected slot and the bag")) {
                    hand.setItemStackForSlot((short) 1, coins.withQuantity(1));
                    bag.setItemStackForSlot(free, coins.withQuantity(1));
                }
            }
            player.click("Buy");
        });
        test.later(30, () -> {
            String readout = GaugePanels.visible(world, x + GAUGE, y, z + 6);
            test.expect(readout.equals("Red_Light 9/80") && vault(GAUGE).contents().equals(List.of(new ItemStack(GOODS, 9))),
                "the gauge shows its sample and exact shortage without taking stock · " + readout);
            var counter = StockMarket.at(world, x + SHOP, y, z + 6);
            test.expect("1".equals(player.text("Sales")) && "3".equals(player.text("Current"))
                && lot.equals(hand.getItemStack((short) 1)) && vault(SHOP).contents().equals(List.of(lot))
                && counter != null && counter.contents().equals(List.of(coins)) && player.text("Drawer").contains("1 / 27"),
                "one payment replaces the selected stack with one lot and leaves one lot in stock");
            screens.checkFeed("a printing sale receipt", open(InstrumentSnapshot.viewer(), SHOP), true);
            player.click("Outlet");
            player.click("Pick3");
            player.click("Collect");
        });
        test.later(34, () -> {
            test.expect(lot.equals(hand.getItemStack((short) 1)) && coins.equals(hand.getItemStack((short) 3))
                && player.text("Drawer").contains("0 / 27") && player.text("Drawer").contains("↓"),
                "collect into the selected slot and enable the owner payment outlet");
            player.click(BlockScreen.CLOSE);
        });
        test.later(37, () -> player.open(filter));
        test.later(40, () -> {
            player.click("Mode");
            player.click("PrevAddress");
        });
        test.later(44, () -> {
            test.expect("16".equals(player.text("Address")) && "Deny".equals(player.text("ModeText")),
                "the gate wraps to the last address and excludes it");
            player.stand(x + 25, y + 1, z + 22);
            player.click("NextAddress");
        });
        test.later(51, () -> {
            test.expect(GaugePanels.visible(world, x + GAUGE, y, z + 6).isEmpty(),
                "the sample and coloured count disappear out of range");
            var gate = StockMarket.at(world, x + FILTER, y, z + 6);
            test.expect(!player.hasPage() && gate != null && gate.address() == 16,
                "leaving the counter closes the page and rejects out-of-reach clicks");
            if (player.hasPage()) {
                player.dismiss();
            }
            hand.clear();
            Containers.copy(saved, hand);
            player.stand(origin.x, origin.y, origin.z);
            clear();
            then.run();
        });
    }
}
