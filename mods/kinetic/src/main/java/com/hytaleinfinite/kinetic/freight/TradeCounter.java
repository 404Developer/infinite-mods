package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.ArrayList;
import java.util.List;

/** On a single world tick, exchange the selected payment for a real lot taken from the shop's store. */
final class TradeCounter {
    private TradeCounter() {}

    static String buy(World world, long pos, StockMarket shop, ItemContainer hand, short slot, int quote) {
        if (quote != shop.quote) return "Offer changed · check again";
        if (!shop.enabled() || shop.sample == null || shop.price == null || shop.paused()) return "Table closed";
        if (shop.cargo.size() >= StockMarket.DRAWER) return "Payment drawer full";
        if (!Parcel.packable(shop.sample) || !Parcel.packable(shop.price)) return "Check the offer";
        var lines = shop.bundle() ? shop.list() : List.of(shop.sample);
        if (lines.isEmpty() || !ShoppingListUse.valid(lines)) return "Check the list";
        ItemStack selected = hand.getItemStack(slot);
        if (ShoppingListUse.paper(selected)) {
            if (!lines.equals(ShoppingListUse.read(selected))) return "List differs from this offer";
            if (!shop.price.equals(ShoppingListUse.cost(selected))) return "Price changed · copy the offer";
            slot = paymentSlot(shop.price, hand);
        }
        ItemStack payment = slot < 0 ? null : hand.getItemStack(slot);
        if (!StockNetwork.matches(shop.price, payment) || payment.getQuantity() < shop.price.getQuantity()) {
            return "Need " + Format.items(shop.price) + " in one slot";
        }
        ItemPort stock = StockMarketSystem.rear(world, pos);
        if (stock == null || !stock.canExtract()) return "Check rear stock";
        int available = Integer.MAX_VALUE;
        for (ItemStack line : lines) {
            int count = StockNetwork.count(stock, line);
            if (count < line.getQuantity()) {
                shop.current = 0;
                return "Short " + Format.items(line.withQuantity(line.getQuantity() - count));
            }
            available = Math.min(available, count / line.getQuantity());
        }

        // Only exchange one live payment slot, after every line has cleared its stock check.
        int change = payment.getQuantity() - shop.price.getQuantity();
        short empty = -1;
        if (change > 0) {
            empty = emptySlot(hand);
            if (empty < 0 || Containers.move(hand, slot, hand, empty, change) != change) {
                return "Free a slot for change";
            }
            payment = hand.getItemStack(slot);
        }
        if (!shop.price.equals(payment)) return "Check payment";

        var taken = new ArrayList<ItemStack>();
        boolean complete = withdraw(stock, lines, taken);
        ItemStack goods = !complete ? null : shop.bundle() ? Parcel.seal(taken, shop.destination()) : taken.getFirst();
        if (goods == null || !payment.equals(hand.getItemStack(slot))
            || !hand.replaceItemStackInSlot(slot, payment, goods).succeeded()) {
            // A port that changed between the preflight and the withdrawal may reject a return.
            // Save every refused remainder in the owner's drawer, including across a restart.
            for (ItemStack lot : taken) {
                int returned = stock.canInsert() ? stock.insert(lot, false) : 0;
                if (returned < lot.getQuantity()) shop.cargo.add(lot.withQuantity(lot.getQuantity() - returned));
            }
            if (empty >= 0 && payment.equals(hand.getItemStack(slot))) Containers.move(hand, empty, hand, slot, change);
            shop.retry = 0;
            FreightSystem.changed(world, pos);
            return "Trade cancelled";
        }
        shop.cargo.add(payment);
        shop.current = shop.bundle() ? available - 1 : StockNetwork.count(stock, shop.sample);
        if (shop.sales < Integer.MAX_VALUE) shop.sales++;
        int held = taken.stream().mapToInt(ItemStack::getQuantity).sum();
        shop.start("Sale " + shop.sales + " · " + held + " for " + payment.getQuantity());
        FreightSystem.changed(world, pos);
        FreightSystem.sound(world, pos, "Sale");
        return shop.receipt;
    }

    private static boolean withdraw(ItemPort stock, List<ItemStack> lines, List<ItemStack> taken) {
        for (ItemStack line : lines) {
            int left = line.getQuantity();
            while (left > 0) {
                ItemStack part = stock.extract(left, stack -> StockNetwork.matches(line, stack), false);
                if (ItemStack.isEmpty(part)) return false;
                Parcel.combine(taken, part);
                if (!StockNetwork.matches(line, part) || part.getQuantity() > left) return false;
                left -= part.getQuantity();
            }
        }
        return lines.equals(taken);
    }

    private static short paymentSlot(ItemStack price, ItemContainer hand) {
        short larger = -1;
        for (short i = 0; i < hand.getCapacity(); i++) {
            ItemStack held = hand.getItemStack(i);
            if (price.equals(held)) return i;
            if (StockNetwork.matches(price, held) && held.getQuantity() > price.getQuantity()) larger = i;
        }
        return larger;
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
