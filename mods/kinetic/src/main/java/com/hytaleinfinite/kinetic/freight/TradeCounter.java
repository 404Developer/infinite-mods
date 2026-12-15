package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;

/** On a single world tick, exchange the selected payment for a real lot taken from the shop's store. */
final class TradeCounter {
    private TradeCounter() {}

    static String buy(World world, long pos, StockMarket shop, ItemContainer hand, short slot, int quote) {
        if (quote != shop.quote) return "Offer changed · check again";
        if (!shop.enabled() || shop.sample == null || shop.price == null || shop.paused()) return "Table closed";
        if (shop.cargo.size() >= StockMarket.DRAWER) return "Payment drawer full";
        if (!Parcel.packable(shop.sample) || !Parcel.packable(shop.price)) return "Check the offer";
        ItemStack payment = hand.getItemStack(slot);
        if (!StockNetwork.matches(shop.price, payment) || payment.getQuantity() < shop.price.getQuantity()) {
            return "Select the asking price";
        }
        ItemPort stock = StockMarketSystem.rear(world, pos);
        if (stock == null || !stock.canExtract()) return "Check rear stock";
        int lot = shop.sample.getQuantity();
        int available = StockNetwork.count(stock, shop.sample);
        shop.current = available;
        if (available < lot) return "Sold out";

        // Make exact change entirely within the buyer's inventory. The payment slot can
        // then be exchanged in one conditional replace, including on a full hotbar.
        int change = payment.getQuantity() - shop.price.getQuantity();
        if (change > 0) {
            short empty = emptySlot(hand);
            if (empty < 0 || Containers.move(hand, slot, hand, empty, change) != change) {
                return "Free a slot for change";
            }
            payment = hand.getItemStack(slot);
        }
        if (!shop.price.equals(payment)) return "Check payment";

        ItemStack goods = null;
        int held = 0;
        while (held < lot) {
            ItemStack part = stock.extract(lot - held, stack -> StockNetwork.matches(shop.sample, stack), false);
            if (ItemStack.isEmpty(part)) break;
            held += part.getQuantity();
            goods = part.withQuantity(held);
        }
        if (goods == null) return "Stock changed";
        if (held != lot || !shop.sample.equals(goods) || !payment.equals(hand.getItemStack(slot))
            || !hand.replaceItemStackInSlot(slot, payment, goods).succeeded()) {
            // A changed port may no longer take returns. Hold any short lot in the
            // drawer so the owner can recover it even after a reload or a break.
            int returned = stock.canInsert() ? stock.insert(goods, false) : 0;
            if (returned < held) shop.cargo.add(goods.withQuantity(held - returned));
            shop.retry = 0;
            FreightSystem.changed(world, pos);
            return "Trade cancelled";
        }
        shop.cargo.add(payment);
        shop.current = available - held;
        if (shop.sales < Integer.MAX_VALUE) shop.sales++;
        shop.start("Sale " + shop.sales + " · " + held + " for " + payment.getQuantity());
        FreightSystem.changed(world, pos);
        FreightSystem.sound(world, pos, "Sale");
        return shop.receipt;
    }

    private static short emptySlot(ItemContainer hand) {
        for (short slot = 0; slot < hand.getCapacity(); slot++) {
            if (ItemStack.isEmpty(hand.getItemStack(slot))) return slot;
        }
        return -1;
    }

    static String collect(World world, long pos, StockMarket shop, ItemContainer hand, short slot) {
        if (shop.cargo.isEmpty()) return "Drawer empty";
        if (!ItemStack.isEmpty(hand.getItemStack(slot))) return "Choose an empty slot";
        ItemStack stack = shop.cargo.getFirst();
        var result = hand.addItemStackToSlot(slot, stack, true, true);
        if (!result.succeeded()) return "No room";
        var left = result.getRemainder();
        if (ItemStack.isEmpty(left)) shop.cargo.removeFirst();
        else shop.cargo.set(0, left);
        FreightSystem.changed(world, pos);
        FreightSystem.sound(world, pos, "Shift");
        return "Collected · " + shop.cargo.size() + " left";
    }
}
