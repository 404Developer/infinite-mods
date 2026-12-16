package com.hytaleinfinite.kinetic.rail;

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
import com.hytaleinfinite.api.item.ItemDisplays;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/** A single network mount for the trip. The server moves its pivot along the same arc as the chair. */
final class RailRide {
    private static final int PASSENGER = MountedComponent.DRIVER_SEAT_INDEX == 0 ? 1 : 0;
    private static final ItemStack PIVOT = new ItemStack("Kinetic_Seat_Pivot", 1);

    final Ref<EntityStore> rider;
    final RailSeat seat;
    @Nullable final Wagon wagon;
    private final long coupling;
    private final Ref<EntityStore> pivot;
    private final int network;
    private boolean crouchReady;
    private int exitTicks;
    @Nullable private Vector3d landing;
    long pos;
    RailSeat.Pose pose;
    boolean seen;
    boolean leaving;

    private RailRide(Ref<EntityStore> rider, long pos, @Nullable Wagon wagon, RailSeat seat,
                     RailSeat.Pose pose, Ref<EntityStore> pivot, int network) {
        this.rider = rider;
        this.pos = pos;
        this.wagon = wagon;
        this.seat = seat;
        coupling = wagon == null ? 0 : Math.abs(wagon.link);
        this.pose = pose;
        this.pivot = pivot;
        this.network = network;
    }

    static boolean interrupted(Ref<EntityStore> ref) {
        var store = ref.getStore();
        return store.getComponent(ref, Teleport.getComponentType()) != null
            || store.getComponent(ref, PendingTeleport.getComponentType()) != null
            || store.getComponent(ref, DeathComponent.getComponentType()) != null;
    }

    static boolean available(World world, Ref<EntityStore> ref) {
        var store = world.getEntityStore().getStore();
        if (!ref.isValid() || ref.getStore() != store || interrupted(ref) || MountPlugin.getInstance() == null) return false;
        var actor = store.getComponent(ref, Player.getComponentType());
        return actor != null && actor.getMountEntityId() <= 0
            && store.getComponent(ref, MountedComponent.getComponentType()) == null;
    }

    @Nullable
    static RailRide attach(World world, Ref<EntityStore> rider, long pos, @Nullable Wagon wagon,
                           RailSeat seat, RailSeat.Pose pose) {
        if (!RailRiders.isChair(seat.id())) return null;
        var store = rider.getStore();
        var parent = ItemDisplays.spawn(store, new ItemDisplays.Shown(PIVOT, pose.feet(), pose.yaw(), 2f));
        if (parent == null || !parent.isValid()) return null;
        RailRide ride = null;
        boolean attached = false;
        try {
            var id = store.getComponent(parent, NetworkId.getComponentType());
            if (id == null) {
                id = new NetworkId(world.getEntityStore().takeNextNetworkId());
                store.addComponent(parent, NetworkId.getComponentType(), id);
            }
            ride = new RailRide(rider, pos, wagon, seat, pose, parent, id.getId());
            // The mount and rider share an origin. A cushion-height offset here would make the
            // native passenger controller and the moving platform disagree about the rider's feet.
            var mount = MountedComponent.forEntity(parent, PASSENGER, null,
                new Vector3f(), MovementControllerType.Passenger);
            store.addComponent(rider, MountedComponent.getComponentType(), mount);
            if (!ride.valid()) return null;
            ride.settle(true);
            RailView.face(rider, pose.yaw());
            ride.follow(pos, pose);
            attached = true;
            return ride;
        } finally {
            if (!attached) {
                if (ride != null) ride.release(world, false);
                else if (parent.isValid()) store.removeEntity(parent, RemoveReason.REMOVE);
            }
        }
    }

    private boolean ownMount() {
        var mount = rider.getStore().getComponent(rider, MountedComponent.getComponentType());
        return mount != null && pivot.equals(mount.getMountedToEntity());
    }

    private boolean samePlayer() {
        var actor = rider.getStore().getComponent(rider, Player.getComponentType());
        return actor != null && (actor.getMountEntityId() <= 0 || actor.getMountEntityId() == network);
    }

    boolean valid() {
        // Reversal changes which end leads. A lost coach must instead end the trip.
        if (wagon != null && Math.abs(wagon.link) != coupling) return false;
        if (!rider.isValid() || !pivot.isValid() || !samePlayer() || !ownMount() || interrupted(rider)) {
            return false;
        }
        var store = rider.getStore();
        var passengers = store.getComponent(pivot, MountedByComponent.getComponentType());
        return passengers != null && passengers.getPassengers().contains(rider)
            && store.getComponent(pivot, TransformComponent.getComponentType()) != null
            && store.getComponent(rider, TransformComponent.getComponentType()) != null;
    }

    /** A crouch already held on entry cannot immediately eject the new passenger. */
    private boolean crouched() {
        var movement = rider.getStore().getComponent(rider, MovementStatesComponent.getComponentType());
        if (movement == null || movement.getMovementStates() == null) return false;
        if (!movement.getMovementStates().crouching) crouchReady = true;
        return crouchReady && movement.getMovementStates().crouching;
    }

    /** A platform edge can pass the chair between frames. While still mounted, try the live
     * landing on each step for at most one ordinary rail cell. Never delay a broken mount. */
    boolean dismounting(World world) {
        if (!valid()) return true;
        if (!leaving && !crouched()) return false;
        leaving = true;
        if (wagon == null || wagon.parked && wagon.phase == 0 || !seat.installed(wagon)) return true;
        var rail = Railways.at(world, pos);
        if (rail == null || rail.car != wagon) return true;
        landing = RailSpace.exit(world, this);
        return landing != null || ++exitTicks >= 2 * Wagon.HALF;
    }

    void follow(long location, RailSeat.Pose next) {
        pos = location;
        seen = true;
        var store = rider.getStore();
        var feet = next.feet();
        var parent = store.getComponent(pivot, TransformComponent.getComponentType());
        if (!parent.getPosition().equals(feet, 1e-6)) parent.setPosition(feet);
        if (pose.yaw() != next.yaw()) {
            parent.setRotation(new Rotation3f(0, next.yaw(), 0));
            var axis = store.getComponent(pivot, HeadRotation.getComponentType());
            if (axis != null) axis.setRotation(new Rotation3f(0, next.yaw(), 0));
        }
        RailView.turn(rider, pose.yaw(), next.yaw());
        pose = next;
        var actor = store.getComponent(rider, TransformComponent.getComponentType());
        // Mirror the pivot in the server's spatial index without sending a stream of player teleports.
        if (!actor.getPosition().equals(feet, 1e-6)) actor.setPosition(new Vector3d(feet));
        store.getComponent(rider, Player.getComponentType()).setCurrentFallDistance(0);
    }

    private void settle(boolean aboard) {
        var store = rider.getStore();
        var player = store.getComponent(rider, Player.getComponentType());
        var velocity = store.getComponent(rider, Velocity.getComponentType());
        if (velocity != null) {
            player.resetVelocity(velocity);
            velocity.setZero();
            velocity.setClient(0, 0, 0);
        }
        player.setCurrentFallDistance(0);
        var movement = store.getComponent(rider, MovementStatesComponent.getComponentType());
        if (movement != null && movement.getMovementStates() != null) {
            var states = new MovementStates(movement.getMovementStates());
            states.falling = states.fallingFar = states.jumping = states.mounting = false;
            states.passenger = aboard;
            states.onGround = true;
            movement.setMovementStates(states);
        }
    }

    void release(World world, boolean disembark) {
        leaving = true;
        try {
            if (!rider.isValid()) return;
            var store = rider.getStore();
            if (ownMount()) store.removeComponent(rider, MountedComponent.getComponentType());
            if (!samePlayer() || store.getComponent(rider, MountedComponent.getComponentType()) != null) return;
            if (disembark && !interrupted(rider)) {
                var actor = store.getComponent(rider, TransformComponent.getComponentType());
                if (actor != null && actor.getPosition().distanceSquared(pose.feet()) < 4) {
                    var exit = landing == null ? RailSpace.exit(world, this) : landing;
                    settle(false);
                    if (exit != null) RailView.stepOff(rider, actor, exit);
                    return;
                }
            }
            var movement = store.getComponent(rider, MovementStatesComponent.getComponentType());
            if (movement != null && movement.getMovementStates() != null && movement.getMovementStates().passenger) {
                var states = new MovementStates(movement.getMovementStates());
                states.passenger = false;
                movement.setMovementStates(states);
            }
        } finally {
            if (pivot.isValid()) pivot.getStore().removeEntity(pivot, RemoveReason.REMOVE);
        }
    }
}
