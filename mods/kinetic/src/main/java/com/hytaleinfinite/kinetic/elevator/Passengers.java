package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** World-local, transient passenger sessions. Never retain a player's entity reference in a saved pulley. */
public final class Passengers implements Resource<EntityStore> {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    static ResourceType<EntityStore, Passengers> type;
    private static final String UNAVAILABLE = "Passenger attachment unavailable";
    private static final String BOARDING = "Securing passengers";
    private static final String OBSTRUCTED = "Clear the platform edges, headroom and underside";
    private final Map<Ref<EntityStore>, ElevatorRide> rides = new HashMap<>();

    private record Board(Ref<EntityStore> rider, Vector3d feet, double bottom) {}

    @Override
    public Passengers clone() {
        return new Passengers();
    }

    static Passengers of(World world) {
        return world.getEntityStore().getStore().getResource(type);
    }

    static boolean riding(Ref<EntityStore> player) {
        if (!player.isValid()) {
            return false;
        }
        var ride = player.getStore().getResource(type).rides.get(player);
        return ride != null && ride.valid();
    }

    /** The client gets a frame with the parent at rest on the landing before it is removed. */
    void begin(World world) {
        var it = rides.values().iterator();
        while (it.hasNext()) {
            var ride = it.next();
            if (ride.landed || !ride.valid()) {
                it.remove();
                ride.release(ride.landed && ride.supported(world));
            } else {
                ride.visited = false;
            }
        }
    }

    /** An unloaded or dismantled elevator must never leave a player attached to an orphan prop. */
    void finish(World world) {
        var it = rides.values().iterator();
        while (it.hasNext()) {
            var ride = it.next();
            if (!ride.visited || ride.stationary >= world.getTps() * 2) {
                it.remove();
                ride.release(ride.visited && ride.supported(world));
            }
        }
    }

    void follow(long pulley, double feet, boolean arrived) {
        for (var ride : rides.values()) {
            if (ride.pulley == pulley && ride.valid()) {
                ride.follow(feet, arrived);
            }
        }
    }

    /** A new cabin in the same shaft must never inherit riders from a removed one. */
    void detach(long pulley) {
        var it = rides.values().iterator();
        while (it.hasNext()) {
            var ride = it.next();
            if (ride.pulley == pulley) {
                it.remove();
                ride.release(false);
            }
        }
    }

    /** Check the whole moving cabin before admitting even the first person. */
    @Nullable
    String prepare(ElevatorDeck deck, double feet, double to, boolean boarding) {
        World world = deck.world();
        int x = BlockPos.x(deck.center()), y = BlockPos.y(deck.center()), z = BlockPos.z(deck.center());
        int nextCell = ElevatorDeck.cell(Elevator.supportAt(to));
        // The solid support can reach slightly below the picture. A descending roof moves
        // a full cell, including the part of its destination above the passenger headroom.
        double low = Math.min(Math.min(y, nextCell), Math.min(feet, to) - 1);
        double headroom = Math.max(feet, to) + 2;
        double high = nextCell < y ? Math.max(headroom, y + 3) : headroom;
        var store = world.getEntityStore().getStore();
        var nearby = new LinkedHashSet<>(Creatures.touching(world, new Vector3d(x - 1, low, z - 1),
            new Vector3d(x + 2, high, z + 2)));
        // Both boarding and changes of world can precede a spatial index update.
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store) {
                nearby.add(ref);
            }
        }
        for (var ride : rides.values()) {
            if (ride.pulley == deck.pulley()) {
                nearby.add(ride.rider);
            }
        }
        var joining = new ArrayList<Board>();
        for (var ref : nearby) {
            if (!ref.isValid()) {
                continue;
            }
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) {
                continue;
            }
            var ride = rides.get(ref);
            boolean aboard = ride != null && ride.pulley == deck.pulley();
            var at = transform.getPosition();
            // Camera and input reports can lag the parent. Existing passengers keep their berth.
            double px = aboard ? ride.x : at.x;
            double pz = aboard ? ride.z : at.z;
            if (Math.abs(px - x - .5) > 4 || Math.abs(pz - z - .5) > 4) {
                continue;
            }
            var bounds = store.getComponent(ref, BoundingBox.getComponentType());
            var box = bounds == null ? null : bounds.getBoundingBox();
            double bottom = box == null ? 0 : box.min.y;
            double top = box == null ? 1.9 : box.max.y;
            if (!aboard && (at.y + bottom >= high || at.y + top <= low)) {
                continue;
            }
            boolean above = !aboard && at.y + bottom >= headroom;
            double west = px - x + (box == null ? -.35 : box.min.x);
            double east = px - x + (box == null ? .35 : box.max.x);
            double north = pz - z + (box == null ? -.35 : box.min.z);
            double south = pz - z + (box == null ? .35 : box.max.z);
            boolean touches = false;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (deck.contains(dx, dz) && west < dx + 1 && east > dx && north < dz + 1 && south > dz
                        && (!above || !Elevators.air(world, x + dx, y + 3, z + dz))) {
                        touches = true;
                    }
                }
            }
            if (!touches && !aboard) {
                continue;
            }
            var player = store.getComponent(ref, Player.getComponentType());
            if (!touches || player == null || top - bottom > 2 - 1.0 / Elevator.STEPS
                || !aboard && Math.abs(at.y + bottom - feet) > .12 || west < -1 || east > 2 || north < -1 || south > 2) {
                return OBSTRUCTED;
            }
            for (int dx = (int) Math.floor(west); dx < east; dx++) {
                for (int dz = (int) Math.floor(north); dz < south; dz++) {
                    if (!deck.contains(dx, dz)) {
                        return "Step fully onto the platform";
                    }
                }
            }
            if (aboard) {
                if (!ride.valid()) {
                    return "Waiting for passengers";
                }
                continue;
            }
            if (MountPlugin.getInstance() == null || MountedComponent.getComponentType() == null) {
                return UNAVAILABLE;
            }
            if (ride != null || player.getMountEntityId() > 0 || store.getComponent(ref, MountedComponent.getComponentType()) != null) {
                return "Dismount before boarding";
            }
            if (ElevatorRide.interrupted(ref)) {
                return "Waiting for passengers";
            }
            if (boarding) {
                joining.add(new Board(ref, new Vector3d(px, feet, pz), bottom));
            }
        }
        return joining.isEmpty() ? null : attach(deck, joining);
    }

    /** All mounts must exist before any floor write. Give the new parents a stationary network frame. */
    private String attach(ElevatorDeck deck, List<Board> joining) {
        List<ElevatorRide> added = new ArrayList<>();
        try {
            for (var board : joining) {
                var ride = ElevatorRide.attach(deck.world(), deck.pulley(), board.rider(), board.feet(), board.bottom());
                if (ride == null) {
                    return UNAVAILABLE;
                }
                added.add(ride);
            }
            for (var ride : added) {
                ride.visited = true;
                rides.put(ride.rider, ride);
            }
            return BOARDING;
        } catch (RuntimeException failure) {
            LOGGER.atWarning().withCause(failure).log("Unable to board elevator in %s", deck.world().getName());
            return UNAVAILABLE;
        } finally {
            if (added.size() != joining.size()) {
                for (var ride : added) {
                    ride.release(true);
                }
            }
        }
    }
}
