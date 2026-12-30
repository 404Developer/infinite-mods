package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryChangeEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.ActionType;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.inventory.transaction.SlotTransaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.HashMap;
import java.util.UUID;

/** Route the new portion of ordinary storage adds after the game's pickup transaction completes.
 * Never intercept a drop, cancel another mod's pickup check, or sweep existing inventory. */
final class Pickup extends EntityEventSystem<EntityStore, InventoryChangeEvent> {
    private record Key(UUID player, short slot) {}
    private record Pending(Slot source, ItemStack after, int added) {}
    private final WorldCache<HashMap<Key,Pending>> queues = new WorldCache<>();

    Pickup() { super(InventoryChangeEvent.class); }
    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                 CommandBuffer<EntityStore> buffer, InventoryChangeEvent event) {
        if (event.getComponentType() != InventoryComponent.Storage.getComponentType()) return;
        var player = chunk.getComponent(index, Player.getComponentType());
        if (player == null || player.getPageManager().getCustomPage() != null) return;
        var ref = chunk.getComponent(index, PlayerRef.getComponentType());
        if (event.getTransaction() instanceof ItemStackTransaction batch) {
            for (var add : batch.getSlotTransactions()) schedule(ref, store, event, add);
        } else if (event.getTransaction() instanceof SlotTransaction add) schedule(ref, store, event, add);
    }

    private void schedule(PlayerRef player, Store<EntityStore> store, InventoryChangeEvent event, SlotTransaction add) {
        if (!add.succeeded() || add.getAction() != ActionType.ADD) return;
        var after = add.getSlotAfter();
        var before = add.getSlotBefore();
        if (!Cargo.automatic(after) || !ItemStack.isEmpty(before) && !Cargo.same(after, before)) return;
        int added = after.getQuantity() - (ItemStack.isEmpty(before) ? 0 : before.getQuantity());
        if (added <= 0) return;
        var source = new Slot(event.getItemContainer(), add.getSlot());
        var world = store.getExternalData().getWorld();
        // Consecutive native adds may share the same destination before the first callback.
        // Combine only a continuous chain of exact stack references, never a replaced stack.
        var key = new Key(player.getUuid(), add.getSlot());
        var queue = queues.computeIfAbsent(world, w -> new HashMap<>());
        var prior = queue.get(key);
        if (prior != null && prior.source().container() == source.container() && prior.after() == before) {
            added += prior.added();
        }
        var pending = new Pending(source, after, added);
        queue.put(key, pending);
        world.execute(() -> {
            if (queue.get(key) != pending) return;
            queue.remove(key);
            var carry = Carry.of(world, player);
            if (carry == null || carry.pockets() != source.container() || source.get() != after) return;
            var actor = player.getReference();
            var owner = store.getComponent(actor, Player.getComponentType());
            if (owner == null || owner.getPageManager().getCustomPage() != null
                    || store.getComponent(actor, DeathComponent.getComponentType()) != null) return;
            int left = pending.added();
            var expected = after;
            for (var pack : carry.packs()) {
                if (left <= 0 || source.get() != expected) break;
                int moved = carry.load(pack, source, left, true);
                if (moved <= 0) continue;
                left -= moved;
                if (left <= 0) break;
                var next = source.get();
                if (ItemStack.isEmpty(next) || !Cargo.same(after, next)
                        || next.getQuantity() != expected.getQuantity() - moved) break;
                expected = next;
            }
        });
    }
}
