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
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.BitSet;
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
    @Nullable private Runnable stepAside;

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
        stepAside = null;
        rides.values().removeIf(ride -> !ride.visited || !ride.active);
        surfaces.values().removeIf(ElevatorSurface::retire);
    }

    List<Ref<EntityStore>> supports(long pulley) {
        var surface = surfaces.get(pulley);
        return surface == null ? List.of() : surface.entities();
    }

    boolean supported(ElevatorDeck deck) {
        var surface = surfaces.get(deck.pulley());
        return surface != null && surface.covers(deck.floor()) && surface.ready(deck.world().getTick());
    }

    /** Prepare the floor as the gates close, before withdrawing the stationary blocks. */
    private boolean board(ElevatorDeck deck, double feet) {
        var surface = surfaces.get(deck.pulley());
        if (surface == null || !surface.covers(deck.floor())) {
            if (surface != null) {
                surfaces.remove(deck.pulley());
                surface.remove();
            }
            surface = new ElevatorSurface(deck.floor());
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

    void landed() {
        var action = stepAside;
        stepAside = null;
        if (action != null) action.run();
    }

    /** Check the entire swept space before allowing a floor write. Only follow a successful move. */
    @Nullable
    String prepare(ElevatorDeck deck, double feet, double to, boolean boarding) {
        stepAside = null;
        World world = deck.world();
        int x = BlockPos.x(deck.center()), y = BlockPos.y(deck.center()), z = BlockPos.z(deck.center());
        int nextCell = ElevatorDeck.cell(Elevator.supportAt(to));
        // The solid support can reach slightly below the picture. A descending roof moves
        // a full cell, including the part of its destination above the passenger headroom.
        double low = Math.min(Math.min(y, nextCell), Math.min(feet, to) - 1);
        double headroom = Math.max(feet, to) + 2;
        double high = nextCell < y ? Math.max(headroom, y + 3) : headroom;
        var store = world.getEntityStore().getStore();
        int radius = deck.floor().radius();
        var nearby = new LinkedHashSet<>(Creatures.touching(world, new Vector3d(x - radius, low, z - radius),
            new Vector3d(x + radius + 1, high, z + radius + 1)));
        nearby.addAll(DroppedItems.within(world, new Vector3d(x - radius, low, z - radius), new Vector3d(x + radius + 1, high, z + radius + 1)));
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
        var below = new LinkedHashSet<Ref<EntityStore>>();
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
            if (Math.abs(at.x - x - .5) > radius + 3 || Math.abs(at.z - z - .5) > radius + 3) {
                continue;
            }
            var body = ElevatorRide.Body.at(ref, at, deck.pulley());
            if (!body.columns().intersects(deck.floor().columns()) || body.soles() >= high || body.head() <= low) {
                continue;
            }
            if (body.soles() >= headroom && !underRoof(world, x, y, z, deck.floor(), body.columns())) {
                continue;
            }
            var player = store.getComponent(ref, Player.getComponentType());
            boolean item = store.getComponent(ref, ItemComponent.getComponentType()) != null;
            if (to < feet && body.head() <= feet && body.soles() < feet - 1 && !rides.containsKey(ref)) {
                below.add(ref);
                continue;
            }
            var ride = rides.get(ref);
            if (ride != null && ride.pulley != deck.pulley()) {
                return "Step fully onto one platform";
            }
            boolean edge = player != null && !deck.floor().covers(body.columns());
            boolean touching = ride == null ? Math.abs(body.soles() - feet) <= (item ? .22 : ElevatorRide.CONTACT)
                : ride.near(body.soles());
            String blocked = ElevatorRide.blocked(ref, player, ride != null && ride.active);
            if (player != null && (edge || !touching || blocked != null) && clearAbove(deck, body, feet, to)) continue;
            if (edge) return "Step fully onto the platform";
            if (!body.fits(deck.floor())) {
                if (item) continue;
                return OBSTRUCTED;
            }
            // A flying drop never holds up the car. Pick it up only after landing.
            if (item && ride == null) {
                var velocity = store.getComponent(ref, Velocity.getComponentType());
                if (velocity != null && Math.abs(velocity.getY()) > .75) continue;
            }
            if (!touching) {
                if (item) continue;
                return OBSTRUCTED;
            }
            if (blocked != null) {
                return blocked;
            }
            needsSurface |= player != null;
            walkers.add(ride == null ? new ElevatorRide(deck, ref, feet, item) : ride);
        }
        if (!below.isEmpty()) {
            var footprint = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
            var columns = deck.floor().columns();
            for (int bit = columns.nextSetBit(0); bit >= 0; bit = columns.nextSetBit(bit + 1)) {
                long panel = ElevatorDeck.panel(deck.center(), bit);
                for (int h = (int) Math.floor(low); h < feet; h++)
                    footprint.add(BlockPos.offset(panel, 0, h - y, 0));
            }
            var exit = BlockMotion.stepAside(world, footprint, below);
            if (exit == null) return OBSTRUCTED;
            if (boarding) stepAside = exit;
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

    /** Once underway, let a walker leave the floor while their entire body clears this step.
     * The next step is checked afresh, including the underside of a descending roof. */
    private static boolean clearAbove(ElevatorDeck deck, ElevatorRide.Body body, double from, double to) {
        if (body.soles() + 1e-7 < Math.max(from, to)) return false;
        var lift = Elevators.at(deck.world(), deck.pulley());
        if (lift == null || lift.locked == 0 || lift.bonded < 0) return false;
        int top = Math.min(CabinCells.RADIUS, (int) Math.ceil(body.head() - Math.min(from, to) - 1e-7));
        for (int bit = body.columns().nextSetBit(0); bit >= 0; bit = body.columns().nextSetBit(bit + 1)) {
            if (!deck.floor().columns().get(bit)) continue;
            for (int h = 1; h <= top; h++) {
                int slot = CabinCells.slot(bit, h);
                if (slot < CabinCells.CORE ? (lift.bonded & 1 << (slot - 9)) != 0 : lift.extension.get(slot)) return false;
            }
        }
        return true;
    }

    private static boolean underRoof(World world, int x, int y, int z, CabinFloor floor, BitSet columns) {
        for (int bit = columns.nextSetBit(0); bit >= 0; bit = columns.nextSetBit(bit + 1)) {
            if (floor.columns().get(bit) && !Elevators.air(world, x + CabinCells.x(bit), y + 3, z + CabinCells.z(bit))) {
                return true;
            }
        }
        return false;
    }
}
