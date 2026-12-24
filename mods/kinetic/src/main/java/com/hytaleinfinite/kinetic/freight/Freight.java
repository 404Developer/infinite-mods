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
import com.hytaleinfinite.kinetic.instruments.DisplayInk;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/** One station. Even in flight the only transferable copy of a package belongs to its sending port. */
public final class Freight implements Component<ChunkStore> {
    public static final int PACKAGER = 0;
    public static final int REPACKAGER = 1;
    public static final int PORT = 2;
    public static final int POSTBOX = 3;
    public static final String POSTBOX_ITEM = "Kinetic_Postbox";
    private static final String ENAMEL = "KineticPostboxEnamel";
    public static final int LINK = 4;
    public static final int REQUESTER = 5;
    public static final int MAIL_SLOTS = 18;
    static final int STROKE = 24;
    private static final int MAX_PULSES = 64;
    /** Count outstanding sealed packages when selecting a supplier for a new order. */
    public enum Demand {
        PLAYER(50), REQUESTER(20), RESTOCK(10);
        final int limit;
        Demand(int limit) { this.limit = limit; }
    }
    static final String ID = "KineticFreight";
    static ComponentType<ChunkStore, Freight> type;

    public record Stock(String item, int count) {}
    /** One exact variant for display or ordering. The unit sample never becomes inventory. */
    public record Offer(ItemStack sample, int count) {}

    public static final BuilderCodec<Freight> CODEC = BuilderCodec.builder(Freight.class, Freight::new)
        .documentation("A shipping machine, mail stop or stock control.")
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (f, v) -> f.kind = v, f -> f.kind)
        .documentation("Packager, repackager, delivery port, postbox, stock link or requester.").add()
        .append(new KeyedCodec<>("Address", Codec.INTEGER), (f, v) -> f.address = Math.clamp(v, 1, Parcel.ADDRESSES), f -> f.address)
        .documentation("Mailing address or destination.").add()
        .append(new KeyedCodec<>("MailName", Codec.STRING), (f, value) -> f.mailName = Parcel.clean(value), f -> f.mailName)
        .documentation("Optional text address. Empty preserves the numbered route.").add()
        .append(new KeyedCodec<>("Builder", Codec.STRING),
            (f, v) -> f.builder = v.isEmpty() ? null : UUID.fromString(v), f -> f.builder == null ? "" : f.builder.toString())
        .documentation("Placer allowed to configure this stock station.").add()
        .append(new KeyedCodec<>("UnusedGroup", Codec.BOOLEAN), (f, v) -> f.unusedGroup = v, f -> f.unusedGroup)
        .documentation("True until the first copy, connection or manual pairing of this installation.").add()
        .append(new KeyedCodec<>("NewStockGroup", Codec.BOOLEAN), (f, v) -> f.newGroup = v, f -> f.newGroup)
        .documentation("Allocate a separate network when a blank station enters the world.").add()
        .append(new KeyedCodec<>("StockGroup", Codec.STRING),
            (f, value) -> f.group = value.isEmpty() ? null : UUID.fromString(value),
            f -> f.group == null ? "" : f.group.toString())
        .documentation("Optional pairing shared by stations copied from the same link.").add()
        .append(new KeyedCodec<>("Network", Codec.INTEGER), (f, v) -> f.network = Math.clamp(v, 1, Parcel.ADDRESSES), f -> f.network)
        .documentation("Stock network, independent of mailing addresses.").add()
        .append(new KeyedCodec<>("PaymentOutlet", Codec.BOOLEAN), (f, v) -> f.outlet = v, f -> f.outlet)
        .documentation("Expose shop payments on the outward face of a private register.").add()
        .append(new KeyedCodec<>("Categories", StockCategory.ARRAY), (f, v) -> {
            for (var category : v) if (category != null && category.valid()) f.categories.add(category);
        }, f -> f.categories.isEmpty() ? null : f.categories.toArray(StockCategory[]::new))
        .documentation("Ordered filters on this link and personal visibility choices.").add()
        .append(new KeyedCodec<>("PrivateNetwork", Codec.STRING),
            (f, v) -> f.owner = v.isEmpty() ? null : UUID.fromString(v), f -> f.owner == null ? "" : f.owner.toString())
        .documentation("Optional private stock network, shared only by stations bound to this player.").add()
        .append(new KeyedCodec<>("Priority", Codec.INTEGER),
            (f, v) -> f.priority = Math.clamp(v, 0, 14), f -> f.priority)
        .documentation("A lower signal level supplies stock first.").add()
        .append(new KeyedCodec<>("Enamel", Codec.STRING), (f, v) -> f.enamel = DisplayInk.clean(v), f -> f.enamel)
        .documentation("Postbox enamel. Red is the original finish.").add()
        .append(new KeyedCodec<>("Collection", Codec.INTEGER), (f, v) -> f.collection = Math.clamp(v, 0, 2),
            f -> f.collection == 0 ? null : f.collection)
        .documentation("Train pickup for this outbox. Any stop, Fetch calls only, or hold for hand collection.").add()
        .append(new KeyedCodec<>("Addressed", Codec.BOOLEAN), (f, v) -> f.addressed = v, f -> f.addressed)
        .documentation("Filter incoming mail at a port or redirect it at a repackager.").add()
        .append(new KeyedCodec<>("SealedRelay", Codec.BOOLEAN), (f, v) -> f.relay = v, f -> f.relay)
        .documentation("Let a signal draw packages and keep them sealed, even without a new address.").add()
        .append(new KeyedCodec<>("Sample", ItemStack.CODEC), (f, v) -> f.sample = ItemStack.isEmpty(v) ? null : v, f -> f.sample)
        .documentation("The order template. It never becomes inventory.").add()
        .append(new KeyedCodec<>("AllowPartial", Codec.BOOLEAN), (f, v) -> f.partial = v, f -> f.partial)
        .documentation("Let this requester send only the available part of its list.").add()
        .append(new KeyedCodec<>("LastSuccess", Codec.BOOLEAN), (f, v) -> f.lastSuccess = v, f -> f.lastSuccess)
        .documentation("Hold the result of the last request until the next attempt or order change.").add()
        .append(new KeyedCodec<>("Powered", Codec.BOOLEAN), (f, v) -> f.powered = v, f -> f.powered)
        .documentation("The last signal level, including across reloads.").add()
        .append(new KeyedCodec<>("RepeatDelay", Codec.INTEGER),
            (f, v) -> f.repeatDelay = Math.clamp(v, 0, 1200), f -> f.repeatDelay > 0 ? f.repeatDelay : null)
        .documentation("Ticks before a held packing signal may repeat. A separate edge is still queued.").add()
        .append(new KeyedCodec<>("Queued", Codec.BOOLEAN), (f, v) -> { if (v) f.pulses++; }, Freight::queued)
        .documentation("The first unprocessed press or rising edge, also read by older saves.").add()
        .append(new KeyedCodec<>("ExtraPulses", Codec.INTEGER),
            (f, v) -> f.pulses += Math.clamp(v, 0, MAX_PULSES - 1), f -> f.pulses > 1 ? f.pulses - 1 : null)
        .documentation("Additional distinct signal edges received while busy.").add()
        .append(new KeyedCodec<>("Activity", Codec.INTEGER), (f, v) -> f.activity = Math.clamp(v, 0, STROKE), f -> f.activity)
        .documentation("Ticks remaining in this stroke.").add()
        .append(new KeyedCodec<>("Incoming", Codec.BOOLEAN), (f, v) -> f.incoming = v, f -> f.incoming)
        .documentation("Waiting for the station to open a sealed delivery.").add()
        .append(new KeyedCodec<>("Cargo", new ArrayCodec<>(ItemStack.CODEC, ItemStack[]::new)), Freight::restore,
            f -> f.cargo.toArray(ItemStack[]::new))
        .documentation("Real packages or the remainder of a partly unloaded shipment.").add()
        .append(new KeyedCodec<>("Outbox", new ArrayCodec<>(ItemStack.CODEC, n -> {
            if (n > MAIL_SLOTS) throw new IllegalArgumentException("Postbox outbox too large");
            return new ItemStack[n];
        })), (f, mail) -> {
            for (var box : mail) if (!ItemStack.isEmpty(box)) f.outgoing.add(box);
        }, f -> f.outgoing.isEmpty() ? null : f.outgoing.toArray(ItemStack[]::new))
        .documentation("Mail awaiting train collection, separate from received parcels.").add()
        .append(new KeyedCodec<>("Fragments", new ArrayCodec<>(ItemStack.CODEC, n -> {
            if (n > OrderLabel.CAPACITY) throw new IllegalArgumentException("Repackager inbox too large");
            return new ItemStack[n];
        })), (f, boxes) -> {
            for (ItemStack box : boxes) if (!ItemStack.isEmpty(box)) f.fragments.add(box);
        }, f -> f.fragments.toArray(ItemStack[]::new))
        .documentation("Sealed parts awaiting other suppliers of the same order.").add()
        .append(new KeyedCodec<>("Program", StockProgram.CODEC), (f, v) -> f.program = v,
            f -> f.kind == LINK && f.builder != null ? f.program : null)
        .documentation("Builder's optional stock automation and progress.").add()
        .append(new KeyedCodec<>("StockTicket", StockTicket.CODEC), (f, v) -> f.ticket = v, f -> f.ticket)
        .documentation("The restocking order belonging to loose cargo in this unpacker.").add()
        .append(new KeyedCodec<>("Target", Codec.LONG), (f, v) -> f.target = v, f -> f.target)
        .documentation("Postbox chosen for the shipment.").add()
        .append(new KeyedCodec<>("Flight", Codec.INTEGER), (f, v) -> f.flight = Math.max(0, v), f -> f.flight)
        .documentation("Duration of this route, zero while waiting to depart.").add()
        .append(new KeyedCodec<>("Elapsed", Codec.INTEGER), (f, v) -> f.elapsed = Math.max(0, v), f -> f.elapsed)
        .documentation("Loaded, unpaused travel ticks.").add()
        .build();

    private int kind;
    private int address = 1;
    private String mailName = "";
    private int network = 1;
    @Nullable private UUID owner;
    @Nullable private UUID builder;
    @Nullable StockProgram program;
    @Nullable UUID group;
    private boolean newGroup;
    boolean unusedGroup;

    // Component templates can be cloned repeatedly. Allocate only on the live block.
    void initializeGroup() {
        if (newGroup && group == null && (kind == LINK || kind == REQUESTER)) {
            group = UUID.randomUUID();
            unusedGroup = true;
        }
        newGroup = false;
    }

    /** Compare against the as-placed form, allowing only the private, never shared network key. */
    boolean matchGroup(Freight actual) {
        if (newGroup) {
            if (!actual.unusedGroup || actual.group == null || actual.newGroup) return false;
            newGroup = false;
            unusedGroup = true;
            group = actual.group;
        }
        return true;
    }
    int priority;
    private boolean outlet;
    private String enamel = "";
    private int collection;
    private boolean addressed;
    private boolean relay;
    @Nullable private ItemStack sample;
    boolean partial;
    boolean lastSuccess;
    boolean powered;
    private int pulses;
    int repeatDelay;
    int activity;
    boolean incoming;
    private final List<StockCategory> categories = new ArrayList<>();
    final List<ItemStack> cargo = new ArrayList<>();
    // Guards callback re-entry only during a synchronous stock withdrawal.
    boolean reserving;
    final List<ItemStack> outgoing = new ArrayList<>();
    final List<ItemStack> fragments = new ArrayList<>();
    @Nullable StockTicket ticket;
    long target;
    int flight;
    int elapsed;

    // Re-evaluated when the station wakes up. No deadlines use wall time.
    String blocked = "";
    int retry;
    @Nullable String receiptSound;

    @Nullable
    public static Freight at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public int kind() { return kind; }
    public int address() { return mailName.isEmpty() ? address : 0; }
    public String destination() { return mailName.isEmpty() ? Integer.toString(address) : mailName; }

    /** Tags and clipboards edit the same field as the wrench. Public service does not
     * grant another player permission to redirect the builder's outgoing stock. */
    boolean setDestination(@Nullable UUID player, String name) {
        if (reserving || kind == LINK || Parcel.clean(name).isEmpty()) return false;
        if (kind == PACKAGER || kind == REQUESTER) {
            if (!configurable(player)) return false;
        } else if (!accessible(player)) return false;
        address(name);
        return true;
    }

    public void address(String name) {
        if (reserving) return;
        name = Parcel.clean(name);
        if (name.isEmpty()) return;
        int n = Parcel.number(name);
        address(n);
        mailName = n == 0 ? name : "";
    }
    public List<StockCategory> categories() { return List.copyOf(categories); }

    public boolean addCategory(UUID player, ItemStack sample) {
        if (kind != LINK || !configurable(player) || categories.size() == StockCategory.LIMIT || ItemStack.isEmpty(sample)) return false;
        var category = new StockCategory(sample);
        if (!category.valid() || categories.stream().anyMatch(c -> c.same(sample))) return false;
        if (builder == null) builder = player;
        categories.add(category);
        return true;
    }

    public boolean removeCategory(UUID player, StockCategory selected) {
        return kind == LINK && configurable(player) && categories.remove(selected);
    }

    public boolean displayCategory(UUID player, StockCategory selected, StockCategory.Mode mode) {
        if (kind != LINK || !accessible(player) || !categories.contains(selected)) return false;
        selected.show(player, mode);
        return true;
    }

    public int network() { return network; }
    public String networkLabel() { return (group == null ? "" : "K") + network; }

    /** A stale ledger must discard its previous selection even when the number and owner still match. */
    @Nullable public UUID stockGroup() { return group; }

    public boolean pair(UUID player) {
        if (!configurable(player) || queued() || reserving || kind != LINK && (kind != REQUESTER || group == null)) return false;
        if (builder == null) builder = player;
        StockProgram.stop(this, "pairing");
        unusedGroup = false;
        group = group == null ? UUID.randomUUID() : null;
        blocked = "";
        return true;
    }
    public boolean outlet() { return kind == LINK && locked() && outlet; }

    public boolean toggleOutlet(UUID player) {
        if (kind != LINK || !locked() || !configurable(player) || reserving) return false;
        outlet = !outlet;
        return true;
    }

    public String collect(World world, int x, int y, int z, UUID player, ItemContainer inventory, short slot) {
        if (kind != LINK || !locked() || !configurable(player) || at(world, x, y, z) != this
                || reserving || slot < 0 || slot >= inventory.getCapacity()) return "Register unavailable";
        reserving = true;
        try {
            return TradeCounter.collect(world, BlockPos.pack(x, y, z), cargo, inventory, slot);
        } finally {
            reserving = false;
        }
    }

    public int priority() { return priority; }
    @Nullable UUID owner() { return owner; }
    public boolean locked() { return owner != null; }
    public boolean accessible(UUID player) { return owner == null || owner.equals(player); }

    public boolean configurable(UUID player) {
        return player != null && accessible(player) && (builder == null || builder.equals(player));
    }

    @Nullable UUID programmer() { return builder; }

    void installProgram(UUID author, @Nullable StockProgram next) {
        if (builder == null && next != null) builder = author;
        program = next;
    }

    boolean install(UUID placedBy, int channel) {
        if (builder != null || owner != null || kind != LINK && kind != REQUESTER && kind != PACKAGER) return false;
        builder = placedBy;
        if (channel != 0) unusedGroup = false;
        if (channel != 0) network = Math.abs(channel);
        if (channel < 0) owner = placedBy;
        return true;
    }

    public boolean togglePrivate(UUID player) {
        if (!configurable(player) || kind != LINK && kind != REQUESTER && kind != PACKAGER || queued() || reserving) return false;
        if (builder == null) builder = player;
        if (kind == LINK && owner != null && !cargo.isEmpty()) return false;
        outlet = false;
        StockProgram.stop(this, "privacy");
        owner = owner == null ? player : null;
        blocked = "";
        return true;
    }

    /** A ledger and its cart are bound to the same live link, channel and owner. */
    public List<Offer> offers(World world, int x, int y, int z, UUID player) {
        return kind == LINK && accessible(player) && at(world, x, y, z) == this
            ? StockNetwork.offers(world, BlockPos.pack(x, y, z), network) : List.of();
    }

    public record Shipment(int count, String problem) {}

    /** The local path completes immediately. Private links can also ask one loaded supply world. */
    public CompletableFuture<Shipment> dispatchAsync(World world, int x, int y, int z, UUID player,
                                                      String to, List<ItemStack> lines, boolean some) {
        return dispatchAsync(world, x, y, z, player, to, lines, some, null);
    }

    public CompletableFuture<Shipment> dispatchAsync(World world, int x, int y, int z, UUID player, String to,
                                                      List<ItemStack> lines, boolean some, @Nullable CraftOrder craft) {
        if (!world.isInThread()) return CompletableFuture.completedFuture(new Shipment(0, "Link unavailable"));
        if (craft != null && !craft.lines().equals(lines)) return CompletableFuture.completedFuture(new Shipment(0, "Check the list"));
        var local = dispatch(world, x, y, z, player, to, lines, some, craft);
        if (local.count() > 0 || !locked() || !StockNetwork.SHORTAGE.equals(local.problem()))
            return CompletableFuture.completedFuture(local);
        return WorldStock.fallback(world, BlockPos.pack(x, y, z), this, Parcel.clean(to), lines, some,
            new StockNetwork.Dispatch(local.problem()), craft).thenApply(s -> new Shipment(s.items(), s.problem()));
    }

    public String dispatch(World world, int x, int y, int z, UUID player, String to, List<ItemStack> lines) {
        return dispatch(world, x, y, z, player, to, lines, false).problem();
    }

    public Shipment dispatch(World world, int x, int y, int z, UUID player, String to, List<ItemStack> lines, boolean some) {
        return dispatch(world, x, y, z, player, to, lines, some, null);
    }

    private Shipment dispatch(World world, int x, int y, int z, UUID player, String to, List<ItemStack> lines, boolean some,
                              @Nullable CraftOrder craft) {
        if (kind != LINK || at(world, x, y, z) != this || !accessible(player)) return new Shipment(0, "Link unavailable");
        if (reserving) return new Shipment(0, "Order in progress");
        if (paused()) return new Shipment(0, "Link paused by signal");
        String destination = Parcel.clean(to);
        if (destination.isEmpty()) return new Shipment(0, "Enter a delivery address");
        long pos = BlockPos.pack(x, y, z);
        var result = craft == null ? StockNetwork.send(world, pos, network, destination, lines, null, "", some)
            : StockNetwork.crafts(world, pos, network, destination, craft, Demand.PLAYER, some);
        if (result.items() > 0) {
            start();
            FreightSystem.changed(world, BlockPos.pack(x, y, z));
        }
        return new Shipment(result.items(), result.problem());
    }

    public String enamel() { return enamel.isEmpty() ? "Red" : enamel; }

    boolean paint(ItemStack swatch) {
        if (kind != POSTBOX) return false;
        var colour = DisplayInk.swatch(swatch);
        if (colour == null) return false;
        enamel = colour.equals("Red") ? "" : colour;
        return true;
    }

    List<ItemStack> drops() {
        if (kind != POSTBOX) return contents();
        var items = new ArrayList<>(contents());
        var box = new ItemStack(POSTBOX_ITEM);
        items.add(enamel().equals("Red") ? box : box.withMetadata(ENAMEL, Codec.STRING, enamel));
        return items;
    }

    void restoreEnamel(ItemStack held) {
        if (kind != POSTBOX || ItemStack.isEmpty(held) || !POSTBOX_ITEM.equals(held.getItemId())) return;
        try {
            String colour = held.getFromMetadataOrNull(ENAMEL, Codec.STRING);
            if (colour != null && !colour.equals("Red")) enamel = DisplayInk.clean(colour);
        } catch (RuntimeException invalid) {
            // An unknown finish leaves the new postbox red.
        }
    }

    String finish(String state) {
        if (kind != POSTBOX || enamel().equals("Red")) return state;
        return "Tint" + enamel.replace("_", "") + (Blocks.DEFAULT_STATE.equals(state) ? "Idle" : state);
    }

    public boolean addressed() { return addressed; }
    public boolean relay() { return kind == REPACKAGER && relay; }

    public boolean toggleRelay() {
        if (kind != REPACKAGER || incoming || activity > 0 || !cargo.isEmpty() || !fragments.isEmpty()) return false;
        relay = !relay;
        clearPulses();
        retry = 0;
        blocked = "";
        return true;
    }
    public boolean powered() { return powered; }
    public int activity() { return activity; }
    public int flight() { return flight; }
    public int elapsed() { return elapsed; }
    @Nullable public ItemStack sample() { return sample; }

    public String status() {
        if (paused()) return "Paused";
        if (reserving && (kind == LINK || kind == REQUESTER)) return "Checking supply";
        if (!blocked.isEmpty()) return blocked;
        if (flight > 0) return "In transit";
        if (activity > 0) return "Active";
        if (queued()) return "Queued";
        if (!cargo.isEmpty()) return "Loaded";
        if (!outgoing.isEmpty()) return "Awaiting train";
        return fragments.isEmpty() ? "Ready" : "Waiting for matching parcels";
    }

    public List<Stock> ledger(World world, int x, int y, int z) {
        return (kind == LINK || kind == REQUESTER) && at(world, x, y, z) == this
            ? StockNetwork.ledger(world, BlockPos.pack(x, y, z), network) : List.of();
    }

    public void cycleNetwork(int delta) {
        if (reserving) return;
        StockProgram.stop(this, "network");
        network = cycle(network, delta);
        blocked = "";
    }

    static int cycle(int number, int delta) {
        return Math.floorMod(number - 1 + delta, Parcel.ADDRESSES) + 1;
    }

    public void address(int number) {
        if (reserving) return;
        mailName = "";
        address = Math.clamp(number, 1, Parcel.ADDRESSES);
        addressed = kind == PORT || kind == REPACKAGER;
        blocked = "";
        retry = 0;
    }

    public void clearFilter() {
        addressed = false;
        blocked = "";
        retry = 0;
    }

    /** Remember the exact variant and quantity, without taking it from the player. */
    public boolean order(@Nullable ItemStack example) {
        if (reserving || kind != REQUESTER || !ItemStack.isEmpty(example) && !Parcel.packable(example)) {
            return false;
        }
        if (ShoppingListUse.paper(example)) {
            var lines = ShoppingListUse.read(example);
            if (lines == null || lines.isEmpty()) return false;
        }
        partial = ShoppingListUse.partial(example);
        lastSuccess = false;
        sample = ItemStack.isEmpty(example) ? null : example.withQuantity(Math.min(Parcel.LIMIT, example.getQuantity()));
        clearPulses();
        blocked = "";
        return true;
    }

    public boolean allowPartial() { return partial; }
    public boolean lastSuccess() { return lastSuccess; }

    public List<ItemStack> orderLines() {
        if (kind != REQUESTER || sample == null) return List.of();
        if (!ShoppingListUse.paper(sample)) return List.of(sample);
        var lines = ShoppingListUse.read(sample);
        return lines == null ? List.of() : lines;
    }

    public boolean acceptsPickup(boolean fetch) {
        return kind == POSTBOX && (collection == 0 || collection == 1 && fetch);
    }

    public void cyclePickup() {
        if (kind == POSTBOX) collection = (collection + 1) % 3;
    }

    public List<ItemStack> outgoing() { return List.copyOf(outgoing); }

    /** The caller accepts ownership of this exact sealed item on the same world tick. */
    @Nullable
    public ItemStack collectMail(World world, long pos) {
        return collectMail(world, pos, "*", false);
    }

    @Nullable
    public ItemStack collectMail(World world, long pos, String filter, boolean simulate) {
        return collectMail(world, pos, filter, simulate, false);
    }

    @Nullable
    public ItemStack collectMail(World world, long pos, String filter, boolean simulate, boolean fetch) {
        return sendMail(world, pos, filter, fetch, simulate ? null : box -> true);
    }

    /** Only remove the offered parcel after the receiver accepts it. A null receiver just inspects. */
    @Nullable
    public ItemStack sendMail(World world, long pos, String filter, boolean fetch, @Nullable Predicate<ItemStack> receiver) {
        if (!acceptsPickup(fetch) || paused() || outgoing.isEmpty() || FreightSystem.at(world, pos) != this) return null;
        for (int i = 0; i < outgoing.size(); i++) {
            var box = outgoing.get(i);
            if (!Parcel.matches(filter, Parcel.destination(box)) || Parcel.contents(box).isEmpty()) continue;
            if (receiver != null) {
                if (!receiver.test(box)) return null;
                outgoing.remove(i);
                start();
                FreightSystem.changed(world, pos);
            }
            return box;
        }
        return null;
    }

    public int waiting() { return fragments.size(); }

    public List<ItemStack> contents() {
        if (fragments.isEmpty() && outgoing.isEmpty()) return List.copyOf(cargo);
        var all = new ArrayList<>(cargo);
        all.addAll(fragments);
        all.addAll(outgoing);
        return List.copyOf(all);
    }

    private void restore(ItemStack[] stacks) {
        cargo.clear();
        for (ItemStack stack : stacks) {
            if (!ItemStack.isEmpty(stack)) {
                cargo.add(stack);
            }
        }
    }

    boolean paused() {
        return powered && kind != REQUESTER && kind != PACKAGER && !relay();
    }

    public boolean canDismantle() {
        if (reserving || locked() || ticket != null || flight != 0 || !outgoing.isEmpty()) return false;
        return kind == PACKAGER || kind == REPACKAGER
            || !queued() && !incoming && activity == 0 && cargo.isEmpty() && fragments.isEmpty();
    }

    /** Detach the exact loads before the removal callback can scatter them. Restore both queues on failure. */
    public boolean collectPress(BooleanSupplier remove, Consumer<ItemStack> give) {
        if ((kind != PACKAGER && kind != REPACKAGER) || !canDismantle()) return false;
        var ready = List.copyOf(cargo);
        var waiting = List.copyOf(fragments);
        cargo.clear();
        fragments.clear();
        boolean changed = false;
        try {
            changed = remove.getAsBoolean();
        } finally {
            if (!changed) {
                cargo.addAll(ready);
                fragments.addAll(waiting);
            }
        }
        if (!changed) return false;
        ready.forEach(give);
        waiting.forEach(give);
        return true;
    }

    public boolean acceptsOrders(Demand demand) {
        if (kind != PACKAGER || reserving || incoming || queued() || paused() || ticket != null || flight != 0
            || cargo.size() >= demand.limit) return false;
        return cargo.stream().allMatch(Parcel::box);
    }

    boolean ready() {
        return !reserving && activity == 0 && cargo.isEmpty() && (relay() ? powered || queued() : !queued()) && !paused();
    }

    public int pendingPulses() { return pulses; }
    boolean queued() { return pulses > 0; }
    void enqueuePulse() { if (pulses < MAX_PULSES) pulses++; }
    void consumePulse() { if (pulses > 0) pulses--; }
    void clearPulses() { pulses = 0; }

    boolean trigger() {
        if (!ready() || kind != PACKAGER && (kind != REQUESTER || sample == null)) {
            return false;
        }
        enqueuePulse();
        retry = 0;
        blocked = "";
        return true;
    }

    void start() {
        activity = STROKE;
        blocked = "";
        retry = 0;
    }

    void give(int slot, int count) {
        var stack = cargo.get(slot);
        if (count < stack.getQuantity()) {
            cargo.set(slot, stack.withQuantity(stack.getQuantity() - count));
        } else {
            cargo.remove(slot);
        }
        if (cargo.isEmpty()) {
            if (flight > 0) activity = 0;
            incoming = false;
            ticket = null;
            target = 0;
            flight = elapsed = 0;
            blocked = "";
            retry = 0;
        }
    }

    @Override
    public Freight clone() {
        var copy = new Freight();
        copy.kind = kind;
        copy.address = address;
        copy.mailName = mailName;
        copy.network = network;
        copy.group = group;
        copy.newGroup = newGroup;
        copy.unusedGroup = unusedGroup;
        copy.owner = owner;
        copy.builder = builder;
        copy.program = program == null ? null : program.copy();
        for (var category : categories) copy.categories.add(category.copy());
        copy.priority = priority;
        copy.outlet = outlet;
        copy.enamel = enamel;
        copy.collection = collection;
        copy.addressed = addressed;
        copy.sample = sample;
        copy.partial = partial;
        copy.lastSuccess = lastSuccess;
        copy.powered = powered;
        copy.relay = relay;
        copy.pulses = pulses;
        copy.repeatDelay = repeatDelay;
        copy.activity = activity;
        copy.incoming = incoming;
        copy.cargo.addAll(cargo);
        copy.fragments.addAll(fragments);
        copy.outgoing.addAll(outgoing);
        copy.ticket = ticket;
        copy.target = target;
        copy.flight = flight;
        copy.elapsed = elapsed;
        copy.blocked = blocked;
        copy.retry = retry;
        return copy;
    }
}
