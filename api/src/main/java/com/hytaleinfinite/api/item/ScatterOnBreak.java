package com.hytaleinfinite.api.item;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.StorageTransfer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * Scatters what a block holds when it's broken or built over, so nothing in a machine is lost.
 *
 * <p>The server allows one system per class, so make a subclass for each component; an anonymous
 * one is enough: {@code new ScatterOnBreak<>(type, Machine::contents) {}}.
 */
public abstract class ScatterOnBreak<T extends Component<ChunkStore>> extends RefSystem<ChunkStore> {
    private record Pickup(World world, long pos, List<ItemStack> drops) {}
    private static final ScopedValue<Pickup> PICKUP = ScopedValue.newInstance();

    /** Redirect the actual removal drops of one block. Neighbour updates keep their own drops.
     * Inventory listeners must run after the chunk store finishes removing the block entity. */
    public static boolean collect(World world, long pos, BooleanSupplier change, Consumer<ItemStack> give) {
        if (!world.isInThread()) return false;
        var pickup = new Pickup(world, pos, new ArrayList<>());
        int delivered = 0;
        try {
            if (!ScopedValue.where(PICKUP, pickup).call(change::getAsBoolean)) return false;
            while (delivered < pickup.drops.size()) {
                give.accept(pickup.drops.get(delivered));
                delivered++;
            }
            return true;
        } finally {
            if (delivered < pickup.drops.size()) {
                var rest = List.copyOf(pickup.drops.subList(delivered, pickup.drops.size()));
                world.execute(() -> DroppedItems.scatter(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), rest));
            }
        }
    }

    /** For removal observers that package their own contents (such as a sealed vessel). */
    public static void release(World world, Vector3i pos, List<ItemStack> items) {
        if (items.isEmpty()) return;
        var pickup = PICKUP.isBound() ? PICKUP.get() : null;
        if (pickup != null && pickup.world == world && pickup.pos == BlockPos.pack(pos.x, pos.y, pos.z)) {
            pickup.drops.addAll(items);
            return;
        }
        // Blocks go while the world's entities are being worked through. New ones wait until after.
        int x = pos.x, y = pos.y, z = pos.z;
        var drops = List.copyOf(items);
        world.execute(() -> DroppedItems.scatter(world, x, y, z, drops));
    }

    private final ComponentType<ChunkStore, T> type;
    private final Function<T, List<ItemStack>> contents;
    private final Query<ChunkStore> query;
    private final boolean carriesContents;

    protected ScatterOnBreak(@Nonnull ComponentType<ChunkStore, T> type, @Nonnull Function<T, List<ItemStack>> contents) {
        this(type, contents, false);
    }

    /** Opt in only if the fitting already snapshots and restores its own complete inventory during movement. */
    protected ScatterOnBreak(@Nonnull ComponentType<ChunkStore, T> type, @Nonnull Function<T, List<ItemStack>> contents,
                             boolean carriesContents) {
        this.carriesContents = carriesContents;
        this.type = type;
        this.contents = contents;
        this.query = Query.and(BlockModule.BlockStateInfo.getComponentType(), type);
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
        T component = commandBuffer.getComponent(ref, type);
        Vector3i pos = BlockEntities.position(ref, commandBuffer);
        if (component == null || pos == null) {
            return;
        }
        var world = commandBuffer.getExternalData().getWorld();
        var items = contents.apply(component);
        if (carriesContents && StorageTransfer.moving(world, BlockPos.pack(pos.x, pos.y, pos.z))) return;
        release(world, pos, items);
    }
}
