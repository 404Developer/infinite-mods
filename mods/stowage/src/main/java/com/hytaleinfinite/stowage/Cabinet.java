package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The sole persistent owner of each store. A controller has no inventory. */
public final class Cabinet implements Component<ChunkStore>, ItemPorts, FluidPorts {
    public static final String CHEST = "Stowage_Field_Chest", DRAWER = "Stowage_Drawer",
        CONTROLLER = "Stowage_Store_Controller";
    static ComponentType<ChunkStore, Cabinet> type;
    static final BuilderCodec<Cabinet> CODEC = new SavedComponentCodec<>(BuilderCodec.builder(Cabinet.class, Cabinet::new)
        .documentation("Stowage store or local controller.")
        .append(new KeyedCodec<>("Kind", Codec.STRING), (c, v) -> c.kind = v, c -> c.kind)
        .documentation("Base block ID.").add()
        .append(new KeyedCodec<>("Version", Codec.INTEGER), (c, v) -> c.version = v, c -> c.version)
        .documentation("Save format version.").add()
        .append(new KeyedCodec<>("Id", Codec.UUID_STRING), (c, v) -> c.id = v, c -> c.id)
        .documentation("Stable identity assigned on placement.").add()
        .append(new KeyedCodec<>("Channel", Codec.STRING), (c, v) -> c.ticket = v, c -> c.ticket).add()
        .append(new KeyedCodec<>("Network", StoreLinks.CODEC), (c, v) -> c.links = v,
            c -> c.links == StoreLinks.EMPTY ? null : c.links).add()
        .append(new KeyedCodec<>("Revision", Codec.LONG), (c, v) -> c.revision = v, c -> c.revision)
        .documentation("Changes to contents or sample.").add()
        .append(new KeyedCodec<>("Items", SimpleItemContainer.CODEC), (c, v) -> c.items = v, c -> c.items)
        .documentation("Real native stacks, including their metadata.").add()
        .append(new KeyedCodec<>("Lock", ItemStack.CODEC), (c, v) -> c.locks[0] = v, c -> c.locks[0])
        .documentation("Non-consumable drawer template retained at zero.").add()
        .append(new KeyedCodec<>("Lock2", ItemStack.CODEC), (c, v) -> c.locks[1] = v, c -> c.locks[1])
        .documentation("Retained sample for the second compartment.").add()
        .append(new KeyedCodec<>("Lock3", ItemStack.CODEC), (c, v) -> c.locks[2] = v, c -> c.locks[2])
        .documentation("Retained sample for the third compartment.").add()
        .append(new KeyedCodec<>("Lock4", ItemStack.CODEC), (c, v) -> c.locks[3] = v, c -> c.locks[3])
        .documentation("Retained sample for the fourth compartment.").add()
        .append(new KeyedCodec<>("Partner", Codec.UUID_STRING), (c, v) -> c.partner = v, c -> c.partner)
        .documentation("Identity of the other chest half.").add()
        .append(new KeyedCodec<>("Side", Codec.INTEGER), (c, v) -> c.side = v, c -> c.side)
        .documentation("World side of the other half.").add()
        .append(new KeyedCodec<>("Shut", Codec.INTEGER), (c, v) -> c.shut = v, c -> c.shut)
        .documentation("Per-side automation restrictions.").add()
        .append(new KeyedCodec<>("Hidden", Codec.INTEGER), (c, v) -> c.hidden = v, c -> c.hidden)
        .documentation("Hidden product displays.").add()
        .append(new KeyedCodec<>("Readout", Codec.INTEGER), (c, v) -> c.readout = v, c -> c.readout)
        .documentation("Two bits per front for amount and fill visibility.").add()
        .append(new KeyedCodec<>("Style", Codec.INTEGER), (c, v) -> c.style = v, c -> c.style)
        .documentation("Timber and barrel head profile.").add()
        .append(new KeyedCodec<>("Finish", Codec.STRING), (c, v) -> c.finish = v, c -> c.finish)
        .documentation("Body and trim, independent of the shell tier and mechanical state.").add()
        .append(new KeyedCodec<>("Compression", Compression.GROUPS), (c,v) -> c.groups=v, c -> c.groups)
        .documentation("Runs of consecutive slots trading against one canonical balance each.").add()
        .append(new KeyedCodec<>("Scaled", StackSpace.CODEC), (c, v) -> c.space = v, c -> c.space)
        .documentation("Additional stock bound to a fitted tray and its exact visible samples.").add()
        .append(new KeyedCodec<>("SlotPlan", SlotPlan.CODEC), (c, v) -> c.plan = v, c -> c.plan)
        .documentation("Optional slot filters, sort exclusions and display selection.").add()
        .append(new KeyedCodec<>("Balance", BulkBalance.CODEC), (c, v) -> c.bulk = v, c -> c.bulk)
        .documentation("Exact base quantities including the first native stack.").add()
        .append(new KeyedCodec<>("Rack", DrawerFittings.CODEC), (c, v) -> c.rack = v, c -> c.rack)
        .documentation("Installed drawer hardware.").add()
        .append(new KeyedCodec<>("Gear", SimpleItemContainer.CODEC), (c, v) -> c.gear = v, c -> c.gear)
        .documentation("Optional general fittings, one tray per physical store.").add()
        .append(new KeyedCodec<>("Name", Codec.STRING), (c, v) -> c.name = v, c -> c.name)
        .documentation("Player label.").add()
        .afterDecode(Cabinet::initialise), c -> c.original, Cabinet::freeze);

    private org.bson.BsonDocument original;
    private void freeze(org.bson.BsonDocument raw) {
        original = raw;
        kind = raw.isString("Kind") ? raw.getString("Kind").getValue() : null;
        invalidPlan = true;
        pendingRefresh = false;
        links = StoreLinks.EMPTY;
    }

    boolean frozen() { return original != null; }
    boolean moving() { return level != null && com.hytaleinfinite.api.world.StorageTransfer.moving(level, at); }

    boolean keepsSettings() {
        if (ticket != null || plan != null || groups != null || space != null || bulk != null || fitted()
                || !rack.vacant() || !name.isEmpty() || !finish.isEmpty() || shut != 0 || hidden != 0
                || readout != 0 || style != 0 || links != StoreLinks.EMPTY) return true;
        for (var lock : locks) if (lock != null) return true;
        return false;
    }

    private String kind;
    private int version = 1;
    UUID id;
    private long revision;
    private SimpleItemContainer items;
    private SimpleItemContainer gear;
    private StackSpace space;
    private Compression[] groups;
    private ItemStack[] locks = new ItemStack[4];
    private UUID partner;
    private int side, shut, hidden, readout, style;
    private String name = "";
    private String finish = "";
    private SlotPlan plan;
    private StoreLinks links = StoreLinks.EMPTY;
    private String ticket;
    // Only bank snapshots have this bit. A block or an item never owns the channel tray.
    boolean shared;
    String ticket() { return ticket; }
    void ticket(String value) { ticket = value; touch(); }
    boolean channel() { return ticket != null || spec() != null && spec().echo(); }
    private World level;
    private long at;
    void attach(World world, long pos) { level = world; at = pos; refreshStacks(); }
    StoreLinks links() { return links; }
    void links(StoreLinks value) { links = value; touch(); }
    void forgetLink() { if (links.parent() != null) links = links.reset(); }
    boolean hub() { return CONTROLLER.equals(kind); }
    NetworkNode node() { return NetworkNode.of(kind); }
    private BulkBalance bulk;
    private DrawerFittings rack = DrawerFittings.empty();
    SupplyPort supplyPort; // Live placement only. Never copied or encoded.
    private boolean invalidPlan, pendingRefresh;
    // A chunk can be decoded before an optional provider registers. Only permanent structural
    // errors belong in invalidPlan. Recheck the whole socket layout on every registry change.
    private long fittingRevision = -1;
    private boolean validGear;
    boolean busy;

    public static boolean toggleLock(World world, long pos, UUID actor, ItemStack sample) {
        var port = Wall.open(world, pos, null, actor);
        if (port == null || port.root.channel() || !port.root.toggleLock(sample)) return false;
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        return true;
    }

    private void initialise() {
        // Missing trays are normal on asset templates only. Never initialise over a damaged save.
        if (id == null && items == null && spec() != null && !controller()) {
            items = new SimpleItemContainer((short) spec().capacity());
            if (spec().compact() && bulk == null) bulk = new BulkBalance();
        }
        invalidPlan = spec() == null || links == null || !links.valid(hub())
            || items != null && Containers.stacks(items).stream().anyMatch(item -> !Cargo.resolved(item))
            || !StackSpace.readable(space, items, gear) || slots() != spec().capacity() || plan != null && !plan.valid(this, true)
            || !Compression.valid(this, groups, gear, scale())
            || rack == null || !rack.valid(spec().rack() ? spec().sockets() : 0)
            || !rack.supports(spec().compartments(), false, spec().compact())
            || (spec().compact() || !rack.vacant()) && bulk == null || bulk != null && (space != null || !bulk.valid(this, true));
        pendingRefresh = !invalidPlan && items != null;
    }

    // Packed items and channel ledgers compare the unmodified input to its encoding
    // first. Only then may we resize a display or move paid units into a reserve.
    private void refreshStacks() {
        if (!pendingRefresh) return;
        pendingRefresh = false;
        if (bulk != null) bulk.restore(this);
        else space = StackSpace.restore(space, items);
    }

    public static Cabinet at(World world, long pos) {
        return BlockEntities.get(type, world, x(pos), y(pos), z(pos));
    }

    public UUID id() { return id; }
    public long revision() { return revision; }
    // Only a mounted aggregate needs a watch. Never copy observers onto a trial or saved item.
    private java.util.Set<Routes.Watch> watches;
    void observe(Routes.Watch watch) {
        if (watches == null) watches = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
        watches.add(watch);
    }

    private void signalEdit() {
        if (watches == null) return;
        for (var watch : watches) watch.invalidate();
    }

    void touch() {
        revision++;
        signalEdit();
    }
    public StoreKind spec() { return StoreKind.of(kind); }
    public boolean drawer() { return spec() != null && spec().divided(); }
    public boolean controller() { return hub() || node() != null; }
    public boolean locked() { return locked(0); }
    public boolean locked(int part) { return locks[spec().compact() ? 0 : part] != null; }
    ItemStack lock(int part) { return locks[part]; }
    boolean acceptsFront(int part, ItemStack form) { return !locked(part) || Cargo.same(locks[part],form); }
    public String name() { return name; }
    public UUID partner() { return partner; }
    public Direction side() { return Direction.values()[side]; }
    boolean iconOff(int part) { return (hidden & (1 << part)) != 0; }
    boolean countsOn(int part) { return (readout & (1 << (2 * part))) == 0; }
    boolean meterOn(int part) { return (readout & (2 << (2 * part))) == 0; }
    public boolean hidden(int part) { return links.hidden(2) || iconOff(part); }
    public boolean showAmount(int part) { return !links.hidden(1) && countsOn(part); }
    public boolean showFill(int part) { return !links.hidden(32) && meterOn(part); }
    String displayTitle() {
        var title = spec().title();
        String tier = spec().tier() + " ";
        return links.hidden(8) && title.startsWith(tier) ? title.substring(tier.length()) : title;
    }
    public int style() { return style; }
    public String finish() { return finish; }
    public int start(int part) { return spec().stacks() * part; }
    public int end(int part) { return start(part + 1); }
    public int slots() { return items == null ? 0 : items.getCapacity(); }
    public List<ItemStack> contents() {
        return items == null ? List.of() : bulk == null || invalidPlan ? Containers.stacks(items) : bulk.contents(this);
    }
    SimpleItemContainer items() { return items; }

    boolean supportsGear() { return !channel() && StoreGear.slots(spec()) > 0; }
    boolean fitted() { return gear != null && !gear.isEmpty(); }
    boolean advanced(Fitting kind) {
        short i = gear == null ? -1 : kind.index(gear);
        return i >= 0 && kind.advanced(gear.getItemStack(i));
    }
    FittingRule rule(Fitting kind) { return gear == null ? null : kind.active(gear); }
    StackSpace space() { return space; }
    private StackLimit scale() { return space == null ? null : space.scale(); }
    public int units(int slot) {
        var group = linked(slot);
        return group == null ? StackSpace.units(space, items, slot) : group.units(slot);
    }
    void debit(short slot, int amount) {
        var group = linked(slot);
        if (group != null) group.debit(slot, amount);
        else StackSpace.take(space, items, slot, amount);
    }

    boolean compressed() { return groups != null; }

    Compression linked(int slot) {
        if (groups != null) for (var group : groups) if (group.holds(slot)) return group;
        return null;
    }

    Compression group(ItemStack sample) {
        if (groups != null) for (var group : groups) if (group.form(sample) >= 0) return group;
        return null;
    }

    /** A click in the fitting panel links a paid run or releases an empty run. */
    String compress(int slot) {
        if (!intact() || rule(Fitting.COMPRESSION) == null || slot < 0 || slot >= slots())
            return "Select a tray slot with Compression enabled.";
        var trial = clone();
        var band = trial.linked(slot);
        String result;
        if (band != null) {
            if (band.balance() > 0) return band.redeemable() ? "Withdraw the shared balance before unlinking."
                : "This recipe is unavailable. Restore the original provider.";
            var removing = band;
            trial.groups = java.util.Arrays.stream(trial.groups).filter(g -> g != removing).toArray(Compression[]::new);
            if (trial.groups.length == 0) trial.groups = null;
            result = "Released the empty slots.";
        } else {
            band = Compression.start(trial,slot);
            if (band == null) return drawer() ? "Choose a reversible stack with compatible following fronts."
                : "Select a reversible item with free or matching slots to its right.";
            for (short i = (short)band.first(); i < band.first() + band.span(); i++) {
                int amount = trial.units(i);
                if (amount > 0) trial.debit(i,amount);
            }
            var next = new java.util.ArrayList<Compression>();
            if (trial.groups != null) next.addAll(List.of(trial.groups));
            next.add(band);
            next.sort(java.util.Comparator.comparingInt(Compression::first));
            trial.groups = next.toArray(Compression[]::new);
            int first = drawer() ? band.first()/spec().stacks() : slot;
            result = (drawer() ? "Linked fronts " : "Linked slots ") + (first+1) + " to " + (first+band.width())
                + " share " + band.balance() + " base items.";
        }
        if (Packed.write(trial,new ItemStack(kind)) == null) return "Cannot safely save this group.";
        adopt(trial);
        touch();
        return result;
    }

    ItemStack visible(int slot) {
        var band = linked(slot);
        return band == null ? items.getItemStack((short)slot) : band.preview(slot,Integer.MAX_VALUE);
    }
    SimpleItemContainer gear() { return StoreGear.copy(gear, StoreGear.slots(spec())); }

    boolean gear(SimpleItemContainer tray) {
        if (!available() || !supportsGear() || !StoreGear.valid(spec(), tray)) return false;
        var next = StackScale.equipped(tray);
        if (!StackSpace.fits(space, items, next) || !Compression.valid(this, groups, tray, next)) return false;
        space = StackSpace.adjust(space, next, slots());
        gear = tray == null || tray.isEmpty() ? null : StoreGear.copy(tray, spec().sockets());
        fittingRevision = -1;
        touch();
        return true;
    }

    private boolean acceptsInput(ItemStack item) {
        return gear == null || Fitting.INPUT.allows(gear, item, items);
    }

    boolean allowsOutput(ItemStack item) {
        return Cargo.retained(item) && (gear == null || Fitting.OUTPUT.allows(gear, item, items));
    }

    void report(java.util.function.BiConsumer<ItemStack, Long> sink) {
        var totals = new java.util.LinkedHashMap<ItemStack, Long>();
        if (bulk != null) {
            for (int i = 0; i < (spec().compact() ? 1 : spec().compartments()); i++) {
                if (!reservedForVending(i) && count(i) > 0) totals.merge(sample(i), (long) count(i), Long::sum);
            }
        } else {
            for (short i = 0; i < slots(); i++) {
                var stack = items.getItemStack(i);
                if (Cargo.resolved(stack)) totals.merge(stack.withQuantity(1), (long) units(i), Long::sum);
            }
        }
        if (groups != null) for (var band : groups) {
            if (band.balance() > 0 && band.redeemable()) totals.merge(band.canonical(), (long)band.balance(), Long::sum);
        }
        totals.forEach((sample, n) -> { if (allowsOutput(sample)) sink.accept(sample, n); });
    }

    /** Only count what could be supplied. Blocked stock must not make a Return Tag report a full pack. */
    int quantity(ItemStack sample) {
        return withdrawAmount(sample, Integer.MAX_VALUE, true);
    }

    SignalReadings.Reading reading() {
        if (bulk != null) {
            int bins = spec().compact() ? 1 : spec().compartments();
            double fullness = 0;
            for (int i = 0; i < bins; i++) fullness += (double) count(i) / Math.max(1, capacity(i));
            int signal = -1;
            for (int i = 0; i < DrawerFittings.UTILITY_SLOTS; i++) {
                var tool = rack.tool(i);
                if (tool != null && tool.signal()) signal = Math.max(signal, new SignalReadings.Reading(
                    SignalReadings.Kind.ITEMS, count(tool.cell()), capacity(tool.cell())).level());
            }
            return new SignalReadings.Reading(SignalReadings.Kind.ITEMS, fullness, bins, signal);
        }
        double used = space == null ? SignalReadings.filledSlots(items, slots()) : space.fullness(items);
        if (groups != null) for (var band : groups) {
            if (band.redeemable()) used += (double)band.balance() / band.capacity(scale()) * band.span();
        }
        return new SignalReadings.Reading(SignalReadings.Kind.ITEMS, used, slots());
    }

    boolean bulk() { return bulk != null; }
    DrawerFittings fittings() { return rack; }
    public int capacity(int part) {
        var sample = sample(part);
        if (sample == null) return 0;
        var band = linked(start(part));
        if (band != null) return band.capacity(start(part),scale());
        return bulk != null ? bulk.capacity(this, part)
            : (int) Math.min(Integer.MAX_VALUE, (long) spec().stacks() * (scale() == null ? sample.getItem().getMaxStack() : scale().limit(sample)));
    }

    boolean fit(DrawerFittings next) {
        if (!intact() || !spec().rack() || next == null || !next.valid(spec().sockets())
                || !next.supports(spec().compartments(), false, spec().compact())) return false;
        if (bulk == null) {
            if (space != null && space.loaded()) return false;
            var balance = new BulkBalance();
            var totals = new int[4];
            var samples = new ItemStack[4];
            for (int p = 0; p < spec().compartments(); p++) {
                totals[p] = count(p);
                samples[p] = sample(p);
                if (totals[p] > 0 && totals[p] > next.capacity(capacity(p), samples[p].getItem().getMaxStack())) return false;
                if (!sealable(p, samples[p])) return false;
            }
            items = new SimpleItemContainer((short) spec().capacity());
            for (int p = 0; p < spec().compartments(); p++) balance.set(this, p, samples[p], totals[p]);
            space = null;
            bulk = balance;
        } else if (!rack.sameCapacity(next) && !bulk.fits(this, next)) return false;
        rack = next;
        touch();
        return true;
    }

    /** Never grow an unsealable variant to millions of loose drops. Verify nested data once,
     * when introducing a new sample, including the case where the player locks that front. */
    @SuppressWarnings("deprecation")
    private boolean sealable(int part, ItemStack item) {
        if (ItemStack.isEmpty(item) || item.getMetadata() == null || item.getMetadata().isEmpty()) return true;
        var trial = clone();
        trial.locks[part] = item.withQuantity(1);
        if (trial.bulk != null) trial.bulk.set(trial, part, item, 1);
        else trial.items.setItemStackForSlot((short) start(part), item.withQuantity(1), false);
        return Packed.write(trial, new ItemStack(kind)) != null;
    }

    private boolean accepts(ItemStack item) {
        return Cargo.allowed(item) && suitable(item);
    }

    private boolean suitable(ItemStack item) {
        if (!spec().armoury()) return true;
        var type = item.getItem();
        return type.getMaxStack() == 1 && (type.getArmor() != null || type.getTool() != null || type.getWeapon() != null);
    }

    boolean plannable() {
        return spec() != null && switch (spec().family()) {
            case CHEST, BARREL, TRUNK -> true;
            default -> false;
        };
    }

    SlotPlan plan() { return plan; }

    boolean importPlan(SlotPlan source, long expected) {
        var layout = source.fit(this);
        if (layout == null || revision() != expected) return false;
        var trial = clone();
        trial.plan = layout;
        if (!trial.available() || Packed.write(trial,new ItemStack(kind)) == null
                || !available() || revision() != expected) return false;
        plan = layout;
        touch();
        return true;
    }
    public boolean reserved(int index) { return plan != null && index >= 0 && index < slots() && plan.reserved(index); }
    public boolean excluded(int index) { return plan != null && index >= 0 && index < slots() && plan.fixed(index); }
    public int displaySlot() { return plan == null ? -1 : plan.display; }
    public int displayTurn() { return plan == null ? 0 : plan.turn; }
    public ItemStack remembered(int index) {
        return plan != null && index >= 0 && index < slots() ? plan.sample(index) : null;
    }
    String plan(String action, int index, ItemStack held) {
        if (!available() || !plannable() || index < 0 || index >= slots()) return "Select a tray slot.";
        if (linked(index) != null) return "Release this compression group before changing the slot.";
        var updated = plan == null ? new SlotPlan(slots()) : plan.copy(slots());
        var result = updated.change(action, index, items.getItemStack((short) index), held);
        if (space != null && updated.sample(index) != null && !Cargo.same(updated.sample(index), remembered(index))) {
            var trial = clone();
            trial.plan = updated;
            if (Packed.write(trial, new ItemStack(kind)) == null) return "The sample is too complex to save.";
        }
        plan = updated;
        touch();
        return result;
    }

    private boolean fittingsAvailable(StoreKind type) {
        if (gear == null) return true;
        long revision = FittingProviders.revision();
        if (fittingRevision != revision) {
            validGear = StoreGear.valid(type,gear);
            fittingRevision = revision;
        }
        return validGear;
    }

    boolean available() {
        refreshStacks();
        if (busy || invalidPlan || id == null || version != 1 || Finish.parse(finish) == null) return false;
        var type = spec();
        if (type == null || !fittingsAvailable(type)
                || Finish.parse(finish).regional() && type.family() != StoreKind.Family.BARREL
                || Finish.parse(finish).panels() != null && !Finish.panelHost(type)
                || slots() != type.capacity() || controller() != (items == null)
                || side < 0 || side >= Direction.values().length || name == null || name.length() > 28
                || partner != null && (type.family() != StoreKind.Family.CHEST || partner.equals(id))
                || (shut & ~4095) != 0 || (hidden >>> type.compartments()) != 0
                || (readout >>> (2 * type.compartments())) != 0 || style < 0 || style > 3
                || style != 0 && type.family() != StoreKind.Family.BARREL) return false;
        for (int i = 0; i < locks.length; i++) {
            if (locks[i] != null && (!drawer() || i >= type.compartments() || locks[i].getQuantity() != 1
                    || !Cargo.retained(locks[i], true))) return false;
        }
        return true;
    }

    /** Validate every physical slot before importing a payload or rebuilding a tray. */
    boolean intact() {
        return intact(false);
    }

    /** An old sealed tray may be opened for recovery, but cannot be newly sealed with another inventory inside. */
    boolean readableCargo() {
        return intact(true);
    }

    private boolean intact(boolean recovering) {
        if (!available() || controller() || !StackSpace.valid(space, items, gear)) return false;
        if (!Compression.valid(this, groups, gear, scale())) return false;
        if (plan != null && !plan.valid(this, recovering)) return false;
        if (!recovering) for (var lock : locks) if (lock != null && !Cargo.retained(lock)) return false;
        if (bulk != null) return bulk.valid(this, recovering);
        for (int part = 0; part < spec().compartments(); part++) {
            var sample = sample(part);
            for (short i = (short) start(part); i < end(part); i++) {
                var item = items.getItemStack(i);
                if (!ItemStack.isEmpty(item) && (!Cargo.retained(item, recovering) || !suitable(item)
                        || drawer() && !Cargo.same(item, sample))) return false;
            }
        }
        return true;
    }

    public ItemStack sample() { return sample(0); }
    public ItemStack sample(int part) {
        if (!drawer()) return null;
        if (bulk != null) return bulk.sample(this, part);
        var band = linked(start(part));
        if (band != null) return band.sample(start(part));
        if (locked(part)) return locks[part];
        for (short i = (short) start(part); i < end(part); i++) {
            var item = items.getItemStack(i);
            if (!ItemStack.isEmpty(item)) return item.withQuantity(1);
        }
        return null;
    }

    public int count(int part) {
        if (bulk != null) return bulk.count(this, part);
        if (drawer() && linked(start(part)) != null) return units(start(part));
        long total = 0;
        for (short i = (short) start(part); i < end(part); i++) {
            var band = linked(i);
            if (band == null || i == band.first()) total += units(i);
        }
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    boolean toggleLock(ItemStack template) { return toggleLock(0, template); }
    boolean toggleLock(int part, ItemStack template) {
        if (!available() || !drawer() || part < 0 || part >= spec().compartments()) return false;
        if (spec().compact()) {
            if (locked(0)) {
                locks[0] = null;
                rack = rack.disarm(-1);
                if (count(0) == 0) bulk.bind(null);
            } else {
                var low = sample(0);
                if (low == null) {
                    var chain = Compaction.eligible(template, spec().compartments());
                    if (chain == null) return false;
                    low = new ItemStack(chain.items().getFirst());
                    bulk.bind(chain);
                }
                if (!Cargo.allowed(low)) return false;
                locks[0] = low;
            }
            touch();
            return true;
        }
        if (locked(part)) {
            locks[part] = null;
            rack = rack.disarm(part);
        }
        else {
            var actual = sample(part);
            if (actual != null && !Cargo.allowed(actual)) return false;
            if (actual == null && (!Cargo.allowed(template) || bulk != null && !sealable(part, template))) return false;
            var next = actual == null ? template.withQuantity(1) : actual;
            if (space != null) {
                var trial = clone();
                trial.locks[part] = next;
                if (Packed.write(trial, new ItemStack(kind)) == null) return false;
            }
            locks[part] = next;
        }
        touch();
        return true;
    }

    void pair(UUID other, Direction direction) {
        partner = other;
        side = other == null ? 0 : direction.ordinal();
        touch();
    }

    void rename(String value) {
        name = value;
        touch();
    }

    void toggleDisplay(int part) {
        hidden ^= 1 << part;
        touch();
    }

    void cycleReadout(int part) {
        int shift = 2 * part;
        int mode = (readout >>> shift) & 3;
        readout ^= (mode ^ ((mode + 1) & 3)) << shift;
        touch();
    }

    void style(int value) {
        style = value;
        touch();
    }

    void finish(Finish value) {
        finish = value.code();
        touch();
    }

    // Two bits per world face. An unsided caller must be allowed on every face.
    public int closed(Direction face) {
        if (face != null) return (shut >> (2 * face.ordinal())) & 3;
        int result = 0;
        for (var d : Direction.ALL) result |= closed(d);
        return result;
    }

    void cycle(Direction face) {
        int shift = 2 * face.ordinal();
        shut ^= (closed(face) ^ ((closed(face) + 1) & 3)) << shift;
        touch();
    }

    /** Lower ranks get the first chance to accept a stack. */
    int priority(ItemStack item) {
        int best = 3;
        for (int i = 0; i < spec().compartments(); i++) {
            int rank = priority(i, item);
            if (rank >= 0) best = Math.min(rank, best);
        }
        return best == 3 ? -1 : best;
    }

    int routePriority(ItemStack item) {
        int best = 3;
        for (int p = 0; p < spec().compartments(); p++) {
            int rank = routePriority(p, item);
            if (rank >= 0) best = Math.min(best, rank);
        }
        return best == 3 ? -1 : best;
    }
    int routePriority(int part, ItemStack item) {
        int rank = priority(part, item);
        return rank == 0 && !drawer() ? 1 : rank;
    }

    int priority(int part, ItemStack item) {
        if (!accepts(item) || !acceptsInput(item)) return -1;
        if (bulk != null) {
            int rank = bulk.rank(this, part, item);
            return rank == 2 && !spec().compact() && !sealable(part, item) ? -1 : rank;
        }
        var band = group(item);
        if (band != null) return band.active() && band.part(item)==part ? 0 : -1;
        if (drawer() && linked(start(part)) != null) return -1;
        if (plan != null && plan.prefers(item)) return 0;
        if (!drawer()) return Cargo.count(items, item) == 0 ? 2 : 1;
        var sample = sample(part);
        if (sample == null) return 2;
        return Cargo.same(sample, item) ? (locked(part) ? 0 : 1) : -1;
    }

    /** A changed definition can make a paid tray withdrawal-only. This is never disposable overflow. */
    boolean acceptsIntake(ItemStack offer) {
        if (space != null && space.overfull(items)) return false;
        var band = group(offer);
        return band == null || band.active() && band.balance() <= band.capacity(scale());
    }

    /** A deliberate one-stack deposit or intake by the host's own collector. */
    int intake(int part, ItemStack item, boolean manual, boolean simulate, Disposal.Receipt receipt) {
        if (!available() || part < 0 || part >= spec().compartments() || priority(part,item) < 0 || !acceptsIntake(item)) return 0;
        return Disposal.admit(rule(Fitting.DISPOSAL), item, manual,
            () -> put(part, item, simulate, manual), simulate ? null : receipt);
    }

    int put(ItemStack item, boolean simulate) {
        return Wall.distribute(List.of(this), item, false, simulate);
    }

    /** Port consent is separate from manual disposal. Never use it for a refund or a paid order. */
    boolean portOverflow(ItemStack offer) {
        if (!available() || shared || !Cargo.allowed(offer)) return false;
        if (bulk != null) {
            for (int p = 0; p < spec().compartments(); p++) {
                if (drawerOverflow(p, offer)) return true;
            }
            return false;
        }
        return gear != null && Disposal.portOverflow(rule(Fitting.DISPOSAL),offer)
            && routePriority(offer) >= 0 && acceptsIntake(offer);
    }

    private boolean drawerOverflow(int part, ItemStack offer) {
        return !Disposal.preserving() && rack.discards(part, offer.getItemId()) && locked(part) && Cargo.same(sample(part), offer)
            && Disposal.eligible(offer) && Cargo.same(offer, new ItemStack(offer.getItemId()))
            && priority(part, offer) >= 0 && bulk.fits(this, rack);
    }

    int fromUtility(int part, ItemStack offer, boolean simulate) {
        int stored = put(part, offer, simulate);
        return stored < offer.getQuantity() && available() && bulk != null && drawerOverflow(part, offer)
            ? offer.getQuantity() : stored;
    }

    int put(int part, ItemStack item, boolean simulate) { return put(part,item,simulate,false); }

    boolean preserveSlot(int index) { return linked(index) != null || plan != null && (plan.skip(index) || plan.sample(index) != null); }

    private int offerBand(Compression band, ItemStack item, int n, boolean simulate) {
        int paid = band.offer(scale(),item,n,simulate);
        if (!simulate && paid > 0) touch();
        return paid;
    }

    int put(int part, ItemStack item, boolean simulate, boolean manual) {
        if (!available() || part < 0 || part >= spec().compartments() || priority(part, item) < 0) return 0;
        if (bulk != null) {
            int n = bulk.put(this, part, item, simulate);
            if (!simulate && n > 0) touch();
            return n;
        }
        var band = group(item);
        if (band != null) return offerBand(band,item,item.getQuantity(),simulate);
        int added = space != null ? scaledOffer(part, item, item.getQuantity(), simulate)
            : offerNative(part, item, simulate);
        if (!simulate && added > 0) {
            compactAfter(item, manual);
            touch();
        }
        return added;
    }

    private void compactAfter(ItemStack item, boolean manual) {
        var press = rule(Fitting.COMPACTOR);
        if (press != null) Compactor.after(press, advanced(Fitting.COMPACTOR), items, this::preserveSlot,
            item, manual, space, drawer() ? this : null);
    }

    private int offerNative(int part, ItemStack item, boolean simulate) {
        int first = start(part), last = end(part);
        if (plan == null) return Cargo.insert(items,item,i -> i < first || i >= last || linked(i) != null,simulate);
        return plan.insert(items,item,simulate,i -> linked(i) != null);
    }

    /** A counted store must always be sealable, including nested metadata on a replacement sample. */
    @SuppressWarnings("deprecation")
    private int scaledOffer(int part, ItemStack sample, int amount, boolean simulate) {
        if (sample.getMetadata() == null || sample.getMetadata().isEmpty())
            return fillScaled(part, sample, amount, simulate);
        var detached = clone();
        int n = detached.fillScaled(part, sample, amount, false);
        if (n == 0 || Packed.write(detached, new ItemStack(kind)) == null) return 0;
        if (!simulate) {
            items = detached.items;
            space = detached.space;
        }
        return n;
    }

    private int fillScaled(int part, ItemStack sample, int amount, boolean simulate) {
        int first = start(part), last = end(part);
        if (drawer()) amount = Math.min(amount, Integer.MAX_VALUE - count(part));
        if (plan == null) return space.offer(items, sample, amount, i -> i < first || i >= last || linked(i) != null, simulate);
        int n = space.offer(items, sample, amount, i -> !Cargo.same(plan.sample(i), sample), simulate);
        if (n == amount) return n;
        return n + space.offer(items, sample, amount - n, i -> linked(i) != null || plan.reserved(i) || Cargo.same(plan.sample(i), sample), simulate);
    }

    /** Return Tag moves the quoted variant without running a processor on the recipient. */
    int receive(int part, ItemStack sample, int amount) {
        if (amount <= 0 || !available() || priority(part, sample) < 0) return 0;
        var band = group(sample);
        if (band != null) return offerBand(band,sample,amount,false);
        int added;
        if (bulk != null) added = bulk.putAmount(this, part, sample, amount, false);
        else if (space != null) added = scaledOffer(part, sample, amount, false);
        else {
            added = 0;
            while (added < amount) {
                var stack = sample.withQuantity(Math.min(amount - added, sample.getItem().getMaxStack()));
                int n = offerNative(part, stack, false);
                if (n == 0) break;
                added += n;
            }
        }
        if (added > 0) touch();
        return added;
    }

    /** Network quantities may exceed one native stack. Physical slots never do. */
    int acceptAmount(ItemStack sample, int offered, boolean simulate) {
        if (offered <= 0 || !available() || controller() || !Cargo.allowed(sample)) return 0;
        var band = group(sample);
        if (band != null) return priority(band.part(sample),sample) < 0 ? 0 : offerBand(band,sample,offered,simulate);
        if (bulk != null) {
            int left = offered;
            for (int rank = 0; rank <= 2 && left > 0; rank++) {
                for (int part = 0; part < spec().compartments() && left > 0; part++) {
                    if (priority(part, sample) == rank) left -= bulk.putAmount(this, part, sample, left, simulate);
                }
            }
            if (!simulate && left < offered) touch();
            return offered - left;
        }
        if (space != null) {
            int left = offered;
            for (int rank = 0; rank <= 2 && left > 0; rank++) {
                for (int part = 0; part < spec().compartments() && left > 0; part++) {
                    if (priority(part, sample) == rank) left -= scaledOffer(part, sample, left, simulate);
                }
            }
            if (!simulate && left < offered) {
                compactAfter(sample, false);
                touch();
            }
            return offered - left;
        }
        int limit = sample.getItem().getMaxStack();
        if (offered <= limit) return put(sample.withQuantity(offered), simulate);
        if (simulate) return clone().acceptAmount(sample, offered, false);
        int left = offered;
        while (left > 0) {
            int n = Math.min(left, limit);
            int accepted = put(sample.withQuantity(n), false);
            left -= accepted;
            if (accepted < n || n == 0) break;
        }
        return offered - left;
    }

    // A compacting drawer has one physical balance regardless of the chosen vending form.
    boolean reservedForVending(int part) {
        return bulk != null && rack.provider(spec().compact() ? -1 : part) != null;
    }

    int withdrawAmount(ItemStack sample, int requested, boolean simulate) {
        if (requested <= 0 || !available() || controller() || !Cargo.allowed(sample) || !allowsOutput(sample)) return 0;
        int left = requested;
        if (bulk != null) {
            for (int i = 0; i < (spec().compact() ? 1 : spec().compartments()) && left > 0; i++) {
                if (reservedForVending(i) || !Cargo.same(sample(i), sample)) continue;
                int n = Math.min(count(i), left);
                if (!simulate && n > 0) bulk.remove(this, i, n);
                left -= n;
            }
        } else {
            for (short i = 0; i < items.getCapacity() && left > 0; i++) {
                var stack = items.getItemStack(i);
                if (!Cargo.same(stack, sample)) continue;
                int n = Math.min(left, units(i));
                if (!simulate) debit(i, n);
                left -= n;
            }
            var band = group(sample);
            if (left > 0 && band != null && band.form(sample) == 0 && band.redeemable()) {
                int n = Math.min(left, band.balance());
                if (!simulate) band.debit(band.first(), n);
                left -= n;
            }
        }
        if (!simulate && left < requested) touch();
        return requested - left;
    }

    ItemStack take(int max, Predicate<ItemStack> filter, boolean simulate) {
        return take(max, filter, simulate, false);
    }

    ItemStack take(int max, Predicate<ItemStack> filter, boolean simulate, boolean machineForms) {
        if (max <= 0 || !available() || controller()) return null;
        long before = revision;
        long policy = FittingProviders.revision();
        if (bulk != null) {
            // Ordinary pipes may request a reversible form. Stock queries and orders
            // see only the base, so no catalogue can sell the same units twice.
            boolean convert = machineForms && spec().compact();
            long recipes = convert ? Compaction.revision() : 0;
            int forms = spec().compact() && !convert ? 1 : spec().compartments();
            for (int p = 0; p < forms; p++) {
                if (reservedForVending(p)) continue;
                var stack = bulk.preview(this, p, max);
                if (stack == null) continue;
                int price = bulk.factor(this, p);
                if (price <= 0) continue;
                boolean accept = allowsOutput(stack) && filter.test(stack);
                if (before != revision || policy != FittingProviders.revision() || !available()
                        || convert && (recipes != Compaction.revision() || !stack.equals(bulk.preview(this, p, max)))) return null;
                if (!accept) continue;
                if (!simulate) {
                    bulk.remove(this, spec().compact() ? 0 : p, stack.getQuantity() * price);
                    touch();
                }
                return stack;
            }
            return null;
        }
        for (short i = 0; i < slots(); i++) {
            var band = linked(i);
            if (band != null && band.first() != i) continue;
            var stack = visible(i);
            if (!Cargo.resolved(stack)) continue;
            boolean accept = allowsOutput(stack) && filter.test(stack);
            if (before != revision || policy != FittingProviders.revision() || !available()) return null;
            if (!accept) continue;
            int n = Math.min(max, Math.min(stack.getQuantity(), stack.getItem().getMaxStack()));
            if (!simulate) {
                debit(i, n);
                touch();
            }
            return stack.withQuantity(n);
        }
        return null;
    }

    int withdraw(int slot, int limit, ItemPort receiver) {
        if (!available() || slot < 0 || slot >= slots() || limit <= 0) return 0;
        if (bulk != null) {
            int p = slot / spec().stacks();
            if (slot != start(p)) return 0;
            // A receiving port may unload its own recipes during insertion. Keep the quoted price.
            int price = bulk.factor(this, p);
            if (price <= 0) return 0;
            var offer = bulk.preview(this, p, limit);
            if (offer == null) return 0;
            busy = true;
            try {
                int n = receiver.insert(offer, false);
                if (n > 0) {
                    bulk.remove(this, spec().compact() ? 0 : p, n * price);
                    touch();
                }
                return n;
            } finally {
                busy = false;
            }
        }
        var stack = visible(slot);
        if (!Cargo.resolved(stack)) return 0;
        busy = true;
        try {
            // A formerly stackable partner item may now have one attached inventory.
            // Splitting that saved stack would copy its payload onto both halves.
            if (stack.getQuantity() > 1 && Cargo.recoverable(stack)
                    && (limit < stack.getQuantity() || receiver.insert(stack,true) != stack.getQuantity())) return 0;
            int n;
            if (space == null && linked(slot) == null) n = Containers.move(items, (short) slot, receiver, limit);
            else {
                n = receiver.insert(stack.withQuantity(Math.min(limit, stack.getQuantity())), false);
                if (n > 0) debit((short) slot, n);
            }
            if (n > 0) touch();
            return n;
        } finally {
            busy = false;
        }
    }

    Cabinet resized(StoreKind target) {
        if (!intact() || target == null || !target.equals(spec().upgrade(StoreKind.kit(target.tier())))) return null;
        var copy = new Cabinet();
        copy.adopt(this);
        copy.kind = target.id();
        if (gear != null) copy.gear = StoreGear.copy(gear, target.sockets());
        copy.items = new SimpleItemContainer((short) target.capacity());
        if (space != null) copy.space = new StackSpace(space.scale(), target.capacity());
        if (plan != null) copy.plan = plan.copy(target.capacity());
        if (copy.groups != null && target.family()==StoreKind.Family.LIMITED) {
            for (var group : copy.groups) group.resize(target.stacks());
        }
        for (int p = 0; p < spec().compartments(); p++) {
            for (int i = 0; i < spec().stacks(); i++) {
                var stack = items.getItemStack((short) (start(p) + i));
                if (ItemStack.isEmpty(stack)) continue;
                short slot = (short) (copy.start(p) + i);
                if (space == null) copy.items.setItemStackForSlot(slot, stack, false);
                else copy.space.record(copy.items, slot, stack, units(start(p) + i));
            }
        }
        copy.touch();
        return copy.intact() ? copy : null;
    }

    boolean sort() { return sort(java.util.Comparator.comparing(ItemStack::getItemId)); }

    /** Dry-run on two detached copies. The caller publishes both only after checking the live pair again. */
    static boolean sortPair(Cabinet first, Cabinet second, java.util.Comparator<ItemStack> order) {
        if (first == second || first.spec().family() != StoreKind.Family.CHEST || first.spec() != second.spec()
                || !first.id.equals(second.partner) || !second.id.equals(first.partner)) return false;
        record Entry(Cabinet from, ItemStack item, int quantity) {}
        var entries = new java.util.ArrayList<Entry>();
        var trays = List.of(first,second);
        for (var tray : trays) {
            if (!tray.intact() || tray.space != null && tray.space.overfull(tray.items)) return false;
            for (short slot = 0; slot < tray.slots(); slot++) {
                var stack = tray.items.getItemStack(slot);
                if (ItemStack.isEmpty(stack) || tray.linked(slot) != null || tray.plan != null && tray.plan.skip(slot)) continue;
                entries.add(new Entry(tray,stack,tray.units(slot)));
            }
        }
        entries.sort(java.util.Comparator.comparing(e -> e.item().withQuantity(e.quantity()), order));
        // Consult filters against the original stock, before any tray is cleared.
        var movable = new java.util.HashSet<Entry>();
        for (var entry : entries) {
            var other = entry.from == first ? second : first;
            if (entry.from.allowsOutput(entry.item) && other.accepts(entry.item)
                    && other.acceptsInput(entry.item) && other.group(entry.item)==null) movable.add(entry);
        }
        for (var tray : trays) for (short slot=0; slot<tray.slots(); slot++) {
            if (tray.linked(slot)!=null || tray.plan!=null && tray.plan.skip(slot)) continue;
            int n=tray.units(slot);
            if (n>0) StackSpace.take(tray.space,tray.items,slot,n);
        }
        for (var entry : entries) {
            int left=entry.quantity;
            for (var tray : trays) {
                if (tray!=entry.from && !movable.contains(entry)) continue;
                java.util.function.IntPredicate keep = i -> tray.linked(i)!=null || tray.plan!=null && tray.plan.skip(i);
                if (tray.space!=null) left-=tray.space.offer(tray.items,entry.item,left,keep,false);
                else for (int i=0; i<=tray.slots() && left>0; i++) {
                    int n=Math.min(left,entry.item.getItem().getMaxStack());
                    int added=Cargo.insert(tray.items,entry.item.withQuantity(n),keep,false);
                    left-=added;
                    if (added<n) break;
                }
                if (left==0) break;
            }
            if (left!=0) return false;
        }
        for (var tray : trays) {
            tray.touch();
            if (!tray.intact()) return false;
        }
        return true;
    }

    boolean sort(java.util.Comparator<ItemStack> order) {
        if (!intact()) return false;
        if (bulk != null) return true;
        if (space != null && space.overfull(items)) return false;
        var trial = new SimpleItemContainer(items.getCapacity());
        var counted = space == null ? null : new StackSpace(space.scale(), slots());
        record Entry(ItemStack item, int amount) {}
        for (int p = 0; p < spec().compartments(); p++) {
            int first = start(p), last = end(p);
            var stacks = new java.util.ArrayList<Entry>();
            for (short i = (short) first; i < last; i++) {
                var stack = items.getItemStack(i);
                if (ItemStack.isEmpty(stack)) continue;
                if (plan != null && plan.skip(i)) {
                    if (counted == null) trial.setItemStackForSlot(i, stack, false);
                    else counted.set(trial, i, stack, units(i));
                } else stacks.add(new Entry(stack, units(i)));
            }
            // Compare the quantities shown in the grid. Only the original native sample is paid into the new tray.
            stacks.sort(java.util.Comparator.comparing(e -> e.item().withQuantity(e.amount()), order));
            java.util.function.IntPredicate blocked = i -> i < first || i >= last || linked(i) != null || plan != null && plan.skip(i);
            for (var entry : stacks) {
                int moved = counted == null ? Cargo.insert(trial, entry.item, blocked, false)
                    : counted.offer(trial, entry.item, entry.amount, blocked, false);
                if (moved != entry.amount) return false;
            }
        }
        items = trial;
        space = counted;
        touch();
        return true;
    }

    void adopt(Cabinet trial) {
        kind = trial.kind;
        id = trial.id;
        version = trial.version;
        items = trial.items;
        revision = trial.revision;
        locks = trial.locks.clone();
        partner = trial.partner;
        side = trial.side;
        name = trial.name;
        hidden = trial.hidden;
        readout = trial.readout;
        style = trial.style;
        finish = trial.finish;
        invalidPlan = trial.invalidPlan;
        pendingRefresh = trial.pendingRefresh;
        rack = trial.rack.copy();
        links = trial.links;
        ticket = trial.ticket;
        shared = trial.shared;
        gear = trial.gear == null ? null : trial.gear();
        fittingRevision = -1;
        space = invalidPlan || trial.space == null ? trial.space : trial.space.copy();
        groups = invalidPlan ? trial.groups : Compression.copy(trial.groups);
        bulk = trial.bulk == null ? null : trial.bulk.copy();
        plan = invalidPlan || trial.plan == null ? trial.plan : trial.plan.copy(trial.slots());
        shut = trial.shut;
        signalEdit();
    }

    @Override public Cabinet clone() {
        var copy = new Cabinet();
        if (original != null) {
            copy.freeze(original);
            copy.id = id;
            return copy;
        }
        copy.adopt(this);
        if (items != null) {
            copy.items = new SimpleItemContainer(items.getCapacity());
            Containers.copy(items, copy.items);
        }
        return copy;
    }

    @Override public ItemPort port(Direction side) { return null; } // Access requires a world and a live placement.

    @Override public ItemPort port(World world, int x, int y, int z, Direction side) {
        return Wall.open(world, pack(x, y, z), side, null);
    }

    @Override public FluidPort fluidPort(Direction side) {
        var all = fluidPorts(side);
        return all.isEmpty() ? null : all.getFirst();
    }
    @Override public List<FluidPort> fluidPorts(Direction side) {
        if (!controller() || level == null || !level.isInThread() || at(level, at) != this) return List.of();
        var wall = Wall.open(level, at, side, null);
        return wall == null ? List.of() : Routes.fluids(wall);
    }
}
