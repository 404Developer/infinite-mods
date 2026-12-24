package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.world.BlockPos;
import javax.annotation.Nonnull;

/** What a Vibration Sensor hears besides movement and building. A part moved by a signal stays silent. */
final class SensorEvents {
    private SensorEvents() {}

    private static Query<EntityStore> living() {
        return Query.and(TransformComponent.getComponentType(),
            Query.or(NPCComponent.getComponentType(), PlayerRef.getComponentType()));
    }

    private static void cry(Ref<EntityStore> ref, CommandBuffer<EntityStore> buffer, int tone) {
        var contacts = Sensors.listening(buffer.getExternalData().getWorld());
        var at = contacts == null ? null : buffer.getComponent(ref, TransformComponent.getComponentType());
        if (at != null) contacts.cry(ref, at.getPosition(), tone, buffer.getComponent(ref, PlayerRef.getComponentType()) != null);
    }

    static final class Use extends EntityEventSystem<EntityStore, UseBlockEvent.Post> {
        Use() { super(UseBlockEvent.Post.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Post event) {
            var world = store.getExternalData().getWorld();
            var contacts = Sensors.listening(world);
            var target = event.getTargetBlock();
            if (contacts != null && target != null && event.getInteractionType() == InteractionType.Use
                    && event.getChunkGrid().isMainChunkGrid()) {
                contacts.used(world, BlockPos.pack(target.x, target.y, target.z));
            }
        }
    }

    static final class Hurt extends DamageEventSystem {
        @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getInspectDamageGroup(); }
        @Override public Query<EntityStore> getQuery() { return living(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Damage event) {
            if (!event.isCancelled() && event.getAmount() > 0) cry(chunk.getReferenceTo(index), buffer, SensorContacts.HURT);
        }
    }

    static final class Death extends DeathSystems.OnDeathSystem {
        @Override @Nonnull public Query<EntityStore> getQuery() { return living(); }

        @Override
        public void onComponentAdded(@Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent death,
                                     @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            cry(ref, buffer, SensorContacts.DIED);
        }
    }
}
