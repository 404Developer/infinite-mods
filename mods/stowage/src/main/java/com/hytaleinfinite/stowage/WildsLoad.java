package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.event.events.ecs.InteractivelyPickupItemEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Limit new pickups and lifts. Never evict a pack inserted by another inventory or restored after death. */
final class WildsLoad extends RefSystem<EntityStore> {
    private final Map<Ref<EntityStore>, Pace> slowed = new ConcurrentHashMap<>();

    static boolean accepts(Carry carry, ItemStack stack, int reserved) {
        var policy = StowageSettings.current();
        return policy.limit() == 0 || policy.allows(count(carry), weight(stack) + reserved);
    }

    @SuppressWarnings("deprecation")
    static int weight(ItemStack stack) {
        if (!Pack.isPack(stack)) return 0;
        int n = 1;
        var meta = stack.getMetadata();
        if (meta == null || !meta.isDocument("StowagePack")) return n;
        var pack = meta.getDocument("StowagePack");
        if (!pack.isDocument("Items") || !pack.getDocument("Items").isDocument("Items")) return n;
        for (var slot : pack.getDocument("Items").getDocument("Items").values()) {
            if (slot.isDocument() && slot.asDocument().isString("Id")
                    && PackCanvas.SHELLS.containsKey(slot.asDocument().getString("Id").getValue())) n++;
        }
        return n;
    }

    static int count(Carry carry) {
        int n = 0;
        var ref = carry.player().getReference();
        for (var type : InventoryComponent.EVERYTHING) {
            var section = ref.getStore().getComponent(ref, type);
            if (section == null) continue;
            var items = section.getInventory();
            for (short i = 0; i < items.getCapacity(); i++) n += weight(items.getItemStack(i));
        }
        return n;
    }

    static void register(StowagePlugin plugin) {
        var policy = StowageSettings.current();
        if (policy.limit() > 0) {
            plugin.getEntityStoreRegistry().registerSystem(new Limit());
            plugin.getEntityStoreRegistry().registerSystem(new PackPickupLimit());
        }
        if (!policy.slowPacks()) return;
        var load = new WildsLoad();
        plugin.getEntityStoreRegistry().registerSystem(load);
        WorldTicks.register(world -> {
            if (world.getTick() % 10 != 0) return;
            for (var player : world.getPlayerRefs()) {
                var carry = Carry.of(world, player);
                if (carry == null) continue;
                var ref = player.getReference();
                var move = ref.getStore().getComponent(ref, MovementManager.getComponentType());
                if (move == null || move.getSettings() == null) continue;
                int speed = policy.speed(count(carry));
                var pace = speed == 100 ? load.slowed.remove(ref) : load.slowed.computeIfAbsent(ref, k -> new Pace());
                if (pace != null && pace.apply(move.getSettings(), speed)) move.update(player.getPacketHandler());
            }
        });
    }

    /** Compose with base-speed bonuses. Restore only values that still equal this system's last write. */
    private static final class Pace {
        private MovementSettings last;
        private final float[] base = new float[10], applied = new float[10];
        private int index;
        private boolean changed;

        private float scale(MovementSettings m, float current, int speed) {
            int i = index++;
            if (m != last || current != applied[i]) base[i] = current;
            float next = speed == 100 ? base[i] : base[i] * (speed / 100f);
            changed |= current != next;
            return applied[i] = next;
        }

        boolean apply(MovementSettings m, int speed) {
            index = 0;
            changed = false;
            m.forwardWalkSpeedMultiplier = scale(m, m.forwardWalkSpeedMultiplier, speed);
            m.backwardWalkSpeedMultiplier = scale(m, m.backwardWalkSpeedMultiplier, speed);
            m.strafeWalkSpeedMultiplier = scale(m, m.strafeWalkSpeedMultiplier, speed);
            m.forwardRunSpeedMultiplier = scale(m, m.forwardRunSpeedMultiplier, speed);
            m.backwardRunSpeedMultiplier = scale(m, m.backwardRunSpeedMultiplier, speed);
            m.strafeRunSpeedMultiplier = scale(m, m.strafeRunSpeedMultiplier, speed);
            m.forwardCrouchSpeedMultiplier = scale(m, m.forwardCrouchSpeedMultiplier, speed);
            m.backwardCrouchSpeedMultiplier = scale(m, m.backwardCrouchSpeedMultiplier, speed);
            m.strafeCrouchSpeedMultiplier = scale(m, m.strafeCrouchSpeedMultiplier, speed);
            m.forwardSprintSpeedMultiplier = scale(m, m.forwardSprintSpeedMultiplier, speed);
            last = m;
            return changed;
        }
    }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
    @Override public void onEntityAdded(Ref<EntityStore> ref, AddReason why, Store<EntityStore> store, CommandBuffer<EntityStore> buffer) {}
    @Override public void onEntityRemove(Ref<EntityStore> ref, RemoveReason why, Store<EntityStore> store, CommandBuffer<EntityStore> buffer) {
        var pace = slowed.remove(ref);
        if (pace != null && pace.last != null) pace.apply(pace.last, 100);
    }

    private static final class Limit extends EntityEventSystem<EntityStore, InteractivelyPickupItemEvent> {
        Limit() { super(InteractivelyPickupItemEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, InteractivelyPickupItemEvent event) {
            if (event.isCancelled() || !Pack.isPack(event.getItemStack())) return;
            var carry = Carry.of(store.getExternalData().getWorld(), chunk.getComponent(index, PlayerRef.getComponentType()));
            if (carry != null && !accepts(carry, event.getItemStack(), 0)) event.setCancelled(true);
        }
    }
}
