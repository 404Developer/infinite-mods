package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Tie inventory transfers to the corresponding block entity change, never to a proposed edit alone. */
final class ToolboxTracker extends BlockTracker {
    private record Placement(long tick, PlaceBlockEvent event, ItemStack held, Toolbox saved, BooleanSupplier validSource) {}
    private record Pickup(long tick, BreakBlockEvent event, Toolbox box, PlayerRef player) {}

    private static final class Pending {
        final Long2ObjectOpenHashMap<Placement> placements = new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<Pickup> pickups = new Long2ObjectOpenHashMap<>();
    }

    private final WorldCache<Pending> changes = new WorldCache<>();

    ToolboxTracker() { super(Toolbox.type); }

    void finish(World world) { changes.remove(world); }

    private static long key(Vector3i at) { return BlockPos.pack(at.x, at.y, at.z); }

    static final class Strike extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        Strike() { super(DamageBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DamageBlockEvent event) {
            if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid() || !Float.isFinite(event.getDamage())
                    || event.getDamage() <= 0) return;
            var block = Blocks.withoutState(event.getBlockType());
            if (block != null && block.getId().startsWith(Toolbox.PREFIX)) event.setDamage(Math.max(1f, event.getDamage()));
        }
    }

    final class Taking extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        Taking() { super(BreakBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) return;
            var block = Blocks.withoutState(event.getBlockType());
            var at = event.getTargetBlock();
            if (at == null || block == null || !block.getId().startsWith(Toolbox.PREFIX)) return;
            var world = store.getExternalData().getWorld();
            var box = Toolbox.at(world, at.x, at.y, at.z);
            var player = chunk.getComponent(i, PlayerRef.getComponentType());
            if (box == null || player == null) return;
            box.item = block.getId();
            changes.computeIfAbsent(world, w -> new Pending()).pickups.put(key(at),
                new Pickup(world.getTick(), event, box, player));
        }
    }

    final class Placing extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placing() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var held = event.getItemInHand();
            var at = event.getTargetBlock();
            if (event.isCancelled() || at == null || ItemStack.isEmpty(held) || !held.getItemId().startsWith(Toolbox.PREFIX)) return;
            var world = store.getExternalData().getWorld();
            long pos = key(at);
            var pending = changes.computeIfAbsent(world, w -> new Pending());
            pending.placements.remove(pos);
            boolean packed = Toolbox.stores(held);
            if (!packed && held.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC) == null) return;
            var saved = packed ? Toolbox.packed(held) : null;
            var bar = chunk.getComponent(i, InventoryComponent.Hotbar.getComponentType());
            var user = chunk.getComponent(i, Player.getComponentType());
            short slot = bar == null ? -1 : bar.getActiveSlot();
            if (!event.getChunkGrid().isMainChunkGrid() || user == null || packed && saved == null
                    || slot < 0 || slot >= bar.getInventory().getCapacity() || held.getQuantity() != 1
                    || !held.equals(bar.getInventory().getItemStack(slot)) || Toolbox.at(world, at.x, at.y, at.z) != null
                    || Blocks.sectionRef(world, at.x, at.y, at.z) == null) {
                event.setCancelled(true);
                if (event.getChunkGrid().isMainChunkGrid()) Blocks.resend(world, at.x, at.y, at.z);
                return;
            }
            // Creative placement copies the sealed contents, never the identity used to
            // replenish hotbar slots. Adventure placement still moves the original box.
            boolean copy = packed && user.getGameMode() == GameMode.Creative;
            if (copy) saved.linkId = null;
            pending.placements.put(pos, new Placement(world.getTick(), event, held, saved,
                () -> !copy || user.getGameMode() == GameMode.Creative
                    && held.equals(bar.getInventory().getItemStack(slot))));
        }
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
                              @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityAdded(ref, reason, store, buffer);
        var at = BlockEntities.position(ref, buffer);
        var box = buffer.getComponent(ref, Toolbox.type);
        if (at == null || box == null) return;
        var world = buffer.getExternalData().getWorld();
        var block = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
        if (block != null && block.getId().startsWith(Toolbox.PREFIX)) box.item = block.getId();
        var pending = changes.get(world);
        if (pending == null) return;
        var entry = pending.placements.remove(key(at));
        if (entry == null || entry.tick != world.getTick() || entry.event.isCancelled()
                || !at.equals(entry.event.getTargetBlock()) || !entry.held.equals(entry.event.getItemInHand())
                || !entry.held.getItemId().equals(box.item) || !box.contents().isEmpty() || !entry.validSource.getAsBoolean()) return;
        if (entry.saved == null) box.label = entry.held.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        else box.restore(entry.saved);
        BlockEntities.markChanged(world, at.x, at.y, at.z);
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
                               @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityRemove(ref, reason, store, buffer);
        if (reason != RemoveReason.REMOVE) return;
        var box = buffer.getComponent(ref, Toolbox.type);
        var at = BlockEntities.position(ref, buffer);
        if (box == null || at == null) return;
        var world = buffer.getExternalData().getWorld();
        if (com.hytaleinfinite.api.world.StorageTransfer.moving(world, key(at)) && box.contents().isEmpty()) return;
        var pending = changes.get(world);
        var pickup = pending == null ? null : pending.pickups.remove(key(at));
        var player = pickup != null && pickup.box == box && pickup.tick == world.getTick()
            && !pickup.event.isCancelled() && at.equals(pickup.event.getTargetBlock()) ? pickup.player : null;
        var drops = box.drops();
        world.execute(() -> pay(world, at, player, drops));
    }

    private static void pay(World world, Vector3i at, PlayerRef player, List<ItemStack> drops) {
        var actor = player == null ? null : WorkshopKit.live(world, player);
        if (actor == null) {
            DroppedItems.scatter(world, at.x, at.y, at.z, drops);
            return;
        }
        var store = actor.getStore();
        var bag = InventoryComponent.getCombined(store, actor, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        if (bag == null) {
            DroppedItems.scatter(world, at.x, at.y, at.z, drops);
            return;
        }
        var inventory = ContainerPort.of(bag);
        for (var stack : drops) {
            int accepted = actor.isValid() ? inventory.insert(stack, false) : 0;
            if (accepted < stack.getQuantity()) DroppedItems.drop(world, at.x + .5, at.y + .5, at.z + .5,
                stack.withQuantity(stack.getQuantity() - accepted));
        }
    }
}
