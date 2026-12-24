package com.hytaleinfinite.circuitry.suit;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nonnull;

/** The armor holds its charge and settings. A world owns only the current wearers' temporary effects. */
public final class PoweredSuit {
    private static ResourceType<EntityStore, Wearers> wearers;

    private PoweredSuit() {}

    public static void setup(JavaPlugin plugin) {
        wearers = plugin.getEntityStoreRegistry().registerResource(Wearers.class, Wearers::new);
    }

    public static void start(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new Departure());
        WorldTicks.register(PoweredSuit::tick);
    }

    public static final class Wearers implements Resource<EntityStore> {
        private final Map<Ref<EntityStore>, Pilot> active = new HashMap<>();

        @Override
        public Wearers clone() {
            return new Wearers();
        }
    }

    /** Revoke the native permission before the entity can move to another world or be saved. */
    private static final class Departure extends RefSystem<EntityStore> {
        @Override
        @Nonnull
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                                  @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commands) {}

        @Override
        public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                                   @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commands) {
            var pilot = store.getResource(wearers).active.remove(ref);
            if (pilot != null) {
                pilot.stop(ref, commands, null);
            }
        }
    }

    private static void tick(World world) {
        var store = world.getEntityStore().getStore();
        var active = store.getResource(wearers).active;
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != store) {
                continue;
            }
            var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
            if (armor != null && (wearing(armor) || Augmentations.active(player, Implant.FLIGHT)
                    || Augmentations.active(player, Implant.NIGHT)) && ref.equals(ChargeStations.live(world, player))) {
                var body = store.getComponent(ref, TransformComponent.getComponentType());
                var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
                if (motion != null && motion.getMovementStates() != null && ready(world, ref, body)) {
                    var pilot = active.computeIfAbsent(ref, unused -> new Pilot());
                    pilot.tick(world, ref, player, body, motion.getMovementStates(), armor.getInventory());
                    continue;
                }
            }
            var old = active.remove(ref);
            if (old != null) {
                old.stop(ref, store, player);
            }
        }
    }

    private static boolean wearing(InventoryComponent.Armor armor) {
        var items = armor.getInventory();
        for (short slot = 0; slot < items.getCapacity(); slot++) {
            var piece = Equipment.of(items.getItemStack(slot));
            if (piece != null && piece.suit() && SuitMode.slot(piece) == slot && piece != Equipment.GLOVES) {
                return true;
            }
        }
        // The glove supply runs on the existing half-second portable charging pulse.
        return false;
    }

    private static boolean ready(World world, Ref<EntityStore> ref, TransformComponent body) {
        if (body == null || body.isSectionLoadPending() || !body.getPosition().isFinite()) {
            return false;
        }
        var p = body.getPosition();
        var store = ref.getStore();
        return store.getComponent(ref, Teleport.getComponentType()) == null
            && store.getComponent(ref, PendingTeleport.getComponentType()) == null
            && Blocks.sectionRef(world, (int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z)) != null;
    }
}
