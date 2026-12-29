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
        .append(new KeyedCodec<>("Name", Codec.STRING), (c, v) -> c.name = v, c -> c.name)
        .documentation("Player label.").add()
        .afterDecode(Cabinet::initialise).build();

    private String kind;
    private int version = 1;
    UUID id;
    private long revision;
    private SimpleItemContainer items;
    private ItemStack[] locks = new ItemStack[4];
    private UUID partner;
    private int side, shut, hidden, readout, style;
    private String name = "";
    private String finish = "";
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
        if (id == null && items == null && spec() != null && !controller()) {
            items = new SimpleItemContainer((short) spec().capacity());
        }
    }

    public static Cabinet at(World world, long pos) {
        return BlockEntities.get(type, world, x(pos), y(pos), z(pos));
    }

    public UUID id() { return id; }
    public long revision() { return revision; }
    public StoreKind spec() { return StoreKind.of(kind); }
    public boolean drawer() { return spec() != null && spec().divided(); }
    public boolean controller() { return CONTROLLER.equals(kind); }
    public boolean locked() { return locked(0); }
    public boolean locked(int part) { return locks[part] != null; }
    public String name() { return name; }
    public UUID partner() { return partner; }
    public Direction side() { return Direction.values()[side]; }
    public boolean hidden(int part) { return (hidden & (1 << part)) != 0; }
    public boolean showAmount(int part) { return (readout & (1 << (2 * part))) == 0; }
    public boolean showFill(int part) { return (readout & (2 << (2 * part))) == 0; }
    public int style() { return style; }
    public String finish() { return finish; }
    public int start(int part) { return spec().stacks() * part; }
    public int end(int part) { return start(part + 1); }
    public int slots() { return items == null ? 0 : items.getCapacity(); }
    public List<ItemStack> contents() { return items == null ? List.of() : Containers.stacks(items); }
    SimpleItemContainer items() { return items; }

    boolean available() {
        if (busy || id == null || version != 1 || Finish.parse(finish) == null) return false;
        var type = spec();
        if (type == null || slots() != type.capacity() || controller() != (items == null)
                || side < 0 || side >= Direction.values().length || name == null || name.length() > 28
                || partner != null && (type.family() != StoreKind.Family.CHEST || partner.equals(id))
                || (shut & ~4095) != 0 || (hidden >>> type.compartments()) != 0
                || (readout >>> (2 * type.compartments())) != 0 || style < 0 || style > 3
                || style != 0 && type.family() != StoreKind.Family.BARREL) return false;
        for (int i = 0; i < locks.length; i++) {
            if (locks[i] != null && (!drawer() || i >= type.compartments() || locks[i].getQuantity() != 1
                    || !Cargo.allowed(locks[i]))) return false;
        }
        return true;
    }

    /** Validate every physical slot before importing a payload or rebuilding a tray. */
    boolean intact() {
        if (!available() || controller()) return false;
        for (int part = 0; part < spec().compartments(); part++) {
            var sample = sample(part);
            for (short i = (short) start(part); i < end(part); i++) {
                var item = items.getItemStack(i);
                if (!ItemStack.isEmpty(item) && (!Cargo.allowed(item) || drawer() && !Cargo.same(item, sample))) return false;
            }
        }
        return true;
    }

    public ItemStack sample() { return sample(0); }
    public ItemStack sample(int part) {
        if (!drawer()) return null;
        if (locked(part)) return locks[part];
        for (short i = (short) start(part); i < end(part); i++) {
            var item = items.getItemStack(i);
            if (!ItemStack.isEmpty(item)) return item.withQuantity(1);
        }
        return null;
    }

    public int count(int part) {
        int total = 0;
        for (short i = (short) start(part); i < end(part); i++) {
            var item = items.getItemStack(i);
            if (!ItemStack.isEmpty(item)) total += item.getQuantity();
        }
        return total;
    }

    boolean toggleLock(ItemStack template) { return toggleLock(0, template); }
    boolean toggleLock(int part, ItemStack template) {
        if (!available() || !drawer() || part < 0 || part >= spec().compartments()) return false;
        if (locked(part)) locks[part] = null;
        else {
            var actual = sample(part);
            if (actual == null && !Cargo.allowed(template)) return false;
            locks[part] = actual == null ? template.withQuantity(1) : actual;
        }
        revision++;
        return true;
    }

    void pair(UUID other, Direction direction) {
        partner = other;
        side = other == null ? 0 : direction.ordinal();
        revision++;
    }

    void rename(String value) {
        name = value;
        revision++;
    }

    void toggleDisplay(int part) {
        hidden ^= 1 << part;
        revision++;
    }

    void cycleReadout(int part) {
        int shift = 2 * part;
        int mode = (readout >>> shift) & 3;
        readout ^= (mode ^ ((mode + 1) & 3)) << shift;
        revision++;
    }

    void style(int value) {
        style = value;
        revision++;
    }

    void finish(Finish value) {
        finish = value.code();
        revision++;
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
        revision++;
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

    int priority(int part, ItemStack item) {
        if (!drawer()) return Cargo.count(items, item) == 0 ? 2 : 1;
        var sample = sample(part);
        if (sample == null) return 2;
        return Cargo.same(sample, item) ? (locked(part) ? 0 : 1) : -1;
    }

    int put(ItemStack item, boolean simulate) {
        return Wall.distribute(List.of(this), item, false, simulate);
    }

    int put(int part, ItemStack item, boolean simulate) {
        if (!available() || part < 0 || part >= spec().compartments() || priority(part, item) < 0) return 0;
        int first = start(part), last = end(part);
        int added = Cargo.insert(items, item, i -> i < first || i >= last, simulate);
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

    Cabinet resized(StoreKind target) {
        if (!intact() || target == null || !target.equals(spec().upgrade(StoreKind.kit(target.tier())))) return null;
        var copy = new Cabinet();
        copy.adopt(this);
        copy.kind = target.id();
        copy.items = new SimpleItemContainer((short) target.capacity());
        for (int p = 0; p < spec().compartments(); p++) {
            for (int i = 0; i < spec().stacks(); i++) {
                var stack = items.getItemStack((short) (start(p) + i));
                if (!ItemStack.isEmpty(stack)) copy.items.setItemStackForSlot((short) (copy.start(p) + i), stack, false);
            }
        }
        copy.revision++;
        return copy.intact() ? copy : null;
    }

    boolean sort() { return sort(java.util.Comparator.comparing(ItemStack::getItemId)); }

    boolean sort(java.util.Comparator<ItemStack> order) {
        if (!intact()) return false;
        var trial = new SimpleItemContainer(items.getCapacity());
        for (int p = 0; p < spec().compartments(); p++) {
            int first = start(p), last = end(p);
            var stacks = Cargo.grid(items, first, last - first);
            stacks.removeIf(stack -> ItemStack.isEmpty(stack));
            stacks.sort(order);
            for (var stack : stacks) {
                if (Cargo.insert(trial, stack, i -> i < first || i >= last, false) != stack.getQuantity()) return false;
            }
        }
        items = trial;
        revision++;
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
        shut = trial.shut;
    }

    @Override public Cabinet clone() {
        var copy = new Cabinet();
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
}
