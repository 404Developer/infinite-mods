package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseEntityEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.interaction.BlockHit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Restrict extended native Use interactions to the actual reach of the selected grip. Only a Post pays. */
final class GripUse {
    private GripUse() {}

    @Nullable private static WorkshopUse.Hand selected(Ref<EntityStore> ref) {
        var store = ref.getStore();
        var main = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var player = store.getComponent(ref, PlayerRef.getComponentType());
        var body = store.getComponent(ref, Player.getComponentType());
        if (main == null || player == null || body == null) return null;
        var items = main.getInventory();
        short slot = main.getActiveSlot();
        if (slot < 0 || slot >= items.getCapacity()) return null;
        var held = items.getItemStack(slot);
        if (ItemStack.isEmpty(held) || !WorkshopKit.GRIP.equals(held.getItemId())) {
            var other = store.getComponent(ref, InventoryComponent.Utility.getComponentType());
            if (other == null) return null;
            items = other.getInventory();
            slot = other.getActiveSlot();
            if (slot < 0 || slot >= items.getCapacity()) return null;
            held = items.getItemStack(slot);
            if (ItemStack.isEmpty(held) || !WorkshopKit.GRIP.equals(held.getItemId())) return null;
        }
        return new WorkshopUse.Hand(store.getExternalData().getWorld(), player, items, slot, held,
            body.getGameMode() == GameMode.Creative, WorkshopKit.crouching(store, ref), null);
    }

    static final class BeforeBlock extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        BeforeBlock() { super(UseBlockEvent.Pre.class); }

        @Override @Nonnull public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            if (event.isCancelled() || event.getInteractionType() != InteractionType.Use || !event.getChunkGrid().isMainChunkGrid()) return;
            var actor = chunk.getReferenceTo(i);
            var hand = selected(actor);
            if (hand == null) return;
            var at = event.getTargetBlock();
            var eye = BlockHit.eye(store, actor);
            if (at == null || eye == null || eye.distanceSquared(at.x + .5, at.y + .5, at.z + .5) <= 36) return;
            if (!ExtensionGrip.grip(hand.item())
                || !at.equals(WorkshopAim.find(hand.world(), actor, ExtensionGrip.reach(actor)))) event.setCancelled(true);
        }
    }

    static final class AfterBlock extends EntityEventSystem<EntityStore, UseBlockEvent.Post> {
        AfterBlock() { super(UseBlockEvent.Post.class); }

        @Override @Nonnull public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Post event) {
            if (event.getInteractionType() != InteractionType.Use || !event.getChunkGrid().isMainChunkGrid()) return;
            var actor = chunk.getReferenceTo(i);
            var hand = selected(actor);
            if (hand == null) return;
            var at = event.getTargetBlock();
            var eye = BlockHit.eye(store, actor);
            if (at == null || eye == null || eye.distanceSquared(at.x + .5, at.y + .5, at.z + .5) <= 36) return;
            AirTools.run(hand, AirTools.GRIP, paid -> true);
        }
    }

    static final class BeforeCreature extends EntityEventSystem<EntityStore, UseEntityEvent.Pre> {
        BeforeCreature() { super(UseEntityEvent.Pre.class); }

        @Override @Nonnull public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseEntityEvent.Pre event) {
            if (event.isCancelled() || event.getInteractionType() != InteractionType.Use) return;
            var actor = chunk.getReferenceTo(i);
            var hand = selected(actor);
            if (hand == null) return;
            var target = event.getTargetEntity();
            if (target == null || !target.isValid() || store.getComponent(target, NPCComponent.getComponentType()) == null) return;
            var pose = store.getComponent(target, TransformComponent.getComponentType());
            var eye = BlockHit.eye(store, actor);
            if (pose == null || eye == null || eye.distanceSquared(pose.getPosition()) <= 36) return;
            if (!ExtensionGrip.grip(hand.item())
                || !target.equals(WorkshopAim.living(hand.world(), actor, ExtensionGrip.reach(actor)))) event.setCancelled(true);
        }
    }

    static final class AfterCreature extends EntityEventSystem<EntityStore, UseEntityEvent.Post> {
        AfterCreature() { super(UseEntityEvent.Post.class); }

        @Override @Nonnull public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseEntityEvent.Post event) {
            if (event.getInteractionType() != InteractionType.Use) return;
            var actor = chunk.getReferenceTo(i);
            var hand = selected(actor);
            if (hand == null) return;
            var target = event.getTargetEntity();
            if (target == null || !target.isValid() || store.getComponent(target, NPCComponent.getComponentType()) == null) return;
            var pose = store.getComponent(target, TransformComponent.getComponentType());
            var eye = BlockHit.eye(store, actor);
            if (pose == null || eye == null || eye.distanceSquared(pose.getPosition()) <= 36) return;
            AirTools.run(hand, AirTools.GRIP, paid -> true);
        }
    }
}
