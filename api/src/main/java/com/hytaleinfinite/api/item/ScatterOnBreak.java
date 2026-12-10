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
import java.util.List;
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
    private final ComponentType<ChunkStore, T> type;
    private final Function<T, List<ItemStack>> contents;
    private final Query<ChunkStore> query;

    protected ScatterOnBreak(@Nonnull ComponentType<ChunkStore, T> type, @Nonnull Function<T, List<ItemStack>> contents) {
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
        BlockModule.BlockStateInfo info = commandBuffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
        if (component == null || info == null) {
            return;
        }
        List<ItemStack> items = List.copyOf(contents.apply(component));
        Vector3i pos = new Vector3i();
        if (items.isEmpty() || !info.fillWorldPos(commandBuffer, pos)) {
            return;
        }
        // Blocks go while the world's entities are being worked through: new ones wait until after.
        World world = commandBuffer.getExternalData().getWorld();
        world.execute(() -> DroppedItems.scatter(world, pos.x, pos.y, pos.z, items));
    }
}
