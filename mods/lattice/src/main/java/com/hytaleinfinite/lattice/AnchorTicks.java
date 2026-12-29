package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.randomtick.RandomTickSystem;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.TickSuppressionRegistry;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.HashSet;
import java.util.Set;
import static com.hypixel.hytale.server.core.universe.world.TickSuppressionRegistry.*;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** A sleeping Hytale section loses all its block entities, including the
 * anchor. Keep the machines awake and restrict the extra random ticks only
 * during the native random-tick pass. No persistent trigger volumes. */
final class AnchorTicks {
    private Set<Long> quiet=Set.of();
    private TickSuppressionRegistry previous,scoped;

    boolean paused(int x,int y,int z) {
        return quiet.contains(NetworkAnchors.origin(pack(x,y,z)));
    }

    void refresh(World world,Set<Long> pins) {
        if (pins.isEmpty()) { quiet=Set.of(); return; }
        var remote=new HashSet<>(pins);
        for (var user:world.getPlayerRefs()) {
            var actor=user.getReference();
            if (actor==null || !actor.isValid() || actor.getStore()!=world.getEntityStore().getStore()) continue;
            var transform=actor.getStore().getComponent(actor,TransformComponent.getComponentType());
            if (transform==null) continue;
            var pos=transform.getPosition();
            // Include the player's own section while the client catches up.
            remote.remove(NetworkAnchors.origin(pack((int)Math.floor(pos.x),(int)Math.floor(pos.y),(int)Math.floor(pos.z))));
            var tracker=user.getChunkTracker();
            remote.removeIf(p->tracker.isLoaded(x(p)>>ChunkUtil.BITS,y(p)>>ChunkUtil.BITS,z(p)>>ChunkUtil.BITS));
            if (remote.isEmpty()) break;
        }
        quiet=Set.copyOf(remote);
    }

    private void begin(Store<EntityStore> entities) {
        if (scoped!=null) end(entities);
        if (quiet.isEmpty()) return;
        var original=entities.getResource(RESOURCE);
        if (original==null) return;
        // Keep all existing random and scheduled restrictions in this
        // temporary view. The trigger-volume manager retains its own rules.
        var sections=quiet;
        var overlay=new TickSuppressionRegistry();
        int kinds=KIND_RANDOM | (original.hasKind(KIND_SCHEDULED) ? KIND_SCHEDULED : 0);
        overlay.setSnapshot((x,y,z,kind)->original.isSuppressed(x,y,z,kind)
            || (kind&KIND_RANDOM)!=0 && sections.contains(NetworkAnchors.origin(
                pack((int)Math.floor(x),(int)Math.floor(y),(int)Math.floor(z)))),kinds);
        previous=original;
        scoped=overlay;
        entities.replaceResource(RESOURCE,overlay);
    }

    private void end(Store<EntityStore> entities) {
        if (scoped!=null && entities.getResource(RESOURCE)==scoped) entities.replaceResource(RESOURCE,previous);
        previous=scoped=null;
    }

    static final class Begin extends TickingSystem<ChunkStore> {
        @Override public Set<Dependency<ChunkStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.BEFORE,RandomTickSystem.class));
        }
        @Override public void tick(float dt,int index,Store<ChunkStore> store) {
            var ticks=NetworkAnchors.ticks(store);
            if (!ticks.quiet.isEmpty() || ticks.scoped!=null)
                ticks.begin(store.getExternalData().getWorld().getEntityStore().getStore());
        }
    }
    static final class End extends TickingSystem<ChunkStore> {
        @Override public Set<Dependency<ChunkStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.AFTER,RandomTickSystem.class));
        }
        @Override public void tick(float dt,int index,Store<ChunkStore> store) {
            var ticks=NetworkAnchors.ticks(store);
            if (ticks.scoped!=null) ticks.end(store.getExternalData().getWorld().getEntityStore().getStore());
        }
    }
}
