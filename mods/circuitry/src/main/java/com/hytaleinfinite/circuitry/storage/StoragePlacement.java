package com.hytaleinfinite.circuitry.storage;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Match one authorized placement to the creation of its component before ports become usable. */
final class StoragePlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private final WorldCache<Map<Long, Pending>> worlds = new WorldCache<>();

    StoragePlacement() { super(PlaceBlockEvent.class); }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        var pos = event.getTargetBlock();
        if (pos == null || event.isCancelled()) return;
        var stack = event.getItemInHand();
        var world = store.getExternalData().getWorld();
        long key = BlockPos.pack(pos.x, pos.y, pos.z);
        if (event.getChunkGrid().isMainChunkGrid()) {
            var requests = worlds.get(world);
            if (requests != null) requests.remove(key);
        }
        if (ItemStack.isEmpty(stack) || !IndustrialStorage.isStorage(stack.getItemId())) return;
        boolean main = event.getChunkGrid().isMainChunkGrid();
        boolean packed = StorageBlock.hasData(stack);
        if (!main || stack.getQuantity() != 1 || packed && !IndustrialStorage.valid(stack)) {
            event.setCancelled(true);
            if (main) Blocks.resend(world, pos.x, pos.y, pos.z);
            return;
        }
        // A Block Placer consumes and installs its own exact payload after all listeners approve.
        if (!packed || com.hytaleinfinite.circuitry.machine.FieldContacts.placing(event)) return;
        var player = chunk.getComponent(index, Player.getComponentType());
        var bar = chunk.getComponent(index, InventoryComponent.Hotbar.getComponentType());
        int slot = bar == null ? -1 : bar.getActiveSlot();
        if (player == null || slot < 0 || slot >= bar.getInventory().getCapacity()
                || !stack.equals(bar.getInventory().getItemStack((short) slot))
                || Blocks.sectionRef(world, pos.x, pos.y, pos.z) == null) {
            event.setCancelled(true);
            Blocks.resend(world, pos.x, pos.y, pos.z);
            return;
        }
        // Adventure already spends the shell. Creative retains it, so strip its payload on success.
        var creative = player.getGameMode() == GameMode.Creative ? bar.getInventory() : null;
        var paid = BlockDrops.payment(world, event, chunk.getComponent(index, PlayerRef.getComponentType()));
        worlds.computeIfAbsent(world, ignored -> new HashMap<>()).put(key,
            new Pending(event, stack, creative, (short) slot, world.getTick(), paid));
    }

    record Pending(PlaceBlockEvent event, ItemStack stack, @Nullable ItemContainer creative, short slot, long tick,
                   BooleanSupplier paid) {
        boolean commit(Vector3i pos) {
            if (!paid.getAsBoolean() || !pos.equals(event.getTargetBlock()) || !stack.equals(event.getItemInHand())) {
                return false;
            }
            return creative == null || stack.equals(creative.getItemStack(slot))
                && creative.replaceItemStackInSlot(slot, stack, new ItemStack(stack.getItemId(), 1)).succeeded();
        }
    }

    @Nullable
    Pending take(World world, Vector3i pos) {
        var map = worlds.get(world);
        if (map == null) return null;
        var entry = map.remove(BlockPos.pack(pos.x, pos.y, pos.z));
        return entry != null && entry.tick == world.getTick() ? entry : null;
    }

    void expire(World world) {
        var map = worlds.get(world);
        if (map == null) return;
        map.values().removeIf(entry -> entry.event.isCancelled() || entry.tick < world.getTick());
        if (map.isEmpty()) worlds.remove(world);
    }
}
