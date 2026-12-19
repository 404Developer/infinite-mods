package com.hytaleinfinite.api.world;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;

/**
 * A single closed storage block in a world-thread move. Keep each slot, including holes and
 * metadata. Never transplant the old component or its listeners to a new chunk.
 */
public final class StorageTransfer {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private record Moving(World world, java.util.function.LongPredicate includes) {}
    private static final ScopedValue<Moving> MOVING = ScopedValue.newInstance();

    // A page owns its watch. Closing the page must not pin an unloaded container or its world.
    private static final Set<Watch> WATCHES = Collections.newSetFromMap(new WeakHashMap<>());

    public static final class Watch {
        private final World world;
        private long pos;
        private ItemContainer slots;

        private Watch(World world, long pos, ItemContainer slots) {
            this.world = world;
            this.pos = pos;
            this.slots = slots;
        }

        public long pos() { return pos; }

        /** A different chest in the same cell never inherits this view. */
        @Nullable public ItemContainer live() {
            return world.isInThread() && storage(world, pos) == slots ? slots : null;
        }
    }

    @Nullable public static Watch watch(World world, long pos) {
        var slots = world.isInThread() ? storage(world, pos) : null;
        if (slots == null) return null;
        var watch = new Watch(world, pos, slots);
        synchronized (WATCHES) { WATCHES.add(watch); }
        return watch;
    }

    /** Publish only a complete permutation. A chain of identical boxes advances each watch once. */
    static void landed(World world, ArrayList<StorageTransfer> moves) {
        if (moves.isEmpty()) return;
        synchronized (WATCHES) {
            for (var watch : WATCHES) {
                if (watch.world != world) continue;
                for (var move : moves) {
                    if (watch.pos != move.from || watch.slots != move.source) continue;
                    watch.pos = move.to;
                    watch.slots = move.destination;
                    break;
                }
            }
        }
    }

    /** Removal observers can distinguish a moving shell from a block being broken, including rollback. */
    public static boolean moving(World world, long pos) {
        return MOVING.isBound() && MOVING.get().world == world && MOVING.get().includes.test(pos);
    }

    public static boolean during(World world, java.util.function.LongPredicate includes, BooleanSupplier change) {
        if (!world.isInThread()) return false;
        return ScopedValue.where(MOVING, new Moving(world, includes)).call(change::getAsBoolean);
    }

    static boolean during(World world, ArrayList<StorageTransfer> boxes, BooleanSupplier change) {
        if (boxes.isEmpty()) return change.getAsBoolean();
        return during(world, pos -> {
            for (var box : boxes) if (box.from == pos || box.to == pos) return true;
            return false;
        }, change);
    }

    @Nullable private final BlockMotion.Settings details;
    private final long from;
    private final long to;
    private final int setting;
    private final ItemContainer source;
    private final ItemContainer contents;
    private ItemContainer destination;
    private boolean lifted;
    private boolean installed;

    private StorageTransfer(long from, long to, ItemContainer source, int setting, @Nullable BlockMotion.Settings details) {
        this.details = details;
        this.setting = setting;
        this.from = from;
        this.to = to;
        this.source = source;
        contents = new SimpleItemContainer(source.getCapacity());
        Containers.copy(source, contents);
    }

    /**
     * Move local slots with a custom block transaction, including overlapping columns. The writer
     * restores its own partial changes on failure. Undo runs only after a successful write if a
     * destination inventory cannot accept its original slots. All callbacks run on the world thread.
     */
    public static boolean carry(World world, Map<Long, Long> moves, BooleanSupplier write, Runnable undo) {
        if (!world.isInThread()) return false;
        if (moves.isEmpty()) return write.getAsBoolean();
        var boxes = new ArrayList<StorageTransfer>(moves.size());
        var destinations = new HashSet<Long>();
        for (var entry : moves.entrySet()) {
            var transfer = plan(world, entry.getKey(), entry.getValue());
            if (transfer == null || !destinations.add(entry.getValue())) return false;
            boxes.add(transfer);
        }
        return during(world, boxes, () -> exchange(world, boxes, write, undo));
    }

    private static boolean exchange(World world, ArrayList<StorageTransfer> boxes, BooleanSupplier write, Runnable undo) {
        boolean written = false, committed = false;
        try {
            for (var box : boxes) if (!box.lift(world)) return false;
            if (!write.getAsBoolean()) return false;
            written = true;
            for (var box : boxes) if (!box.reserve(world)) return false;
            for (var box : boxes) if (!box.install(world)) return false;
            landed(world, boxes);
            committed = true;
            return true;
        } catch (RuntimeException failure) {
            LOGGER.atWarning().withCause(failure).log("A storage move failed in world %s", world.getName());
            return false;
        } finally {
            if (!committed) {
                for (var box : boxes) box.withdraw();
                try {
                    if (written) undo.run();
                } finally {
                    for (var box : boxes) box.restore(world);
                }
            }
        }
    }

    /** Reject unresolved loot, open windows, multi-cell furniture and other kinds of saved data. */
    @Nullable
    static ItemContainer storage(World world, long pos) {
        return candidate(world, pos, false);
    }

    /** A preview must neither close a viewer's window nor expose its inventory to the carrier. */
    static boolean canCarry(World world, long pos) {
        return candidate(world, pos, true) != null;
    }

    @Nullable
    private static ItemContainer candidate(World world, long pos, boolean allowViewers) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        BlockType type = Blocks.type(world, x, y, z);
        var special = BlockMotion.registeredStorage(type);
        if (special != null) {
            var slots = special.access().slots(world, x, y, z);
            return slots != null && slots.getCapacity() == special.capacity() && Blocks.spaces(world, x, y, z).length == 1
                ? slots : null;
        }
        var block = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x, y, z);
        if (block == null || block.getDroplist() != null && !block.getDroplist().isBlank()
                || !allowViewers && !block.getWindows().isEmpty() || block.getItemContainer() == null) return null;
        if (type == null || type.isState() && !"CloseWindow".equals(type.getCurrentInteractionState())
                && !(allowViewers && "OpenWindow".equals(type.getCurrentInteractionState()))) return null;
        var template = BlockMotion.storageTemplate(type);
        if (template == null || Blocks.spaces(world, x, y, z).length != 1
                || block.getCapacity() != template.getCapacity()
                || block.isStayOpenWhenEmpty() != template.isStayOpenWhenEmpty()) return null;
        return block.getItemContainer();
    }

    /** Invalidate the actual player windows before relinquishing the original slots. */
    static boolean closeViewers(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var box = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x, y, z);
        if (box == null) return false;
        var store = world.getEntityStore().getStore();
        for (var entry : new ArrayList<>(box.getWindows().entrySet())) {
            var window = entry.getValue();
            var player = window == null ? null : window.getPlayerRef();
            var ref = player == null ? null : player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != store || !player.getUuid().equals(entry.getKey())) return false;
            var body = store.getComponent(ref, Player.getComponentType());
            if (body == null || body.getWindowManager().getWindow(window.getId()) != window) return false;
            body.getWindowManager().closeWindow(ref, window.getId(), store);
        }
        if (!box.getWindows().isEmpty() || BlockEntities.get(ItemContainerBlock.getComponentType(), world, x, y, z) != box)
            return false;
        if ("OpenWindow".equals(Blocks.state(world, x, y, z)) && !Blocks.setState(world, x, y, z, "CloseWindow")) return false;
        return storage(world, pos) == box.getItemContainer();
    }

    @Nullable
    static StorageTransfer plan(World world, long from, long to) {
        var source = storage(world, from);
        if (source == null) return null;
        var special = BlockMotion.registeredStorage(Blocks.type(world, BlockPos.x(from), BlockPos.y(from), BlockPos.z(from)));
        var details = special == null ? null : special.access().details(world, from);
        return new StorageTransfer(from, to, source, BlockMotion.storageSetting(world, from), details);
    }

    private boolean matches(ItemContainer inventory) {
        if (inventory.getCapacity() != contents.getCapacity()) return false;
        for (short i = 0; i < contents.getCapacity(); i++) {
            if (!Objects.equals(contents.getItemStack(i), inventory.getItemStack(i))) return false;
        }
        return true;
    }

    /** Empty every old inventory before any block changes, including overlapping destinations. */
    boolean lift(World world) {
        if (storage(world, from) != source || !matches(source) || BlockMotion.storageSetting(world, from) != setting) return false;
        lifted = true;
        source.clear();
        return source.isEmpty();
    }

    boolean reserve(World world) {
        destination = storage(world, to);
        return destination != null && destination.isEmpty() && destination.getCapacity() == contents.getCapacity();
    }

    boolean install(World world) {
        if (storage(world, to) != destination || !destination.isEmpty()
                || !BlockMotion.restoreStorageSetting(world, to, setting)
                || details != null && !details.restore(world, to)) return false;
        installed = true;
        Containers.copy(contents, destination);
        BlockEntities.markChanged(world, BlockPos.x(to), BlockPos.y(to), BlockPos.z(to));
        return matches(destination);
    }

    void withdraw() {
        if (installed) destination.clear();
    }

    void restore(World world) {
        if (!lifted) return;
        var original = storage(world, from);
        if (original != null && original.getCapacity() == contents.getCapacity() && (original == source || original.isEmpty())) {
            if (!BlockMotion.restoreStorageSetting(world, from, setting)
                    || details != null && !details.restore(world, from)) {
                LOGGER.atWarning().log("Could not restore inventory settings at %s in %s", BlockPos.toString(from), world.getName());
            }
            original.clear();
            Containers.copy(contents, original);
            BlockEntities.markChanged(world, BlockPos.x(from), BlockPos.y(from), BlockPos.z(from));
            return;
        }
        // A neighbouring update took the reserved cell during rollback. Never overwrite the new owner.
        LOGGER.atSevere().log("Returning cargo from a failed move at %s in %s", BlockPos.toString(from), world.getName());
        DroppedItems.scatter(world, BlockPos.x(from), BlockPos.y(from), BlockPos.z(from), Containers.stacks(contents));
    }
}
