package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Only live trips carry a passenger list. A restored freight record can never teleport a player. */
final class GatePassengers {
    private GatePassengers() {}

    record Rider(UUID id, boolean creature, int car, int place, String seat) {}
    record Landing(Rider rider, double x, double y, double z, float yaw) {}
    record Receipt(List<Landing> seats) {
        static final Receipt EMPTY = new Receipt(List.of());
    }

    @Nullable static List<Rider> riders(Train train) {
        if (!RailDispatch.aboard(train)) return List.of();
        var registry = RailRiders.of(train.world());
        var riders = new ArrayList<Rider>();
        for (var car : train.cars()) {
            for (var ride : registry.riders(car.wagon())) {
                if (!ride.valid() || ride.leaving) return null;
                var player = ride.rider.getStore().getComponent(ride.rider, PlayerRef.getComponentType());
                int place = RailSeat.places(car.wagon()).indexOf(ride.seat);
                if (place < 0 || player != null && !player.isValid()) return null;
                var identity = ride.rider.getStore().getComponent(ride.rider, UUIDComponent.getComponentType());
                if (player == null && (identity == null || !SeatVisitors.creature(ride.rider))) return null;
                UUID id = player == null ? identity.getUuid() : player.getUuid();
                riders.add(new Rider(id, player == null, car.wagon().index, place, ride.seat.id()));
            }
        }
        return List.copyOf(riders);
    }

    @Nullable private static RailSeat seat(Train.Car car, Rider rider) {
        var seats = RailSeat.places(car.wagon());
        if (rider.place >= seats.size()) return null;
        var seat = seats.get(rider.place);
        return seat.id().equals(rider.seat) && RailRiders.isChair(seat.id()) ? seat : null;
    }

    /** Check actual headroom over the rotated seat, even on a fitted or articulated body. */
    @Nullable static Receipt prepare(Train train, List<Rider> riders) {
        if (riders.isEmpty()) return Receipt.EMPTY;
        var seats = new ArrayList<Landing>();
        for (Rider rider : riders) {
            if (rider.car >= train.cars().size()) return null;
            if (rider.creature && train.world().getEntityStore().getRefFromUUID(rider.id) != null) return null;
            var car = train.cars().get(rider.car);
            var seat = seat(car, rider);
            if (seat == null) return null;
            var part = seat.part() == null ? RailSeat.ridingPosition(car.wagon()) : seat.part();
            if (!RailSpace.fits(train, car.pos(), car.wagon(), part, true, null)) return null;
            var at = seat.at(train.world(), car.pos(), car.wagon());
            var feet = at.feet();
            seats.add(new Landing(rider, feet.x, feet.y, feet.z, at.yaw()));
        }
        return new Receipt(List.copyOf(seats));
    }

    /** Keep the original seats still until the receiver confirms placement, or the rider gets off. */
    static final class Departure {
        private final List<RailRide> seats;
        private final long deadline;
        private final List<Rider> riders;

        Departure(Train train, List<Rider> riders) {
            this.riders = new ArrayList<>(riders);
            seats = new ArrayList<>();
            deadline = train.world().getTick() + 10L * train.world().getTps();
            RailRiders.of(train.world()).take(train, seats);
        }

        List<Rider> waiting() { return List.copyOf(riders); }

        void expire(World world) {
            if (seats.isEmpty()) return;
            for (int i = seats.size() - 1; i >= 0; i--) {
                var ride = seats.get(i);
                if (world.getTick() >= deadline || !ride.valid() || ride.dismounting(world)) {
                    seats.remove(i);
                    riders.remove(i);
                    ride.release(world, true);
                }
            }
        }

        void leave(World world, UUID destination, Receipt receipt) {
            var target = Universe.get().getWorld(destination);
            for (int i = 0; i < seats.size(); i++) {
                var ride = seats.get(i);
                var rider = riders.get(i);
                if (target == null || !ride.valid() || ride.leaving) {
                    ride.release(world, true);
                    continue;
                }
                var ref = ride.rider;
                var store = ref.getStore();
                var player = store.getComponent(ref, PlayerRef.getComponentType());
                var seat = receipt.seats.stream().filter(p -> p.rider.equals(rider)).findFirst().orElse(null);
                if (seat == null || (rider.creature ? !SeatVisitors.creature(ref)
                        : player == null || !player.isValid() || !ref.equals(player.getReference()) || !rider.id.equals(player.getUuid()))) {
                    ride.release(world, true);
                    continue;
                }
                ride.release(world, false);
                if (!RailRide.available(world, ref)) continue;
                var feet = new Vector3d(seat.x, seat.y, seat.z);
                var look = new Rotation3f(0, seat.yaw, 0);
                var move = rider.creature ? new Teleport(target, feet, look) : Teleport.createForPlayer(target, feet, look);
                store.putComponent(ref, Teleport.getComponentType(), move);
            }
            seats.clear();
        }
    }

    static final class Arrival {
        private final List<Landing> seats;
        final long deadline;
        Arrival(World world, Receipt receipt) {
            this.seats = new ArrayList<>(receipt.seats);
            deadline = world.getTick() + 15L * world.getTps();
        }

        boolean waiting(Train train) {
            var world = train.world();
            if (world.getTick() >= deadline) return false;
            seats.removeIf(at -> board(train, at));
            return !seats.isEmpty();
        }

        private boolean board(Train train, Landing at) {
            var world = train.world();
            Ref<EntityStore> actor;
            if (at.rider.creature) {
                actor = world.getEntityStore().getRefFromUUID(at.rider.id);
                if (actor != null && !SeatVisitors.creature(actor)) return true;
            } else {
                var player = Universe.get().getPlayer(at.rider.id);
                if (player == null) return true;
                actor = player.getReference();
            }
            if (actor == null || actor.getStore() != world.getEntityStore().getStore() || !actor.isValid()
                    || !RailRide.available(world, actor)) return false;
            var pose = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
            if (pose == null || pose.getPosition().distanceSquared(at.x, at.y, at.z) > 4) return true;
            if (at.rider.car >= train.cars().size()) return true;
            var car = train.cars().get(at.rider.car);
            var selected = seat(car, at.rider);
            return selected == null || RailRiders.boardSeat(world, actor, car.pos(), selected, true);
        }
    }
}
