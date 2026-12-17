package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** Rebuild every sale and every debit from live counters. No goods, totals or addresses on paper are trusted. */
final class MarketBasket {
    private static final String OFFERS = "KineticBasketOffers";
    private static final String PRICES = "KineticBasketPrices";
    private static final int HEADER = 4, LIMIT = 64;
    private final World world;
    private final Freight desk;
    private final List<MarketOrder.Sale> sales = new ArrayList<>();
    private final Map<ItemStack, Integer> goods = new LinkedHashMap<>(), costs = new LinkedHashMap<>();
    private String address = "";

    private MarketBasket(World world, Freight desk) {
        this.world = world;
        this.desk = desk;
    }

    static boolean present(@Nullable ItemStack sheet) {
        if (!ShoppingListUse.paper(sheet)) return false;
        try {
            var rows = sheet.getFromMetadataOrNull(OFFERS, Codec.STRING_ARRAY);
            return rows != null && rows.length > 0;
        } catch (RuntimeException damaged) {
            return true;
        }
    }

    static ItemStack clear(ItemStack sheet) {
        return present(sheet) ? sheet.withMetadata(OFFERS, Codec.STRING_ARRAY, new String[0])
            .withMetadata(PRICES, ShoppingListUse.LINES, new ItemStack[0]) : sheet;
    }

    static List<ItemStack> prices(@Nullable ItemStack sheet) {
        if (!present(sheet)) return List.of();
        try {
            var values = sheet.getFromMetadataOrNull(PRICES, ShoppingListUse.LINES);
            if (values != null && ShoppingListUse.validOrder(List.of(values))) return List.of(values);
        } catch (RuntimeException damaged) {
            // An unreadable total can only invalidate the basket.
        }
        return List.of();
    }

    private static List<ItemStack> stacks(Map<ItemStack, Integer> counts) {
        return counts.entrySet().stream().map(e -> e.getKey().withQuantity(e.getValue())).toList();
    }

    private static void add(Map<ItemStack, Integer> counts, ItemStack line) {
        counts.merge(line.withQuantity(1), line.getQuantity(), Integer::sum);
    }

    private String[] stamp() {
        var stamp = new String[HEADER + sales.size()];
        stamp[0] = world.getWorldConfig().getUuid().toString();
        var key = desk.owner() + "/" + desk.stockGroup();
        stamp[1] = java.util.UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        stamp[2] = desk.networkLabel();
        stamp[3] = address;
        for (int i = 0; i < sales.size(); i++) {
            var row = sales.get(i);
            stamp[HEADER + i] = row.pos() + "/" + row.shop().quote();
        }
        return stamp;
    }

    private boolean append(long pos, StockMarket shop) {
        if (sales.size() >= LIMIT || !shop.shipping() || !shop.enabled() || shop.paused()
                || !ShoppingListUse.validPrice(shop.price) || shop.sample == null
                || !desk.owner().equals(shop.owner) || desk.network() != shop.network
                || !java.util.Objects.equals(desk.stockGroup(), shop.group)
                || !address.isEmpty() && !address.equals(shop.destination())) return false;
        var register = MarketOrder.register(world, pos, shop);
        if (register == null || register.paused()) return false;
        var lot = MarketOrder.offer(shop);
        if (lot.isEmpty() || !ShoppingListUse.valid(lot)) return false;
        address = shop.destination();
        sales.add(new MarketOrder.Sale(pos, shop));
        for (var item : lot) add(goods, item);
        add(costs, shop.price);
        return ShoppingListUse.validOrder(stacks(goods)) && ShoppingListUse.validOrder(stacks(costs));
    }

    private boolean read(ItemStack sheet) {
        try {
            var rows = sheet.getFromMetadataOrNull(OFFERS, Codec.STRING_ARRAY);
            if (rows == null || rows.length <= HEADER || rows.length > HEADER + LIMIT
                    || !world.getWorldConfig().getUuid().toString().equals(rows[0])) return false;
            for (int i = HEADER; i < rows.length; i++) {
                var row = rows[i];
                if (row.length() > 34) return false;
                long pos = Long.parseLong(row.substring(0, row.indexOf('/')));
                var shop = StockMarket.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                if (shop == null || !append(pos, shop)) return false;
            }
            return Arrays.equals(rows, stamp()) && stacks(goods).equals(ShoppingListUse.read(sheet))
                && stacks(costs).equals(prices(sheet));
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    static String copy(World world, long pos, StockMarket shop, ItemContainer hand, short slot, int quote) {
        var desk = MarketOrder.register(world, pos, shop);
        if (desk == null || desk.paused() || !shop.enabled()) return "Check private link and offer";
        if (quote != shop.quote) return "Offer changed · check again";
        var sheet = hand.getItemStack(slot);
        var basket = new MarketBasket(world, desk);
        if (present(sheet) ? !basket.read(sheet) : !List.of().equals(ShoppingListUse.read(sheet)))
            return "Use a blank or matching shop list";
        if (!basket.append(pos, shop)) return "Check the shop, address and list limits";
        var items = stacks(basket.goods);
        var prices = stacks(basket.costs);
        var written = ShoppingListUse.write(sheet, items);
        if (written == null) return "Cannot write this list";
        try {
            var description = Message.raw(basket.address + "\n" + ShoppingListUse.summary(items)
                + "\nTotal\n" + ShoppingListUse.summary(prices));
            written = written.withMetadata(OFFERS, Codec.STRING_ARRAY, basket.stamp())
                .withMetadata(PRICES, ShoppingListUse.LINES, prices.toArray(ItemStack[]::new))
                .withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                    new ItemDisplayMetadata(sheet.getItem().getTranslationMessage(), description));
            if (!prices.equals(prices(written)) || !Arrays.equals(basket.stamp(), written.getFromMetadataOrNull(OFFERS, Codec.STRING_ARRAY))
                    || !sheet.equals(hand.getItemStack(slot)) || !hand.replaceItemStackInSlot(slot, sheet, written).succeeded())
                return "Cannot update this list";
        } catch (RuntimeException invalid) {
            return "Cannot update this list";
        }
        return basket.sales.size() + " offers · " + basket.address;
    }

    static String checkout(World world, long pos, Freight desk, ItemContainer hand, short slot) {
        if (desk.kind() != Freight.LINK || !desk.locked() || desk.paused() || desk.reserving
                || FreightSystem.at(world, pos) != desk) return "Check the private register";
        var basket = new MarketBasket(world, desk);
        var sheet = hand.getItemStack(slot);
        if (!present(sheet) || !basket.read(sheet)) return "Check list, live offers and network";
        var blank = ShoppingListUse.write(sheet, List.of());
        if (blank == null) return "Cannot clear the list";
        var result = MarketOrder.pay(world, pos, desk, basket.address, basket.sales, stacks(basket.goods),
            stacks(basket.costs), hand, slot);
        if (result.paid() && sheet.equals(hand.getItemStack(slot))) hand.replaceItemStackInSlot(slot, sheet, blank);
        return result.message();
    }
}
