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
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.StorageTransfer;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.ObjLongConsumer;
import java.util.function.UnaryOperator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Keeps a block's energy when it's broken: the item it drops as holds it (see {@link ItemEnergy}),
 * and the block has it again once that's placed.
 *
 * <p>The server allows one system per class, so make a subclass for each component; an anonymous
 * one is enough: {@code new KeepEnergy<>(type, "My_Battery", MyBattery::setEnergy) {}}.
 */
public abstract class KeepEnergy<T extends Component<ChunkStore>> extends RefSystem<ChunkStore> {
    private static final List<KeepEnergy<?>> KEEPERS = new CopyOnWriteArrayList<>();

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
    ) {
        var pos = BlockEntities.position(ref, commandBuffer);
        if (pos == null) return;
        var item = BlockDrops.placed(store.getExternalData().getWorld(), pos, reason);
        if (item == null || !items.contains(item.getItemId())) return;
        T block = commandBuffer.getComponent(ref, type);
        if (!(block instanceof EnergyStorage storage)) return;
        long current = storage.getAmount();
        long room = Math.max(0, restoreCapacity(block, storage) - current);
        restoreEnergy(block, item, current + Math.min(ItemEnergy.get(item), room));
        commandBuffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType()).markNeedsSaving();
    }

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
        T block = commandBuffer.getComponent(ref, type);
        if (block instanceof EnergyStorage storage && pos != null) {
            World world = commandBuffer.getExternalData().getWorld();
            long key = BlockPos.pack(pos.x, pos.y, pos.z);
            BlockDrops.clear(world, key);
            if (StorageTransfer.moving(world, key) || storage.getAmount() <= 0 && !carriesContents(block)) return;
            BlockDrops.prepare(world, key, stack -> items.contains(stack.getItemId())
                && stack.getFromMetadataOrNull(ItemEnergy.KEY) == null && !hasContents(stack), captureEnergy(block, storage));
        }
    }

    /** A machine may request a placement decision without handing over an item. Suppress
     * charging for that event alone, including when a listener changes its target. */
    public static void preview(PlaceBlockEvent event, Runnable consult) {
        BlockDrops.preview(event, consult);
    }

    /** The energy marker may be zero for a block carrying only another store. */
    public static void place(@Nonnull World world, @Nonnull PlaceBlockEvent event) {
        place(world, event, null);
    }

    private static void place(World world, PlaceBlockEvent event, @Nullable PlayerRef actor) {
        var item = event.getItemInHand();
        if (event.isCancelled() || ItemStack.isEmpty(item) || event.getTargetBlock() == null) return;
        Long energy = item.getFromMetadataOrNull(ItemEnergy.KEY);
        boolean carries = energy != null && (energy > 0
            || KEEPERS.stream().anyMatch(k -> k.items.contains(item.getItemId()) && k.hasContents(item)));
        BlockDrops.placing(world, event, actor, carries && keeper(world, event.getTargetBlock()) == null);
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

    /** A shared drop can carry other stores. Mark such items with ItemEnergy.KEY even at zero charge. */
    protected boolean carriesContents(T block) { return false; }

    /** Recognise the owner's extra payload on placement and avoid claiming the same drop twice. */
    protected boolean hasContents(ItemStack item) { return false; }

    /** Snapshot any source-specific balances now, before the dropped item entity exists. */
    protected UnaryOperator<ItemStack> captureEnergy(T block, EnergyStorage storage) {
        long energy = storage.getAmount(), capacity = storage.getCapacity();
        return stack -> ItemEnergy.with(stack, energy, capacity);
    }

    /** The total includes any charge already in the newly placed block. */
    protected void restoreEnergy(T block, ItemStack source, long total) {
        setEnergy.accept(block, total);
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
                place(store.getExternalData().getWorld(), event, chunk.getComponent(index, PlayerRef.getComponentType()));
            }
        }
    }
}
