package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.StorageTransfer;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.ObjLongConsumer;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Keeps a block's energy when it's broken: the item it drops as holds it (see {@link ItemEnergy}),
 * and the block has it again once that's placed.
 *
 * <p>The server allows one system per class, so make a subclass for each component; an anonymous
 * one is enough: {@code new KeepEnergy<>(type, "My_Battery", MyBattery::setEnergy) {}}.
 */
public abstract class KeepEnergy<T extends Component<ChunkStore>> extends RefSystem<ChunkStore> {
    /**
     * How long a broken block's item, or a block that's placed, may take to turn up, in ticks. It's
     * less than it takes before a player can pick the item up.
     */
    private static final int WAIT = 10;
    /** How far from the middle of a broken block its item may be by then. */
    private static final double REACH = 2;

    private static final List<KeepEnergy<?>> KEEPERS = new CopyOnWriteArrayList<>();
    private static final Queue<Awaited> AWAITED = new ConcurrentLinkedQueue<>();

    private final ComponentType<ChunkStore, T> type;
    private final Set<String> items;
    private final ObjLongConsumer<T> setEnergy;
    private final Query<ChunkStore> query;

    /**
     * @param type the component of the blocks whose energy is kept: it must implement {@link EnergyStorage}
     * @param item the item that such a block drops
     * @param setEnergy sets how much energy the component holds, which is never more than it can
     */
    protected KeepEnergy(@Nonnull ComponentType<ChunkStore, T> type, @Nonnull String item, @Nonnull ObjLongConsumer<T> setEnergy) {
        this(type, Set.of(item), setEnergy);
    }

    /** @param items as {@code item}, for a component that more than one kind of block has: what each of them drops */
    protected KeepEnergy(@Nonnull ComponentType<ChunkStore, T> type, @Nonnull Set<String> items, @Nonnull ObjLongConsumer<T> setEnergy) {
        this.type = type;
        this.items = Set.copyOf(items);
        this.setEnergy = setEnergy;
        this.query = Query.and(BlockModule.BlockStateInfo.getComponentType(), type);
        KEEPERS.add(this);
    }

    @Override
    public Query<ChunkStore> getQuery() {
        return query;
    }

    @Override
    public void onEntityAdded(
        @Nonnull Ref<ChunkStore> ref,
        @Nonnull AddReason reason,
        @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer
    ) {}

    @Override
    public void onEntityRemove(
        @Nonnull Ref<ChunkStore> ref,
        @Nonnull RemoveReason reason,
        @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer
    ) {
        if (reason != RemoveReason.REMOVE) {
            return; // Its chunk unloaded, holding it still; or a builder took it back.
        }
        Vector3i pos = BlockEntities.position(ref, commandBuffer);
        if (commandBuffer.getComponent(ref, type) instanceof EnergyStorage storage && storage.getAmount() > 0 && pos != null) {
            World world = commandBuffer.getExternalData().getWorld();
            if (StorageTransfer.moving(world, BlockPos.pack(pos.x, pos.y, pos.z))) return;
            AWAITED.add(new Drop(world, pos, items, storage.getAmount(), storage.getCapacity()));
        }
    }

    /** A player is placing a block. If its item holds energy, the block gets it once it's there. */
    public static void place(@Nonnull World world, @Nonnull PlaceBlockEvent event) {
        long energy = ItemEnergy.get(event.getItemInHand());
        if (energy > 0 && !event.isCancelled() && keeper(world, event.getTargetBlock()) == null) {
            AWAITED.add(new Placed(world, event, energy));
        }
    }

    /** Each tick: sees to what's been broken or placed in a world. */
    static void tick(@Nonnull World world) {
        AWAITED.removeIf(awaited -> awaited.world == world && awaited.tick());
    }

    /** What keeps the energy of the block there, or null. */
    private static KeepEnergy<?> keeper(World world, Vector3i pos) {
        for (KeepEnergy<?> keeper : KEEPERS) {
            if (BlockEntities.get(keeper.type, world, pos.x, pos.y, pos.z) != null) {
                return keeper;
            }
        }
        return null;
    }

    /** Charge the item can carry back, even before removable upgrades are fitted again. */
    protected long restoreCapacity(T block, EnergyStorage storage) {
        return storage.getCapacity();
    }

    private void fill(World world, Vector3i pos, long energy) {
        T block = BlockEntities.get(type, world, pos.x, pos.y, pos.z);
        if (block instanceof EnergyStorage storage) {
            setEnergy.accept(block, Math.min(storage.getAmount() + energy, restoreCapacity(block, storage)));
            BlockEntities.markChanged(world, pos.x, pos.y, pos.z);
        }
    }

    /** Something that's due to turn up in a world. */
    private abstract static class Awaited {
        final World world;
        private int ticks;

        Awaited(World world) {
            this.world = world;
        }

        /** Whether it's been seen to, or needn't be waited for any longer. */
        boolean tick() {
            return ++ticks > WAIT || seen();
        }

        /** Sees to it if it's there; returns whether it was. */
        abstract boolean seen();
    }

    /** The item of a block that was broken. */
    private static final class Drop extends Awaited {
        private final Vector3d middle;
        private final Set<String> items;
        private final long energy;
        private final long capacity;

        Drop(World world, Vector3i pos, Set<String> items, long energy, long capacity) {
            super(world);
            this.middle = new Vector3d(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5);
            this.items = items;
            this.energy = energy;
            this.capacity = capacity;
        }

        @Override
        boolean seen() {
            return DroppedItems.change(world, middle, REACH, stack ->
                items.contains(stack.getItemId()) && stack.getQuantity() == 1 && ItemEnergy.get(stack) == 0
                    ? ItemEnergy.with(stack, energy, capacity)
                    : null);
        }
    }

    /** A block placed from an item that holds energy. */
    private static final class Placed extends Awaited {
        private final PlaceBlockEvent event;
        private final long energy;

        Placed(World world, PlaceBlockEvent event, long energy) {
            super(world);
            this.event = event;
            this.energy = energy;
        }

        @Override
        boolean seen() {
            if (event.isCancelled()) {
                return true;
            }
            Vector3i pos = event.getTargetBlock();
            KeepEnergy<?> keeper = keeper(world, pos);
            if (keeper == null) {
                return false;
            }
            keeper.fill(world, pos, energy);
            return true;
        }
    }

    /** Runs when a player places any block, before it's placed. */
    static final class PlacingSystem extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        PlacingSystem() {
            super(PlaceBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull PlaceBlockEvent event) {
            if (event.getChunkGrid().isMainChunkGrid()) {
                place(store.getExternalData().getWorld(), event);
            }
        }
    }
}
