package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/** An individual passenger's non-persistent attachment point. Its origin travels at shoe height. */
final class ElevatorRide {
    private static final int PASSENGER = MountedComponent.DRIVER_SEAT_INDEX == 0 ? 1 : 0;
    private static final ItemStack FOOTING = new ItemStack("Kinetic_Elevator_Footing", 1);

    final long pulley;
    final Ref<EntityStore> rider;
    private final Ref<EntityStore> footing;
    final double x;
    final double z;
    private final double bottom;
    private final int networkId;
    private double feet;
    boolean visited;
    boolean landed;
    int stationary;

    private ElevatorRide(long pulley, Ref<EntityStore> rider, Ref<EntityStore> footing, Vector3d at, double bottom, int id) {
        this.pulley = pulley;
        this.rider = rider;
        this.footing = footing;
        this.x = at.x;
        this.z = at.z;
        this.feet = at.y;
        this.bottom = bottom;
        this.networkId = id;
    }

    static boolean interrupted(Ref<EntityStore> rider) {
        var store = rider.getStore();
        return store.getComponent(rider, Teleport.getComponentType()) != null
            || store.getComponent(rider, PendingTeleport.getComponentType()) != null
            || store.getComponent(rider, DeathComponent.getComponentType()) != null;
    }

    @Nullable
    static ElevatorRide attach(World world, long pulley, Ref<EntityStore> rider, Vector3d at, double bottom) {
        var store = world.getEntityStore().getStore();
        var parent = ItemDisplays.spawn(store, new ItemDisplays.Shown(FOOTING, at, 0, 1));
        if (parent == null || !parent.isValid()) {
            return null;
        }
        ElevatorRide ride = null;
        boolean attached = false;
        try {
            var network = store.getComponent(parent, NetworkId.getComponentType());
            if (network == null) {
                network = new NetworkId(world.getEntityStore().takeNextNetworkId());
                store.addComponent(parent, NetworkId.getComponentType(), network);
            }
            ride = new ElevatorRide(pulley, rider, parent, at, bottom, network.getId());
            // The mount system records the passenger on the parent when it adds the rider.
            // Pre-filling that list reserves the seat twice and cancels the mount.
            var mount = MountedComponent.forEntity(parent, PASSENGER, null, new Vector3f(0, (float) -bottom, 0),
                MovementControllerType.Passenger);
            store.addComponent(rider, MountedComponent.getComponentType(), mount);
            if (!ride.valid()) {
                return null;
            }
            ride.settle(true);
            attached = true;
            return ride;
        } finally {
            if (!attached) {
                if (ride != null) {
                    ride.release(false);
                } else if (parent.isValid()) {
                    store.removeEntity(parent, RemoveReason.REMOVE);
                }
            }
        }
    }

    private boolean ownsMount() {
        if (!rider.isValid()) {
            return false;
        }
        var mounted = rider.getStore().getComponent(rider, MountedComponent.getComponentType());
        return mounted != null && footing.equals(mounted.getMountedToEntity());
    }

    private boolean ourPlayer() {
        if (!rider.isValid()) {
            return false;
        }
        var player = rider.getStore().getComponent(rider, Player.getComponentType());
        return player != null && (player.getMountEntityId() <= 0 || player.getMountEntityId() == networkId);
    }

    boolean valid() {
        if (!footing.isValid() || !ownsMount() || !ourPlayer() || interrupted(rider)) {
            return false;
        }
        var store = rider.getStore();
        var passengers = store.getComponent(footing, MountedByComponent.getComponentType());
        return passengers != null && passengers.getPassengers().contains(rider)
            && store.getComponent(footing, TransformComponent.getComponentType()) != null
            && store.getComponent(rider, TransformComponent.getComponentType()) != null;
    }

    /** Let the native passenger controller follow one stable network entity for the trip. */
    void follow(double height, boolean arrived) {
        var store = rider.getStore();
        stationary = feet == height ? stationary + 1 : 0;
        feet = height;
        visited = true;
        landed = arrived;
        store.getComponent(footing, TransformComponent.getComponentType()).setPosition(new Vector3d(x, feet, z));
        store.getComponent(rider, TransformComponent.getComponentType()).setPosition(new Vector3d(x, feet - bottom, z));
        store.getComponent(rider, Player.getComponentType()).setCurrentFallDistance(0);
    }

    /** A panel may be broken in the frame between docking and dismounting. */
    boolean supported(World world) {
        int step = Elevator.supportAt(feet);
        int y = ElevatorDeck.cell(step);
        long pos = BlockPos.pack((int) Math.floor(x), y, (int) Math.floor(z));
        String name = Elevators.id(world, pos);
        return (Elevators.PLATFORM.equals(name) || Elevators.CONTROLS.equals(name))
            && ElevatorDeck.height(Elevators.state(world, pos)) == step - y * Elevator.STEPS;
    }

    /** Clear any residual fall at a real supporting surface. Preserve look and unrelated movement settings. */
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
            states.falling = states.fallingFar = states.jumping = false;
            states.mounting = false;
            states.passenger = aboard;
            states.onGround = true;
            movement.setMovementStates(states);
        }
    }

    void release(boolean supported) {
        try {
            if (!rider.isValid()) {
                return;
            }
            var store = rider.getStore();
            boolean attached = ownsMount();
            if (attached) {
                store.removeComponent(rider, MountedComponent.getComponentType());
            }
            if (!ourPlayer() || store.getComponent(rider, MountedComponent.getComponentType()) != null) {
                return;
            }
            var transform = store.getComponent(rider, TransformComponent.getComponentType());
            if (attached && supported && transform != null && !interrupted(rider)) {
                double floor = Elevator.supportAt(feet) / (double) Elevator.STEPS;
                transform.setPosition(new Vector3d(x, floor - bottom, z));
                settle(false);
            } else {
                var movement = store.getComponent(rider, MovementStatesComponent.getComponentType());
                if (movement != null && movement.getMovementStates() != null && movement.getMovementStates().passenger) {
                    var states = new MovementStates(movement.getMovementStates());
                    states.passenger = false;
                    movement.setMovementStates(states);
                }
            }
        } finally {
            if (footing.isValid()) {
                footing.getStore().removeEntity(footing, RemoveReason.REMOVE);
            }
        }
    }
}
