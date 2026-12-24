package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.annotation.Nullable;

/** A public price on private stock. A purchaser can ask only for the exact offer at its posted destination. */
final class MarketOrder {
    private MarketOrder() {}

    static String connect(World world, long pos, StockMarket shop, UUID player, @Nullable ItemStack held) {
        if (!shop.cargo.isEmpty()) return "Collect the drawer first";
        if (shop.shipping()) {
            shop.scope = StockMarket.STORE;
            shop.group = null;
            shop.locked = false;
            shop.register = 0;
            shop.registerWorld = null;
            shop.switched = false;
            shop.current = 0;
            shop.address("1");
            return "Using rear stock · Reopen to sell";
        }
        if (ItemStack.isEmpty(held) || !Parcel.TAG.equals(held.getItemId()) || Parcel.destination(held).isEmpty())
            return "Select the shop’s address tag";
        for (long desk : FreightSystem.nearby(world, pos, Freight.LINK)) {
            if (FreightSystem.distanceSquared(pos, desk) > 16 * 16) break;
            var link = FreightSystem.at(world, desk);
            if (link == null || !player.equals(link.owner())) continue;
            shop.register = desk;
            shop.registerWorld = world.getWorldConfig().getUuid();
            shop.scope = StockMarket.NETWORK;
            link.unusedGroup = false;
            FreightSystem.changed(world, desk);
            shop.group = link.stockGroup();
            shop.network = link.network();
            shop.locked = true;
            shop.outlet = shop.switched = false;
            shop.current = 0;
            shop.address(Parcel.destination(held));
            return "Network " + link.networkLabel() + " · Ship to " + shop.destination();
        }
        return "Place a private link within 16 blocks";
    }

    @Nullable
    static Freight register(World world, long pos, StockMarket shop) {
        if (!shop.shipping() || shop.owner == null || !shop.locked || FreightSystem.distanceSquared(pos, shop.register) > 256
                || shop.registerWorld != null && !shop.registerWorld.equals(world.getWorldConfig().getUuid())
                || !FreightSystem.loaded(world, shop.register)) return null;
        var link = FreightSystem.at(world, shop.register);
        return link != null && link.kind() == Freight.LINK && shop.owner.equals(link.owner()) && shop.network == link.network()
            && Objects.equals(shop.group, link.stockGroup()) ? link : null;
    }

    static List<ItemStack> offer(StockMarket shop) {
        return shop.bundle() ? shop.list() : shop.sample == null ? List.of() : List.of(shop.sample);
    }

    static void measure(World world, long pos, StockMarket shop) {
        shop.current = 0;
        var desk = register(world, pos, shop);
        if (desk == null || desk.paused()) {
            shop.blocked = "Check private link";
            return;
        }
        if (!ShoppingListUse.validPrice(shop.price) || !fits(desk, List.of(shop.price))) {
            shop.blocked = "Check register";
            return;
        }
        if (shop.bundle()) {
            int sets = Integer.MAX_VALUE;
            for (var line : shop.lines)
                sets = Math.min(sets, StockNetwork.count(world, shop.register, shop.network, line) / line.getQuantity());
            shop.current = shop.lines.isEmpty() ? 0 : sets;
        } else shop.current = StockNetwork.count(world, shop.register, shop.network, shop.sample);
    }

    private static boolean fits(Freight desk, List<ItemStack> prices) {
        int slots = desk.cargo.size();
        for (var price : prices) slots += Math.ceilDiv(price.getQuantity(), price.getItem().getMaxStack());
        return slots <= StockMarket.DRAWER;
    }

    static String buy(World world, long pos, StockMarket shop, ItemContainer hand, short slot, int quote) {
        if (shop.quote != quote) return "Offer changed · check again";
        var desk = register(world, pos, shop);
        if (desk == null || desk.paused() || desk.reserving) return "Check private link";
        if (!shop.enabled() || shop.paused() || shop.sample == null || !ShoppingListUse.validPrice(shop.price)) return "Table closed";
        var lines = offer(shop);
        if (lines.isEmpty() || !ShoppingListUse.valid(lines)) return "Check the offer";
        var selected = hand.getItemStack(slot);
        if (MarketBasket.present(selected)) return MarketBasket.checkout(world, shop.register, desk, hand, slot);
        if (ShoppingListUse.paper(selected) && (!lines.equals(ShoppingListUse.read(selected))
                || !shop.price.equals(ShoppingListUse.cost(selected)))) return "Check the list and price";
        return pay(world, shop.register, desk, shop.destination(), List.of(new Sale(pos, shop)), lines,
            List.of(shop.price), hand, slot).message();
    }

    record Sale(long pos, StockMarket shop) {}

    record Payment(String message, boolean paid) {
        Payment(String problem) { this(problem, false); }
    }

    static Payment pay(World world, long register, Freight desk, String address, List<Sale> sales, List<ItemStack> lines,
                      List<ItemStack> prices, ItemContainer hand, short slot) {
        if (!fits(desk, prices)) return new Payment("Collect register payments");
        var debits = new ArrayList<TradeCounter.Debit>();
        for (var price : prices) {
            var parts = TradeCounter.payment(price, hand, slot);
            if (parts.isEmpty()) return new Payment("Need " + Format.items(price));
            debits.addAll(parts);
        }
        var escrow = new SimpleItemContainer((short) debits.size());
        desk.reserving = true;
        boolean paid = false;
        try {
            if (!TradeCounter.charge(hand, debits, escrow, 0)) return new Payment("Payment cancelled");
            var sent = StockNetwork.send(world, register, desk.network(), address, lines, null);
            if (sent.items() == 0) return new Payment(sent.problem());
            // Draw only the actual paid stacks. Coalesce split inventory slots of each exact variant.
            for (var price : prices) {
                int limit = price.getItem().getMaxStack();
                for (int n = price.getQuantity(); n > 0; n -= limit) desk.cargo.add(price.withQuantity(Math.min(limit, n)));
            }
            paid = true;
            FreightSystem.changed(world, register);
            var receipt = sent.items() + " shipped · " + address;
            for (var sale : sales) {
                var shop = sale.shop;
                if (shop.sales < Integer.MAX_VALUE) shop.sales++;
                shop.start(receipt);
                measure(world, sale.pos, shop);
                FreightSystem.changed(world, sale.pos);
            }
            FreightSystem.sound(world, sales.getFirst().pos, "Sale");
            return new Payment(receipt, true);
        } finally {
            desk.reserving = false;
            if (!paid) TradeCounter.refund(world, register, hand, debits, escrow, 0);
        }
    }
}
