package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import java.util.List;
import java.util.UUID;

/** Continue at the empty ledger yard. The sales counter has no rear inventory. */
record NetworkShopTests(SelfTest test, World world, int x, int y, int z, UUID owner) {
    private static final UUID BUYER = new UUID(91, 41);
    private static final String DESTINATION = "Side street";
    private static final ItemStack PRICE = new ItemStack("Ingredient_Bar_Copper", 3);
    private static final ItemStack LOT = new ItemStack("Ingredient_Stick", 2);

    private Freight desk() { return Freight.at(world, x - 3, y, z); }

    private String act(int dx, SimpleItemContainer purse, short slot, UUID actor, String action) {
        var shop = StockMarket.at(world, x + dx, y, z);
        return shop.act(world, x + dx, y, z, purse, slot, actor, action, shop.quote());
    }

    private void configure(int dx, ItemStack goods, ItemStack price) {
        var items = new SimpleItemContainer((short) 3);
        items.setItemStackForSlot((short) 0, goods);
        items.setItemStackForSlot((short) 1, price);
        items.setItemStackForSlot((short) 2, Parcel.tune(new ItemStack(Parcel.TAG), DESTINATION));
        act(dx, items, (short) 0, owner, "Sample");
        act(dx, items, (short) 1, owner, "Price");
        act(dx, items, (short) 2, owner, "Ship");
        var shop = StockMarket.at(world, x + dx, y, z);
        var copy = StockMarket.CODEC.decode(StockMarket.CODEC.encode(shop.clone(), new ExtraInfo()), new ExtraInfo());
        test.expect(!shop.enabled() && copy.shipping() && copy.locked() && DESTINATION.equals(copy.destination())
            && "Owner controls only".equals(act(dx, items, (short) 2, BUYER, "Ship")), "bind a protected delivery address to a private counter");
        act(dx, items, (short) 0, owner, "Enable");
    }

    void use(PretendPlayer visitor, Runnable then) {
        test.expect(desk().togglePrivate(owner) && Freight.at(world, x, y + 1, z).togglePrivate(owner)
            && Blocks.place(world, x - 4, y, z, "Kinetic_Sale_Table", RotationTuple.NONE),
            "open a private warehouse at an empty shop");
        test.later(4, () -> {
            configure(-4, LOT, PRICE);
            var purse = new SimpleItemContainer((short) 12);
            purse.setItemStackForSlot((short) 1, PRICE.withQuantity(1));
            purse.setItemStackForSlot((short) 11, PRICE);
            String shortfall = act(-4, purse, (short) 1, BUYER, "Buy");
            test.expect(shortfall.contains("Stock short") && PRICE.equals(purse.getItemStack((short) 11))
                && PRICE.withQuantity(1).equals(purse.getItemStack((short) 1)) && desk().contents().isEmpty(),
                "a shipping shortfall restores two exact payment slots · " + shortfall);
            var vault = ItemVault.at(world, x, y, z + 1);
            vault.insert(LOT, false);
            desk().cycleNetwork(1);
            test.expect(act(-4, purse, (short) 1, BUYER, "Buy").contains("Check private link")
                && vault.contents().equals(List.of(LOT)), "retuning a register invalidates the previous shipping agreement");
            desk().cycleNetwork(-1);
            String receipt = act(-4, purse, (short) 1, BUYER, "Buy");
            var saved = Freight.CODEC.decode(Freight.CODEC.encode(desk(), new ExtraInfo()), new ExtraInfo());
            test.expect(receipt.contains(DESTINATION) && saved.contents().equals(List.of(PRICE))
                && vault.contents().isEmpty() && ItemStack.isEmpty(purse.getItemStack((short) 1))
                && PRICE.withQuantity(1).equals(purse.getItemStack((short) 11)), "charge an exact price for linked stock · " + receipt);
            test.expect(!desk().togglePrivate(owner) && !desk().canDismantle()
                && desk().collect(world, x - 3, y, z, BUYER, purse, (short) 1).contains("unavailable"),
                "no public access, unlocking or dismantling a full register");
        });
        test.later(33, () -> {
            var box = ItemLookup.find(world, x, y, z, null).extract(1, Parcel::box, false);
            test.expect(DESTINATION.equals(Parcel.destination(box)) && Parcel.contents(box).equals(List.of(LOT)),
                "the paid order leaves the warehouse press addressed to the shop");
            desk().toggleOutlet(owner);
            var port = ItemLookup.find(world, x - 3, y, z, Direction.UP);
            test.expect(port != null && PRICE.equals(port.extract(3, i -> true, true))
                && PRICE.withQuantity(1).equals(port.extract(1, i -> true, false)), "opted-in automation can claim part of a payment");
            desk().toggleOutlet(owner);
            var cash = new SimpleItemContainer((short) 1);
            var result = desk().collect(world, x - 3, y, z, owner, cash, (short) 0);
            test.expect(port != null && !port.canExtract() && PRICE.withQuantity(2).equals(cash.getItemStack((short) 0))
                && desk().contents().isEmpty(), "one click collects the register balance · " + result);
            Blocks.place(world, x - 5, y, z, "Kinetic_Market_Cloth", RotationTuple.NONE);
            Blocks.place(world, x - 2, y, z, "Kinetic_Burner", RotationTuple.NONE);
            test.later(4, () -> basket(visitor, then));
        });
    }

    private void basket(PretendPlayer visitor, Runnable then) {
        var second = new ItemStack("Ingredient_Fibre", 2);
        var iron = new ItemStack("Ingredient_Bar_Iron");
        var list = new ItemStack(ShoppingListUse.ITEM);
        var wallet = new SimpleItemContainer((short) 3);
        wallet.setItemStackForSlot((short) 0, list);
        wallet.setItemStackForSlot((short) 1, PRICE.withQuantity(6));
        wallet.setItemStackForSlot((short) 2, iron);
        var vault = ItemVault.at(world, x, y, z + 1);
        vault.insert(LOT.withQuantity(4), false);
        vault.insert(second, false);
        var samples = new SimpleItemContainer((short) 2);
        samples.setItemStackForSlot((short) 0, second);
        samples.setItemStackForSlot((short) 1, new ItemStack("Kinetic_Plate_Bronze"));
        act(-5, samples, (short) 0, owner, "Sample");
        act(-4, wallet, (short) 0, BUYER, "Copy");
        var reserved = wallet.getItemStack((short) 0);
        var refusal = act(-5, wallet, (short) 0, BUYER, "Copy");
        test.expect(!reserved.equals(list) && reserved.equals(wallet.getItemStack((short) 0))
                && refusal.startsWith("Use a blank"), "a local offer cannot erase the quoted shopping list");
        wallet.setItemStackForSlot((short) 0, list);
        configure(-5, second, iron);
        act(-4, wallet, (short) 0, BUYER, "Copy");
        act(-5, wallet, (short) 0, BUYER, "Copy");
        act(-5, wallet, (short) 0, owner, "PriceUp");
        act(-5, wallet, (short) 0, owner, "Enable");
        var changed = act(-4, wallet, (short) 0, BUYER, "Buy");
        test.expect(changed.startsWith("Check list") && desk().contents().isEmpty() && vault.contents().size() == 2,
            "raising one price invalidates the whole basket before charging · " + changed);
        act(-5, wallet, (short) 0, owner, "PriceDown");
        act(-5, wallet, (short) 0, owner, "Enable");
        wallet.setItemStackForSlot((short) 0, list);
        act(-4, wallet, (short) 0, BUYER, "Copy");
        act(-5, wallet, (short) 0, BUYER, "Copy");
        String copied = act(-4, wallet, (short) 0, BUYER, "Copy");
        var paper = wallet.getItemStack((short) 0);
        var lines = List.of(LOT.withQuantity(4), second);
        var prices = List.of(PRICE.withQuantity(6), iron);
        test.expect(lines.equals(ShoppingListUse.read(paper)) && prices.equals(ShoppingListUse.totals(paper))
            && ShoppingListUse.totals(ShoppingListUse.write(paper, List.of())).isEmpty(),
            "three offers from two counters add up by exact goods and currency · " + copied);
        var offered = StockMarket.at(world, x - 5, y, z);
        int quote = offered.quote();
        act(-5, samples, (short) 1, owner, "Finish");
        test.expect("Bronze".equals(offered.cloth()) && quote == offered.quote(), "changing the finish preserves an outstanding quote");
        wallet.removeItemStackFromSlot((short) 2, false);
        test.expect(act(-4, wallet, (short) 0, BUYER, "Buy").startsWith("Need ") && desk().contents().isEmpty()
            && prices.getFirst().equals(wallet.getItemStack((short) 1)), "one missing currency cancels all charges");
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var motion = store.getComponent(actor, MovementStatesComponent.getComponentType());
        var previous = motion.getMovementStates();
        var active = bar.getActiveSlot();
        var items = bar.getInventory();
        var saved = new ItemStack[3];
        for (short i = 0; i < 3; i++) saved[i] = items.getItemStack(i);
        items.setItemStackForSlot((short) 0, paper, false);
        items.setItemStackForSlot((short) 1, prices.getFirst(), false);
        items.setItemStackForSlot((short) 2, iron, false);
        bar.setActiveSlot((byte) 0, actor, store);
        var crouched = new MovementStates();
        crouched.crouching = true;
        motion.setMovementStates(crouched);
        visitor.stand(x - 1.5, y, z - 1.5);
        var keeper = new StockKeeperTests(test, world, x - 2, y, z);
        test.expect(keeper.useBurner(actor), "a burner recognises the shopper’s held basket");
        keeper.useBurner(actor);
        test.later(5, () -> {
            test.expect(desk().contents().equals(prices) && vault.contents().isEmpty()
                && ShoppingListUse.read(items.getItemStack((short) 0)).isEmpty() && ItemStack.isEmpty(items.getItemStack((short) 1))
                && ItemStack.isEmpty(items.getItemStack((short) 2)) && !visitor.hasPage(),
                "one checkout debits both currencies, empties the list and keeps the warehouse private");
            for (short i = 0; i < 3; i++) {
                if (ItemStack.isEmpty(saved[i])) items.removeItemStackFromSlot(i, false);
                else items.setItemStackForSlot(i, saved[i], false);
            }
            bar.setActiveSlot(active, actor, store);
            motion.setMovementStates(previous);
        });
        test.later(32, () -> {
            var shipment = ItemLookup.find(world, x, y, z, null).extract(1, Parcel::box, false);
            test.expect(DESTINATION.equals(Parcel.destination(shipment)) && lines.equals(Parcel.contents(shipment))
                && Freight.at(world, x, y, z).contents().isEmpty(), "the keeper ships one complete, addressed basket");
            desk().collect(world, x - 3, y, z, owner, wallet, (short) 2);
            var cloth = new MarketClothTests(test, world, x - 5, y, z);
            var old = StockMarket.at(world, x - 5, y, z);
            cloth.replace(visitor, cloth.lift(), false);
            var returned = StockMarket.at(world, x - 5, y, z);
            test.expect(returned != null && returned.shipping() && returned.locked() && !returned.enabled()
                && returned.editable(owner) && !returned.editable(BUYER) && DESTINATION.equals(returned.destination())
                && old.sample().equals(returned.sample()) && old.price().equals(returned.price())
                && java.util.Objects.equals(old.stockGroup(), returned.stockGroup()) && returned.network() == old.network(),
                "replacing the cloth keeps its private register, address and price without reopening the shop");
            for (int dx : new int[] {-2, -4, -5}) Blocks.place(world, x + dx, y, z, "air", RotationTuple.NONE);
            then.run();
        });
    }
}
