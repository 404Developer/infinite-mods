package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/** The drink and the pipe spray use one non-stacking timed effect. Leave protected strikes alone. */
final class TeaHaste extends EntityEventSystem<EntityStore, DamageBlockEvent> {
    TeaHaste() { super(DamageBlockEvent.class); }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DamageBlockEvent event) {
        if (event.isCancelled() || event.getDamage() <= 0 || !Float.isFinite(event.getDamage())) return;
        var effects = chunk.getComponent(index, EffectControllerComponent.getComponentType());
        if (effects == null) return;
        int haste = EntityEffect.getAssetMap().getIndex("Kinetic_Builders_Tea");
        if (haste != Integer.MIN_VALUE && effects.hasEffect(haste)) {
            event.setDamage(event.getDamage() * 1.2f);
        }
    }
}
