package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** World-thread seat assignments. Only paid fittings and a safe parking brake belong in the save. */
public final class RailRiders implements Resource<EntityStore> {
    private static ResourceType<EntityStore, RailRiders> type;
    private final Map<Ref<EntityStore>, RailRide> people = new HashMap<>();
    private final Map<Wagon, List<RailRide>> cars = new IdentityHashMap<>();
    private final Map<Long, RailRide> stationary = new HashMap<>();
    private final Map<Wagon, Fitting> fittings = new IdentityHashMap<>();
    private final Set<RailRide> departures = new HashSet<>();
    private final Map<Wagon, Cruise> running = new IdentityHashMap<>();

    /**
     * The last deliberate command belongs to this formation alone. A negative speed requests
     * a change of ends at the next centre. Never keep the old player, mount or page alive.
     */
    private record Cruise(Wagon cab, RailSeat seat, long coupling, int length, int speed) {
        boolean valid(Train train) {
            if (train.cars().size() != length || train.head().wagon().schedule != null
                || cab.index < 0 || cab.index >= length || train.cars().get(cab.index).wagon() != cab
                || Math.abs(cab.link) != coupling || !installed(cab, seat)) return false;
            for (var car : train.cars()) {
                if (!car.wagon().manual || car.wagon().parked) return false;
            }
            return true;
        }

        Cruise turned() { return new Cruise(cab, seat, coupling, length, -speed); }
    }

    private static final class Fitting {
        final BlockProp prop = new BlockProp();
        boolean seen;
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(RailRiders.class, RailRiders::new);
    }

    @Override
    public RailRiders clone() { return new RailRiders(); }

    private static RailRiders of(World world) {
        return world.getEntityStore().getStore().getResource(type);
    }

    static boolean isSeat(String id) {
        return RailSeat.CAB.equals(id) || RailSeat.SEAT.equals(id);
    }

    static boolean occupied(World world, Wagon wagon) {
        return of(world).cars.containsKey(wagon);
    }

    static boolean occupant(World world, Wagon wagon, Ref<EntityStore> actor) {
        var ride = of(world).people.get(actor);
        return ride != null && ride.wagon == wagon;
    }

    private List<RailRide> riders(Wagon wagon) {
        return cars.getOrDefault(wagon, List.of());
    }

    static void displayedCab(World world, Wagon wagon, @Nullable WagonBody.Part part, Ref<EntityStore> chair) {
        for (var ride : of(world).riders(wagon)) {
            if (!ride.driver || ride.seat.part() != part) continue;
            var id = chair.getStore().getComponent(chair,
                NetworkId.getComponentType());
            if (id != null) ride.displayedCab(chair, id);
        }
    }

    private boolean taken(Wagon wagon, @Nullable WagonBody.Part part) {
        for (var ride : riders(wagon)) if (ride.seat.part() == part) return true;
        return false;
    }

    static boolean seatTaken(World world, Wagon wagon, @Nullable WagonBody.Part part) {
        return of(world).taken(wagon, part);
    }

    static String visual(World world, Wagon wagon, WagonBody.Part part) {
        return of(world).taken(wagon, part) ? RailSeat.occupied(part.id()) : part.id();
    }

    static boolean clear(Train train, long cell) {
        return RailSpace.clear(train.world(), cell, train, null);
    }

    /** Transient sweep geometry. Neither the rider nor the extra headroom is a paid body part. */
    @Nullable
    static WagonBody withSeats(World world, Wagon wagon) {
        if (wagon.fitting == null && !occupied(world, wagon)) return wagon.body;
        var parts = new ArrayList<WagonBody.Part>();
        Direction forward = wagon.out;
        if (wagon.body != null) {
            if (wagon.body.standing != 0) return wagon.body;
            parts.addAll(wagon.body.parts());
            forward = wagon.body.forward();
        } else if (wagon.fitting != null) {
            parts.add(RailSeat.fitting(wagon.fitting));
        }
        for (var ride : of(world).riders(wagon)) {
            var part = ride.seat.part();
            if (part != null) parts.add(RailSpace.above(part));
            else if (wagon.fitting != null) parts.add(RailSpace.above(RailSeat.fitting(wagon.fitting)));
        }
        return new WagonBody(forward, parts, new int[0], 0);
    }

    static boolean intersects(World world, long pos, Wagon wagon, LongSet cells) {
        return WagonClearance.intersects(world, pos, wagon, cells);
    }

    @Nullable
    private static RailRide driver(Train train) {
        var registry = of(train.world());
        for (var car : train.cars()) {
            if (car.wagon().spacer) continue;
            for (var ride : registry.riders(car.wagon())) if (ride.driver) return ride;
        }
        return null;
    }

    @Nullable
    private static Cruise cruise(Train train) {
        return of(train.world()).running.get(train.head().wagon());
    }

    static boolean driven(Train train) { return cruise(train) != null || driver(train) != null; }

    static int speed(Train train, int fallback) {
        var cruise = cruise(train);
        if (cruise != null) return cruise.speed == 2 ? 2 : 1;
        var drive = driver(train);
        return drive == null ? fallback : drive.throttle == 2 * drive.direction ? 2 : 1;
    }

    private static void manual(Train train, boolean active) {
        of(train.world()).running.remove(train.head().wagon());
        for (var car : train.cars()) car.wagon().manual = active;
        train.brake(true);
    }

    /** A direction change is committed only at a centre. The normal route and signal checks still follow. */
    static boolean ready(Train train) {
        var lead = train.head().wagon();
        var cruise = cruise(train);
        if (cruise != null) {
            if (!cruise.valid(train)) {
                manual(train, false);
            } else if (cruise.speed < 0 && lead.phase == 0) {
                var running = of(train.world()).running;
                running.remove(lead);
                train.reverse();
                running.put(train.last().wagon(), cruise.turned());
                return false;
            }
            return true;
        }
        var drive = driver(train);
        if (drive == null) {
            for (var car : train.cars()) {
                if (car.wagon().manual) {
                    manual(train, false);
                    break;
                }
            }
            return true;
        }
        if (!drive.valid() || !lead.manual || !drive.wagon.manual || lead.schedule != null) {
            drive.leaving = true;
            manual(train, false);
            return false;
        }
        boolean brake = drive.throttle == 0;
        if (brake != lead.parked) train.brake(brake);
        if (!brake && lead.phase == 0 && drive.direction != Integer.signum(drive.throttle)) {
            train.reverse();
            drive.direction = -drive.direction;
            return false;
        }
        return true;
    }

    /** Called only by the Exit button and a fresh crouch. A broken mount must apply the brake. */
    static void depart(RailRide ride) {
        if (ride.driver && ride.valid()) {
            ride.rider.getStore().getResource(type).departures.add(ride);
        }
    }

    static void begin(World world) {
        var registry = of(world);
        for (var fitting : registry.fittings.values()) fitting.seen = false;
        var iterator = registry.people.values().iterator();
        while (iterator.hasNext()) {
            var ride = iterator.next();
            ride.seen = false;
            if (!registry.departures.contains(ride) && !ride.dismounting(world)) {
                if (ride.wagon != null) continue;
                if (ride.seat.equals(RailSeat.stationary(world, ride.pos))
                        && RailSpace.clear(world, offset(ride.pos, Direction.UP), null, ride.rider)) {
                    ride.follow(world, ride.pos, ride.seat.at(world, ride.pos, null));
                    continue;
                }
            }
            iterator.remove();
            registry.release(world, ride, registry.departures.remove(ride) && ride.valid());
        }
    }

    private static boolean installed(Wagon wagon, RailSeat seat) {
        return seat.part() == null
            ? wagon.fitting != null && seat.id().equals(wagon.fitting.getItemId())
            : wagon.fitting == null && wagon.body != null && wagon.body.parts().contains(seat.part());
    }

    static void observe(World world, long pos, Wagon wagon) {
        var registry = of(world);
        var riders = registry.riders(wagon);
        boolean fitted = wagon.fitting != null && isSeat(wagon.fitting.getItemId());
        if (!fitted && (riders.isEmpty() || wagon.body == null)) return;
        var pose = fitted ? WagonPose.physical(world, pos, wagon) : WagonPose.loadedBody(world, pos, wagon);
        if (pose == null) return;
        for (var ride : riders) {
            if (ride.valid() && installed(wagon, ride.seat)) {
                ride.follow(world, pos, ride.seat.on(wagon, pose));
            }
        }
        if (!fitted) return;
        String id = wagon.fitting.getItemId();
        var view = registry.fittings.computeIfAbsent(wagon, ignored -> new Fitting());
        view.seen = WagonDisplays.showFitting(world, view.prop,
            registry.taken(wagon, null) ? RailSeat.occupied(id) : id, pose);
        if (view.seen) RailSeatTargets.attach(world, wagon, null, view.prop);
    }

    static void finish(World world) {
        var registry = of(world);
        // Stale commands cannot survive unloading. The saved manual flag resolves to a parked brake.
        registry.running.keySet().removeIf(car -> !car.manual || car.lastTick != world.getTick());
        registry.fittings.values().removeIf(view -> {
            if (view.seen) return false;
            view.prop.remove(world);
            return true;
        });
        registry.people.values().removeIf(ride -> {
            if (ride.seen) return false;
            registry.departures.remove(ride);
            registry.release(world, ride, false);
            return true;
        });
    }

    private void relinquish(Train train, RailRide ride, boolean deliberate) {
        var lead = train.head().wagon();
        int speed = ride.throttle * ride.direction;
        var owner = deliberate ? ride.rider.getStore().getComponent(ride.rider, PlayerRef.getComponentType()) : null;
        // A driver stepping off at a standstill (including a held signal) leaves the brake set.
        boolean stopped = lead.phase == 0 && ride.speed == 0 && !lead.status.isEmpty() && speed > 0;
        if (owner == null || !owner.isValid() || !ride.rider.equals(owner.getReference())
            || speed == 0 || stopped || !lead.manual || !ride.wagon.manual
            || lead.schedule != null || !installed(ride.wagon, ride.seat)) {
            manual(train, false);
            return;
        }
        // Manual stays set on every car so even a save mid-journey reloads safely parked.
        running.put(lead, new Cruise(ride.wagon, ride.seat, Math.abs(ride.wagon.link), train.cars().size(), speed));
        if (lead.parked) train.brake(false);
    }

    private void release(World world, RailRide ride, boolean deliberate) {
        var car = ride.wagon;
        if (car == null) {
            stationary.remove(ride.pos);
            if (ride.seat.equals(RailSeat.stationary(world, ride.pos))) {
                Blocks.setState(world, x(ride.pos), y(ride.pos), z(ride.pos), Blocks.DEFAULT_STATE);
            }
        } else {
            var occupants = riders(car);
            occupants.remove(ride);
            if (occupants.isEmpty()) cars.remove(car);
            if (ride.driver) {
                var rail = at(world, ride.pos);
                Train train = rail == null || rail.car != car ? null : Train.find(world, ride.pos, rail);
                if (train != null) relinquish(train, ride, deliberate);
                else {
                    car.manual = false;
                    car.parked = true;
                    if (rail != null && rail.car == car) changed(world, ride.pos, rail);
                }
            }
        }
        ride.release(world, true);
    }

    /** Empty hand takes the chair back. Only a parked, unoccupied car can change its fitting. */
    public static boolean fitting(World world, int x, int y, int z, ItemContainer hand, short slot) {
        if (!world.isInThread() || hand == null || slot < 0 || slot >= hand.getCapacity()) return false;
        long pos = pack(x, y, z);
        var train = RailDispatch.editable(world, pos);
        if (train == null) return false;
        var target = train.car(pos);
        if (target == null) return false;
        var car = target.wagon();
        if (car.spacer || car.buddy != 0 || car.body != null || occupied(world, car)) return false;
        var held = hand.getItemStack(slot);
        if (ItemStack.isEmpty(held)) {
            if (car.fitting == null) return false;
            var result = hand.addItemStackToSlot(slot, car.fitting);
            if (!result.succeeded() || !ItemStack.isEmpty(result.getRemainder())) return false;
            car.fitting = null;
        } else {
            if (car.fitting != null || !isSeat(held.getItemId()) || held.getQuantity() < 1
                    || !RailSpace.fits(train, pos, car, RailSeat.fitting(held), false, null)
                    || !hand.removeItemStackFromSlot(slot, 1).succeeded()) return false;
            car.fitting = held.withQuantity(1);
        }
        train.save();
        sound(world, pos, "Couple");
        return true;
    }

    /** Catch a moving train before a deferred boarding request can miss it at the next rail joint. */
    private static boolean stop(World world, long pos, Wagon car, PlayerRef player) {
        if (!car.manual && !(car.parked && car.phase != 0)) return false;
        var rail = at(world, pos);
        if (rail == null || rail.car != car || car.spacer) return false;
        var train = Train.find(world, pos, rail);
        if (train == null) return false;
        if (cruise(train) != null) {
            manual(train, false);
            sound(world, pos, "Brake");
        } else if (!car.parked || car.phase == 0 || !hasCab(train) || driven(train)) {
            return false;
        }
        // Another Use during braking must not release the train again.
        message(player, "cabBrake");
        return true;
    }

    static boolean useCar(World world, Ref<EntityStore> actor, PlayerRef player, long pos, Rail rail,
                          ItemContainer hand, short slot, @Nullable ItemStack held, boolean crouching) {
        if (reopen(world, actor) || ItemStack.isEmpty(held) && leave(world, actor)) return true;
        var wagon = rail.car;
        if (wagon == null || wagon.spacer) return false;
        boolean empty = ItemStack.isEmpty(held);
        if (empty && !crouching && stop(world, pos, wagon, player)) return true;
        if (empty ? crouching && wagon.fitting != null : isSeat(held.getItemId())) {
            boolean changed = fitting(world, x(pos), y(pos), z(pos), hand, slot);
            message(player, !changed ? "fitBusy" : empty ? "fitOff" : "fitOn");
            return true;
        }
        if (!empty || crouching || RailSeat.in(wagon).isEmpty()) return false;
        var train = Train.find(world, pos, rail);
        if (train == null || !boarding(train)) return false;
        if (!wagon.parked && train.head().wagon().schedule == null && cab(wagon) && !driven(train)) return false;
        request(world, actor, pos, wagon, null);
        return true;
    }

    static boolean useSeat(World world, Ref<EntityStore> actor, long pos) {
        if (RailSeat.stationary(world, pos) == null) return false;
        if (!reopen(world, actor) && !leave(world, actor)) request(world, actor, pos, null, null);
        return true;
    }

    private static void message(PlayerRef player, String key) {
        player.sendMessage(Message.translation("kinetic.rail." + key));
    }

    /** A mounted driver's Use belongs to their own cab, even while passing another car. */
    public static boolean reopen(World world, Ref<EntityStore> actor) {
        if (!world.isInThread()) return false;
        var ride = of(world).people.get(actor);
        if (ride == null || !ride.driver || ride.leaving) return false;
        ride.recall();
        return true;
    }

    static boolean requestSeat(World world, Ref<EntityStore> actor, long pos, Wagon wagon, RailSeat seat) {
        if (!world.isInThread() || wagon == null || seat == null) return false;
        if (reopen(world, actor) || leave(world, actor)) return true;
        if (!actor.isValid() || actor.getStore() != world.getEntityStore().getStore()) return false;
        var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !actor.equals(player.getReference())) return false;
        if (!stop(world, pos, wagon, player)) request(world, actor, pos, wagon, seat);
        return true;
    }

    private static void request(World world, Ref<EntityStore> actor, long pos, @Nullable Wagon expected,
                                @Nullable RailSeat seat) {
        // Entity components and the page are changed after interaction command buffers have flushed.
        world.execute(() -> {
            if (!actor.isValid() || actor.getStore() != world.getEntityStore().getStore()) return;
            var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
            if (player == null) return;
            var rail = at(world, pos);
            if ((rail == null ? null : rail.car) != expected || !boardSeat(world, actor, pos, seat)) {
                message(player, "seatBusy");
            }
        });
    }

    public static boolean riding(World world, Ref<EntityStore> actor) {
        return world.isInThread() && of(world).people.containsKey(actor);
    }

    public static boolean leave(World world, Ref<EntityStore> actor) {
        if (!world.isInThread()) return false;
        var ride = of(world).people.get(actor);
        if (ride == null) return false;
        ride.leaving = true;
        return true;
    }

    private static boolean cab(Wagon car) {
        for (var seat : RailSeat.in(car)) if (seat.cab()) return true;
        return false;
    }

    private static boolean hasCab(Train train) {
        for (var car : train.cars()) if (cab(car.wagon())) return true;
        return false;
    }

    /** The front car holds the station clock for every car. */
    private static boolean boarding(Train train) {
        var lead = train.head().wagon();
        if (lead.phase != 0) return false;
        if (lead.parked) return true;
        return train.head().rail().kind() == Rail.STOP && (lead.dwell > 0
            || lead.schedule != null && (lead.schedule.remaining() >= 0 || !lead.status.isEmpty()));
    }

    /** A driver claims one unscheduled train. Scheduled cabs are additional passenger places. */
    public static boolean board(World world, Ref<EntityStore> actor, int x, int y, int z) {
        return boardSeat(world, actor, pack(x, y, z), null);
    }

    /** A direct hit claims precisely that chair. A click on the rail can choose the first free place. */
    @SuppressWarnings("deprecation") // Guard mount creation while the entity store is iterating.
    public static boolean boardSeat(World world, Ref<EntityStore> actor, long pos, @Nullable RailSeat selected) {
        if (!world.isInThread() || !RailRide.available(world, actor) || actor.getStore().isProcessing()
            || riding(world, actor)) return false;
        var store = actor.getStore();
        var transform = store.getComponent(actor, TransformComponent.getComponentType());
        var player = store.getComponent(actor, PlayerRef.getComponentType());
        int x = x(pos), y = y(pos), z = z(pos);
        if (transform == null || player == null || !actor.equals(player.getReference())
            || selected == null && transform.getPosition().distanceSquared(x + .5, y + .5, z + .5) > 36) {
            return false;
        }
        var seats = of(world);
        var rail = at(world, pos);
        if (rail == null) {
            if (selected != null) return false;
            var seat = RailSeat.stationary(world, pos);
            if (seat == null || seats.stationary.containsKey(pos)
                || !RailSpace.clear(world, offset(pos, Direction.UP), null, actor)) return false;
            var ride = RailRide.attach(world, actor, pos, null, seat, false, seat.at(world, pos, null));
            if (ride == null) return false;
            seats.people.put(actor, ride);
            seats.stationary.put(pos, ride);
            Blocks.setState(world, x, y, z, RailSeat.OCCUPIED);
            message(player, "seated");
            return true;
        }
        Train train = Train.find(world, pos, rail);
        if (train == null || !boarding(train)) return false;
        var lead = train.head().wagon();
        var car = rail.car;
        if (car == null || car.spacer) return false;
        var frame = car.body == null ? WagonPose.physical(world, pos, car) : WagonPose.loadedBody(world, pos, car);
        if (frame == null) return false;
        boolean scheduled = lead.schedule != null;
        boolean driverAvailable = lead.parked && !scheduled && !driven(train);
        var options = RailSeat.in(car);
        for (boolean wantCab : new boolean[]{true, false}) {
            for (var seat : options) {
                if (selected != null && (!selected.id().equals(seat.id()) || selected.part() != seat.part())) continue;
                if (seat.cab() != wantCab || seat.cab() && !scheduled && !driverAvailable
                    || seats.taken(car, seat.part())) continue;
                var pose = seat.on(car, frame);
                if (transform.getPosition().distanceSquared(pose.center()) > 36) continue;
                var part = seat.part() == null ? RailSeat.fitting(car.fitting) : seat.part();
                if (!RailSpace.fits(train, pos, car, part, true, actor)) continue;
                boolean driver = seat.cab() && !scheduled;
                var ride = RailRide.attach(world, actor, pos, car, seat, driver, pose);
                if (ride == null) return false;
                seats.people.put(actor, ride);
                seats.cars.computeIfAbsent(car, ignored -> new ArrayList<>()).add(ride);
                RailPlatforms.boarded(world, car, seat.part());
                if (driver) {
                    manual(train, true);
                    ride.open(world);
                    message(player, "driving");
                } else {
                    if (lead.parked && (scheduled || !hasCab(train))) {
                        train.brake(false);
                    }
                    message(player, "seated");
                }
                return true;
            }
        }
        return false;
    }

    static boolean inspect(World world, long pos, @Nullable Wagon car, List<String> lines) {
        var seats = of(world);
        if (car == null) {
            var seat = RailSeat.stationary(world, pos);
            if (seat == null) return false;
            lines.add(seats.stationary.containsKey(pos) ? "Occupied" : "F to sit · Crouch to leave");
            if (seat.cab()) lines.add("Use Train Controls on a parked wagon to drive it");
            return true;
        }
        var options = RailSeat.in(car);
        if (options.isEmpty()) return false;
        int occupied = seats.riders(car).size();
        lines.add("Seats · " + occupied + " of " + options.size() + " occupied");
        var train = Train.find(world, pos, at(world, pos));
        var driver = train == null ? null : driver(train);
        var cruise = train == null ? null : cruise(train);
        if (driver != null) {
            lines.add("Driver aboard · " + Format.number(driver.speed) + " blocks/s");
            lines.add("Esc to look around · F to restore controls");
        } else if (cruise != null) {
            int request = cruise.speed * cruise.seat.driveSign(cruise.cab);
            lines.add("Driverless · " + (request > 0 ? "Ahead" : "Reverse")
                + (Math.abs(request) == 2 ? " · Fast" : " · Cruise"));
            lines.add("F to brake · Use the cab again when parked");
        } else if (cab(car) && train != null && train.head().wagon().schedule == null) {
            lines.add(car.parked ? "F to drive · Brake before Exit to park" : "F to park before driving");
        } else {
            lines.add("F empty-handed to board while parked or at a stop");
        }
        if (car.fitting != null && occupied == 0) lines.add("Park and crouch-F empty-handed to remove the seat");
        return true;
    }
}
