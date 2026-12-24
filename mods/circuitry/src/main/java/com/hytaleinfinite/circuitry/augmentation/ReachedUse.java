package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionSyncData;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseEntityEvent;
import com.hypixel.hytale.server.core.event.events.entity.LivingEntityUseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.DelegateItemContainer;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.InteractionConfiguration;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import java.lang.reflect.Proxy;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hypixel.hytale.protocol.InteractionType.Use;

/** Execute the target's own Use behavior as the wearer, including server rules and protection events. */
final class ReachedUse {
    private ReachedUse() {}

    private static boolean allowed(World world, RootInteraction root) {
        return root != null && root.getOperationMax() > 0 && world.getGameplayConfig().getWorldConfig().isRootInteractionAllowed(root);
    }

    /** Run on the wearer's own command buffer, even if another player occupies the same archetype. */
    private static boolean dispatch(Ref<EntityStore> ref, Predicate<CommandBuffer<EntityStore>> action) {
        return ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (ref.equals(chunk.getReferenceTo(i))) return action.test(buffer);
            }
            return false;
        });
    }

    static boolean entity(World world, Ref<EntityStore> ref, Ref<EntityStore> target) {
        var store = ref.getStore();
        if (!target.isValid() || target.getStore() != store || target.equals(ref)) return false;
        var actions = store.getComponent(target, Interactions.getComponentType());
        var id = actions == null ? null : actions.getInteractionId(Use);
        var root = id == null ? null : RootInteraction.getAssetMap().getAsset(id);
        var net = store.getComponent(target, NetworkId.getComponentType());
        if (!allowed(world, root) || net == null) return false;
        return dispatch(ref, buffer -> {
            var manager = buffer.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
            if (manager == null || !manager.canRun(Use, root)) return false;
            var context = InteractionContext.forInteraction(manager, ref, Use, buffer);
            context.getMetaStore().putMetaObject(Interaction.TARGET_ENTITY, target);
            var pre = new UseEntityEvent.Pre(Use, context, target);
            buffer.invoke(ref, pre);
            if (pre.isCancelled() || !ref.isValid() || !target.equals(pre.getTargetEntity()) || !target.isValid()
                    || actions != buffer.getComponent(target, Interactions.getComponentType())
                    || !id.equals(actions.getInteractionId(Use)) || !target.equals(context.getTargetEntity())) return false;
            if (!run(ref, buffer, context, root, net.getId(), null, 0)) return false;
            buffer.invoke(ref, new UseEntityEvent.Post(Use, context, target));
            return true;
        });
    }

    @SuppressWarnings("removal") // Also notify existing listeners while Hytale still emits this legacy event.
    static boolean block(World world, Ref<EntityStore> ref, Vector3i raw, Vector3i at, BlockType type, String id, double range) {
        var root = RootInteraction.getAssetMap().getAsset(id);
        if (!allowed(world, root)) return false;
        var grid = world.getChunkStore();
        return dispatch(ref, buffer -> {
            var manager = buffer.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
            if (manager == null || !manager.canRun(Use, root)) return false;
            var context = InteractionContext.forInteraction(manager, ref, Use, emptyHandView(ref, buffer));
            if (context.getHeldItem() == ItemStack.EMPTY) context.setHeldItem(null);
            var meta = context.getMetaStore();
            var anchor = new BlockPosition(at.x, at.y, at.z);
            var clicked = new BlockPosition(raw.x, raw.y, raw.z);
            meta.putMetaObject(Interaction.TARGET_CHUNK_GRID, grid);
            meta.putMetaObject(Interaction.TARGET_BLOCK, anchor);
            meta.putMetaObject(Interaction.TARGET_BLOCK_RAW, clicked);
            meta.putMetaObject(Interaction.TARGET_BLOCK_TYPE, type);
            meta.putMetaObject(Interaction.TARGET_BLOCK_ROTATION_INDEX, Blocks.rotation(world, at.x, at.y, at.z).index());
            var pre = new UseBlockEvent.Pre(grid, Use, context, new Vector3i(at), type);
            buffer.invoke(ref, pre);
            // Event listeners can mutate a BlockPosition in place, so compare to the original ray.
            if (pre.isCancelled() || !ref.isValid() || !at.equals(pre.getTargetBlock()) || pre.getBlockType() != type
                    || context.getTargetChunkGrid() != grid || Blocks.type(world, at.x, at.y, at.z) != type
                    || !same(at, context.getTargetBlock()) || !same(raw, context.getTargetBlockRaw())) return false;
            if (!run(ref, buffer, context, root, -1, clicked, range)) return false;
            buffer.invoke(ref, new UseBlockEvent.Post(grid, Use, context, new Vector3i(at), type));
            HytaleServer.get().getEventBus().dispatchFor(LivingEntityUseBlockEvent.class, world.getName())
                .dispatch(new LivingEntityUseBlockEvent(ref, type.getId()));
            return true;
        });
    }

    private static boolean same(Vector3i at, @Nullable BlockPosition pos) {
        return pos != null && at.equals(pos.x, pos.y, pos.z);
    }

    private static boolean run(Ref<EntityStore> ref, CommandBuffer<EntityStore> buffer, InteractionContext context,
                               RootInteraction root, int entityId, @Nullable BlockPosition clicked, double range) {
        var manager = context.getInteractionManager();
        var chain = manager.initChain(Use, context, root, entityId, clicked, false);
        if (!manager.applyRules(context, chain.getChainData(), Use, root)) return false;
        // Simple block actions wait for a client ray. This binding has no client block hit, so
        // supply just the authoritative selection. All other interactions drive their own state.
        if (clicked != null && root.getOperation(0) instanceof SimpleBlockInteraction) {
            var first = chain.getOrCreateInteractionEntry(0);
            var hit = new InteractionSyncData(first.getServerState());
            hit.blockPosition = clicked;
            hit.chunkGridNetworkId = context.getTargetChunkGridNetworkId();
            hit.state = InteractionState.Finished;
            hit.progress = 1;
            if (!first.setClientState(hit)) return false;
        }
        var held = context.getHeldItem();
        var hand = clicked == null ? held : new ExtendedHand(held == null ? ItemStack.EMPTY : held, (float) range);
        context.setHeldItem(hand);
        try {
            manager.executeChain(ref, buffer, chain);
        } finally {
            if (context.getHeldItem() == hand) context.setHeldItem(held);
        }
        return !Interaction.failed(chain.getServerState());
    }

    /** Hytale represents a bare hand as null. Its item-change check requires two actual
     * stacks to compare. Expose EMPTY only to this interaction's active-slot read. */
    @SuppressWarnings("unchecked")
    private static ComponentAccessor<EntityStore> emptyHandView(Ref<EntityStore> ref, CommandBuffer<EntityStore> buffer) {
        var type = InventoryComponent.Hotbar.getComponentType();
        var bar = buffer.getComponent(ref, type);
        if (bar == null || bar.getActiveItem() != null || bar.getActiveSlot() < 0) return buffer;
        var slot = bar.getActiveSlot();
        var hand = new DelegateItemContainer<>(bar.getInventory()) {
            @Override public ItemStack getItemStack(short index) {
                var stack = getDelegate().getItemStack(index);
                return index == slot && stack == null ? ItemStack.EMPTY : stack;
            }
        };
        var view = new InventoryComponent.Hotbar(hand, slot);
        return (ComponentAccessor<EntityStore>) Proxy.newProxyInstance(ComponentAccessor.class.getClassLoader(),
            new Class<?>[]{ComponentAccessor.class}, (ignored, method, args) ->
                method.getName().equals("getComponent") && args[1] == type && ref.equals(args[0])
                    ? view : method.invoke(buffer, args));
    }

    /** Native block actions read UseDistance from the hand. Scope it to this single action
     * without modifying the player's inventory, client assets or other wearers' item settings. */
    private static final class ExtendedHand extends ItemStack {
        private final Item projection;

        @SuppressWarnings("deprecation")
        private ExtendedHand(ItemStack held, float range) {
            itemId = held.getItemId();
            quantity = held.getQuantity();
            durability = held.getDurability();
            maxDurability = held.getMaxDurability();
            qualityIndexOverride = held.getQualityIndex();
            metadata = held.getMetadata();
            projection = new Item(held.getItem()) {
                @Override public InteractionConfiguration getInteractionConfig() {
                    return new InteractionConfiguration() {
                        @Override public float getUseDistance(GameMode mode) { return range; }
                    };
                }
            };
        }

        @Override @Nonnull public Item getItem() { return projection; }
    }
}
