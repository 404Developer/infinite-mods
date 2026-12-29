package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Detached edit of a single pack. Only the encoded stack owns the cargo. */
public final class Pack {
    public static final String FIELD = "Stowage_Field_Pack", IRON = "Stowage_Iron_Pack", KIT = "Stowage_Iron_Kit";
    public static final String TAG = "Stowage_Return_Tag", DEPOSIT = "Stowage_Deposit",
        RESTOCK = "Stowage_Restock", PICKUP = "Stowage_Pickup", REFILL = "Stowage_Refill";
    private static final List<String> SHELLS = StoreKind.TIERS.stream().map(t -> "Stowage_" + t + "_Pack").toList();
    private static final int[] SLOTS = {27, 45, 54, 81, 108, 120};
    private static final int[] SOCKETS = {1, 1, 2, 3, 5, 7};
    private static final Set<String> TRAYS = Set.of("Items", "Sockets", "List");
    static final KeyedCodec<UUID> HOME = new KeyedCodec<>("StowageHome", Codec.UUID_STRING);
    private static final String KEY = "StowagePack";
    private static final BuilderCodec<Pack> CODEC = BuilderCodec.builder(Pack.class, Pack::new)
        .append(new KeyedCodec<>("Version", Codec.INTEGER), (p, v) -> p.version = v, p -> p.version).add()
        .append(new KeyedCodec<>("Id", Codec.UUID_STRING), (p, v) -> p.id = v, p -> p.id).add()
        .append(new KeyedCodec<>("Items", SimpleItemContainer.CODEC), (p, v) -> p.items = v, p -> p.items).add()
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
    private String label;

    private Pack() {}

    static boolean fitting(ItemStack item) {
        var kind = Fitting.type(item);
        return kind != null && kind.portable && FittingRule.read(item) != null;
    }

    static boolean isPack(ItemStack item) {
        return !ItemStack.isEmpty(item) && SHELLS.contains(item.getItemId());
    }

    /** Avoid decoding a full pack on each idle tick just to discover an empty set of sockets. */
    @SuppressWarnings("deprecation")
    static boolean hasCollector(ItemStack shell, boolean placed) {
        if (!isPack(shell)) return false;
        var metadata = shell.getMetadata();
        if (metadata == null || !metadata.isDocument(KEY)) return false;
        var pack = metadata.getDocument(KEY);
        if (!pack.isDocument("Sockets")) return false;
        var tray = pack.getDocument("Sockets");
        if (!tray.isDocument("Items")) return false;
        for (var entry : tray.getDocument("Items").values()) {
            if (!entry.isDocument() || !entry.asDocument().isString("Id")) return true;
            var kind = Fitting.ITEMS.get(entry.asDocument().getString("Id").getValue());
            if (kind == Fitting.MAGNET || placed && (kind == Fitting.PICKUP || kind == Fitting.NEST)) return true;
        }
        return false;
    }

    static boolean isKit(String id) { return StoreKind.grade(id) >= 0; }

    /** Refuse a damaged or newer payload intact. A blank shell is the only source of a fresh pack. */
    public static Pack read(ItemStack shell) { return read(shell, false); }

    @SuppressWarnings("deprecation")
    private static Pack read(ItemStack shell, boolean nested) {
        if (!isPack(shell) || shell.getQuantity() != 1) return null;
        int tier = SHELLS.indexOf(shell.getItemId());
        if (shell.getMetadata() == null || !shell.getMetadata().containsKey(KEY)) {
            var empty = new Pack();
            if (tier > 0) empty.enlarge(tier);
            return empty;
        }
        try {
            var data = shell.getMetadata().getDocument(KEY);
            if (!data.isInt32("Version") || !data.isString("Id") || !data.isInt64("Protected")) return null;
            int format = data.getInt32("Version").getValue();
            if (format == 1) {
                if (data.containsKey("ProtectedHigh") || !(tier == 0 || IRON.equals(shell.getItemId()))) return null;
            } else if (format != 2 || !data.isInt64("ProtectedHigh")) return null;
            // A native tray with its slot map missing decodes as empty. Never write that over a damaged save.
            for (var key : TRAYS) {
                if (!data.isDocument(key) || !data.getDocument(key).isDocument("Items")) return null;
            }
            var pack = shell.getFromMetadataOrNull(DATA);
            if (pack == null || pack.version != format || pack.id == null || pack.targets.getCapacity() != 9
                    || pack.sockets.getCapacity() != SOCKETS[tier] || pack.items.getCapacity() != SLOTS[tier]
                    || SLOTS[tier] < Long.SIZE && pack.protectedSlots >>> SLOTS[tier] != 0
                    || pack.protectedHigh >>> Math.max(0, SLOTS[tier] - Long.SIZE) != 0) return null;
            // A native decoder can omit unrecognised fields or invalid slots. Do not migrate a lossy read.
            var roundTrip = CODEC.encode(pack).asDocument();
            if (format == 1) roundTrip.remove("ProtectedHigh");
            if (!roundTrip.equals(data)) return null;
            pack.grade = tier;
            pack.version = 2;
            if (pack.label != null && (!validLabel(pack.label) || pack.label.isBlank())) return null;
            var installed = new HashSet<Fitting>();
            for (var module : Containers.stacks(pack.sockets)) {
                if (!fitting(module) || !installed.add(Fitting.type(module))) return null;
            }
            var listed = new HashSet<ItemStack>();
            for (var target : Containers.stacks(pack.targets)) {
                if (!Cargo.automatic(target) || !listed.add(target.withQuantity(1))) return null;
            }
            if (nested && installed.contains(Fitting.NEST)) return null;
            var children = new HashSet<UUID>();
            children.add(pack.id);
            for (var stack : Containers.stacks(pack.items)) {
                if (Cargo.allowed(stack)) continue;
                if (nested || !isPack(stack) || !pack.fitted(Fitting.NEST.id) || stack.getMetadata() == null
                        || !stack.getMetadata().containsKey(KEY)) return null;
                var child = read(stack, true);
                if (child == null || !children.add(child.id)) return null;
            }
            return pack;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    public ItemStack write(ItemStack shell) {
        if (!isPack(shell) || shell.getQuantity() != 1 || SHELLS.indexOf(shell.getItemId()) > grade) return null;
        try {
            String upgraded = SHELLS.get(grade);
            if (!upgraded.equals(shell.getItemId())) shell = new ItemStack(upgraded, 1, shell.getMetadata());
            ItemStack result = shell.withMetadata(DATA, this);
            ItemMetadataValidation.requireValid(result.getMetadata());
            var check = read(result);
            if (check == null || !id.equals(check.id) || protectedSlots != check.protectedSlots || protectedHigh != check.protectedHigh
                    || !equal(items, check.items) || !equal(sockets, check.sockets) || !equal(targets, check.targets)) return null;
            return result;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static boolean equal(SimpleItemContainer a, SimpleItemContainer b) {
        return a.getCapacity() == b.getCapacity() && Cargo.grid(a, 0, a.getCapacity()).equals(Cargo.grid(b, 0, b.getCapacity()));
    }

    public boolean iron() { return IRON.equals(SHELLS.get(grade)); }
    public String name() { return label == null ? StoreKind.TIERS.get(grade) + " Pack" : label; }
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
    String modules() {
        if (sockets.isEmpty()) return "No fittings installed";
        return Containers.stacks(sockets).stream().map(s -> s.getItemId().substring("Stowage_".length()).replace('_', ' '))
            .collect(Collectors.joining("   "));
    }
    public UUID id() { return id; }
    public SimpleItemContainer items() { return items; }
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
        var larger = new SimpleItemContainer((short) SLOTS[target]);
        Containers.copy(items, larger);
        items = larger;
        var fittings = new SimpleItemContainer((short) SOCKETS[target]);
        Containers.copy(sockets, fittings);
        sockets = fittings;
        grade = target;
    }

    public boolean fitted(String name) {
        var kind = Fitting.ITEMS.get(name);
        if (kind == null || kind.active(sockets) == null) return false;
        return kind.id.equals(name) || kind.advanced(sockets.getItemStack(kind.index(sockets)));
    }

    public boolean fit(ItemStack module) {
        if (!fitting(module) || Fitting.type(module).index(sockets) >= 0) return false;
        for (short i = 0; i < sockets.getCapacity(); i++) {
            if (ItemStack.isEmpty(sockets.getItemStack(i))) {
                sockets.setItemStackForSlot(i, module, false);
                return true;
            }
        }
        return false;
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
        if (!Cargo.automatic(sample) || quantity < 0 || quantity > sample.getItem().getMaxStack()) return false;
        short slot = -1;
        for (short i = 0; i < targets.getCapacity(); i++) {
            var there = targets.getItemStack(i);
            if (Cargo.same(there, sample)) { slot = i; break; }
            if (slot < 0 && ItemStack.isEmpty(there)) slot = i;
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
    boolean output(ItemStack item) { return Fitting.OUTPUT.allows(sockets, item, items); }

    int insert(ItemStack offer) { return input(offer) ? Cargo.insert(items, offer, this::protectedSlot, false) : 0; }

    /** Only a deliberate edit can insert a child. Blank shells acquire an identity before insertion. */
    int manual(ItemStack offer) {
        if (!isPack(offer)) return input(offer) ? Cargo.insert(items, offer, 0, false) : 0;
        if (!fitted(Fitting.NEST.id)) return 0;
        var child = read(offer, true);
        if (child == null || id.equals(child.id)) return 0;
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
        var kind = Fitting.type(sockets.getItemStack(socket));
        return kind != null && (kind != Fitting.NEST || Containers.stacks(items).stream().noneMatch(Pack::isPack));
    }

    boolean configure(short slot, FittingRule rule) {
        if (slot < 0 || slot >= sockets.getCapacity() || rule.paused && !removable(slot)) return false;
        var current = sockets.getItemStack(slot);
        if (Fitting.type(current) == null) return false;
        var saved = rule.write(current);
        if (saved == null) return false;
        sockets.setItemStackForSlot(slot, saved, false);
        return true;
    }

    /** Top up an existing hotbar stack to its list target, or one native stack if unlisted. */
    int refill(ItemStack held) {
        if (!Cargo.automatic(held) || !permits(Fitting.REFILL, held)) return 0;
        int target = Cargo.count(targets, held);
        if (target == 0) target = held.getItem().getMaxStack();
        int missing = target - held.getQuantity();
        int moved = 0;
        for (short i = (short) (items.getCapacity() - 1); i >= 0 && moved < missing; i--) {
            var supply = items.getItemStack(i);
            if (protectedSlot(i) || !Cargo.same(supply, held)) continue;
            int take = Math.min(missing - moved, supply.getQuantity());
            Cargo.remove(items, i, take);
            moved += take;
        }
        return moved;
    }

    public int pickup(ItemStack offer) {
        if (!Cargo.automatic(offer) || !input(offer)) return 0;
        var nest = Fitting.NEST.active(sockets);
        boolean childrenFirst = nest != null && nest.childFirst;
        int n = childrenFirst ? childrenPickup(offer) : localPickup(offer);
        if (nest != null && n < offer.getQuantity()) {
            var rest = offer.withQuantity(offer.getQuantity() - n);
            n += childrenFirst ? localPickup(rest) : childrenPickup(rest);
        }
        return n;
    }

    private int localPickup(ItemStack offer) {
        var rule = Fitting.PICKUP.active(sockets);
        if (rule == null) return 0;
        boolean pass = rule.mode == FittingRule.Mode.DEFAULT
            ? Cargo.count(items, offer) > 0 || Cargo.count(targets, offer) > 0 : rule.matches(offer, items);
        return pass ? insert(offer) : 0;
    }

    private int childrenPickup(ItemStack offer) {
        int left = offer.getQuantity();
        for (short i = 0; i < items.getCapacity() && left > 0; i++) {
            var stack = items.getItemStack(i);
            if (protectedSlot(i) || !isPack(stack)) continue;
            var child = read(stack, true);
            if (child == null) continue;
            int n = child.localPickup(offer.withQuantity(left));
            if (n == 0) continue;
            var written = child.write(stack);
            if (written == null) continue;
            items.setItemStackForSlot(i, written, false);
            left -= n;
        }
        return offer.getQuantity() - left;
    }
}
