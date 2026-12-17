package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** World-local floor contacts. A stopped, unloaded or dismantled car leaves no player controls to restore. */
public final class Passengers implements Resource<EntityStore> {
    static ResourceType<EntityStore, Passengers> type;
    private static final String OBSTRUCTED = "Clear the platform edges, headroom and underside";
    private final Map<Ref<EntityStore>, ElevatorRide> rides = new HashMap<>();
    private final Map<Long, ElevatorSurface> surfaces = new HashMap<>();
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
        surfaces.values().forEach(ElevatorSurface::begin);
        for (var ride : rides.values()) {
            ride.prepared = false;
            ride.visited = false;
        }
    }

    void finish(World world) {
        rides.values().removeIf(ride -> !ride.visited || !ride.active);
        surfaces.values().removeIf(ElevatorSurface::retire);
    }

    List<Ref<EntityStore>> supports(long pulley) {
        var surface = surfaces.get(pulley);
        return surface == null ? List.of() : surface.entities();
    }

    boolean supported(ElevatorDeck deck) {
        var surface = surfaces.get(deck.pulley());
        return surface != null && surface.covers(deck.mask()) && surface.ready(deck.world().getTick());
    }

    /** Prepare the floor as the gates close, before withdrawing the stationary blocks. */
    private boolean board(ElevatorDeck deck, double feet) {
        var surface = surfaces.get(deck.pulley());
        if (surface == null || !surface.covers(deck.mask())) {
            if (surface != null) {
                surfaces.remove(deck.pulley());
                surface.remove();
            }
            surface = new ElevatorSurface(deck.mask());
            if (!surface.install(deck, feet)) return false;
            surfaces.put(deck.pulley(), surface);
        }
        surface.move(feet, false);
        return true;
    }

    void follow(long pulley, double feet, boolean arrived) {
        var surface = surfaces.get(pulley);
        if (surface != null) surface.move(feet, arrived);
        for (var ride : rides.values()) {
            if (ride.pulley == pulley) {
                ride.active = ride.follow(feet, tps, arrived);
                ride.visited = true;
            }
        }
    }

    void detach(long pulley) {
        rides.values().removeIf(ride -> ride.pulley == pulley);
        var surface = surfaces.remove(pulley);
        if (surface != null) surface.remove();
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
        nearby.addAll(DroppedItems.within(world, new Vector3d(x - 1, low, z - 1), new Vector3d(x + 2, high, z + 2)));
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
        boolean needsSurface = false;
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
            boolean item = store.getComponent(ref, ItemComponent.getComponentType()) != null;
            if (player != null && body.columns() != overlap) {
                return "Step fully onto the platform";
            }
            if (!body.fits(deck.mask())) {
                if (item) continue;
                return OBSTRUCTED;
            }
            var ride = rides.get(ref);
            if (ride != null && ride.pulley != deck.pulley()) {
                return "Step fully onto one platform";
            }
            // A flying drop never holds up the car. Pick it up only after landing.
            if (item && ride == null) {
                var velocity = store.getComponent(ref, Velocity.getComponentType());
                if (velocity != null && Math.abs(velocity.getY()) > .75) continue;
            }
            if (ride == null ? Math.abs(body.soles() - feet) > (item ? .22 : ElevatorRide.CONTACT) : !ride.near(body.soles())) {
                if (item) continue;
                return OBSTRUCTED;
            }
            String blocked = ElevatorRide.blocked(ref, player, ride != null && ride.active);
            if (blocked != null) {
                return blocked;
            }
            needsSurface |= player != null;
            walkers.add(ride == null ? new ElevatorRide(deck, ref, feet, item) : ride);
        }
        if (needsSurface && (!board(deck, feet) || boarding && !supported(deck))) {
            return "Waiting for the moving floor";
        }
        if (!boarding) return null;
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
