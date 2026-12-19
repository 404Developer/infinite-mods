package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.freight.StockMarket.*;

/** A menu sends an action and a slot number only. Re-read its contents at the time of every click. */
final class MarketControls {
    private MarketControls() {}

    static String apply(World world, long pos, StockMarket m, ItemContainer hand, short slot, UUID player,
                        String action, int quote) {
        if (m.kind() == TABLE && "Buy".equals(action)) {
            return m.shipping() ? MarketOrder.buy(world, pos, m, hand, slot, quote)
                : TradeCounter.buy(world, pos, m, hand, slot, quote);
        }
        ItemStack held = hand.getItemStack(slot);
        if (m.kind() != FILTER && "Copy".equals(action)) {
            if (!ShoppingListUse.paper(held)) return "Select a shopping list";
            if (m.shipping()) return MarketBasket.copy(world, pos, m, hand, slot, quote);
            if (MarketBasket.present(held)) return "Use a blank or matching shop list";
            List<ItemStack> lines = m.lines;
            if (lines.isEmpty() && m.kind() == TABLE && m.sample != null) lines = List.of(m.sample);
            if (lines.isEmpty()) return "Add items first";
            ItemStack cost = m.kind() == TABLE && (m.lines.isEmpty() || m.bundle()) ? m.price : null;
            ItemStack written = ShoppingListUse.write(held, lines, cost);
            if (written == null || !hand.replaceItemStackInSlot(slot, held, written).succeeded()) {
                return "Cannot write this list";
            }
            return "Copied " + lines.size() + " to list";
        }
        if (!m.editable(player)) return "Owner controls only";
        if (m.kind() == TABLE && "Collect".equals(action)) {
            return TradeCounter.collect(world, pos, m.cargo, hand, slot);
        }
        if (m.kind() == GAUGE && ("Order".equals(action) || "Request".equals(action))) {
            if (m.owner == null) return "Set up the gauge first";
            if (m.paused()) return "Signal pause";
            if (m.pending > 0 && (m.scope != STORE || "Order".equals(action) || m.pending >= m.target - m.current))
                return "Awaiting delivery";
            if (m.activity > 0) return "Busy";
            return StockMarketSystem.request(world, pos, m, "Order".equals(action));
        }

        int delta = switch (action) {
            case "PrevAddress", "PrevNetwork", "Lower", "Less", "PrevMode" -> -1;
            default -> 1;
        };
        String result;
        switch (action) {
            case "Sample", "Price" -> {
                boolean price = "Price".equals(action);
                if (m.kind() == FILTER || price && m.kind() != TABLE) return "Unavailable";
                if (m.pending > 0) return "Awaiting delivery";
                if (!sample(held)) return "Select a loose item";
                int limit = price ? MAX_PRICE : Parcel.LIMIT;
                if (m.kind() == TABLE && held.getQuantity() > limit) return "Choose up to " + limit + " per lot";
                ItemStack template = held.withQuantity(Math.min(held.getQuantity(), limit));
                if (price) m.price = template;
                else {
                    m.sample = template;
                    m.bundle = false;
                }
                if (m.kind() == TABLE) m.switched = false;
                m.current = 0;
                result = price ? "Price set" : "Product set";
            }
            case "PriceUp", "PriceDown" -> {
                if (m.kind() != TABLE || m.price == null) return "Set a price first";
                int amount = Math.clamp(m.price.getQuantity() + (action.equals("PriceUp") ? 1 : -1), 1, MAX_PRICE);
                m.price = m.price.withQuantity(amount);
                m.switched = false;
                result = "Price " + amount + " · Reopen to sell";
            }
            case "Finish" -> {
                String colour = MarketCloth.swatch(held);
                if (m.kind() != TABLE || m.cloth.isEmpty() || colour.isEmpty()) return "Choose wool or a metal plate";
                m.cloth = colour;
                result = "Finish · " + colour.replace('_', ' ');
            }
            case "Ship" -> {
                if (m.kind() != TABLE) return "Unavailable";
                boolean wasShipping = m.shipping();
                result = MarketOrder.connect(world, pos, m, player, held);
                if (wasShipping == m.shipping()) return result;
            }
            case "Outlet" -> {
                if (m.shipping()) return "Collect at the Stock Link";
                if (m.kind() != TABLE) return "Unavailable";
                m.outlet = !m.outlet;
                result = m.outlet ? "Payments available underneath" : "Payment outlet closed";
            }
            case "Lower", "Higher", "Less", "More" -> {
                if (m.kind() != GAUGE) return "Unavailable";
                int step = "Less".equals(action) || "More".equals(action) ? 16 : 1;
                m.target = Math.clamp(m.target + delta * step, 1, MAX_TARGET);
                result = "Target " + m.target;
            }
            case "AccessNetwork" -> {
                if (m.kind() != GAUGE) return "Unavailable";
                if (!m.controlsAccess(player)) return "Owner controls only";
                if (m.pending > 0) return "Awaiting delivery";
                m.locked = !m.locked;
                m.current = 0;
                m.switched = m.pulse = false;
                result = m.locked ? "Private · Use your locked links" : "Public · Shared network";
            }
            case "NextNetwork", "PrevNetwork" -> {
                if (m.kind() != GAUGE) return "Unavailable";
                if (m.pending > 0) return "Awaiting delivery";
                m.network = Freight.cycle(m.network, delta);
                result = "Network " + m.networkLabel();
            }
            case "NextAddress", "PrevAddress" -> {
                if (m.kind() == TABLE) return "Unavailable";
                if (m.pending > 0 || !m.cargo.isEmpty()) return "Finish the delivery first";
                String address = !ItemStack.isEmpty(held) && Parcel.TAG.equals(held.getItemId())
                    ? Parcel.destination(held) : Integer.toString(Freight.cycle(m.address(), delta));
                if (address.isEmpty()) return "Use a valid tag";
                m.address(address);
                result = "Address " + m.destination();
            }
            case "Mode", "PrevMode" -> {
                if (m.kind() == TABLE) return "Unavailable";
                if (!m.cargo.isEmpty()) return "Finish the delivery first";
                m.mode = Math.floorMod(m.mode + delta, m.kind() == GAUGE ? 3 : 2);
                m.pulse = false;
                result = m.mode();
            }
            case "Enable" -> {
                if (!m.enabled() && m.kind() == TABLE && (m.sample == null || m.price == null)) {
                    return "Set offer and price";
                }
                if (!m.enabled() && m.kind() == GAUGE && m.sample == null) return "Set a product";
                m.switched = !m.switched;
                m.restockTicks = 0;
                m.pulse = false;
                result = m.kind() == TABLE ? m.mode() : m.enabled() ? "Enabled" : "Off";
            }
            case "Suggest" -> {
                if (m.kind() != GAUGE || m.pending > 0) return "Finish the delivery first";
                String address = AddressBook.suggest(world, pos, player);
                if (address.isBlank()) return "No receiving station nearby";
                m.address(address);
                result = "Suggested · " + address;
            }
            case "Stamp" -> {
                if (m.kind() != GAUGE || m.scope != RECIPE) return "Select Recipe first";
                if (m.pending > 0) return "Awaiting delivery";
                m.stamp = !m.stamp;
                result = m.stamp ? "Send matching 3x3 layouts" : "Send ingredients without layout";
            }
            case "Scope" -> {
                if (m.kind() != GAUGE) return "Unavailable";
                if (m.pending > 0) return "Awaiting delivery";
                m.scope = (m.scope + 1) % 3;
                m.switched = m.pulse = false;
                m.current = 0;
                result = switch (m.scope) {
                    case NETWORK -> "Watch all linked stock";
                    case RECIPE -> "Order ingredients when the product runs low";
                    default -> "Restock the rear inventory";
                };
            }
            case "Expiry" -> {
                if (m.kind() != GAUGE || m.pending > 0) return "Finish the delivery first";
                m.timeout = m.timeout >= MAX_TIMEOUT ? 0 : m.timeout < 60 ? m.timeout + 30 : m.timeout + 60;
                result = m.timeout == 0 ? "Wait indefinitely" : "Retry missing deliveries after " + m.timeout();
            }
            case "Reset" -> {
                if (m.kind() != GAUGE || m.pending == 0) return "Nothing pending";
                m.clearOrder("Tracking cleared");
                result = "Old orders may arrive";
            }
            case "Add" -> {
                if (m.kind() == FILTER) return "Unavailable";
                if (!sample(held)) return "Select a loose item";
                if (held.getQuantity() > Parcel.LIMIT) return "Choose up to 64 per line";
                int index = -1;
                for (int i = 0; i < m.lines.size(); i++) {
                    if (StockNetwork.matches(m.lines.get(i), held)) index = i;
                }
                if (index == -1 && m.lines.size() >= Parcel.SLOTS) return "List full";
                if (index == -1) m.lines.add(held);
                else m.lines.set(index, held);
                if (m.bundle()) {
                    m.switched = false;
                    m.sample = m.lines.getFirst();
                }
                result = index == -1 ? "Added to list" : "Quantity updated";
            }
            case "Clear" -> {
                if (m.kind() == FILTER || m.lines.isEmpty()) return "List empty";
                m.lines.clear();
                m.routes.clear();
                if (m.bundle()) {
                    m.sample = null;
                    m.bundle = false;
                    m.switched = false;
                }
                result = "List cleared";
            }
            case "Read" -> {
                if (m.kind() == FILTER) return "Unavailable";
                List<ItemStack> lines = ShoppingListUse.read(held);
                if (lines == null || lines.isEmpty()) return "Select a written list";
                if (m.kind() == TABLE && !ShoppingListUse.valid(lines)) return "One stack per sale line";
                m.lines.clear();
                m.routes.clear();
                m.lines.addAll(lines);
                if (m.kind() == TABLE) {
                    m.bundle = true;
                    m.sample = lines.getFirst();
                    m.price = null;
                    m.switched = false;
                    result = "Bundle loaded · Set its total price";
                } else {
                    result = "Loaded " + lines.size() + " lines";
                }
            }
            default -> { return "Unavailable"; }
        }
        // A teammate editing a shared gauge doesn't acquire the right to lock its network.
        if (m.owner == null) m.owner = m.builder == null ? player : m.builder;
        // A new price or product must void an old quote. A finish or drawer outlet changes neither.
        if (m.kind() == TABLE && !"Finish".equals(action) && !"Outlet".equals(action)) m.quote++;
        m.retry = 0;
        m.blocked = "";
        FreightSystem.changed(world, pos);
        FreightSystem.sound(world, pos, "Shift");
        return result;
    }

    private static boolean sample(@Nullable ItemStack held) {
        return Parcel.packable(held) && !ShoppingListUse.paper(held);
    }
}
