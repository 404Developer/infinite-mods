package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.List;

/** On a single world tick, exchange exact inventory payments for real stock. */
final class TradeCounter {
    private TradeCounter() {}

    static String buy(World world, long pos, StockMarket shop, ItemContainer hand, short slot, int quote) {
        if (quote != shop.quote) return "Offer changed · check again";
        if (!shop.enabled() || shop.sample == null || shop.price == null || shop.paused()) return "Table closed";
        if (!Parcel.packable(shop.sample) || !ShoppingListUse.validPrice(shop.price)) return "Check the offer";
        if (!shop.paymentFits()) return "Payment drawer full";
        var lines = shop.bundle() ? shop.list() : List.of(shop.sample);
        if (lines.isEmpty() || !ShoppingListUse.valid(lines)) return "Check the list";
        ItemStack selected = hand.getItemStack(slot);
        if (ShoppingListUse.paper(selected)) {
            if (!lines.equals(ShoppingListUse.read(selected))) return "List differs from this offer";
            if (!shop.price.equals(ShoppingListUse.cost(selected))) return "Price changed · copy the offer";
        }
        var debits = payment(shop.price, hand, slot);
        if (debits.isEmpty()) return "Need " + Format.items(shop.price);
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

        // Exchange the first slot for the purchase only after all other payment slots have settled.
        var first = debits.getFirst();
        int change = first.before.getQuantity() - first.amount;
        short empty = -1;
        if (change > 0) {
            empty = changeSlot(hand, first, change);
            if (empty < 0 || Containers.move(hand, first.slot, hand, empty, change) != change) {
                return "Free a slot for change";
            }
        }
        var payment = first.before.withQuantity(first.amount);
        var taken = new ArrayList<ItemStack>();
        boolean complete = withdraw(stock, lines, taken);
        ItemStack goods = !complete ? null : shop.bundle() ? Parcel.seal(taken, shop.destination()) : taken.getFirst();
        var escrow = new SimpleItemContainer((short) debits.size());
        if (goods == null || !charge(hand, debits, escrow, 1)
                || !payment.equals(hand.getItemStack(first.slot))
                || !hand.replaceItemStackInSlot(first.slot, payment, goods).succeeded()) {
            refund(world, pos, hand, debits, escrow, 1);
            // A port that changed between the preflight and the withdrawal may reject a return.
            // Save every refused remainder in the owner's drawer, including across a restart.
            for (ItemStack lot : taken) {
                int returned = stock.canInsert() ? StockTransfer.insert(stock, lot, false) : 0;
                if (returned < lot.getQuantity()) shop.cargo.add(lot.withQuantity(lot.getQuantity() - returned));
            }
            if (empty >= 0 && payment.equals(hand.getItemStack(first.slot))) Containers.move(hand, empty, hand, first.slot, change);
            shop.retry = 0;
            FreightSystem.changed(world, pos);
            return "Trade cancelled";
        }
        // A price can exceed one physical stack. All paid units are the same exact variant.
        int stack = payment.getItem().getMaxStack();
        int paid = payment.getQuantity() + Containers.stacks(escrow).stream().mapToInt(ItemStack::getQuantity).sum();
        for (int left = paid; left > 0; left -= stack) shop.cargo.add(payment.withQuantity(Math.min(stack, left)));
        shop.current = shop.bundle() ? available - 1 : StockNetwork.count(stock, shop.sample);
        if (shop.sales < Integer.MAX_VALUE) shop.sales++;
        int held = taken.stream().mapToInt(ItemStack::getQuantity).sum();
        shop.start("Sale " + shop.sales + " · " + held + " for " + paid);
        FreightSystem.changed(world, pos);
        FreightSystem.sound(world, pos, "Sale");
        return shop.receipt;
    }

    private static boolean withdraw(ItemPort stock, List<ItemStack> lines, List<ItemStack> taken) {
        for (ItemStack line : lines) {
            int left = line.getQuantity();
            while (left > 0) {
                ItemStack part = StockTransfer.extract(stock, left, stack -> StockNetwork.matches(line, stack), false);
                if (ItemStack.isEmpty(part)) return false;
                Parcel.combine(taken, part);
                if (!StockNetwork.matches(line, part) || part.getQuantity() > left) return false;
                left -= part.getQuantity();
            }
        }
        return lines.equals(taken);
    }

    record Debit(short slot, ItemStack before, int amount) {}

    /** Prefer a selected matching stack, then exact payments and small stacks that free space. */
    static List<Debit> payment(ItemStack price, ItemContainer hand, short selected) {
        var candidates = new ArrayList<Debit>();
        int total = price.getQuantity();
        for (short i = 0; i < hand.getCapacity(); i++) {
            var held = hand.getItemStack(i);
            if (StockNetwork.matches(price, held)) candidates.add(new Debit(i, held, held.getQuantity()));
        }
        candidates.sort(java.util.Comparator.comparingInt(d -> d.amount > total ? 3 :
            d.slot == selected ? 0 : d.amount == total ? 1 : 2));
        int left = total;
        var parts = new ArrayList<Debit>();
        for (var d : candidates) {
            int n = Math.min(left, d.amount);
            parts.add(new Debit(d.slot, d.before, n));
            left -= n;
            if (left == 0) return parts;
        }
        return List.of();
    }

    private static short changeSlot(ItemContainer hand, Debit source, int change) {
        short empty = -1;
        for (short i = 0; i < hand.getCapacity(); i++) {
            if (i == source.slot) continue;
            var held = hand.getItemStack(i);
            if (ItemStack.isEmpty(held)) {
                if (empty < 0) empty = i;
            } else if (StockNetwork.matches(source.before, held)
                    && held.getQuantity() + change <= held.getItem().getMaxStack()) return i;
        }
        return empty;
    }

    static boolean charge(ItemContainer hand, List<Debit> debits, ItemContainer escrow, int first) {
        for (short i = (short) first; i < debits.size(); i++) {
            var d = debits.get(i);
            if (!d.before.equals(hand.getItemStack(d.slot))
                || Containers.move(hand, d.slot, escrow, i, d.amount) != d.amount) return false;
        }
        return true;
    }

    static void refund(World world, long pos, ItemContainer hand, List<Debit> debits, ItemContainer escrow, int first) {
        for (short i = (short) first; i < debits.size(); i++) {
            var d = debits.get(i);
            if (ItemStack.isEmpty(escrow.getItemStack(i))) continue;
            Containers.move(escrow, i, hand, d.slot, d.amount);
            // A slot filter may refuse even a return. Keep every real unit on the buyer's side of the sale.
            if (!ItemStack.isEmpty(escrow.getItemStack(i))) {
                Containers.move(escrow, i, ContainerPort.of(hand), d.amount);
                var left = escrow.getItemStack(i);
                if (!ItemStack.isEmpty(left)) {
                    DroppedItems.drop(world, BlockPos.x(pos) + .5, BlockPos.y(pos) + 1, BlockPos.z(pos) + .5, left);
                }
            }
        }
    }

    static String collect(World world, long pos, List<ItemStack> drawer, ItemContainer hand, short slot) {
        if (drawer.isEmpty()) return "Drawer empty";
        var inventory = ContainerPort.of(hand);
        int total = 0;
        for (int i = 0; i < drawer.size();) {
            var stack = drawer.get(i);
            int moved = 0;
            if (ItemStack.isEmpty(hand.getItemStack(slot))) {
                var result = hand.addItemStackToSlot(slot, stack, true, true);
                if (result.succeeded()) moved = stack.getQuantity() -
                    (ItemStack.isEmpty(result.getRemainder()) ? 0 : result.getRemainder().getQuantity());
            }
            if (moved == 0) moved = inventory.insert(stack, false);
            total += moved;
            if (moved == stack.getQuantity()) drawer.remove(i);
            else {
                if (moved > 0) drawer.set(i, stack.withQuantity(stack.getQuantity() - moved));
                i++;
            }
        }
        if (total == 0) return "No room";
        FreightSystem.changed(world, pos);
        FreightSystem.sound(world, pos, "Shift");
        return "Collected " + total + " · " + drawer.size() + " stacks left";
    }
}
