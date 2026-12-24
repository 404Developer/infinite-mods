package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.InteractionManager;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.player.ChunkTracker;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.InteractionSimulationHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Resolve an owner on the loaded target world. A temporary PlayerRef carries only the builder's
 * identity during an offline contact, with no network session, inventory or chunk tickets. */
public final class MachineActor {
    private MachineActor() {}

    private static final class Identity extends PlayerRef {
        private InteractionManager manager;

        Identity(Holder<EntityStore> holder, UUID id, String label) {
            super(holder, id, label, I18nModule.DEFAULT_LANGUAGE, null, new ChunkTracker());
        }

        @Override public void sendMessage(@Nonnull Message message) { /* no client attached */ }

        InteractionManager manager() {
            // No interaction tick or network queue. Only construct a context for the native veto.
            if (manager == null) manager = new InteractionManager(this, new InteractionSimulationHandler());
            return manager;
        }
    }

    /** An optional explicit item represents the tool or empty hand of a remote operation. */
    public static boolean use(World world, Ref<EntityStore> actor, long pos, InteractionType action, @Nullable ItemStack held) {
        if (actor == null || !actor.isValid() || actor.getStore() != world.getEntityStore().getStore()) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        var entities = actor.getStore();
        var identity = entities.getComponent(actor, PlayerRef.getComponentType());
        if (type == null || identity == null || identity.getReference() != actor) return false;
        var manager = identity instanceof Identity offline ? offline.manager()
            : entities.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
        if (manager == null) return false;
        var grid = world.getChunkStore();
        var context = InteractionContext.forInteraction(manager, actor, action, entities);
        if (held != null) context.setHeldItem(held);
        var meta = context.getMetaStore();
        meta.putMetaObject(Interaction.TARGET_CHUNK_GRID, grid);
        meta.putMetaObject(Interaction.TARGET_BLOCK, new BlockPosition(x, y, z));
        meta.putMetaObject(Interaction.TARGET_BLOCK_RAW, new BlockPosition(x, y, z));
        meta.putMetaObject(Interaction.TARGET_BLOCK_TYPE, type);
        var event = new UseBlockEvent.Pre(grid, action, context, new Vector3i(x, y, z), type);
        entities.invoke(actor, event);
        var raw = context.getTargetBlockRaw();
        var target = context.getTargetBlock();
        return !event.isCancelled() && event.getChunkGrid() == grid && event.getBlockType() == type
            && new Vector3i(x, y, z).equals(event.getTargetBlock()) && context.getTargetChunkGrid() == grid
            && raw != null && raw.x == x && raw.y == y && raw.z == z
            && target != null && target.x == x && target.y == y && target.z == z
            && meta.getMetaObject(Interaction.TARGET_BLOCK_TYPE) == type
            && (held == null || held.equals(context.getHeldItem()))
            && actor.isValid() && identity.getReference() == actor && entities.getComponent(actor, PlayerRef.getComponentType()) == identity
            && Blocks.type(world, x, y, z) == type;
    }

    public static boolean consult(World world, UUID id, String label, Predicate<PlayerRef> action) {
        if (id == null || !world.isInThread()) return false;
        for (var player : world.getPlayerRefs()) {
            if (!id.equals(player.getUuid())) continue;
            var ref = player.getReference();
            return ref != null && ref.isValid() && ref.getStore() == world.getEntityStore().getStore()
                && ref.getStore().getComponent(ref, PlayerRef.getComponentType()) == player && action.test(player);
        }
        var entities = world.getEntityStore().getStore();
        var holder = EntityStore.REGISTRY.newHolder();
        var actor = new Identity(holder, id, label);
        actor.setWorldUuid(world.getWorldConfig().getUuid());
        holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        Ref<EntityStore> ref = entities.addEntity(holder, AddReason.SPAWN);
        if (ref == null) return false;
        try {
            // Bind the identity only while firing the event. The machine has no Player body
            // for the server's login and inventory setup.
            entities.addComponent(ref, PlayerRef.getComponentType(), actor);
            actor.addedToStore(ref);
            return ref.isValid() && actor.getReference() == ref && action.test(actor);
        } finally {
            if (ref.isValid()) {
                entities.tryRemoveComponent(ref, PlayerRef.getComponentType());
                entities.removeEntity(ref, RemoveReason.REMOVE);
            }
        }
    }
}
