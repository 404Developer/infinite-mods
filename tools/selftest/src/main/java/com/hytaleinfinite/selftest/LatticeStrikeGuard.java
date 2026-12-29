package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/** Inspect one synchronous tool activation at the native damage filter. */
final class LatticeStrikeGuard extends DamageEventSystem {
    private static final ThreadLocal<Trial> ACTIVE = new ThreadLocal<>();

    static final class Trial implements AutoCloseable {
        private final Ref<EntityStore> target;
        private final boolean veto;
        int hits;
        float amount;
        String cause;
        Ref<EntityStore> source;

        Trial(Ref<EntityStore> target, boolean veto) {
            if (ACTIVE.get() != null) throw new IllegalStateException("Already observing damage");
            this.target = target;
            this.veto = veto;
            ACTIVE.set(this);
        }

        @Override public void close() { ACTIVE.remove(); }
    }

    @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getFilterDamageGroup(); }
    @Override public Query<EntityStore> getQuery() { return EntityStatMap.getComponentType(); }

    @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                 @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Damage hit) {
        var trial = ACTIVE.get();
        if (trial == null || !trial.target.equals(chunk.getReferenceTo(index))) return;
        trial.hits++;
        trial.amount = hit.getInitialAmount();
        var cause = DamageCause.getAssetMap().getAsset(hit.getDamageCauseIndex());
        trial.cause = cause == null ? null : cause.getId();
        if (hit.getSource() instanceof Damage.EntitySource attacker) trial.source = attacker.getRef();
        if (trial.veto) hit.setCancelled(true);
    }
}
