package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Detached edit of a single pack. Only the encoded stack owns the cargo. */
public final class Pack {
    public static final String FIELD = "Stowage_Field_Pack", IRON = "Stowage_Iron_Pack", KIT = "Stowage_Iron_Kit";
    public static final String TAG = "Stowage_Return_Tag", DEPOSIT = "Stowage_Deposit",
        RESTOCK = "Stowage_Restock", PICKUP = "Stowage_Pickup", REFILL = "Stowage_Refill";
    private Finish.Shade shade = Finish.Shade.Natural, trim = Finish.Shade.Natural;
    private static final int[] SLOTS = {27, 45, 54, 81, 108, 120};
    private static final int[] SOCKETS = {1, 1, 2, 3, 5, 7};
    static int maxSockets() { return SOCKETS[SOCKETS.length-1]; }
    private static final Set<String> TRAYS = Set.of("Items", "Sockets", "List");
    static final KeyedCodec<UUID> HOME = new KeyedCodec<>("StowageHome", Codec.UUID_STRING);
    private static final String KEY = "StowagePack";
    private static final BuilderCodec<Pack> CODEC = BuilderCodec.builder(Pack.class, Pack::new)
        .append(new KeyedCodec<>("Version", Codec.INTEGER), (p, v) -> p.version = v, p -> p.version).add()
        .append(new KeyedCodec<>("Id", Codec.UUID_STRING), (p, v) -> p.id = v, p -> p.id).add()
        .append(new KeyedCodec<>("Items", SimpleItemContainer.CODEC), (p, v) -> p.items = v, p -> p.items).add()
        .append(new KeyedCodec<>("Scaled", StackSpace.CODEC), (p, v) -> p.space = v, p -> p.space).add()
        .append(new KeyedCodec<>("Layout", SlotPlan.CODEC), (p, v) -> p.layout = v, p -> p.layout).add()
        .append(new KeyedCodec<>("Sockets", SimpleItemContainer.CODEC), (p, v) -> p.sockets = v, p -> p.sockets).add()
        .append(new KeyedCodec<>("List", SimpleItemContainer.CODEC), (p, v) -> p.targets = v, p -> p.targets).add()
        .append(new KeyedCodec<>("Protected", Codec.LONG), (p, v) -> p.protectedSlots = v, p -> p.protectedSlots).add()
        .append(new KeyedCodec<>("ProtectedHigh", Codec.LONG), (p, v) -> p.protectedHigh = v, p -> p.protectedHigh).add()
        .append(new KeyedCodec<>("Label", Codec.STRING), (p, v) -> p.label = v, p -> p.label).add()
        .build();
    static final KeyedCodec<Pack> DATA = new KeyedCodec<>(KEY, CODEC);

    // The shell determines the tier. No saved field may grant space or unlock a higher tier.
    private int version = 2, grade;
    private UUID id = UUID.randomUUID();
    private SimpleItemContainer items = new SimpleItemContainer((short) 27);
    private SimpleItemContainer sockets = new SimpleItemContainer((short) 1);
    private SimpleItemContainer targets = new SimpleItemContainer((short) 9);
    private long protectedSlots, protectedHigh;
    private StackSpace space;
    private SlotPlan layout;
    private String label;

    private Pack() {}

    static boolean fitting(ItemStack item) {
        var kind = Fitting.type(item);
        return kind != null && kind.portable && FittingProviders.permits(item,FittingProviders.Host.PACK)
            && (kind != Fitting.STACK || StackScale.type(item).pack) && FittingRule.read(item) != null;
    }

    static boolean isPack(ItemStack item) {
        return !ItemStack.isEmpty(item) && PackCanvas.SHELLS.containsKey(item.getItemId());
    }

    /** Avoid decoding a full pack on each idle tick just to discover an empty set of sockets. */
    @SuppressWarnings("deprecation")
    static boolean hasCollector(ItemStack shell, boolean placed) {
        return hasModule(shell, kind -> kind == Fitting.MAGNET || placed && (kind == Fitting.PICKUP || kind == Fitting.NEST));
    }

    @SuppressWarnings("deprecation")
    static boolean hasModule(ItemStack shell, java.util.function.Predicate<Fitting> test) {
        if (!isPack(shell)) return false;
        var metadata = shell.getMetadata();
        if (metadata == null || !metadata.isDocument(KEY)) return false;
        var pack = metadata.getDocument(KEY);
        if (!pack.isDocument("Sockets")) return false;
        var tray = pack.getDocument("Sockets");
        if (!tray.isDocument("Items")) return false;
        for (var entry : tray.getDocument("Items").values()) {
            if (!entry.isDocument() || !entry.asDocument().isString("Id")) return true;
            var kind = Fitting.lookup(entry.asDocument().getString("Id").getValue());
            if (test.test(kind)) return true;
        }
        return false;
    }

    /** Read only the short fitting list before decoding a pack for automatic service. */
    @SuppressWarnings("deprecation")
    static boolean hasService(ItemStack shell) { return hasService(shell, false); }

    @SuppressWarnings("deprecation")
    static boolean hasService(ItemStack shell, boolean pumpOnly) {
        if (!isPack(shell)) return false;
        var meta = shell.getMetadata();
        if (meta == null || !meta.isDocument(KEY)) return false;
        var pack = meta.getDocument(KEY);
        if (!pack.isDocument("Sockets") || !pack.getDocument("Sockets").isDocument("Items")) return false;
        for (var value : pack.getDocument("Sockets").getDocument("Items").values()) {
            if (!value.isDocument() || !value.asDocument().isString("Id")) continue;
            var module = value.asDocument();
            var kind = Fitting.lookup(module.getString("Id").getValue());
            if (pumpOnly && kind == Fitting.PUMP) return true;
            if (pumpOnly || !PackUnit.role(kind)) continue;
            if (!module.isDocument("Metadata")) continue;
            var data = module.getDocument("Metadata");
            if (data.isDocument(FittingRule.KEY) && data.getDocument(FittingRule.KEY).isDocument("Unit")) {
                var unit = data.getDocument(FittingRule.KEY).getDocument("Unit");
                if (unit.isBoolean("Automatic") && unit.getBoolean("Automatic").getValue()) return true;
            }
        }
        return false;
    }

    static boolean isKit(String id) { return StoreKind.grade(id) >= 0; }

    /** Refuse a damaged or newer payload intact. A blank shell is the only source of a fresh pack. */
    public static Pack read(ItemStack shell) { return read(shell, false); }

    @SuppressWarnings("deprecation")
    private static Pack read(ItemStack shell, boolean nested) {
        if (!isPack(shell) || shell.getQuantity() != 1 || Channels.bound(shell)
                || Containers.hasAttachedInventory(shell)) return null;
        var canvas = PackCanvas.SHELLS.get(shell.getItemId());
        int tier = canvas.grade();
        if (shell.getMetadata() == null || !shell.getMetadata().containsKey(KEY)) {
            var empty = new Pack();
            empty.shade = canvas.shade();
            empty.trim = canvas.trim();
            if (tier > 0) empty.enlarge(tier);
            return empty;
        }
        try {
            var data = SaveNumbers.widen(shell.getMetadata().getDocument(KEY), "Protected");
            data = SaveNumbers.widen(data, "ProtectedHigh");
            if (!data.isInt32("Version") || !data.isString("Id") || !data.isInt64("Protected")) return null;
            int format = data.getInt32("Version").getValue();
            if (format == 1) {
                if (data.containsKey("ProtectedHigh") || !(FIELD.equals(shell.getItemId()) || IRON.equals(shell.getItemId()))) return null;
            } else if (format != 2 || !data.isInt64("ProtectedHigh")) return null;
            // A native tray with its slot map missing decodes as empty. Never write that over a damaged save.
            for (var key : TRAYS) {
                if (!data.isDocument(key) || !data.getDocument(key).isDocument("Items")) return null;
            }
            var pack = shell.getFromMetadataOrNull(DATA);
            if (pack == null || pack.sockets.getCapacity() != SOCKETS[tier]) return null;
            int capacity = SLOTS[tier] - PackUnit.space(pack.sockets);
            if (pack.version != format || pack.id == null || pack.targets.getCapacity() != 9
                    || pack.items.getCapacity() != capacity || capacity < 1
                    || capacity < Long.SIZE && pack.protectedSlots >>> capacity != 0
                    || pack.protectedHigh >>> Math.max(0, capacity - Long.SIZE) != 0) return null;
            // A native decoder can omit unrecognised fields or invalid slots. Do not migrate a lossy read.
            var roundTrip = CODEC.encode(pack).asDocument();
            if (format == 1) roundTrip.remove("ProtectedHigh");
            if (!roundTrip.equals(data)) return null;
            pack.grade = tier;
            pack.shade = canvas.shade();
            pack.trim = canvas.trim();
            pack.version = 2;
            if (pack.label != null && (!validLabel(pack.label) || pack.label.isBlank())) return null;
            var installed = new HashSet<Fitting>();
            int scales = 0;
            for (var module : Containers.stacks(pack.sockets)) {
                if (!fitting(module) || !FittingProviders.current(module,FittingProviders.Host.PACK)
                        || (Fitting.type(module) == Fitting.STACK ? ++scales > 3 : !installed.add(Fitting.type(module)))
                        || !WildsMark.valid(module, pack.id, nested)
                        || PackUnit.role(Fitting.type(module)) && !serviceFits(module, capacity)) return null;
            }
            var listed = new HashSet<ItemStack>();
            for (var target : Containers.stacks(pack.targets)) {
                // A restock target is a requested quantity, not a physical overstack.
                var sample = target.withQuantity(1);
                if (!Cargo.stackCandidate(sample) && !Cargo.withdrawalOnly(sample) || !listed.add(sample)) return null;
            }
            if (nested && installed.contains(Fitting.NEST) || !StackSpace.readable(pack.space, pack.items, pack.sockets)) return null;
            pack.space = StackSpace.restore(pack.space, pack.items);
            if (!StackSpace.valid(pack.space, pack.items, pack.sockets)
                    || pack.layout != null && !pack.layout.validPack(pack.items)) return null;
            var children = new HashSet<UUID>();
            children.add(pack.id);
            for (var stack : Containers.stacks(pack.items)) {
                if (Cargo.allowed(stack)) continue;
                if (Cargo.withdrawalOnly(stack) || Cargo.recoverable(stack)) {
                    if (pack.withdrawals == null) pack.withdrawals = new java.util.ArrayList<>();
                    pack.withdrawals.add(stack);
                    continue;
                }
                if (nested || !isPack(stack) || !pack.fitted(Fitting.NEST.id) || stack.getMetadata() == null
                        || !stack.getMetadata().containsKey(KEY)) return null;
                var child = read(stack, true);
                if (child == null || !children.add(child.id)) return null;
                if (child.withdrawals != null) {
                    if (pack.withdrawals == null) pack.withdrawals = new java.util.ArrayList<>();
                    pack.withdrawals.add(stack);
                }
            }
            return pack;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    // Withdrawal-only migration for older packs. The codec never serialises this derived list.
    private java.util.List<ItemStack> withdrawals;

    private boolean retainsOnly(Pack next) {
        if (next.withdrawals == null) return true;
        if (withdrawals == null) return false;
        var left = new java.util.ArrayList<>(withdrawals);
        return next.withdrawals.stream().allMatch(left::remove);
    }

    @SuppressWarnings("deprecation")
    public ItemStack write(ItemStack shell) {
        if (!isPack(shell) || shell.getQuantity() != 1 || PackCanvas.SHELLS.get(shell.getItemId()).grade() > grade) return null;
        try {
            if (!syncScale()) return null;
            if (withdrawals != null) {
                var original = read(shell);
                if (original == null || !id.equals(original.id) || !original.retainsOnly(this)) return null;
            }
            String upgraded = new PackCanvas(grade, shade, trim).id();
            if (!upgraded.equals(shell.getItemId())) {
                if (Containers.hasAttachedInventory(shell)) return null;
                shell = new ItemStack(upgraded, 1, shell.getMetadata());
            }
            ItemStack result = describe(shell.withMetadata(DATA, this));
            if (!RecoveryShell.fits(result)) return null;
            var check = read(result);
            if (check == null || check.shade != shade || check.trim != trim || check.grade != grade || !id.equals(check.id) || protectedSlots != check.protectedSlots || protectedHigh != check.protectedHigh
                    || !equal(items, check.items) || !equal(sockets, check.sockets) || !equal(targets, check.targets)
                    || !retainsOnly(check)) return null;
            return result;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static boolean equal(SimpleItemContainer a, SimpleItemContainer b) {
        return a.getCapacity() == b.getCapacity() && Cargo.grid(a, 0, a.getCapacity()).equals(Cargo.grid(b, 0, b.getCapacity()));
    }

    /** Keep foreign display overrides. Only update the summary owned by Stowage. */
    private ItemStack describe(ItemStack stack) {
        var previous = stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        if (previous != null) {
            var description = previous.getDescription();
            if (description == null || description.getRawText() == null
                    || !description.getRawText().startsWith("Stowage   /   ")) return stack;
        }
        var cargo = Containers.stacks(items);
        var summary = new StringBuilder("Stowage   /   ").append(cargo.size()).append(" of ")
            .append(items.getCapacity()).append(" slots   /   ").append(Containers.stacks(sockets).size())
            .append(" of ").append(sockets.getCapacity()).append(" fittings");
        if (trim != Finish.Shade.Natural)
            summary.append("\nCanvas ").append(shade.label).append("   /   Trim ").append(trim.label);
        WildsMark.describe(this, line -> summary.append("\n").append(line));
        for (var role : new Fitting[]{Fitting.TANK, Fitting.CELL}) {
            var unit = PackUnit.of(this, role);
            if (unit != null) summary.append("\n").append(unit.amount());
        }
        int shown = 0;
        for (short i = 0; i < items.getCapacity() && shown < 3; i++) {
            var item = items.getItemStack(i);
            if (ItemStack.isEmpty(item)) continue;
            shown++;
            var text = item.getItemId().replace('_', ' ');
            summary.append("\n").append(units(i)).append(" x ").append(text, 0, Math.min(48, text.length()));
        }
        if (cargo.size() > 3) summary.append("\n+ ").append(cargo.size() - 3).append(" more stacks");
        summary.append("\nSecondary or Open Pack to inspect.");
        return stack.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(Message.raw(name()), Message.raw(summary.toString())));
    }

    public boolean iron() { return grade == StoreKind.TIERS.indexOf("Iron"); }
    public Finish.Shade shade() { return shade; }

    public Finish.Shade trim() { return trim; }

    ItemStack recolour(ItemStack shell, Finish.Shade next, Finish.Shade accent) {
        if (!PackCanvas.SWATCHES.contains(next) || !PackCanvas.SWATCHES.contains(accent)) return null;
        var before = shade;
        var original = trim;
        shade = next;
        trim = accent;
        try { return write(shell); }
        finally { shade = before; trim = original; }
    }
    public String name() {
        return label == null ? StoreKind.TIERS.get(grade) + (shade == Finish.Shade.Natural ? "" : " " + shade.label)
            + " Pack" + (trim == Finish.Shade.Natural ? "" : " / " + trim.label) : label;
    }
    String label() { return label == null ? "" : label; }

    private static boolean validLabel(String value) {
        return value != null && value.length() <= 32 && value.strip().equals(value)
            && value.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT);
    }

    boolean rename(String value) {
        if (!validLabel(value)) return false;
        label = value.isEmpty() ? null : value;
        return true;
    }
    int pages() { return Math.ceilDiv(items.getCapacity(), 27); }
    String modules() { return modules("en-US"); }

    String modules(String language) {
        if (sockets.isEmpty()) return "No fittings installed";
        return Containers.stacks(sockets).stream().map(s -> Fitting.label(s, language))
            .collect(Collectors.joining("   "));
    }
    public UUID id() { return id; }
    /** Native stacks visible to the game. Use units for the full stock in a fitted slot. */
    public SimpleItemContainer items() { return items; }
    public int units(int slot) { return StackSpace.units(space, items, slot); }
    public long total(ItemStack sample) { return StackSpace.total(space, items, sample); }
    StackSpace space() { return space; }
    void debit(short slot, int count) { StackSpace.take(space, items, slot, count); }

    private boolean syncScale() {
        var next = StackScale.equipped(sockets);
        if (!StackSpace.fits(space, items, next)) return false;
        space = StackSpace.adjust(space, next, items.getCapacity());
        return true;
    }

    /** The old module remains in the socket unless every slot fits the replacement. */
    ItemStack replaceScale(ItemStack module) {
        short index = Fitting.STACK.index(sockets);
        if (index < 0 || Fitting.type(module) != Fitting.STACK || !fitting(module)) return null;
        var old = sockets.getItemStack(index);
        if (old.equals(module)) return null;
        sockets.setItemStackForSlot(index, module, false);
        if (syncScale()) return old;
        sockets.setItemStackForSlot(index, old, false);
        return null;
    }
    SimpleItemContainer sockets() { return sockets; }
    SimpleItemContainer targets() { return targets; }

    public boolean upgrade() { return upgrade(KIT); }

    public boolean upgrade(String kit) {
        int target = StoreKind.grade(kit);
        if (target <= grade) return false;
        enlarge(target);
        return true;
    }

    private void enlarge(int target) {
        var larger = new SimpleItemContainer((short) (SLOTS[target] - PackUnit.space(sockets)));
        Containers.copy(items, larger);
        items = larger;
        if (layout != null) layout = layout.copy(larger.getCapacity());
        if (space != null) space = space.copy(space.scale(), larger.getCapacity());
        var fittings = new SimpleItemContainer((short) SOCKETS[target]);
        Containers.copy(sockets, fittings);
        sockets = fittings;
        grade = target;
    }

    public boolean fitted(String name) {
        var kind = Fitting.lookup(name);
        if (kind == Fitting.STACK) {
            for (var module : Containers.stacks(sockets)) if (name.equals(module.getItemId())) {
                var rule = FittingRule.read(module);
                if (rule != null && !rule.paused) return true;
            }
            return false;
        }
        if (kind == null || kind.active(sockets) == null) return false;
        if (kind == Fitting.SUPPLY || !Fitting.ITEMS.containsKey(name)) return name.equals(sockets.getItemStack(kind.index(sockets)).getItemId());
        return kind.id.equals(name) || kind.advanced(sockets.getItemStack(kind.index(sockets)));
    }

    public boolean fit(ItemStack module) { return fit(module,null); }

    boolean fit(ItemStack module, com.hypixel.hytale.server.core.universe.PlayerRef actor) {
        if (!Supply.permitted(module,actor) || !fitting(module) || WildsMark.marked(module)) return false;
        if (Fitting.type(module) == Fitting.STACK ? !StackScale.room(sockets, 3) : Fitting.type(module).index(sockets) >= 0) return false;
        for (short i = 0; i < sockets.getCapacity(); i++) {
            if (ItemStack.isEmpty(sockets.getItemStack(i))) {
                var mounted = PackUnit.mount(module);
                if (mounted == null || !resize(items.getCapacity() - PackUnit.cost(module))) return false;
                sockets.setItemStackForSlot(i, mounted, false);
                if (Fitting.type(module) != Fitting.STACK || syncScale()) return true;
                sockets.setItemStackForSlot(i, ItemStack.EMPTY, false);
                return false;
            }
        }
        return false;
    }

    private static boolean serviceFits(ItemStack module, int capacity) {
        var rule = FittingRule.read(module);
        return rule != null && rule.unit != null && rule.unit.slot < capacity;
    }

    /** Trade whole rows for equipment. Never silently shift protected, occupied or selected service slots. */
    private boolean resize(int capacity) {
        if (capacity == items.getCapacity()) return true;
        if (capacity <= 0 || capacity > SLOTS[grade]) return false;
        if (capacity < items.getCapacity()) for (var module : Containers.stacks(sockets))
            if (PackUnit.role(Fitting.type(module)) && !serviceFits(module, capacity)) return false;
        for (int i = capacity; i < items.getCapacity(); i++) {
            if (protectedSlot(i) || excluded(i) || memory(i) != null || !ItemStack.isEmpty(items.getItemStack((short) i))) return false;
        }
        var resized = new SimpleItemContainer((short) capacity);
        for (short i = 0; i < Math.min(capacity, items.getCapacity()); i++) {
            var stack = items.getItemStack(i);
            if (!ItemStack.isEmpty(stack)) resized.setItemStackForSlot(i, stack, false);
        }
        items = resized;
        if (layout != null) layout = layout.copy(capacity);
        if (space != null) space = space.copy(space.scale(), capacity);
        return true;
    }

    boolean unfit(short socket) {
        if (!removable(socket) || WorkOrder.busy(sockets.getItemStack(socket))) return false;
        if (!resize(items.getCapacity() + PackUnit.cost(sockets.getItemStack(socket)))) return false;
        sockets.setItemStackForSlot(socket, ItemStack.EMPTY, false);
        return syncScale();
    }

    public boolean protect(int slot) {
        if (slot < 0 || slot >= items.getCapacity()) return false;
        if (slot < Long.SIZE) protectedSlots ^= 1L << slot;
        else protectedHigh ^= 1L << (slot - Long.SIZE);
        return protectedSlot(slot);
    }

    public boolean protectedSlot(int slot) {
        if (slot < 0 || slot >= items.getCapacity()) return false;
        return slot < Long.SIZE ? (protectedSlots & (1L << slot)) != 0
            : (protectedHigh & (1L << (slot - Long.SIZE))) != 0;
    }

    public boolean target(ItemStack sample, int quantity) {
        if (quantity < 0 || quantity > 0 && (!Cargo.automatic(sample) || quantity > sample.getItem().getMaxStack())) return false;
        short slot = -1;
        for (short i = 0; i < targets.getCapacity(); i++) {
            var there = targets.getItemStack(i);
            if (Cargo.same(there, sample)) { slot = i; break; }
            if (quantity > 0 && slot < 0 && ItemStack.isEmpty(there)) slot = i;
        }
        if (slot < 0) return false;
        targets.setItemStackForSlot(slot, quantity == 0 ? ItemStack.EMPTY : sample.withQuantity(quantity), false);
        return true;
    }

    boolean permits(Fitting action, ItemStack item) {
        var rule = action.active(sockets);
        return rule != null && rule.matches(item, items)
            && (action == Fitting.DEPOSIT || action == Fitting.REFILL ? output(item) : input(item));
    }

    boolean input(ItemStack item) { return Fitting.INPUT.allows(sockets, item, items); }

    ItemStack memory(int slot) { return layout == null ? null : layout.sample(slot); }
    boolean excluded(int slot) { return layout != null && layout.fixed(slot); }
    String plan(String action, int slot, ItemStack held) {
        if (slot < 0 || slot >= items.getCapacity()) return "Choose a cargo slot.";
        if (!"Remember".equals(action) && !"Exclude".equals(action)) return "Choose a slot setting.";
        var trial = layout == null ? new SlotPlan(items.getCapacity()) : layout.copy(items.getCapacity());
        String message = trial.change(action, slot, items.getItemStack((short) slot), held);
        if (trial.validPack(items)) layout = trial;
        return message;
    }

    /** Sort actual balances, leaving personal slots, carriers and service positions untouched. */
    boolean sort(java.util.Comparator<ItemStack> order) {
        if (space != null && space.overfull(items)) return false;
        var pinned = new java.util.BitSet(items.getCapacity());
        for (var module : Containers.stacks(sockets)) if (PackUnit.role(Fitting.type(module))) {
            var rule = FittingRule.read(module);
            if (rule != null && rule.unit != null) pinned.set(rule.unit.slot);
        }
        var next = new SimpleItemContainer(items.getCapacity());
        var quantities = space == null ? null : new StackSpace(space.scale(), items.getCapacity());
        record Entry(ItemStack item, int units) {}
        var movable = new java.util.ArrayList<Entry>();
        for (short i = 0; i < items.getCapacity(); i++) {
            var stack = items.getItemStack(i);
            if (protectedSlot(i) || excluded(i) || memory(i) != null || !ItemStack.isEmpty(stack) && !Cargo.allowed(stack))
                pinned.set(i);
            if (ItemStack.isEmpty(stack)) continue;
            if (!pinned.get(i)) movable.add(new Entry(stack, units(i)));
            else if (quantities == null) next.setItemStackForSlot(i, stack, false);
            else quantities.set(next, i, stack, units(i));
        }
        movable.sort(java.util.Comparator.comparing(e -> e.item().withQuantity(e.units()), order));
        for (var entry : movable) {
            int count = quantities == null ? Cargo.insert(next, entry.item(), pinned::get, false)
                : quantities.offer(next, entry.item(), entry.units(), pinned::get, false);
            if (count != entry.units()) return false;
        }
        items = next;
        space = quantities;
        return true;
    }
    boolean output(ItemStack item) { return Fitting.OUTPUT.allows(sockets, item, items); }

    int insert(ItemStack offer) { return input(offer) ? add(offer,false) : 0; }

    private int add(ItemStack offer, boolean byHand) {
        int n = store(offer, byHand);
        if (n > 0) {
            var press = Fitting.COMPACTOR.active(sockets);
            if (press != null) Compactor.after(press, fitted(Fitting.COMPACTOR.upgrade), items, this::protectedSlot, offer, byHand, space);
        }
        return n;
    }

    private int store(ItemStack offer, boolean byHand) {
        if (!Cargo.allowed(offer)) return 0;
        if (space != null) return storeScaled(offer, offer.getQuantity(), byHand);
        return layout == null ? Cargo.insert(items, offer, i -> !byHand && protectedSlot(i), false)
            : layout.insert(items, offer, false, i -> !byHand && protectedSlot(i));
    }

    private int storeScaled(ItemStack offer, int amount, boolean byHand) {
        if (layout == null) return space.offer(items, offer, amount, i -> !byHand && protectedSlot(i), false);
        int matched = space.offer(items, offer, amount, i -> !byHand && protectedSlot(i) || !Cargo.same(memory(i), offer), false);
        return matched + space.offer(items, offer, amount - matched,
            i -> !byHand && protectedSlot(i) || Cargo.same(memory(i), offer), false);
    }

    /** Packing lists must converge on the requested variant even with automatic processing fitted. */
    int restock(ItemStack offer) { return input(offer) ? store(offer, false) : 0; }

    int fromPort(ItemStack sample, int amount) {
        int stored = insertAmount(sample, amount);
        return stored < amount && Cargo.automatic(sample) && input(sample)
            && (space == null || !space.overfull(items))
            && Disposal.portOverflow(Fitting.DISPOSAL.active(sockets), sample) ? amount : stored;
    }

    int insertAmount(ItemStack sample, int amount) {
        if (amount <= 0 || !Cargo.automatic(sample) || !input(sample)) return 0;
        if (space != null) {
            int n = storeScaled(sample, amount, false);
            if (n > 0) Compactor.after(Fitting.COMPACTOR.active(sockets), fitted(Fitting.COMPACTOR.upgrade),
                items, this::protectedSlot, sample, false, space);
            return n;
        }
        int left = amount;
        while (left > 0) {
            int offer = Math.min(left, sample.getItem().getMaxStack());
            int n = insert(sample.withQuantity(offer));
            left -= n;
            if (n < offer || n == 0) break;
        }
        return amount - left;
    }

    int extractAmount(ItemStack sample, int requested) {
        if (requested <= 0 || !Cargo.automatic(sample) || !output(sample)) return 0;
        int left = requested;
        for (short i = 0; i < items.getCapacity() && left > 0; i++) {
            if (protectedSlot(i) || !Cargo.same(items.getItemStack(i), sample)) continue;
            int n = Math.min(units(i), left);
            debit(i, n);
            left -= n;
        }
        return requested - left;
    }

    int collect(ItemStack offer) {
        return gather(offer, true);
    }

    int manual(ItemStack offer) { return manual(offer, null); }

    /** Only a deliberate edit can insert a child. Blank shells acquire an identity before insertion. */
    int manual(ItemStack offer, Disposal.Receipt receipt) {
        if (space != null && space.overfull(items)) return 0;
        if (!isPack(offer)) return input(offer) ? Disposal.admit(Fitting.DISPOSAL.active(sockets), offer, true,
            () -> add(offer,true), receipt) : 0;
        if (!fitted(Fitting.NEST.id)) return 0;
        var child = read(offer, true);
        if (child == null || child.withdrawals != null || id.equals(child.id)) return 0;
        short empty = -1;
        for (short i = 0; i < items.getCapacity(); i++) {
            var here = items.getItemStack(i);
            if (ItemStack.isEmpty(here) && empty < 0) empty = i;
            if (!isPack(here)) continue;
            var other = read(here, true);
            if (other == null || child.id.equals(other.id)) return 0;
        }
        if (empty < 0) return 0;
        var written = child.write(offer);
        if (written == null) return 0;
        items.setItemStackForSlot(empty, written, false);
        return 1;
    }

    boolean removable(short socket) {
        if (socket < 0 || socket >= sockets.getCapacity()) return false;
        if (WildsMark.marked(sockets.getItemStack(socket)) || ReelDeck.occupied(sockets.getItemStack(socket))
                || Supply.occupied(sockets.getItemStack(socket))) return false;
        var kind = Fitting.type(sockets.getItemStack(socket));
        if (kind == Fitting.STACK) return StackSpace.fits(space, items, StackScale.equipped(sockets, socket));
        if (PackUnit.role(kind)) {
            var rule = FittingRule.read(sockets.getItemStack(socket));
            return rule != null && rule.unit != null && rule.unit.stored == 0;
        }
        return kind != null && (kind != Fitting.NEST || Containers.stacks(items).stream().noneMatch(Pack::isPack));
    }

    boolean configure(short slot, FittingRule rule) {
        if (slot < 0 || slot >= sockets.getCapacity() || rule.paused && !removable(slot)) return false;
        var current = sockets.getItemStack(slot);
        if (Fitting.type(current) == null) return false;
        var saved = rule.write(current);
        if (saved == null) return false;
        sockets.setItemStackForSlot(slot, saved, false);
        if (syncScale()) return true;
        sockets.setItemStackForSlot(slot, current, false);
        return false;
    }

    /** Top up an existing hotbar stack to its list target, or one native stack if unlisted. */
    int refill(ItemStack held) {
        return !Cargo.automatic(held) ? 0 : refill(held, held.getQuantity());
    }

    int refill(ItemStack held, int present) {
        if (present < 0 || !Cargo.automatic(held) || !permits(Fitting.REFILL, held)) return 0;
        int target = Cargo.count(targets, held);
        int normal = held.getItem().getMaxStack();
        int missing = (target == 0 ? normal : Math.min(target, normal)) - present;
        if (missing <= 0) return 0;
        var nest = Fitting.NEST.active(sockets);
        if (nest == null || !StowageSettings.current().shareNestedCargo()) return draw(held, missing);
        int moved = nest.childFirst ? childrenDraw(held,missing) : draw(held,missing);
        return moved + (nest.childFirst ? draw(held,missing-moved) : childrenDraw(held,missing-moved));
    }

    private int childrenDraw(ItemStack held, int missing) {
        int moved = 0;
        for (short i = 0; i < items.getCapacity() && moved < missing; i++) {
            var shell = items.getItemStack(i);
            if (protectedSlot(i) || !isPack(shell)) continue;
            var child = read(shell,true);
            if (child == null || !child.output(held)) continue;
            int paid = child.draw(held,missing-moved);
            if (paid == 0) continue;
            var changed = child.write(shell);
            if (changed != null && items.setItemStackForSlot(i,changed,false).succeeded()) moved += paid;
        }
        return moved;
    }

    private int draw(ItemStack held, int missing) {
        int moved = 0;
        for (short i = (short) (items.getCapacity() - 1); i >= 0 && moved < missing; i--) {
            var supply = items.getItemStack(i);
            if (protectedSlot(i) || !Cargo.same(supply, held)) continue;
            int take = Math.min(missing - moved, supply.getQuantity());
            debit(i, take);
            moved += take;
        }
        return moved;
    }

    public int pickup(ItemStack offer) {
        return gather(offer, false);
    }

    /** Pay parent overflow only after trying every permitted physical destination. */
    private int gather(ItemStack offer, boolean magnet) {
        if (!Cargo.automatic(offer) || !input(offer) || space != null && space.overfull(items)) return 0;
        var nest = Fitting.NEST.active(sockets);
        boolean local = magnet || matchesPickup(offer);
        if (!local) return nest == null ? 0 : childrenPickup(offer, false);
        return Disposal.admit(Fitting.DISPOSAL.active(sockets), offer, false, () -> {
            if (nest == null) return insert(offer);
            int n = nest.childFirst ? childrenPickup(offer,true) : insert(offer);
            if (n >= offer.getQuantity()) return n;
            var rest = offer.withQuantity(offer.getQuantity()-n);
            return n + (nest.childFirst ? insert(rest) : childrenPickup(rest,true));
        }, null);
    }

    private boolean matchesPickup(ItemStack offer) {
        var rule = Fitting.PICKUP.active(sockets);
        if (rule == null) return false;
        return rule.mode == FittingRule.Mode.DEFAULT
            ? Cargo.count(items, offer) > 0 || Cargo.count(targets, offer) > 0 : rule.matches(offer, items);
    }

    private int childrenPickup(ItemStack offer, boolean inherited) {
        var settings = StowageSettings.current();
        boolean share = inherited && settings.shareNestedCargo();
        if (!share && !settings.nestedFittings()) return 0;
        int left = offer.getQuantity();
        for (short i = 0; i < items.getCapacity() && left > 0; i++) {
            var stack = items.getItemStack(i);
            if (protectedSlot(i) || !isPack(stack)) continue;
            var child = read(stack, true);
            if (child == null || !child.input(offer)) continue;
            boolean fitted = settings.nestedFittings() && Fitting.PICKUP.index(child.sockets) >= 0;
            if (fitted ? !child.matchesPickup(offer) : !share) continue;
            var part = offer.withQuantity(left);
            int n = fitted ? child.collect(part) : child.insert(part);
            if (n == 0) continue;
            var written = child.write(stack);
            if (written == null || !items.setItemStackForSlot(i, written, false).succeeded()) continue;
            left -= n;
        }
        return offer.getQuantity() - left;
    }
}
