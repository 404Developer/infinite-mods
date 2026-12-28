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
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The sole persistent owner of each store. A controller has no inventory. */
public final class Cabinet implements Component<ChunkStore>, ItemPorts {
    public static final String CHEST = "Stowage_Field_Chest", DRAWER = "Stowage_Drawer",
        CONTROLLER = "Stowage_Store_Controller";
    static ComponentType<ChunkStore, Cabinet> type;
    static final BuilderCodec<Cabinet> CODEC = BuilderCodec.builder(Cabinet.class, Cabinet::new)
        .documentation("Stowage store or local controller.")
        .append(new KeyedCodec<>("Kind", Codec.STRING), (c, v) -> c.kind = v, c -> c.kind)
        .documentation("Base block ID.").add()
        .append(new KeyedCodec<>("Version", Codec.INTEGER), (c, v) -> c.version = v, c -> c.version)
        .documentation("Save format version.").add()
        .append(new KeyedCodec<>("Id", Codec.UUID_STRING), (c, v) -> c.id = v, c -> c.id)
        .documentation("Stable identity assigned on placement.").add()
        .append(new KeyedCodec<>("Revision", Codec.LONG), (c, v) -> c.revision = v, c -> c.revision)
        .documentation("Changes to contents or sample.").add()
        .append(new KeyedCodec<>("Items", SimpleItemContainer.CODEC), (c, v) -> c.items = v, c -> c.items)
        .documentation("Real native stacks, including their metadata.").add()
        .append(new KeyedCodec<>("Lock", ItemStack.CODEC), (c, v) -> c.lock = v, c -> c.lock)
        .documentation("Non-consumable drawer template retained at zero.").add()
        .afterDecode(Cabinet::initialise).build();

    private String kind;
    private int version = 1;
    UUID id;
    private long revision;
    private SimpleItemContainer items;
    private ItemStack lock;
    boolean busy;
    long labelRevision = -1;
    Direction labelFace;

    public static boolean toggleLock(World world, long pos, UUID actor, ItemStack sample) {
        var port = Wall.open(world, pos, null, actor);
        if (port == null || !port.root.toggleLock(sample)) return false;
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        return true;
    }

    private void initialise() {
        // Missing trays are normal on asset templates only. Never initialise over a damaged save.
        if (id == null && items == null && (drawer() || CHEST.equals(kind))) {
            items = new SimpleItemContainer((short) (drawer() ? 32 : 27));
        }
    }

    public static Cabinet at(World world, long pos) {
        return BlockEntities.get(type, world, x(pos), y(pos), z(pos));
    }

    public UUID id() { return id; }
    public long revision() { return revision; }
    public boolean drawer() { return DRAWER.equals(kind); }
    public boolean controller() { return CONTROLLER.equals(kind); }
    public boolean locked() { return lock != null; }
    public int slots() { return items == null ? 0 : items.getCapacity(); }
    public List<ItemStack> contents() { return items == null ? List.of() : Containers.stacks(items); }
    SimpleItemContainer items() { return items; }

    boolean available() {
        if (busy || id == null || version != 1) return false;
        if (controller()) return items == null && lock == null;
        if (drawer()) return slots() == 32 && (lock == null || lock.getQuantity() == 1 && Cargo.allowed(lock));
        return CHEST.equals(kind) && slots() == 27 && lock == null;
    }

    public ItemStack sample() {
        if (lock != null || !drawer()) return lock;
        for (short i = 0; i < slots(); i++) {
            var item = items.getItemStack(i);
            if (!ItemStack.isEmpty(item)) return item.withQuantity(1);
        }
        return null;
    }

    boolean toggleLock(ItemStack template) {
        if (!available() || !drawer()) return false;
        if (locked()) lock = null;
        else {
            var actual = sample();
            if (actual == null && !Cargo.allowed(template)) return false;
            lock = actual == null ? template.withQuantity(1) : actual;
        }
        revision++;
        return true;
    }

    /** A higher number means a less specific destination. */
    int priority(ItemStack item) {
        if (!drawer()) return Cargo.count(items, item) == 0 ? 2 : 1;
        var sample = sample();
        if (sample == null) return 2;
        return Cargo.same(sample, item) ? (locked() ? 0 : 1) : -1;
    }

    int put(ItemStack item, boolean simulate) {
        if (!available() || controller() || priority(item) < 0) return 0;
        int added = Cargo.insert(items, item, 0, simulate);
        if (!simulate && added > 0) revision++;
        return added;
    }

    ItemStack take(int max, Predicate<ItemStack> filter, boolean simulate) {
        if (max <= 0 || !available() || controller()) return null;
        long before = revision;
        for (short i = 0; i < slots(); i++) {
            var stack = items.getItemStack(i);
            if (ItemStack.isEmpty(stack) || !stack.isValid()) continue;
            boolean accept = filter.test(stack);
            if (before != revision || !available()) return null;
            if (!accept) continue;
            int n = Math.min(max, Math.min(stack.getQuantity(), stack.getItem().getMaxStack()));
            if (!simulate) {
                Cargo.remove(items, i, n);
                revision++;
            }
            return stack.withQuantity(n);
        }
        return null;
    }

    int withdraw(int slot, int limit, ItemPort receiver) {
        if (!available() || slot < 0 || slot >= slots() || limit <= 0) return 0;
        var stack = items.getItemStack((short) slot);
        if (ItemStack.isEmpty(stack) || !stack.isValid()) return 0;
        busy = true;
        try {
            int n = Containers.move(items, (short) slot, receiver, limit);
            if (n > 0) revision++;
            return n;
        } finally {
            busy = false;
        }
    }

    void adopt(Cabinet trial) {
        items = trial.items;
        revision = trial.revision;
    }

    @Override public Cabinet clone() {
        var copy = new Cabinet();
        copy.kind = kind;
        copy.id = id;
        copy.version = version;
        copy.revision = revision;
        copy.lock = lock;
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
}
