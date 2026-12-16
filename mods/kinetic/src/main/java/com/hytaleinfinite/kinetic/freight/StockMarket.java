package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

/** A gauge, shop counter or parcel gate. Samples, lists and receipts never count as cargo. */
public final class StockMarket implements Component<ChunkStore> {
    public static final int GAUGE = 0;
    public static final int TABLE = 1;
    public static final int FILTER = 2;
    public static final int MAX_TARGET = 4096;
    static final int AUTO = 0;
    static final int PULSE = 1;
    static final int MANUAL = 2;
    static final int DRAWER = 9;
    static final String ID = "KineticStockMarket";
    static ComponentType<ChunkStore, StockMarket> type;

    public static final BuilderCodec<StockMarket> CODEC = BuilderCodec.builder(StockMarket.class, StockMarket::new)
        .documentation("An automatic restocker, sale table or address filter.")
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (m, v) -> m.kind = Math.clamp(v, GAUGE, FILTER), m -> m.kind)
        .documentation("Gauge, table or filter.").add()
        .append(new KeyedCodec<>("Owner", Codec.STRING),
            (m, v) -> m.owner = v.isEmpty() ? null : UUID.fromString(v),
            m -> m.owner == null ? "" : m.owner.toString())
        .documentation("The player who first configured the station.").add()
        .append(new KeyedCodec<>("Network", Codec.INTEGER), (m, v) -> m.network = Math.clamp(v, 1, Parcel.ADDRESSES), m -> m.network)
        .documentation("Source stock network.").add()
        .append(new KeyedCodec<>("Address", Codec.INTEGER), (m, v) -> m.address = Math.clamp(v, 1, Parcel.ADDRESSES), m -> m.address)
        .documentation("Delivery or filter address.").add()
        .append(new KeyedCodec<>("Target", Codec.INTEGER), (m, v) -> m.target = Math.clamp(v, 1, MAX_TARGET), m -> m.target)
        .documentation("Number of matching items to maintain.").add()
        .append(new KeyedCodec<>("Mode", Codec.INTEGER), (m, v) -> m.mode = Math.clamp(v, AUTO, MANUAL), m -> m.mode)
        .documentation("Gauge signal mode or filter polarity.").add()
        .append(new KeyedCodec<>("Switched", Codec.BOOLEAN), (m, v) -> m.switched = v, m -> m.switched)
        .documentation("Toggle from initial state. Only filters start enabled.").add()
        .append(new KeyedCodec<>("Powered", Codec.BOOLEAN), (m, v) -> m.powered = v, m -> m.powered)
        .documentation("Last signal level for edge detection after reload.").add()
        .append(new KeyedCodec<>("Pulse", Codec.BOOLEAN), (m, v) -> m.pulse = v, m -> m.pulse)
        .documentation("One pending signal request.").add()
        .append(new KeyedCodec<>("Sample", ItemStack.CODEC), (m, v) -> m.sample = ItemStack.isEmpty(v) ? null : v, m -> m.sample)
        .documentation("Exact product variant to order or sell.").add()
        .append(new KeyedCodec<>("Price", ItemStack.CODEC), (m, v) -> m.price = ItemStack.isEmpty(v) ? null : v, m -> m.price)
        .documentation("Exact cost of the displayed lot.").add()
        .append(new KeyedCodec<>("List", ShoppingListUse.LINES), (m, v) -> restore(m.lines, v),
            m -> m.lines.toArray(ItemStack[]::new))
        .documentation("Up to nine requested variants.").add()
        .append(new KeyedCodec<>("Bundle", Codec.BOOLEAN), (m, v) -> m.bundle = v, m -> m.bundle)
        .documentation("Sell the entire displayed shopping list for one stated price.").add()
        .append(new KeyedCodec<>("Cargo", new ArrayCodec<>(ItemStack.CODEC, n -> {
            // A cancelled purchase may need to hold a refused return alongside existing payments.
            if (n > DRAWER + Parcel.SLOTS) throw new IllegalArgumentException("Table drawer overflow");
            return new ItemStack[n];
        })), (m, v) -> restore(m.cargo, v),
            m -> m.cargo.toArray(ItemStack[]::new))
        .documentation("Payments or the parcel held at a filter.").add()
        .append(new KeyedCodec<>("Order", Codec.STRING),
            (m, v) -> m.order = v.isEmpty() ? null : UUID.fromString(v),
            m -> m.order == null ? "" : m.order.toString())
        .documentation("Identifier of the single outstanding top-up.").add()
        .append(new KeyedCodec<>("Pending", Codec.INTEGER), (m, v) -> m.pending = Math.clamp(v, 0, Parcel.LIMIT), m -> m.pending)
        .documentation("Number still awaiting delivery, including partial loads.").add()
        .append(new KeyedCodec<>("Receipt", Codec.STRING), (m, v) -> m.receipt = v, m -> m.receipt)
        .documentation("Last completed transaction.").add()
        .append(new KeyedCodec<>("Sales", Codec.INTEGER), (m, v) -> m.sales = Math.max(0, v), m -> m.sales)
        .documentation("Number of successful exchanges.").add()
        .append(new KeyedCodec<>("Quote", Codec.INTEGER), (m, v) -> m.quote = v, m -> m.quote)
        .documentation("Offer revision shown to a buyer.").add()
        .append(new KeyedCodec<>("Activity", Codec.INTEGER), (m, v) -> m.activity = Math.clamp(v, 0, Freight.STROKE),
            m -> m.activity)
        .documentation("Ticks left in the current stroke.").add()
        .build();

    private int kind;
    @Nullable UUID owner;
    int network = 1;
    int address = 1;
    int target = Parcel.LIMIT;
    int mode;
    boolean switched;
    boolean bundle;
    boolean powered;
    boolean pulse;
    @Nullable ItemStack sample;
    @Nullable ItemStack price;
    final List<ItemStack> lines = new ArrayList<>();
    final List<ItemStack> cargo = new ArrayList<>();
    @Nullable UUID order;
    int pending;
    String receipt = "";
    int sales;
    int quote;
    int activity;

    // Local measurements are refreshed only while loaded.
    int current;
    int retry;
    String blocked = "";

    private static void restore(List<ItemStack> into, ItemStack[] saved) {
        into.clear();
        for (ItemStack stack : saved) {
            if (!ItemStack.isEmpty(stack)) into.add(stack);
        }
    }

    @Nullable
    public static StockMarket at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public int kind() { return kind; }
    public int network() { return network; }
    public int address() { return address; }
    public int target() { return target; }
    public int current() { return kind == FILTER ? cargo.size() : current; }
    public int pending() { return pending; }
    public int activity() { return activity; }
    public int sales() { return sales; }
    public boolean bundle() { return kind == TABLE && bundle; }
    public int quote() { return quote; }
    public boolean powered() { return powered; }
    public boolean enabled() { return kind == FILTER ? !switched : switched; }
    public boolean editable(UUID player) { return player != null && (owner == null || owner.equals(player)); }
    @Nullable public ItemStack sample() { return sample; }
    @Nullable public ItemStack price() { return price; }
    public String receipt() { return receipt; }
    public List<ItemStack> list() { return List.copyOf(lines); }
    public List<ItemStack> contents() { return List.copyOf(cargo); }

    public String mode() {
        if (kind == FILTER) return mode == 0 ? "Allow" : "Deny";
        if (kind == TABLE) return enabled() ? (bundle ? "Bundle" : "Open") : "Closed";
        return mode == AUTO ? "Auto" : mode == PULSE ? "Pulse" : "Manual";
    }

    boolean paused() {
        return powered && (kind != GAUGE || mode != PULSE);
    }

    boolean satisfied() {
        return switch (kind) {
            case GAUGE -> sample != null && current >= target;
            case TABLE -> enabled() && sample != null && current >= (bundle ? 1 : sample.getQuantity())
                && cargo.size() < DRAWER;
            default -> !cargo.isEmpty();
        };
    }

    public String status() {
        if (paused()) return "Signal pause";
        if (activity > 0) return "Active";
        if (kind == TABLE && !enabled()) return "Closed";
        if (kind == TABLE && cargo.size() >= DRAWER) return "Collect payments";
        if (!blocked.isEmpty()) return blocked;
        if (kind == GAUGE && pending > 0) return "Awaiting delivery";
        if (kind == GAUGE && sample == null) return "Choose an item";
        if (!enabled()) return "Off";
        if (kind == FILTER) return cargo.isEmpty() ? "Ready" : "Parcel held";
        if (kind == TABLE) return satisfied() ? "Open" : "Sold out";
        return satisfied() ? "Target reached" : mode == PULSE ? "Awaiting pulse" : "Below target";
    }

    void start(String message) {
        receipt = message;
        blocked = "";
        activity = Freight.STROKE;
        retry = 0;
    }

    boolean received(UUID ticket, ItemStack goods, int accepted) {
        if (kind != GAUGE || pending <= 0 || !ticket.equals(order) || sample == null
            || !StockNetwork.matches(sample, goods) || accepted <= 0) return false;
        pending = Math.max(0, pending - accepted);
        if (pending == 0) order = null;
        retry = 0;
        blocked = "";
        receipt = pending == 0 ? "Delivered · address " + address : "Delivered part · " + pending + " due";
        return true;
    }

    /** Called on the world thread with the real player inventory and the revision last shown to that player. */
    public String act(World world, int x, int y, int z, ItemContainer hand, short slot, UUID player,
                      String action, int shownQuote) {
        if (at(world, x, y, z) != this || player == null || hand == null || slot < 0 || slot >= hand.getCapacity()
            || action == null) return "Station unavailable";
        return MarketControls.apply(world, BlockPos.pack(x, y, z), this, hand, slot, player, action, shownQuote);
    }

    @Override
    public StockMarket clone() {
        var m = new StockMarket();
        m.kind = kind;
        m.owner = owner;
        m.network = network;
        m.address = address;
        m.target = target;
        m.mode = mode;
        m.switched = switched;
        m.bundle = bundle;
        m.powered = powered;
        m.pulse = pulse;
        m.sample = sample;
        m.price = price;
        m.lines.addAll(lines);
        m.cargo.addAll(cargo);
        m.order = order;
        m.pending = pending;
        m.receipt = receipt;
        m.sales = sales;
        m.quote = quote;
        m.activity = activity;
        m.current = current;
        m.retry = retry;
        m.blocked = blocked;
        return m;
    }
}
