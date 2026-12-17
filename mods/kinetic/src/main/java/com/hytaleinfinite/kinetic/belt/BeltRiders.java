package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.workshop.DivingSuit;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Carries players, creatures and loose physical blocks at belt speed. A stationary rider is
 * drawn to the middle of it, as things put on it are; a player who crouches isn't carried.
 */
public final class BeltRiders {
    /** How far above or below a belt's top someone's feet can be, and be on it, in blocks. */
    private static final double BELOW = 0.3;
    private static final double ABOVE = 0.35;
    /** How fast someone standing still is drawn to the middle, in blocks a second for each block off it; and at most. */
    private static final double CENTRING = 3;
    private static final double MOST_CENTRING = 1.5;
    private static final int TICKS_PER_SECOND = 30;

    private BeltRiders() {}

    public static void tick(@Nonnull World world) {
        if (world.getTick() % (10 * TICKS_PER_SECOND) == 0) {
            Pushing.forget(world);
        }
        if (!Belts.running(world)) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Ref<EntityStore>> riders = new ArrayList<>();
        var loose = Query.and(BlockEntity.getComponentType(), Query.not(PropComponent.getComponentType()),
            Query.not(Intangible.getComponentType()));
        var who = Query.or(Player.getComponentType(), NPCComponent.getComponentType(), loose);
        store.forEachChunk(Query.and(who, TransformComponent.getComponentType()), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) riders.add(chunk.getReferenceTo(i));
        });
        for (Ref<EntityStore> rider : riders) {
            if (rider.isValid()) {
                carry(world, store, rider);
            }
        }
    }

    private static void carry(World world, Store<EntityStore> store, Ref<EntityStore> rider) {
        TransformComponent transform = store.getComponent(rider, TransformComponent.getComponentType());
        MovementStates states = Pushing.states(store, rider);
        if (transform == null || states != null && (states.crouching || states.flying || states.passenger || states.mounting)) {
            return;
        }
        Vector3d feet = transform.getPosition();
        var block = store.getComponent(rider, BlockEntity.getComponentType());
        if (block != null) {
            var physics = block.getSimplePhysicsProvider();
            if (physics == null || physics.isSwimming() || physics.isImpacted()) return;
            var bounds = store.getComponent(rider, BoundingBox.getComponentType());
            if (bounds != null && bounds.getBoundingBox() != null) {
                feet = new Vector3d(feet).add(0, bounds.getBoundingBox().min.y, 0);
            }
        }
        Belts.Ride ride = under(world, feet);
        if (ride == null) {
            return;
        }
        BeltPath path = ride.path();
        double speed = KineticNetworks.of(world).speed(path.x(), path.y(), path.z()) * Belts.BLOCKS_PER_TURN / 60;
        double along = path.along(feet.x, feet.z);
        Direction ahead = path.ahead();
        Direction right = path.right();
        if (speed == 0 || ahead == null || right == null) {
            return;
        }
        double fast = speed * path.pace(along);
        if (DivingSuit.weighted(store.getComponent(rider, InventoryComponent.Armor.getComponentType()))) return;
        boolean creature = store.getComponent(rider, NPCComponent.getComponentType()) != null;
        boolean still = block != null || creature || !Pushing.isMoving(store, rider);
        double toMiddle = still ? Math.clamp(-path.aside(feet.x, feet.z) * CENTRING, -MOST_CENTRING, MOST_CENTRING) : 0;
        Vector3d wanted = new Vector3d(ahead.dx * fast + right.dx * toMiddle, 0, ahead.dz * fast + right.dz * toMiddle);
        if (block != null) {
            var physics = block.getSimplePhysicsProvider();
            var current = physics.getVelocity();
            if (current.y < -3 || current.y > 1) return;
            physics.setResting(false);
            physics.setVelocity(wanted.setComponent(1, current.y));
            return;
        }
        if (creature) {
            slowWalking(store, rider);
            if (path.slopes() && fast > 0) {
                // Follow the rising tread, within a one-block step. Let native collision resolve the climb.
                var velocity = store.getComponent(rider, Velocity.getComponentType());
                double top = path.place(Math.min(along + 1, path.length()), 0).y;
                double up = top - feet.y;
                if (velocity != null && up > 0 && up <= 1.01) {
                    wanted.y = Math.max(0, Math.min(fast, up * TICKS_PER_SECOND) - velocity.getVelocity().y);
                }
            }
        }
        Pushing.push(world, rider, wanted, still);
    }

    /** Slow the animal's own walking for a fraction of a second. Belt speed and player input stay independent. */
    private static void slowWalking(Store<EntityStore> store, Ref<EntityStore> rider) {
        var effects = store.getComponent(rider, EffectControllerComponent.getComponentType());
        if (effects == null) return;
        var map = EntityEffect.getAssetMap();
        int id = map.getIndex("Kinetic_Belt_Footing");
        if (id == Integer.MIN_VALUE) return;
        var active = effects.getActiveEffects().get(id);
        if (active == null || active.getRemainingDuration() < .12f) {
            var effect = map.getAsset(id);
            if (effect != null) effects.addEffect(rider, effect, .35f, OverlapBehavior.OVERWRITE, store);
        }
    }

    /** The block of a belt that someone with their feet here stands on; null if there's none. */
    @Nullable
    static Belts.Ride under(@Nonnull World world, @Nonnull Vector3d feet) {
        int x = (int) Math.floor(feet.x);
        int z = (int) Math.floor(feet.z);
        int y = (int) Math.floor(feet.y);
        for (int below = 0; below <= 1; below++) {
            Belts.Ride ride = Belts.ride(world, x, y - below, z);
            if (ride == null) {
                continue;
            }
            BeltPath path = ride.path();
            double along = Math.clamp(path.along(feet.x, feet.z), 0, path.length());
            double top = path.place(along, 0).y;
            if (feet.y > top - BELOW && feet.y < top + ABOVE && Math.abs(path.aside(feet.x, feet.z)) < 0.5) {
                return ride;
            }
        }
        return null;
    }
}
