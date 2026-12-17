package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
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

    void use(Runnable then) {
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
            Blocks.place(world, x - 4, y, z, "air", RotationTuple.NONE);
            then.run();
        });
    }
}
