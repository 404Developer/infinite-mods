package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** World-local floor contacts. A stopped, unloaded or dismantled car leaves no player controls to restore. */
public final class Passengers implements Resource<EntityStore> {
    static ResourceType<EntityStore, Passengers> type;
    private static final String OBSTRUCTED = "Clear the platform edges, headroom and underside";
    private final Map<Ref<EntityStore>, ElevatorRide> rides = new HashMap<>();
    private int tps;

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
        return ride != null && ride.active;
    }

    void begin(World world) {
        tps = Math.max(1, world.getTps());
        for (var ride : rides.values()) {
            ride.prepared = false;
            ride.visited = false;
        }
    }

    void finish(World world) {
        rides.values().removeIf(ride -> !ride.visited || !ride.active);
    }

    void follow(long pulley, double feet, boolean arrived) {
        for (var ride : rides.values()) {
            if (ride.pulley == pulley) {
                ride.active = ride.follow(feet, tps, arrived);
                ride.visited = true;
            }
        }
    }

    void detach(long pulley) {
        rides.values().removeIf(ride -> ride.pulley == pulley);
    }

    /** Check the entire swept space before allowing a floor write. Only follow a successful move. */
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
        var walkers = new ArrayList<ElevatorRide>();
        for (var ref : nearby) {
            if (!ref.isValid()) {
                continue;
            }
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) {
                continue;
            }
            var at = transform.getPosition();
            if (Math.abs(at.x - x - .5) > 4 || Math.abs(at.z - z - .5) > 4) {
                continue;
            }
            var body = ElevatorRide.Body.at(ref, at, deck.pulley());
            int overlap = deck.mask() & body.columns();
            if (overlap == 0 || body.soles() >= high || body.head() <= low) {
                continue;
            }
            if (body.soles() >= headroom && !underRoof(world, x, y, z, overlap)) {
                continue;
            }
            var player = store.getComponent(ref, Player.getComponentType());
            if (player != null && body.columns() != overlap) {
                return "Step fully onto the platform";
            }
            if (player == null || !body.fits(deck.mask())) {
                return OBSTRUCTED;
            }
            var ride = rides.get(ref);
            if (ride != null && ride.pulley != deck.pulley()) {
                return "Step fully onto one platform";
            }
            if (ride == null ? Math.abs(body.soles() - feet) > ElevatorRide.CONTACT : !ride.near(body.soles())) {
                return OBSTRUCTED;
            }
            String blocked = ElevatorRide.blocked(ref, player, ride != null && ride.active);
            if (blocked != null) {
                return blocked;
            }
            if (boarding) {
                walkers.add(ride == null ? new ElevatorRide(deck, ref, feet) : ride);
            }
        }
        for (var walker : walkers) {
            walker.prepared = true;
            rides.put(walker.rider, walker);
        }
        return null;
    }

    private static boolean underRoof(World world, int x, int y, int z, int overlap) {
        for (int bit = 0; bit < 9; bit++) {
            if ((overlap & 1 << bit) != 0 && !Elevators.air(world, x + bit % 3 - 1, y + 3, z + bit / 3 - 1)) {
                return true;
            }
        }
        return false;
    }
}
