package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.DespawnComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockEntities;
import org.joml.Vector3i;

/** Protect only this item entity or placement. Death and inventory rules remain those of the world. */
final class PackProtection extends RefSystem<EntityStore> {
    private static final ScopedValue<PlacedPack> LIFT = ScopedValue.newInstance();

    static boolean editable(PlacedPack placed, Carry carry, long pos) {
        return ScopedValue.where(LIFT, placed).call(() -> Workshop.editable(carry, pos));
    }

    private static boolean protectedAt(World world, Vector3i target) {
        var placed = BlockEntities.get(PlacedPack.type, world, target.x, target.y, target.z);
        if (placed == null) return WildsCamp.protectedAt(world, target);
        var bag = Pack.read(placed.slot().get());
        if (WildsMark.on(bag, Fitting.BEDROLL) != null) return true;
        if (LIFT.isBound() && LIFT.get() == placed) return false;
        return bag != null && bag.fitted(Fitting.GUARD.id);
    }

    static void register(StowagePlugin plugin) {
        var registry = plugin.getEntityStoreRegistry();
        registry.registerSystem(new PackProtection());
        registry.registerSystem(new Damaging());
        registry.registerSystem(new Breaking());
    }

    @Override public Query<EntityStore> getQuery() {
        return Query.and(ItemComponent.getComponentType(), DespawnComponent.getComponentType());
    }

    @Override public void onEntityAdded(Ref<EntityStore> ref, AddReason why, Store<EntityStore> store,
                                        CommandBuffer<EntityStore> buffer) {
        var item = buffer.getComponent(ref, ItemComponent.getComponentType());
        if (item == null || !Pack.isPack(item.getItemStack())) return;
        var bag = Pack.read(item.getItemStack());
        if (bag == null || !bag.fitted(Fitting.GUARD.id) && WildsMark.on(bag, Fitting.CARRIER) == null) return;
        buffer.tryRemoveComponent(ref, DespawnComponent.getComponentType());
        buffer.putComponent(ref, Invulnerable.getComponentType(), Invulnerable.INSTANCE);
    }

    @Override public void onEntityRemove(Ref<EntityStore> ref, RemoveReason why, Store<EntityStore> store,
                                         CommandBuffer<EntityStore> buffer) {}

    private static final class Damaging extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        Damaging() { super(DamageBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return Query.any(); }
        @Override public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, DamageBlockEvent event) {
            if (event.getChunkGrid().isMainChunkGrid() && !event.isCancelled()
                    && protectedAt(store.getExternalData().getWorld(), event.getTargetBlock())) event.setCancelled(true);
        }
    }

    private static final class Breaking extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        Breaking() { super(BreakBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return Query.any(); }
        @Override public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, BreakBlockEvent event) {
            if (event.getChunkGrid().isMainChunkGrid() && !event.isCancelled()
                    && protectedAt(store.getExternalData().getWorld(), event.getTargetBlock())) event.setCancelled(true);
        }
    }
}
