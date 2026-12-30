package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.Spectating;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerItemEntityPickupSystem;
import com.hypixel.hytale.server.core.modules.entity.system.PlayerSpatialSystem;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Set;
import java.util.UUID;

/**
 * Walking onto an item calls Player.giveItem directly in 0.8.3. The interactive pickup event
 * only covers the other path. Defer the native pickup while it could exceed a player's limit.
 * Never remove, respawn, teleport or reset the expiry of the drop.
 */
final class PackPickupLimit extends EntityTickingSystem<EntityStore> {
    private static final class Pulse {
        long tick;
        final HashMap<UUID,Integer> reserved = new HashMap<>();
    }
    private final WorldCache<Pulse> pulses = new WorldCache<>();

    @Override public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, PlayerSpatialSystem.class),
            new SystemDependency<>(Order.BEFORE, PlayerItemEntityPickupSystem.class));
    }

    @Override public Query<EntityStore> getQuery() {
        return Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType(),
            Query.not(PreventPickup.getComponentType()), Query.not(PickupItemComponent.getComponentType()));
    }

    @Override public void tick(float dt, int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                               CommandBuffer<EntityStore> buffer) {
        var item = chunk.getComponent(index,ItemComponent.getComponentType());
        if (item == null || !Pack.isPack(item.getItemStack())) return;
        // Probe a copy, including the frame in which a pre-existing delay expires.
        var probe = item.clone();
        if (!probe.pollPickupDelay(dt) || !probe.pollPickupThrottle(dt)) return;
        var world = store.getExternalData().getWorld();
        var at = chunk.getComponent(index,TransformComponent.getComponentType()).getPosition();
        var players = store.getResource(EntityModule.get().getPlayerSpatialResourceType()).getSpatialStructure();
        var nearby = new ArrayList<Ref<EntityStore>>();
        players.ordered(at,item.getPickupRadius(buffer),nearby);
        if (nearby.isEmpty()) return;
        var pulse = pulses.computeIfAbsent(world,w -> new Pulse());
        if (pulse.tick != world.getTick()) {
            pulse.tick = world.getTick();
            pulse.reserved.clear();
        }
        int weight = WildsLoad.weight(item.getItemStack());
        // The native loop can fall through to any nearby player if an earlier inventory is full.
        var candidates = new ArrayList<UUID>();
        for (var ref : nearby) {
            if (!ref.isValid() || store.getComponent(ref,DeathComponent.getComponentType()) != null
                    || store.getComponent(ref,Spectating.getComponentType()) != null) continue;
            var player = store.getComponent(ref,PlayerRef.getComponentType());
            if (player == null) continue;
            var carry = Carry.of(world,player);
            if (carry == null) continue;
            var id = player.getUuid();
            if (WildsLoad.count(carry) + pulse.reserved.getOrDefault(id,0) + weight > WildsLoad.LIMIT) {
                item.setPickupDelay(dt + 0.05f);
                return;
            }
            candidates.add(id);
        }
        for (var id : candidates) pulse.reserved.merge(id,weight,Integer::sum);
    }
}
