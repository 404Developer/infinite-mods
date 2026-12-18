package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Cancel breaks at one chosen cell, including events from a queued wrench transaction. */
final class BreakGuard extends EntityEventSystem<EntityStore, BreakBlockEvent> {
    private static volatile Claim active;

    static final class Claim implements AutoCloseable {
        private final World world;
        private final Vector3i cell;
        private int denied;

        private Claim(World world, Vector3i cell) { this.world = world; this.cell = new Vector3i(cell); }
        int denied() { return denied; }
        @Override public void close() { if (active == this) active = null; }
    }

    BreakGuard() { super(BreakBlockEvent.class); }

    static Claim protect(World world, Vector3i at) {
        if (active != null) throw new IllegalStateException("A break check is still running");
        return active = new Claim(world, at);
    }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
        var guard = active;
        if (guard != null && guard.world == store.getExternalData().getWorld() && guard.cell.equals(event.getTargetBlock())) {
            guard.denied++;
            event.setCancelled(true);
        }
    }
}
