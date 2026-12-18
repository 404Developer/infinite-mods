package com.hytaleinfinite.kinetic;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.item.ItemDisplays;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/** Native passenger mount shared by moving seats and suspended riders. One unsaved pivot
 * follows the actual rider. Neither following nor leaving can take over someone else's mount. */
public final class PassengerMount {
    private static final int PASSENGER = MountedComponent.DRIVER_SEAT_INDEX == 0 ? 1 : 0;
    private static final ItemStack PIVOT = new ItemStack("Kinetic_Seat_Pivot", 1);

    private final Ref<EntityStore> rider;
    private final Ref<EntityStore> pivot;
    private final int network;
    private boolean crouchReady;
    private Vector3d last;
    private float yaw;

    private PassengerMount(Ref<EntityStore> rider, Ref<EntityStore> pivot, int network, float yaw) {
        this.rider = rider;
        this.pivot = pivot;
        this.network = network;
        this.yaw = yaw;
    }

    public static boolean interrupted(Ref<EntityStore> ref) {
        var store = ref.getStore();
        return store.getComponent(ref, Teleport.getComponentType()) != null
            || store.getComponent(ref, PendingTeleport.getComponentType()) != null
            || store.getComponent(ref, DeathComponent.getComponentType()) != null;
    }

    public static boolean available(World world, Ref<EntityStore> ref) {
        return available(world, ref, false);
    }

    public static boolean available(World world, Ref<EntityStore> ref, boolean allowCreature) {
        var store = world.getEntityStore().getStore();
        if (!ref.isValid() || ref.getStore() != store || interrupted(ref) || MountPlugin.getInstance() == null) return false;
        var actor = store.getComponent(ref, Player.getComponentType());
        if (store.getComponent(ref, MountedComponent.getComponentType()) != null) return false;
        if (actor != null) return actor.getMountEntityId() <= 0;
        if (!allowCreature || store.getComponent(ref, MountedByComponent.getComponentType()) != null) return false;
        var npc = store.getComponent(ref, NPCComponent.getComponentType());
        return npc != null && !npc.isReserved() && !npc.isDespawning()
            && store.getComponent(ref, TransformComponent.getComponentType()) != null;
    }

    @Nullable
    public static PassengerMount attach(World world, Ref<EntityStore> rider, Vector3d feet, float yaw) {
        return attach(world, rider, feet, yaw, false);
    }

    @Nullable
    @SuppressWarnings("deprecation") // Mount creation must wait until entity iteration finishes.
    public static PassengerMount attach(World world, Ref<EntityStore> rider, Vector3d feet, float yaw, boolean allowCreature) {
        if (!available(world, rider, allowCreature) || rider.getStore().isProcessing()) return null;
        var store = rider.getStore();
        var parent = ItemDisplays.spawn(store, new ItemDisplays.Shown(PIVOT, feet, yaw, 2f));
        if (parent == null || !parent.isValid()) return null;
        PassengerMount ride = null;
        boolean attached = false;
        try {
            var id = store.getComponent(parent, NetworkId.getComponentType());
            if (id == null) {
                id = new NetworkId(world.getEntityStore().takeNextNetworkId());
                store.addComponent(parent, NetworkId.getComponentType(), id);
            }
            ride = new PassengerMount(rider, parent, id.getId(), yaw);
            // The mount and rider share an origin. A cushion-height offset here would make the
            // native passenger controller and the moving platform disagree about the rider's feet.
            var mount = MountedComponent.forEntity(parent, PASSENGER, null,
                new Vector3f(), MovementControllerType.Passenger);
            store.addComponent(rider, MountedComponent.getComponentType(), mount);
            if (!ride.valid()) return null;
            ride.settle(true);
            ride.follow(feet, yaw);
            attached = true;
            return ride;
        } finally {
            if (!attached) {
                if (ride != null) ride.release(false);
                else if (parent.isValid()) store.removeEntity(parent, RemoveReason.REMOVE);
            }
        }
    }

    private boolean ownMount() {
        var mount = rider.getStore().getComponent(rider, MountedComponent.getComponentType());
        return mount != null && pivot.equals(mount.getMountedToEntity());
    }

    private boolean sameRider() {
        var actor = rider.getStore().getComponent(rider, Player.getComponentType());
        if (actor != null) return actor.getMountEntityId() <= 0 || actor.getMountEntityId() == network;
        return rider.getStore().getComponent(rider, NPCComponent.getComponentType()) != null;
    }

    public boolean valid() {
        if (!rider.isValid() || !pivot.isValid() || !sameRider() || !ownMount() || interrupted(rider)) {
            return false;
        }
        var store = rider.getStore();
        var passengers = store.getComponent(pivot, MountedByComponent.getComponentType());
        return passengers != null && passengers.getPassengers().contains(rider)
            && store.getComponent(pivot, TransformComponent.getComponentType()) != null
            && store.getComponent(rider, TransformComponent.getComponentType()) != null;
    }

    /** A crouch already held on entry cannot immediately eject the new passenger. */
    public boolean crouched() {
        if (rider.getStore().getComponent(rider, Player.getComponentType()) == null) return false;
        var movement = rider.getStore().getComponent(rider, MovementStatesComponent.getComponentType());
        if (movement == null || movement.getMovementStates() == null) return false;
        if (!movement.getMovementStates().crouching) crouchReady = true;
        return crouchReady && movement.getMovementStates().crouching;
    }

    public void follow(Vector3d feet, float heading) {
        last = new Vector3d(feet);
        var store = rider.getStore();
        var parent = store.getComponent(pivot, TransformComponent.getComponentType());
        if (!parent.getPosition().equals(feet, 1e-6)) parent.setPosition(feet);
        if (yaw != heading) {
            yaw = heading;
            parent.setRotation(new Rotation3f(0, heading, 0));
            var axis = store.getComponent(pivot, HeadRotation.getComponentType());
            if (axis != null) axis.setRotation(new Rotation3f(0, heading, 0));
        }
        var actor = store.getComponent(rider, TransformComponent.getComponentType());
        // Mirror the pivot in the server's spatial index without sending a stream of player teleports.
        if (!actor.getPosition().equals(feet, 1e-6)) actor.setPosition(new Vector3d(feet));
        var player = store.getComponent(rider, Player.getComponentType());
        if (player != null) player.setCurrentFallDistance(0);
        else {
            var velocity = store.getComponent(rider, Velocity.getComponentType());
            if (velocity != null) velocity.setZero();
        }
    }

    private void settle(boolean aboard) {
        var store = rider.getStore();
        var player = store.getComponent(rider, Player.getComponentType());
        var velocity = store.getComponent(rider, Velocity.getComponentType());
        if (velocity != null) {
            if (player != null) player.resetVelocity(velocity);
            velocity.setZero();
            velocity.setClient(0, 0, 0);
        }
        if (player != null) player.setCurrentFallDistance(0);
        var movement = store.getComponent(rider, MovementStatesComponent.getComponentType());
        if (movement != null && movement.getMovementStates() != null) {
            var states = new MovementStates(movement.getMovementStates());
            states.falling = states.fallingFar = states.jumping = states.mounting = false;
            states.passenger = aboard;
            states.onGround = true;
            movement.setMovementStates(states);
        }
    }

    /** True only when it is safe for the caller to move this rider onto a nearby landing. */
    public boolean release(boolean disembark) {
        try {
            if (!rider.isValid()) return false;
            var store = rider.getStore();
            if (ownMount()) store.removeComponent(rider, MountedComponent.getComponentType());
            if (!sameRider() || store.getComponent(rider, MountedComponent.getComponentType()) != null) return false;
            if (disembark && last != null && !interrupted(rider)) {
                var actor = store.getComponent(rider, TransformComponent.getComponentType());
                if (actor != null && actor.getPosition().distanceSquared(last) < 4) {
                    settle(false);
                    return true;
                }
            }
            var movement = store.getComponent(rider, MovementStatesComponent.getComponentType());
            if (movement != null && movement.getMovementStates() != null && movement.getMovementStates().passenger) {
                var states = new MovementStates(movement.getMovementStates());
                states.passenger = false;
                movement.setMovementStates(states);
            }
            return false;
        } finally {
            if (pivot.isValid()) pivot.getStore().removeEntity(pivot, RemoveReason.REMOVE);
        }
    }
}
