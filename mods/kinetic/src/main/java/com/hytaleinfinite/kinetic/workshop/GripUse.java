package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseEntityEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.event.InteractionChainStartEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.interaction.BlockHit;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Keep native near-hand actions, validate extended Use, and charge only successful strokes. */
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

    /** A main-hand click starts its own chain even when the utility item has no click binding.
     * Leave nearby targets to the ordinary chain. Only replace a supported distant action. */
    static final class MainHand extends EntityEventSystem<EntityStore, InteractionChainStartEvent> {
        MainHand() { super(InteractionChainStartEvent.class); }

        @Override @Nonnull public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override @Nonnull public Set<Dependency<EntityStore>> getDependencies() { return RootDependency.lastSet(); }

        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull InteractionChainStartEvent event) {
            if (event.isCancelled()) return;
            boolean primary = event.getType() == InteractionType.Primary;
            if (!primary && event.getType() != InteractionType.Secondary) return;
            var actor = chunk.getReferenceTo(i);
            var context = event.getContext();
            if (context == null || !actor.equals(context.getEntity())) return;
            var other = store.getComponent(actor, InventoryComponent.Utility.getComponentType());
            if (other == null || other.getActiveSlot() < 0 || other.getActiveSlot() >= other.getInventory().getCapacity()
                || !ExtensionGrip.grip(other.getInventory().getItemStack(other.getActiveSlot()))) return;
            var hand = selected(actor);
            if (hand == null || hand.bar() != other.getInventory()) return;
            var material = ExtensionGrip.material(hand);
            if (material == null || context.getHeldItemContainer() != material.items()
                || context.getHeldItemSlot() != material.slot()) return;
            var held = material.get();
            if (ItemStack.isEmpty(held) || held.isBroken() || !held.equals(context.getHeldItem())) return;
            int grid = context.getTargetChunkGridNetworkId();
            if (grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) return;
            var target = distant(actor, hand, held, primary);
            if (target == null) return;

            // Re-run the server ray once the entity iteration ends. A switch of hand, world, tool
            // or target in between must never direct a deferred swing at a different object.
            event.setCancelled(true);
            hand.world().execute(() -> {
                if (!hand.holding() || !actor.isValid() || !actor.equals(hand.player().getReference())
                        || !material.equals(ExtensionGrip.material(hand)) || !held.equals(material.get())
                        || !target.equals(distant(actor, hand, held, primary))) return;
                WorkshopUse.utility(hand.world(), hand.player(), primary);
            });
        }

        @Nullable private static Object distant(Ref<EntityStore> actor, WorkshopUse.Hand hand, ItemStack held, boolean primary) {
            var world = hand.world();
            int reach = ExtensionGrip.reach(actor);
            if (reach <= 6) return null;
            if (primary) {
                boolean melee = GripStrike.melee(held);
                if (!melee && held.getItem().getTool() == null) return null;
                var creature = WorkshopAim.living(world, actor, reach);
                if (creature != null) return melee && WorkshopAim.living(world, actor, 6) == null ? creature : null;
                if (held.getItem().getTool() == null) return null;
            } else if (!held.getItem().hasBlockType()) return null;
            if (WorkshopAim.find(world, actor, 6) != null) return null;
            return WorkshopAim.find(world, actor, reach);
        }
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
            AirTools.run(hand, paid -> true);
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
            AirTools.run(hand, paid -> true);
        }
    }
}
