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
    private static final Set<String> FITTINGS = Set.of(DEPOSIT, RESTOCK, PICKUP, REFILL);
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
        .build();
    static final KeyedCodec<Pack> DATA = new KeyedCodec<>(KEY, CODEC);

    // The shell determines the tier. No saved field may grant space or unlock a higher tier.
    private int version = 2, grade;
    private UUID id = UUID.randomUUID();
    private SimpleItemContainer items = new SimpleItemContainer((short) 27);
    private SimpleItemContainer sockets = new SimpleItemContainer((short) 1);
    private SimpleItemContainer targets = new SimpleItemContainer((short) 9);
    private long protectedSlots, protectedHigh;

    private Pack() {}

    static boolean fitting(ItemStack item) {
        return !ItemStack.isEmpty(item) && FITTINGS.contains(item.getItemId()) && item.getQuantity() == 1;
    }

    static boolean isPack(ItemStack item) {
        return !ItemStack.isEmpty(item) && SHELLS.contains(item.getItemId());
    }

    static boolean isKit(String id) { return StoreKind.grade(id) >= 0; }

    /** Refuse a damaged or newer payload intact. A blank shell is the only source of a fresh pack. */
    @SuppressWarnings("deprecation")
    public static Pack read(ItemStack shell) {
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
            var installed = new HashSet<String>();
            for (var module : Containers.stacks(pack.sockets)) {
                if (!fitting(module) || !installed.add(module.getItemId())) return null;
            }
            var listed = new HashSet<ItemStack>();
            for (var target : Containers.stacks(pack.targets)) {
                if (!Cargo.automatic(target) || !listed.add(target.withQuantity(1))) return null;
            }
            for (var stack : Containers.stacks(pack.items)) if (!Cargo.allowed(stack)) return null;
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
    public String name() { return StoreKind.TIERS.get(grade) + " Pack"; }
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
        for (var module : Containers.stacks(sockets)) if (name.equals(module.getItemId())) return true;
        return false;
    }

    public boolean fit(ItemStack module) {
        if (!fitting(module) || fitted(module.getItemId())) return false;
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

    int insert(ItemStack offer) { return Cargo.insert(items, offer, this::protectedSlot, false); }

    /** Top up an existing hotbar stack to its list target, or one native stack if unlisted. */
    int refill(ItemStack held) {
        if (!fitted(REFILL) || !Cargo.automatic(held)) return 0;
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
        return fitted(PICKUP) && Cargo.automatic(offer)
            && (Cargo.count(items, offer) > 0 || Cargo.count(targets, offer) > 0) ? insert(offer) : 0;
    }
}
