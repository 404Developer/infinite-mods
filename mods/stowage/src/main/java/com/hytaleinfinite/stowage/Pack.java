package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Detached edit of a single pack. Only the encoded stack owns the cargo. */
public final class Pack {
    public static final String FIELD = "Stowage_Field_Pack", IRON = "Stowage_Iron_Pack", KIT = "Stowage_Iron_Kit";
    public static final String TAG = "Stowage_Return_Tag", DEPOSIT = "Stowage_Deposit",
        RESTOCK = "Stowage_Restock", PICKUP = "Stowage_Pickup";
    private static final Set<String> FITTINGS = Set.of(DEPOSIT, RESTOCK, PICKUP);
    private static final Set<String> TRAYS = Set.of("Items", "Sockets", "List");
    static final KeyedCodec<UUID> HOME = new KeyedCodec<>("StowageHome", Codec.UUID_STRING);
    private static final String KEY = "StowagePack";
    static final KeyedCodec<Pack> DATA = new KeyedCodec<>(KEY, BuilderCodec.builder(Pack.class, Pack::new)
        .append(new KeyedCodec<>("Version", Codec.INTEGER), (p, v) -> p.version = v, p -> p.version).add()
        .append(new KeyedCodec<>("Id", Codec.UUID_STRING), (p, v) -> p.id = v, p -> p.id).add()
        .append(new KeyedCodec<>("Items", SimpleItemContainer.CODEC), (p, v) -> p.items = v, p -> p.items).add()
        .append(new KeyedCodec<>("Sockets", SimpleItemContainer.CODEC), (p, v) -> p.sockets = v, p -> p.sockets).add()
        .append(new KeyedCodec<>("List", SimpleItemContainer.CODEC), (p, v) -> p.targets = v, p -> p.targets).add()
        .append(new KeyedCodec<>("Protected", Codec.LONG), (p, v) -> p.protectedSlots = v, p -> p.protectedSlots).add()
        .build());

    private int version = 1;
    private UUID id = UUID.randomUUID();
    private SimpleItemContainer items = new SimpleItemContainer((short) 27);
    private SimpleItemContainer sockets = new SimpleItemContainer((short) 1);
    private SimpleItemContainer targets = new SimpleItemContainer((short) 9);
    private long protectedSlots;

    private Pack() {}

    static boolean fitting(ItemStack item) {
        return !ItemStack.isEmpty(item) && FITTINGS.contains(item.getItemId()) && item.getQuantity() == 1;
    }

    static boolean isPack(ItemStack item) {
        return !ItemStack.isEmpty(item) && (FIELD.equals(item.getItemId()) || IRON.equals(item.getItemId()));
    }

    /** Refuse a damaged or newer payload intact. A blank shell is the only source of a fresh pack. */
    @SuppressWarnings("deprecation")
    public static Pack read(ItemStack shell) {
        if (!isPack(shell) || shell.getQuantity() != 1) return null;
        boolean iron = IRON.equals(shell.getItemId());
        if (shell.getMetadata() == null || !shell.getMetadata().containsKey(KEY)) {
            var empty = new Pack();
            if (iron) empty.upgrade();
            return empty;
        }
        try {
            var data = shell.getMetadata().getDocument(KEY);
            if (!data.containsKey("Version") || !data.containsKey("Id") || !data.containsKey("Protected")) return null;
            // A native tray with its slot map missing decodes as empty. Never write that over a damaged save.
            for (var key : TRAYS) {
                if (!data.isDocument(key) || !data.getDocument(key).isDocument("Items")) return null;
            }
            var pack = shell.getFromMetadataOrNull(DATA);
            if (pack == null || pack.version != 1 || pack.id == null || pack.targets.getCapacity() != 9
                    || pack.sockets.getCapacity() != (iron ? 2 : 1) || pack.items.getCapacity() != (iron ? 54 : 27)
                    || pack.protectedSlots >>> pack.items.getCapacity() != 0) return null;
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
        if (!isPack(shell) || shell.getQuantity() != 1 || IRON.equals(shell.getItemId()) && !iron()) return null;
        try {
            if (iron() && FIELD.equals(shell.getItemId())) shell = new ItemStack(IRON, 1, shell.getMetadata());
            ItemStack result = shell.withMetadata(DATA, this);
            ItemMetadataValidation.requireValid(result.getMetadata());
            var check = read(result);
            if (check == null || !id.equals(check.id) || protectedSlots != check.protectedSlots
                    || !equal(items, check.items) || !equal(sockets, check.sockets) || !equal(targets, check.targets)) return null;
            return result;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static boolean equal(SimpleItemContainer a, SimpleItemContainer b) {
        return a.getCapacity() == b.getCapacity() && Cargo.grid(a, 0, a.getCapacity()).equals(Cargo.grid(b, 0, b.getCapacity()));
    }

    public boolean iron() { return items.getCapacity() == 54; }
    public UUID id() { return id; }
    public SimpleItemContainer items() { return items; }
    SimpleItemContainer sockets() { return sockets; }
    SimpleItemContainer targets() { return targets; }

    public boolean upgrade() {
        if (iron()) return false;
        var larger = new SimpleItemContainer((short) 54);
        Containers.copy(items, larger);
        items = larger;
        var pair = new SimpleItemContainer((short) 2);
        Containers.copy(sockets, pair);
        sockets = pair;
        return true;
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
        protectedSlots ^= 1L << slot;
        return protectedSlot(slot);
    }

    public boolean protectedSlot(int slot) { return (protectedSlots & (1L << slot)) != 0; }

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

    int insert(ItemStack offer) { return Cargo.insert(items, offer, protectedSlots, false); }

    public int pickup(ItemStack offer) {
        return fitted(PICKUP) && Cargo.automatic(offer)
            && (Cargo.count(items, offer) > 0 || Cargo.count(targets, offer) > 0) ? insert(offer) : 0;
    }
}
