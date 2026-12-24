package com.hytaleinfinite.kinetic.freight;

import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.KineticText;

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
    public static final int DRAWER = 27;
    static final int MAX_PRICE = 100;
    static final int STORE = 0, NETWORK = 1, RECIPE = 2;
    static final int MAX_TIMEOUT = 31 * 60;
    static final String ID = "KineticStockMarket";
    static ComponentType<ChunkStore, StockMarket> type;

    // Use a non-recursive codec for the three inserts. Older single gauges remain slot one.
    private static BuilderCodec.Builder<StockMarket> fields() {
        return BuilderCodec.builder(StockMarket.class, StockMarket::new)
            .documentation("An automatic restocker, sale table or address filter.")
            .append(new KeyedCodec<>("Kind", Codec.INTEGER), (m, v) -> m.kind = Math.clamp(v, GAUGE, FILTER), m -> m.kind)
            .documentation("Gauge, table or filter.").add()
            .append(new KeyedCodec<>("Cloth", Codec.STRING), (m, v) -> m.cloth = MarketCloth.finish(v), m -> m.cloth)
            .documentation("Fabric or metal on a flat sale counter. Empty for a freestanding stall.").add()
            .append(new KeyedCodec<>("Owner", Codec.STRING),
                (m, v) -> m.owner = v.isEmpty() ? null : UUID.fromString(v),
                m -> m.owner == null ? "" : m.owner.toString())
            .documentation("The player who first configured the station.").add()
            .append(new KeyedCodec<>("Builder", Codec.STRING),
                (m, v) -> m.builder = v.isEmpty() ? null : UUID.fromString(v), m -> m.builder == null ? "" : m.builder.toString())
            .documentation("Builder of the stock gauge or sale counter.").add()
            .append(new KeyedCodec<>("UnusedGroup", Codec.BOOLEAN), (m, v) -> m.unusedGroup = v, m -> m.unusedGroup)
            .documentation("True until the first copy, connection or manual pairing of this installation.").add()
            .append(new KeyedCodec<>("NewStockGroup", Codec.BOOLEAN), (m, v) -> m.newGroup = v, m -> m.newGroup)
            .documentation("Allocate a separate network when a blank station enters the world.").add()
            .append(new KeyedCodec<>("StockGroup", Codec.STRING),
                (m, value) -> m.group = value.isEmpty() ? null : UUID.fromString(value),
                m -> m.group == null ? "" : m.group.toString())
            .documentation("Optional pairing shared by stations copied from the same link.").add()
            .append(new KeyedCodec<>("Network", Codec.INTEGER), (m, v) -> m.network = Math.clamp(v, 1, Parcel.ADDRESSES), m -> m.network)
            .documentation("Source stock network.").add()
            .append(new KeyedCodec<>("Address", Codec.INTEGER), (m, v) -> m.address = Math.clamp(v, 1, Parcel.ADDRESSES), m -> m.address)
            .documentation("Delivery or filter address.").add()
            .append(new KeyedCodec<>("MailName", Codec.STRING), (m, value) -> m.mailName = Parcel.clean(value), m -> m.mailName)
            .documentation("Optional text address. Empty preserves the numbered route.").add()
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
            .append(new KeyedCodec<>("PaymentOutlet", Codec.BOOLEAN), (m, v) -> m.outlet = v, m -> m.outlet)
            .documentation("Allow automation under a sale table to collect the owner's payments.").add()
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
            .documentation("Ticket in saves made before multi-shipment restocking.").add()
            .append(new KeyedCodec<>("Deliveries", new ArrayCodec<>(GaugeDelivery.CODEC, n -> {
                if (n > MAX_TARGET) throw new IllegalArgumentException("Too many outstanding shipments");
                return new GaugeDelivery[n];
            })), (m, v) -> {
                var seen = new java.util.HashSet<UUID>();
                for (var entry : v) if (entry != null && entry.id != null && entry.quantity > 0 && seen.add(entry.id)) {
                    m.deliveries.add(entry);
                }
            }, m -> m.deliveries.toArray(GaugeDelivery[]::new))
            .documentation("Independent top-ups in transit to the rear store.").add()
            .append(new KeyedCodec<>("Pending", Codec.INTEGER), (m, v) -> m.pending = Math.max(0, v), m -> m.pending)
            .documentation("Number still awaiting delivery, including partial loads.").add()
            .append(new KeyedCodec<>("PrivateNetwork", Codec.BOOLEAN), (m, v) -> m.locked = v, m -> m.locked)
            .documentation("Use only stock links bound to the gauge owner.").add()
            .append(new KeyedCodec<>("Register", Codec.LONG), (m, v) -> m.register = v, m -> m.register)
            .documentation("Private stock link used for storefront sales and payment collection.").add()
            .append(new KeyedCodec<>("RegisterWorld", Codec.UUID_STRING), (m, v) -> m.registerWorld = v, m -> m.registerWorld)
            .documentation("World containing the shop's linked register.").add()
            .append(new KeyedCodec<>("PanelId", Codec.UUID_STRING), (m, v) -> m.panelId = v, m -> m.panelId)
            .documentation("Supplier panel identity assigned on first connection.").add()
            .append(new KeyedCodec<>("Sources", new ArrayCodec<>(GaugeRoute.CODEC, n -> {
                if (n > Parcel.SLOTS) throw new IllegalArgumentException("Too many ingredient connections");
                return new GaugeRoute[n];
            })), (m, v) -> {
                for (var route : v) if (route != null && route.valid()) m.routes.add(route);
            }, m -> m.routes.isEmpty() ? null : m.routes.toArray(GaugeRoute[]::new))
            .documentation("Ingredient-specific networks for production orders.").add()
            .append(new KeyedCodec<>("Stamp", Codec.BOOLEAN), (m, v) -> m.stamp = v, m -> m.stamp)
            .documentation("Stamp known crafting layouts onto recipe shipments.").add()
            .append(new KeyedCodec<>("Scope", Codec.INTEGER), (m, v) -> m.scope = Math.clamp(v, STORE, RECIPE), m -> m.scope)
            .documentation("Rear inventory, linked network or production order.").add()
            .append(new KeyedCodec<>("Timeout", Codec.INTEGER),
                (m, v) -> m.timeout = v == 0 ? 0 : Math.clamp(v, 30, MAX_TIMEOUT), m -> m.timeout)
            .documentation("Expiry of a missing delivery in active seconds, zero to wait indefinitely.").add()
            .append(new KeyedCodec<>("Waiting", Codec.INTEGER),
                (m, v) -> m.waiting = Math.clamp(v, 0, MAX_TIMEOUT), m -> m.waiting)
            .documentation("Elapsed loaded seconds since the last receipt.").add()
            .append(new KeyedCodec<>("Observed", Codec.INTEGER),
                (m, v) -> m.observed = Math.max(-1, v), m -> m.observed)
            .documentation("Last complete stock reading while an order is outstanding.").add()
            .append(new KeyedCodec<>("Expected", Codec.INTEGER), (m, v) -> m.expected = Math.max(0, v), m -> m.expected)
            .documentation("Network stock expected after completing the current recipe.").add()
            .append(new KeyedCodec<>("Receipt", Codec.STRING), (m, v) -> m.receipt = v, m -> m.receipt)
            .documentation("Last completed transaction.").add()
            .append(new KeyedCodec<>("Sales", Codec.INTEGER), (m, v) -> m.sales = Math.max(0, v), m -> m.sales)
            .documentation("Number of successful exchanges.").add()
            .append(new KeyedCodec<>("Quote", Codec.INTEGER), (m, v) -> m.quote = v, m -> m.quote)
            .documentation("Offer revision shown to a buyer.").add()
            .append(new KeyedCodec<>("Activity", Codec.INTEGER), (m, v) -> m.activity = Math.clamp(v, 0, Freight.STROKE),
                m -> m.activity)
            .documentation("Ticks left in the current stroke.").add()
            .afterDecode(m -> {
                if (m.scope == RECIPE && m.observed < 0 && m.pending > 0 && m.expected >= m.pending) {
                    m.observed = m.expected - m.pending;
                }
                if (m.scope != STORE) return;
                if (m.order != null && m.pending > 0 && m.deliveries.isEmpty()) {
                    m.deliveries.add(new GaugeDelivery(m.order, Math.min(Parcel.LIMIT, m.pending), m.waiting));
                }
                m.order = null;
                m.updateTotals();
            });
    }

    private static final BuilderCodec<StockMarket> INSERT = fields().build();
    public static final BuilderCodec<StockMarket> CODEC = fields()
        .append(new KeyedCodec<>("ExtraPanels", new ArrayCodec<>(INSERT, n -> {
            if (n > 3) throw new IllegalArgumentException("Too many gauges");
            return new StockMarket[n];
        })), (m, v) -> {
            m.inserts.clear();
            if (m.kind == GAUGE) for (var panel : v) {
                if (panel != null && panel.kind == GAUGE && panel.cargo.isEmpty()) m.inserts.add(panel);
            }
        }, m -> m.inserts.isEmpty() ? null : m.inserts.toArray(StockMarket[]::new))
        .documentation("Additional gauges mounted on the same plate, in reading order.").add()
        .build();

    private final List<StockMarket> inserts = new ArrayList<>(0);
    private int kind;
    String cloth = "";
    @Nullable UUID owner;
    @Nullable UUID builder;
    @Nullable UUID group;
    private boolean newGroup;
    boolean unusedGroup;

    // Component templates can be cloned repeatedly. Allocate only on the live block.
    void initializeGroup() {
        if (newGroup && group == null && (kind == GAUGE)) {
            group = UUID.randomUUID();
            unusedGroup = true;
        }
        newGroup = false;
    }

    /** Compare against the as-placed form, allowing only the private, never shared network key. */
    boolean matchGroup(StockMarket actual) {
        if (newGroup) {
            if (!actual.unusedGroup || actual.group == null || actual.newGroup) return false;
            newGroup = false;
            unusedGroup = true;
            group = actual.group;
        }
        return true;
    }
    long register;
    @Nullable UUID registerWorld;
    int network = 1;
    int address = 1;
    String mailName = "";
    int target = Parcel.LIMIT;
    int mode;
    boolean outlet;
    boolean switched;
    boolean bundle;
    boolean powered;
    boolean pulse;
    @Nullable ItemStack sample;
    @Nullable ItemStack price;
    final List<ItemStack> lines = new ArrayList<>();
    final List<ItemStack> cargo = new ArrayList<>();
    @Nullable UUID order;
    final List<GaugeDelivery> deliveries = new ArrayList<>();
    int restockTicks;
    int pending;
    boolean locked;
    UUID panelId;
    final List<GaugeRoute> routes = new ArrayList<>(0);
    boolean stamp = true;
    int scope;
    int timeout = KineticSettings.current().gaugeExpirySeconds();
    int waiting;
    private int expected;
    private int observed = -1;
    private int elapsed;
    String receipt = "";
    int sales;
    int quote;
    int activity;

    // Local measurements are refreshed only while loaded.
    int current;
    int retry;
    boolean incomplete;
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

    public int panelCount() { return 1 + inserts.size(); }
    public StockMarket panel(int slot) { return slot == 0 ? this : inserts.get(slot - 1); }
    public int indexOf(StockMarket panel) {
        if (panel == this) return 0;
        int index = inserts.indexOf(panel);
        return index < 0 ? -1 : index + 1;
    }

    public StockMarket pointing(World world, org.joml.Vector3i at, @Nullable com.hytaleinfinite.api.interaction.BlockHit hit) {
        if (hit == null || inserts.isEmpty()) return this;
        var pose = Blocks.rotation(world, at.x, at.y, at.z);
        var right = Blocks.rotate(pose, -1, 0, 0);
        var up = Blocks.rotate(pose, 0, 1, 0);
        int slot = hit.x() * right.x + hit.y() * right.y + hit.z() * right.z > 0 ? 1 : 0;
        if (hit.x() * up.x + hit.y() * up.y + hit.z() * up.z < 0) slot += 2;
        return slot < panelCount() ? panel(slot) : this;
    }

    String install(ItemContainer hand, short slot, ItemStack held, UUID player) {
        if (kind != GAUGE || !editable(player)) return "Owner controls only";
        if (inserts.size() == 3) return "Four gauges already mounted";
        if (!"Kinetic_Factory_Gauge".equals(held.getItemId())
            || !hand.removeItemStackFromSlot(slot, held, 1, true, true).succeeded()) return "Hold a gauge";
        var panel = new StockMarket();
        panel.powered = powered;
        StockTuning.bind(panel, player, StockTuning.channel(held), held);
        inserts.add(panel);
        return "Mounted gauge " + panelCount() + " of 4";
    }

    public int kind() { return kind; }
    public String cloth() { return cloth; }
    public int network() { return network; }
    public String networkLabel() { return (group == null ? "" : "K") + network; }
    public int address() { return mailName.isEmpty() ? address : 0; }
    public String destination() { return mailName.isEmpty() ? Integer.toString(address) : mailName; }

    public void address(String name) {
        name = Parcel.clean(name);
        if (name.isEmpty()) return;
        int n = Parcel.number(name);
        address = Math.max(1, n);
        mailName = n == 0 ? name : "";
    }
    public int target() { return target; }
    public int current() { return kind == FILTER ? cargo.size() : current; }
    public int pending() { return pending; }
    public boolean locked() { return locked; }
    public boolean incomplete() { return kind == GAUGE && incomplete; }
    public List<GaugeRoute> routes() { return List.copyOf(routes); }
    public boolean stamped() { return stamp; }
    public boolean shipping() { return kind == TABLE && scope == NETWORK; }
    public boolean monitorsNetwork() { return scope == NETWORK; }
    public boolean ordersRecipes() { return scope == RECIPE; }
    public String scope() { return scope == STORE ? "Rear" : scope == NETWORK ? "Network" : "Recipe"; }
    public String timeout() { return timeout == 0 ? "Never" : timeout % 60 != 0 ? timeout + "s" : (timeout / 60) + "m"; }
    public int waiting() { return waiting; }
    public int shipments() { return deliveries.size(); }

    void dispatched(UUID ticket, int quantity) {
        if (deliveries.isEmpty()) restartTimer();
        deliveries.add(new GaugeDelivery(ticket, quantity, 0));
        pending += quantity;
        observed = current;
    }

    void awaitProduct(int amount) {
        pending = amount;
        observed = current;
        expected = Math.clamp((long) current + pending, 1, Integer.MAX_VALUE);
        restartTimer();
    }

    /** Only changes between complete readings count. Spending stock never undoes a delivery. */
    boolean observe() {
        if (pending == 0 || current == observed) return false;
        int gained = observed < 0 ? 0 : Math.min(pending, Math.max(0, current - observed));
        observed = current;
        if (scope == RECIPE) {
            pending -= gained;
            if (pending == 0) clearOrder("Product received");
            else {
                expected = Math.clamp((long) current + pending, 1, Integer.MAX_VALUE);
                if (gained > 0) restartTimer();
            }
        } else if (gained > 0) {
            // Goods without a return label settle the oldest outstanding quantities first.
            while (gained > 0 && !deliveries.isEmpty()) {
                var delivery = deliveries.getFirst();
                int accepted = Math.min(gained, delivery.quantity);
                gained -= accepted;
                delivery.quantity -= accepted;
                delivery.age = 0;
                if (delivery.quantity == 0) deliveries.removeFirst();
            }
            delivered();
        }
        return true;
    }

    private void updateTotals() {
        pending = waiting = 0;
        for (var delivery : deliveries) {
            pending += delivery.quantity;
            waiting = Math.max(waiting, delivery.age);
        }
        if (pending == 0) observed = -1;
    }

    void restartTimer() {
        elapsed = waiting = 0;
    }

    void clearOrder(String message) {
        order = null;
        deliveries.clear();
        pending = expected = retry = restockTicks = 0;
        observed = -1;
        restartTimer();
        receipt = message;
    }

    /** Age promises only in active, loaded time. Signal pauses and unloaded time do not count. */
    boolean age(int tps) {
        if (pending == 0 || timeout == 0 || ++elapsed < tps) return false;
        elapsed = 0;
        if (scope == STORE) {
            if (deliveries.removeIf(d -> ++d.age >= timeout)) {
                receipt = "Expired · late mail may arrive";
                restockTicks = retry = 0;
            }
            updateTotals();
        } else if (++waiting >= timeout) clearOrder("Expired · late mail may arrive");
        return true;
    }
    public int activity() { return activity; }
    public int sales() { return sales; }
    public boolean bundle() { return kind == TABLE && bundle; }
    public int quote() { return quote; }
    public boolean powered() { return powered; }
    public boolean enabled() { return kind == FILTER ? !switched : switched; }
    // Only the offer travels on the item. Payments, live orders, signal state and an open outlet stay behind.
    void writeListing(StockMarket target) {
        target.kind = TABLE;
        target.cloth = cloth;
        target.owner = owner;
        target.builder = builder;
        target.sample = sample;
        target.price = price;
        target.lines.clear();
        target.lines.addAll(lines);
        target.bundle = bundle;
        if (shipping()) {
            target.scope = NETWORK;
            target.network = network;
            target.group = group;
            target.register = register;
            target.registerWorld = registerWorld;
            target.locked = true;
            target.address = address;
            target.mailName = mailName;
        }
    }

    public boolean canDismantle() {
        return owner == null && !locked && pending == 0 && waiting == 0 && cargo.isEmpty() && inserts.isEmpty();
    }

    @Nullable public UUID stockGroup() { return group; }

    public boolean leaveGroup(UUID player) {
        if (kind != GAUGE || group == null || !controlsAccess(player) || pending > 0) return false;
        unusedGroup = false;
        group = null;
        current = retry = 0;
        switched = pulse = false;
        return true;
    }

    public boolean controlsAccess(UUID player) {
        UUID manager = builder == null ? owner : builder;
        return player != null && (manager == null || manager.equals(player));
    }

    public boolean editable(UUID player) {
        if (kind == GAUGE && !locked) return player != null;
        return controlsAccess(player) && (owner == null || owner.equals(player));
    }
    @Nullable public ItemStack sample() { return sample; }
    @Nullable public ItemStack price() { return price; }
    public String receipt() { return receipt; }
    public List<ItemStack> list() { return List.copyOf(lines); }
    public List<ItemStack> contents() {
        if (inserts.isEmpty()) return List.copyOf(cargo);
        return List.of(new ItemStack("Kinetic_Factory_Gauge", inserts.size()));
    }

    public String mode() { return mode(KineticText.DEFAULT); }

    public String mode(KineticText labels) {
        if (kind == FILTER) return labels.ui(mode == 0 ? "common.allow" : "market.deny");
        if (kind == TABLE) return labels.ui(!enabled() ? "market.closed" : bundle ? "market.asBundle" : "market.opened");
        return labels.ui(mode == AUTO ? "threshold.auto" : mode == PULSE ? "market.pulse" : "market.manual");
    }

    boolean paused() {
        return powered && (kind != GAUGE || mode != PULSE);
    }

    public boolean outlet() { return kind == TABLE && outlet && owner != null; }

    boolean paymentFits() {
        if (price == null) return cargo.size() < DRAWER;
        return ShoppingListUse.validPrice(price)
            && cargo.size() + Math.ceilDiv(price.getQuantity(), price.getItem().getMaxStack()) <= DRAWER;
    }

    boolean satisfied() {
        if (incomplete()) return false;
        return switch (kind) {
            case GAUGE -> sample != null && current >= target;
            case TABLE -> enabled() && sample != null && current >= (bundle ? 1 : sample.getQuantity())
                && paymentFits();
            default -> !cargo.isEmpty();
        };
    }

    public String status() { return status(KineticText.DEFAULT); }

    public String status(KineticText labels) {
        if (paused()) return labels.ui("market.signalPause");
        if (incomplete()) return labels.ui("market.unloaded");
        if (activity > 0) return labels.ui("market.active");
        if (kind == TABLE && !enabled()) return labels.ui("market.closed");
        if (kind == TABLE && !paymentFits()) return labels.ui("market.collectPayments");
        if (!blocked.isEmpty()) return blocked;
        if (kind == GAUGE && pending > 0) return labels.ui(scope == RECIPE ? "market.awaitProduct" : "market.awaitDelivery");
        if (kind == GAUGE && sample == null) return labels.ui("market.choose");
        if (!enabled()) return labels.ui("market.off");
        if (kind == FILTER) return labels.ui(cargo.isEmpty() ? "market.ready" : "market.held");
        if (kind == TABLE) return labels.ui(satisfied() ? "market.opened" : "market.soldOut");
        if (satisfied()) return labels.ui("market.reached");
        return labels.ui(scope != NETWORK && mode == PULSE ? "market.awaitPulse" : "market.below");
    }

    void start(String message) {
        receipt = message;
        blocked = "";
        activity = Freight.STROKE;
        retry = 0;
    }

    boolean received(UUID ticket, ItemStack goods, int accepted) {
        boolean changed = false;
        for (var insert : inserts) changed |= insert.received(ticket, goods, accepted);
        if (kind != GAUGE || scope != STORE || pending <= 0 || sample == null || accepted <= 0
            || !StockNetwork.matches(sample, goods)) return changed;
        // A labelled arrival, even a late one from before Reset, is never a second unlabelled gain.
        if (observed >= 0) observed = Math.clamp((long) observed + accepted, 0, Integer.MAX_VALUE);
        retry = 0;
        var delivery = deliveries.stream().filter(d -> ticket.equals(d.id)).findFirst().orElse(null);
        if (delivery != null) {
            delivery.age = 0;
            delivery.quantity -= accepted;
            if (delivery.quantity <= 0) deliveries.remove(delivery);
            delivered();
        }
        return true;
    }

    private void delivered() {
        updateTotals();
        retry = 0;
        blocked = "";
        receipt = pending == 0 ? "Delivered · address " + destination() : "Delivered part · " + pending + " due";
    }

    /** Called on the world thread with the real player inventory and the revision last shown to that player. */
    public String act(World world, int x, int y, int z, ItemContainer hand, short slot, UUID player,
                      String action, int shownQuote) {
        StockMarket plate = at(world, x, y, z);
        if (plate == null || plate.indexOf(this) < 0 || player == null || hand == null || slot < 0 || slot >= hand.getCapacity()
            || action == null) return "Station unavailable";
        return MarketControls.apply(world, BlockPos.pack(x, y, z), this, hand, slot, player, action, shownQuote);
    }

    @Override
    public StockMarket clone() {
        var m = new StockMarket();
        copySettings(m);
        for (var insert : inserts) m.inserts.add(insert.clone());
        return m;
    }

    /** A move changes two cells without replacing either plate or disturbing the other panels. */
    void moveInto(StockMarket empty) {
        boolean signal = powered, other = empty.powered;
        UUID original = builder;
        copySettings(empty);
        new StockMarket().copySettings(this);
        builder = original;
        powered = signal;
        empty.powered = other;
        empty.retry = empty.current = 0;
        empty.pulse = false;
    }

    private void copySettings(StockMarket m) {
        m.lines.clear();
        m.cargo.clear();
        m.deliveries.clear();
        m.routes.clear();
        m.kind = kind;
        m.cloth = cloth;
        m.owner = owner;
        m.builder = builder;
        m.network = network;
        m.group = group;
        m.newGroup = newGroup;
        m.unusedGroup = unusedGroup;
        m.address = address;
        m.mailName = mailName;
        m.target = target;
        m.mode = mode;
        m.outlet = outlet;
        m.switched = switched;
        m.bundle = bundle;
        m.powered = powered;
        m.pulse = pulse;
        m.sample = sample;
        m.price = price;
        m.lines.addAll(lines);
        m.cargo.addAll(cargo);
        m.order = order;
        for (var d : deliveries) m.deliveries.add(new GaugeDelivery(d.id, d.quantity, d.age));
        m.restockTicks = restockTicks;
        m.pending = pending;
        m.locked = locked;
        m.register = register;
        m.registerWorld = registerWorld;
        m.panelId = panelId;
        for (var route : routes) m.routes.add(route.copy());
        m.stamp = stamp;
        m.scope = scope;
        m.timeout = timeout;
        m.waiting = waiting;
        m.expected = expected;
        m.observed = observed;
        m.elapsed = elapsed;
        m.receipt = receipt;
        m.sales = sales;
        m.quote = quote;
        m.activity = activity;
        m.current = current;
        m.retry = retry;
        m.incomplete = incomplete;
        m.blocked = blocked;
    }
}
