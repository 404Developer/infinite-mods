package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import com.hytaleinfinite.kinetic.glue.MovingUse;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** Per-world passenger seats and control stands. A manual train always saves with its brake on. */
public final class RailRiders implements Resource<EntityStore> {
    private static ResourceType<EntityStore, RailRiders> type;
    private final SeatVisitors.Departures departures = new SeatVisitors.Departures();
    final CabKeys keys = new CabKeys();
    final RailTransfer transfer = new RailTransfer();
    final Trackside trackside = new Trackside();
    final TrainImpact.Cooldown impacts = new TrainImpact.Cooldown();
    @Nullable RailRide riding(Ref<EntityStore> actor) { return people.get(actor); }

    private final Map<Ref<EntityStore>, RailRide> people = new HashMap<>();
    private final Map<Wagon, List<RailRide>> cars = new IdentityHashMap<>();
    private final Map<Long, RailRide> stationary = new HashMap<>();
    private final Map<Wagon, Fitting> fittings = new IdentityHashMap<>();
    private final Map<Wagon, Cruise> running = new IdentityHashMap<>();
    private final Set<Wagon> manualBraking = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<Wagon, Map<WagonBody.Part, Long>> horns = new IdentityHashMap<>();
    static final int HORN = 3;

    /** Keep the requested direction relative to the physical switch, even when the train changes ends. */
    private record Cruise(Wagon car, RailSeat board, long coupling, int length, int setting,
                          @Nullable RailSchedule schedule) {
        int power() { return setting * board.driveSign(car); }

        int indicated(Wagon wagon, RailSeat panel) {
            if (wagon == car && panel.part() == board.part()) return setting;
            return power() * panel.driveSign(wagon);
        }

        boolean valid(Train train, Map<Wagon, Cruise> commands) {
            if (train.cars().size() != length || train.head().wagon().schedule != schedule
                || car.index < 0 || car.index >= length || train.cars().get(car.index).wagon() != car
                || Math.abs(car.link) != coupling || !installed(car, board)) return false;
            for (var rail : train.cars()) {
                var wagon = rail.wagon();
                if (!wagon.manual || wagon.parked || commands.get(wagon) != this) return false;
            }
            return true;
        }
    }

    private static final class Fitting {
        final BlockProp prop = new BlockProp();
        boolean seen;
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(RailRiders.class, RailRiders::new);
        plugin.getEntityStoreRegistry().registerSystem(new SeatVisitors());
        CabKeys.setup(plugin);
        BlockMotion.registerSeats(new CarriedSeats());
    }

    @Override
    public RailRiders clone() { return new RailRiders(); }

    private static final class CarriedSeats implements BlockMotion.Seats {
        @Override @Nullable public Map<Long, Ref<EntityStore>> riders(World world, Set<Long> selected) {
            var fixed = of(world).stationary;
            if (fixed.isEmpty()) return Map.of();
            var result = new HashMap<Long, Ref<EntityStore>>();
            for (var ride : fixed.values()) {
                if (!selected.contains(ride.pos)) continue;
                if (ride.leaving || !ride.valid() || !ride.seat.equals(RailSeat.stationary(world, ride.pos))) return null;
                result.put(ride.pos, ride.rider);
            }
            return result;
        }

        @Override public void land(World world, Map<Long, Long> seats) {
            var fixed = of(world).stationary;
            var moved = new HashMap<Long, RailRide>();
            seats.forEach((from, to) -> moved.put(to, fixed.remove(from)));
            moved.forEach((to, ride) -> {
                if (ride == null) return;
                fixed.put(to, ride);
                ride.follow(to, ride.seat.at(world, to, null));
            });
        }
    }

    static RailRiders of(World world) {
        return world.getEntityStore().getStore().getResource(type);
    }

    /** Empty and upholstered seat items, excluding hidden pivots and train controls. */
    public static boolean passengerSeat(String id) {
        return id != null && RailSeat.CHAIRS.contains(id);
    }

    static boolean isSeat(String id) {
        return RailSeat.CAB.equals(id) || passengerSeat(id);
    }

    static boolean coachSeat(String id) {
        return RailSeat.CAB.equals(id) || isChair(id);
    }

    static boolean isChair(String id) {
        if (passengerSeat(id)) return true;
        if (id == null || !id.startsWith("Furniture_") || !(id.endsWith("_Chair") || id.endsWith("_Stool"))) return false;
        var type = BlockType.getAssetMap().getAsset(id);
        return WagonFurniture.accepts(type) && type.getSeats() != null && type.getSeats().getRaw().length == 1;
    }

    /** Passengers seated at one fixed chair or aboard the car directly over this track. */
    @Nullable
    public static List<String> seatedNames(World world, long pos) {
        var registry = of(world);
        var rail = at(world, pos);
        List<RailRide> seats;
        if (rail == null) {
            var seat = RailSeat.stationary(world, pos);
            if (seat == null || !isChair(seat.id())) return null;
            var ride = registry.stationary.get(pos);
            seats = ride == null ? List.of() : List.of(ride);
        } else seats = rail.occupied() ? registry.riders(rail.car) : List.of();
        if (seats.isEmpty()) return List.of();
        var names = new ArrayList<String>();
        for (var ride : seats) {
            if (!ride.rider.isValid()) continue;
            var player = ride.rider.getStore().getComponent(ride.rider, PlayerRef.getComponentType());
            if (player != null && player.isValid()) names.add(player.getUsername());
            else if (SeatVisitors.creature(ride.rider)) names.add(SeatVisitors.name(ride.rider));
        }
        return names;
    }

    static int seated(Train train) {
        var registry = of(train.world());
        int count = 0;
        for (var car : train.cars()) count += registry.riders(car.wagon()).size();
        return count;
    }

    static int seatedPlayers(Train train) {
        var registry = of(train.world());
        int count = 0;
        for (var car : train.cars()) {
            for (var ride : registry.riders(car.wagon())) {
                if (!ride.rider.isValid()) continue;
                var player = ride.rider.getStore().getComponent(ride.rider, PlayerRef.getComponentType());
                if (player != null && player.isValid()) count++;
            }
        }
        return count;
    }

    static boolean playersAboard(Train train) {
        var registry = of(train.world());
        for (var car : train.cars()) {
            for (var ride : registry.riders(car.wagon())) if (!SeatVisitors.creature(ride.rider)) return true;
        }
        return false;
    }

    static boolean occupied(World world, Wagon wagon) {
        return of(world).cars.containsKey(wagon);
    }

    static boolean occupant(World world, Wagon wagon, Ref<EntityStore> actor) {
        var ride = of(world).people.get(actor);
        return ride != null && ride.wagon == wagon;
    }

    void take(Train train, List<RailRide> seats) {
        for (var car : train.cars()) {
            var leaving = cars.remove(car.wagon());
            if (leaving == null) continue;
            for (var ride : leaving) {
                people.remove(ride.rider);
                seats.add(ride);
            }
        }
    }

    List<RailRide> riders(Wagon wagon) {
        return cars.getOrDefault(wagon, List.of());
    }

    private boolean taken(Wagon wagon, @Nullable WagonBody.Part part) {
        for (var ride : riders(wagon)) if (ride.seat.part() == part) return true;
        return false;
    }

    static boolean seatTaken(World world, Wagon wagon, @Nullable WagonBody.Part part) {
        return of(world).taken(wagon, part);
    }

    static String visual(World world, Wagon wagon, WagonBody.Part part) {
        return of(world).visual(world, wagon, part, part.id());
    }

    private String visual(World world, Wagon wagon, @Nullable WagonBody.Part part, String id) {
        if (!RailSeat.CAB.equals(id)) return taken(wagon, part) ? RailSeat.occupied(id) : id;
        String state = switchState(wagon, part, world.getTick());
        if (state == null) return id;
        var block = BlockType.getAssetMap().getAsset(id);
        var variant = block == null ? null : block.getBlockForState(state);
        return variant == null ? id : variant.getId();
    }

    /** Each panel indicates the order from its own end of the carriage. */
    @Nullable
    private String switchState(Wagon wagon, @Nullable WagonBody.Part part, long now) {
        var pulses = horns.get(wagon);
        if (pulses != null && now < pulses.getOrDefault(part, 0L)) return "Horn";
        if (wagon.parked) return "Brake";
        var cruise = running.get(wagon);
        // The tick validates the installed part once for the whole train, even on a large deck.
        if (cruise == null || !wagon.manual || cruise.board.part() != null && cruise.car.body == null) return null;
        return cruise.indicated(wagon, new RailSeat(RailSeat.CAB, part)) > 0 ? "Ahead" : "Reverse";
    }

    /** The input handler discards duplicate events. Each separate press restarts its button animation. */
    private void horn(Wagon wagon, RailSeat board, long now, int ticks) {
        horns.computeIfAbsent(wagon, ignored -> new IdentityHashMap<>())
            .put(board.part(), now + Math.max(1, ticks / 4));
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
        } else if (wagon.fitting != null || RailSeat.bare(wagon)) {
            parts.add(RailSeat.ridingPosition(wagon));
        }
        for (var ride : of(world).riders(wagon)) {
            var part = ride.seat.part();
            if (part != null) parts.add(RailSpace.above(part));
            else if (!parts.isEmpty()) parts.add(RailSpace.above(parts.getFirst()));
        }
        return new WagonBody(forward, parts, new int[0], 0);
    }

    static boolean intersects(World world, long pos, Wagon wagon, LongSet cells) {
        return WagonClearance.intersects(world, pos, wagon, cells);
    }

    static boolean driven(Train train) {
        var registry = of(train.world());
        var lead = train.head().wagon();
        return registry.running.containsKey(lead)
            || lead.parked && lead.phase > 0 && registry.manualBraking.contains(lead);
    }

    /** Active keyboard throttle, from 1 through 18. The panel's latching controls return zero. */
    public static int throttle(World world, int x, int y, int z) {
        var rail = at(world, pack(x, y, z));
        return rail == null || rail.car == null ? 0 : of(world).keys.throttle(rail.car);
    }

    static int speed(Train train, int fallback) {
        var request = of(train.world()).running.get(train.head().wagon());
        // A change of ends waits for the centre. A change of speed applies on the next step.
        return request == null ? fallback : Math.abs(request.setting);
    }

    /** A single order belongs to all the cars, including reserved gaps. No player reference is retained. */
    private void set(Train train, @Nullable Cruise cruise) {
        var lead = train.head().wagon();
        // An interrupted manual trip stays manual while rolling to a stop. Finish any turnout
        // already entered and allow the operator to change their mind before the centre.
        var previous = running.get(lead);
        if (cruise != null || lead.phase == 0) {
            manualBraking.remove(lead);
        } else if (lead.schedule != null && previous != null && previous.valid(train, running)) {
            manualBraking.add(lead);
        }
        for (var car : train.cars()) {
            var wagon = car.wagon();
            wagon.manual = cruise != null;
            if (cruise == null) running.remove(wagon);
            else running.put(wagon, cruise);
        }
        train.brake(cruise == null);
    }

    /** Commit direction changes at a rail centre. The ordinary route, clearance and signals still apply. */
    static boolean ready(Train train) {
        var registry = of(train.world());
        var lead = train.head().wagon();
        var request = registry.running.get(lead);
        if (request != null) {
            if (!request.valid(train, registry.running)) {
                registry.set(train, null);
            } else if (request.power() < 0 && lead.phase == 0) {
                train.reverse();
                return false;
            }
        } else {
            for (var car : train.cars()) {
                if (car.wagon().manual) {
                    registry.set(train, null);
                    break;
                }
            }
        }
        return true;
    }

    /** Server automation operates the first panel of the car over this rail. */
    public static boolean operate(World world, int x, int y, int z, int command) {
        if (!world.isInThread()) return false;
        long pos = pack(x, y, z);
        var rail = at(world, pos);
        if (rail == null || rail.car == null) return false;
        for (var board : RailSeat.in(rail.car)) {
            if (board.cab()) return control(world, null, pos, rail.car, board, command);
        }
        return false;
    }

    /** Signed setting at the most recently operated console. A brake or automatic service reads zero. */
    public static int command(World world, int x, int y, int z) {
        if (!world.isInThread()) return 0;
        long pos = pack(x, y, z);
        var rail = at(world, pos);
        if (rail == null || rail.car == null || !rail.car.manual) return 0;
        var registry = of(world);
        var request = registry.running.get(rail.car);
        var train = request == null ? null : Train.find(world, pos, rail);
        return train != null && request.valid(train, registry.running) ? request.setting : 0;
    }

    /** The target interaction has already checked the hit, sight line and cancellable use event. */
    static boolean press(World world, Ref<EntityStore> actor, long pos, Wagon wagon, RailSeat board, int command) {
        if (!world.isInThread() || actor == null || !actor.isValid()
            || actor.getStore() != world.getEntityStore().getStore() || RailRide.interrupted(actor)) return false;
        return control(world, actor, pos, wagon, board, command);
    }

    /** A direct interaction already reached the surface within six blocks. Its centre can be
     * another part of a block away, especially for a raised seat or a panel on a slope. */
    static boolean reachable(Ref<EntityStore> actor, Vector3d center, boolean direct) {
        var store = actor.getStore();
        var eye = BlockHit.eye(store, actor);
        if (eye == null || !eye.isFinite() || !center.isFinite()) return false;
        var model = store.getComponent(actor, ModelComponent.getComponentType());
        if (model != null && model.getModel() != null) {
            eye.y += model.getModel().getEyeHeight(actor, store) - model.getModel().getEyeHeight();
        }
        int reach = RailSeatSight.REACH + (direct ? 1 : 0);
        return eye.distanceSquared(center) <= reach * reach;
    }

    private static boolean control(World world, @Nullable Ref<EntityStore> actor, long pos,
                                   Wagon wagon, RailSeat board, int command) {
        if (command < -2 || command > HORN || wagon == null || wagon.spacer
            || board == null || !board.cab() || !installed(wagon, board)) return false;
        var rail = at(world, pos);
        if (rail == null || rail.car != wagon || wagon.derailed) return false;
        var train = Train.find(world, pos, rail);
        if (train == null || command != HORN && CouplerTakeup.active(train)) return false;
        var frame = board.part() == null ? WagonPose.physical(world, pos, wagon)
            : WagonPose.loadedBody(world, pos, wagon);
        if (frame == null) return false;
        var center = board.on(wagon, frame).center();
        if (!WagonDisplays.loaded(world, center, null)) return false;
        long panel = pack((int) Math.floor(center.x), (int) Math.floor(center.y), (int) Math.floor(center.z));
        PlayerRef player = null;
        if (actor != null) {
            player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
            if (player == null || !player.isValid() || !actor.equals(player.getReference())
                || !reachable(actor, center, true)) return false;
        }
        var registry = of(world);
        if (command == HORN) {
            registry.horn(wagon, board, world.getTick(), world.getTps());
            if (!RailEffects.horn(train)) sound(world, panel, "Whistle");
            return true;
        }
        if (command != 0 && registry.keys.busy(wagon)) return false;
        if (!registry.drive(train, wagon, board, command)) {
            if (player != null) message(player, "scheduleBrake");
            return false;
        }
        if (command == 0) {
            registry.keys.brake(world, actor, train, wagon, board);
            sound(world, panel, "Brake");
        }
        return true;
    }

    void emergency(Train train) {
        set(train, null);
    }

    boolean drive(Train train, Wagon wagon, RailSeat board, int command) {
        if (train.head().wagon().derailed) return false;
        if (command == 0) {
            set(train, null);
            return true;
        }
        var lead = train.head().wagon();
        var previous = running.get(lead);
        if (lead.schedule != null && (previous == null || !previous.valid(train, running))) {
            if (!lead.parked || lead.phase != 0 && !manualBraking.contains(lead)) return false;
            // Keep the itinerary and station progress. Discard the path from the old starting point.
            lead.schedule.plan = null;
            lead.schedule.retry = 0;
        }
        set(train, new Cruise(wagon, board, Math.abs(wagon.link), train.cars().size(), command, lead.schedule));
        return true;
    }

    /** Follow the displayed chair within a step. The position index only changes when the real blocks land. */
    public static boolean seated(World world, long pos) {
        var ride = of(world).stationary.get(pos);
        return ride != null && ride.valid() && !ride.leaving;
    }

    public static void carried(World world, String id, long pos, Vector3d center, double yaw) {
        if (id == null || !id.contains(RailSeat.SEAT)) return;
        var ride = of(world).stationary.get(pos);
        if (ride == null || !ride.valid() || ride.leaving) return;
        var rest = ride.seat.at(world, pos, null);
        ride.movingAt = world.getTick();
        ride.follow(pos, new RailSeat.Pose(new Vector3d(center), (float) (rest.yaw() + yaw), 0));
    }

    static void begin(World world) {
        var registry = of(world);
        for (var fitting : registry.fittings.values()) fitting.seen = false;
        var iterator = registry.people.values().iterator();
        while (iterator.hasNext()) {
            var ride = iterator.next();
            ride.seen = false;
            if (!ride.dismounting(world)) {
                if (ride.wagon != null) continue;
                if (ride.seat.equals(RailSeat.stationary(world, ride.pos))
                        && RailSpace.clear(world, offset(ride.pos, Direction.UP), null, ride.rider)) {
                    if (ride.movingAt >= world.getTick() - 1) ride.seen = true;
                    else ride.follow(ride.pos, ride.seat.at(world, ride.pos, null));
                    continue;
                }
            }
            iterator.remove();
            registry.release(world, ride);
        }
        registry.departures.expire(world);
        registry.keys.tick();
    }

    static boolean installed(Wagon wagon, RailSeat seat) {
        if (seat.part() == null) return wagon.body == null && seat.installed(wagon);
        return wagon.body != null && wagon.body.standing == 0
            && seat.id().equals(seat.part().id()) && seat.installed(wagon);
    }

    static void retain(World world, Wagon wagon) {
        var view = of(world).fittings.get(wagon);
        if (view != null) view.seen = true;
    }

    static void observe(World world, long pos, Wagon wagon) {
        var registry = of(world);
        SeatVisitors.check(world, pos, wagon);
        var riders = registry.riders(wagon);
        boolean fitted = wagon.fitting != null && isSeat(wagon.fitting.getItemId());
        if (!fitted && riders.isEmpty()) return;
        var pose = wagon.body == null ? WagonPose.physical(world, pos, wagon) : WagonPose.loadedBody(world, pos, wagon);
        if (pose == null) return;
        for (var ride : riders) {
            if (ride.valid() && installed(wagon, ride.seat)) {
                var chair = ride.seat.on(wagon, pose);
                if (WagonDisplays.loaded(world, chair.center(), null)) ride.follow(pos, chair);
            }
        }
        if (!fitted || wagon.fromGate && GateTransit.views(world).hidden(wagon)) return;
        String id = wagon.fitting.getItemId();
        var view = registry.fittings.computeIfAbsent(wagon, ignored -> new Fitting());
        view.seen = WagonDisplays.showFitting(world, view.prop,
            registry.visual(world, wagon, null, id), pose);
        if (view.seen) RailSeatTargets.attach(world, wagon, null, view.prop);
    }

    static void finish(World world) {
        var registry = of(world);
        // Stale commands cannot survive unloading. The saved manual flag resolves to a parked brake.
        registry.running.keySet().removeIf(car -> !car.manual || car.lastTick != world.getTick());
        registry.manualBraking.removeIf(car -> !car.parked || car.phase == 0 || car.lastTick != world.getTick());
        registry.horns.values().removeIf(pulses -> {
            pulses.values().removeIf(until -> world.getTick() >= until);
            return pulses.isEmpty();
        });
        registry.fittings.values().removeIf(view -> {
            if (view.seen) return false;
            view.prop.remove(world);
            return true;
        });
        registry.people.values().removeIf(ride -> {
            if (ride.seen) return false;
            registry.release(world, ride);
            return true;
        });
    }

    private void release(World world, RailRide ride) {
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
        }
        departures.remember(world, ride.rider);
        ride.release(world, true);
    }

    /** Empty hand takes the fitting back. Only a parked, unoccupied car can change its fitting. */
    public static boolean fitting(World world, int x, int y, int z, ItemContainer hand, short slot) {
        if (!world.isInThread() || hand == null || slot < 0 || slot >= hand.getCapacity()) return false;
        long pos = pack(x, y, z);
        var train = RailDispatch.editable(world, pos);
        if (train == null || CouplerTakeup.active(train)) return false;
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
            of(world).horns.remove(car);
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

    static boolean useCar(World world, Ref<EntityStore> actor, PlayerRef player, long pos, Rail rail,
                          ItemContainer hand, short slot, @Nullable ItemStack held, boolean crouching) {
        boolean empty = ItemStack.isEmpty(held);
        if (empty && leave(world, actor)) return true;
        var wagon = rail.car;
        if (wagon == null || wagon.spacer) return false;
        if (empty ? crouching && wagon.fitting != null : isSeat(held.getItemId())) {
            boolean panel = RailSeat.CAB.equals((empty ? wagon.fitting : held).getItemId());
            boolean changed = fitting(world, x(pos), y(pos), z(pos), hand, slot);
            if (!changed) message(player, "fitBusy");
            else if (panel) message(player, empty ? "controlsOff" : "controlsOn");
            else message(player, empty ? "fitOff" : "fitOn");
            return true;
        }
        if (!empty && SeatVisitors.ROPE.equals(held.getItemId()) && wagon.fitting != null && isChair(wagon.fitting.getItemId())) {
            request(world, actor, pos, wagon, null);
            return true;
        }
        if (!empty || crouching) return false;
        if (wagon.manual || wagon.parked && wagon.phase != 0) {
            // The ordinary track brake is also reachable from the platform. Repeated Use while
            // settling to the centre must not release it or let an interrupted service depart.
            var train = Train.find(world, pos, rail);
            if (train == null || !wagon.manual && !hasCab(train)) return false;
            if (wagon.manual) {
                of(world).set(train, null);
                sound(world, pos, "Brake");
            }
            message(player, "standBrake");
            return true;
        }
        // A click on the rail under a console can resume automatic service. Chairs next to the
        // console are still directly usable, without releasing the brake on a manually driven car.
        // The assembler keeps its empty-hand launch action. Elsewhere an empty, parked cart can be ridden.
        if (RailSeat.bare(wagon) && rail.kind() == Rail.ASSEMBLER) return false;
        var options = RailSeat.places(wagon);
        if (options.isEmpty()) return false;
        for (var seat : options) if (seat.cab()) return false;
        var train = Train.find(world, pos, rail);
        if (train == null || !railBoarding(train)) return false;
        // A direct hit chooses a passenger. The track under a full animal car still operates its brake.
        if (of(world).riders(wagon).size() == options.size() && !playersAboard(train)) return false;
        request(world, actor, pos, wagon, null);
        return true;
    }

    public static boolean useSeat(World world, Ref<EntityStore> actor, long pos) {
        var seat = RailSeat.stationary(world, pos);
        if (seat == null) return false;
        if (seat.cab()) {
            var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
            if (player != null) message(player, "controlsOffTrain");
        } else if (!leave(world, actor)) {
            request(world, actor, pos, null, null);
        }
        return true;
    }

    private static void message(PlayerRef player, String key) {
        player.sendMessage(Message.translation("kinetic.rail." + key));
    }

    static boolean requestSeat(World world, Ref<EntityStore> actor, long pos, Wagon wagon, RailSeat seat) {
        if (!world.isInThread() || actor == null || wagon == null || seat == null || !isChair(seat.id())
            || !installed(wagon, seat) || !actor.isValid() || actor.getStore() != world.getEntityStore().getStore()
            || RailRide.interrupted(actor)) return false;
        var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !player.isValid() || !actor.equals(player.getReference())) return false;
        if (!leave(world, actor)) request(world, actor, pos, wagon, seat);
        return true;
    }

    private static void request(World world, Ref<EntityStore> actor, long pos, @Nullable Wagon expected,
                                @Nullable RailSeat seat) {
        boolean rope = SeatVisitors.rope(actor);
        var chair = expected == null ? MovingUse.chair(world, pos) : null;
        var fitting = expected == null ? null : expected.fitting;
        long coupling = expected == null ? 0 : Math.abs(expected.link);
        // Mount after the interaction buffer flushes. A rail joint can pass underneath the
        // selected chair in that time, leaving the old rail empty or occupied by another car.
        world.execute(() -> {
            if (!actor.isValid() || actor.getStore() != world.getEntityStore().getStore()) return;
            var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
            if (player == null || !player.isValid() || !actor.equals(player.getReference())) return;
            long current = pos;
            var rail = at(world, current);
            if (expected != null && (rail == null || rail.car != expected)) {
                current = expected.displayPos;
                rail = at(world, current);
            }
            if (chair != null) {
                var currentChair = MovingUse.chair(world, current);
                if (currentChair == null || !chair.ref().equals(currentChair.ref())) {
                    message(player, "seatBusy");
                    return;
                }
            }
            boolean same = expected == null ? rail == null : rail != null && rail.car == expected
                && expected.fitting == fitting && Math.abs(expected.link) == coupling;
            if (same && of(world).letOff(world, actor, current, expected, seat)) {
                message(player, "letOff");
            } else if (rope) {
                boolean led = same && SeatVisitors.rope(actor) && guide(world, actor, current, expected, seat);
                message(player, led ? "led" : "leadBusy");
            } else if (!same || !boardSeat(world, actor, current, seat)) message(player, "seatBusy");
        });
    }

    private static boolean guide(World world, Ref<EntityStore> actor, long pos, @Nullable Wagon wagon,
                                 @Nullable RailSeat selected) {
        if (riding(world, actor)) return false;
        var seat = selected;
        if (wagon == null) seat = RailSeat.stationary(world, pos);
        else {
            if (wagon.phase != 0 || wagon.drive.speed() > 0) return false;
            if (seat == null && wagon.fitting != null) seat = new RailSeat(wagon.fitting.getItemId(), null);
            if (seat == null || !installed(wagon, seat)) return false;
        }
        if (seat == null || !isChair(seat.id())) return false;
        var pose = seat.at(world, pos, wagon);
        if (!reachable(actor, pose.center(), selected != null)) return false;
        var passenger = SeatVisitors.nearest(world, pose, pos);
        return passenger != null && boardSeat(world, passenger, pos, wagon == null ? null : seat, false, true);
    }

    private boolean letOff(World world, Ref<EntityStore> actor, long pos, @Nullable Wagon wagon,
                           @Nullable RailSeat seat) {
        RailRide passenger;
        if (wagon == null) passenger = stationary.get(pos);
        else {
            if (wagon.phase != 0 || riders(wagon).isEmpty()) return false;
            var train = Train.find(world, pos, at(world, pos));
            if (train == null || train.head().wagon().phase != 0 || train.head().wagon().drive.speed() > 0) return false;
            passenger = null;
            for (var ride : riders(wagon)) {
                if (seat == null ? wagon.fitting == null : !ride.seat.equals(seat)) continue;
                passenger = ride;
                break;
            }
        }
        return passenger != null && SeatVisitors.creature(passenger.rider)
            && reachable(actor, passenger.pose.center(), seat != null) && leave(world, passenger.rider);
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

    public static boolean conducting(World world, Ref<EntityStore> actor) {
        var ride = of(world).people.get(actor);
        if (ride == null || ride.leaving || ride.wagon == null || ride.seat.part() == null
            || ride.wagon.spacer || ride.wagon.body == null || ride.wagon.body.standing != 0
            || !SeatVisitors.creature(actor) || !ride.valid()) return false;
        for (var part : ride.wagon.body.crewPositions()) if (ride.seat.part() == part) return true;
        return false;
    }

    static boolean conductor(Train train) {
        var registry = of(train.world());
        for (var car : train.cars()) {
            var wagon = car.wagon();
            if (wagon.spacer || wagon.body == null || wagon.body.standing != 0) continue;
            for (var part : wagon.body.crewPositions()) {
                if (wagon.workshop != null && wagon.workshop.burner(part) != null) return true;
                for (var ride : registry.riders(wagon)) {
                    if (ride.seat.part() == part && !ride.leaving && SeatVisitors.creature(ride.rider) && ride.valid()) return true;
                }
            }
        }
        return false;
    }

    static boolean hasCab(Train train) {
        for (var car : train.cars()) if (cab(car.wagon())) return true;
        return false;
    }

    /** Bare track keeps its running brake. A direct chair hit can board at any phase. */
    private static boolean railBoarding(Train train) {
        var lead = train.head().wagon();
        if (lead.phase != 0) return false;
        if (lead.parked || RailDispatch.NO_CREW.equals(lead.status)) return true;
        return train.head().rail().kind() == Rail.STOP && (lead.dwell > 0
            || lead.schedule != null && (lead.schedule.remaining() >= 0 || !lead.status.isEmpty()));
    }

    /** Take the first available passenger chair. Control stands never count as seats. */
    public static boolean board(World world, Ref<EntityStore> actor, int x, int y, int z) {
        return boardSeat(world, actor, pack(x, y, z), null);
    }

    /** A direct hit claims precisely that chair. A click on the rail can choose the first free place. */
    @SuppressWarnings("deprecation") // Guard mount creation while the entity store is iterating.
    public static boolean boardSeat(World world, Ref<EntityStore> actor, long pos, @Nullable RailSeat selected) {
        return boardSeat(world, actor, pos, selected, false);
    }

    static boolean boardSeat(World world, Ref<EntityStore> actor, long pos, @Nullable RailSeat selected, boolean returning) {
        return boardSeat(world, actor, pos, selected, returning, false);
    }

    private static boolean boardSeat(World world, Ref<EntityStore> actor, long pos, @Nullable RailSeat selected,
                                     boolean returning, boolean guided) {
        if (!world.isInThread() || actor == null || selected != null && !isChair(selected.id())
            || !RailRide.available(world, actor) || actor.getStore().isProcessing() || riding(world, actor)) return false;
        var store = actor.getStore();
        var player = store.getComponent(actor, PlayerRef.getComponentType());
        int x = x(pos), y = y(pos), z = z(pos);
        var seats = of(world);
        if (player == null) {
            if (!SeatVisitors.creature(actor) || seats.departures.recent(actor)) return false;
        } else if (!player.isValid() || !actor.equals(player.getReference())) return false;
        var rail = at(world, pos);
        if (rail == null) {
            if (selected != null) return false;
            var seat = RailSeat.stationary(world, pos);
            if (seat == null || !isChair(seat.id()) || seats.stationary.containsKey(pos)
                || !RailSpace.clear(world, offset(pos, Direction.UP), null, actor)) return false;
            var pose = seat.at(world, pos, null);
            var chair = MovingUse.chair(world, pos);
            if (chair != null) {
                var center = chair.center();
                long head = pack((int) Math.floor(center.x), (int) Math.floor(center.y) + 1, (int) Math.floor(center.z));
                if (!RailSpace.clear(world, head, null, actor)) return false;
                pose = new RailSeat.Pose(center, (float) (pose.yaw() + chair.yaw()), 0);
            }
            if (player == null ? !guided && !SeatVisitors.touches(actor, pose, false)
                    : !reachable(actor, pose.center(), chair != null)) return false;
            var ride = RailRide.attach(world, actor, pos, null, seat, pose);
            if (ride == null) return false;
            seats.people.put(actor, ride);
            seats.stationary.put(pos, ride);
            Blocks.setState(world, x, y, z, RailSeat.OCCUPIED);
            if (player != null) message(player, "seated");
            return true;
        }
        Train train = Train.find(world, pos, rail);
        if (train == null || CouplerTakeup.active(train) || GateTransit.arriving(train) != returning
                || !returning && player == null && !railBoarding(train)) return false;
        var lead = train.head().wagon();
        var car = rail.car;
        if (car == null || car.derailed || car.spacer || car.body != null && car.body.standing != 0) return false;
        if (selected != null && !installed(car, selected)) return false;
        var frame = car.body == null ? WagonPose.physical(world, pos, car) : WagonPose.loadedBody(world, pos, car);
        if (frame == null) return false;
        if (player == null && RailSeat.bare(car)) return false;
        var options = selected == null ? RailSeat.places(car) : List.of(selected);
        for (var seat : options) {
            if (!isChair(seat.id()) || seats.taken(car, seat.part())) continue;
            var pose = seat.on(car, frame);
            if (player == null ? !guided && !SeatVisitors.touches(actor, pose, seat.part() == null)
                    : !reachable(actor, pose.center(), selected != null)) continue;
            var part = seat.part() == null ? RailSeat.ridingPosition(car) : seat.part();
            if (!RailSpace.fits(train, pos, car, part, true, actor)) continue;
            var ride = RailRide.attach(world, actor, pos, car, seat, pose);
            if (ride == null) return false;
            seats.people.put(actor, ride);
            seats.cars.computeIfAbsent(car, ignored -> new ArrayList<>()).add(ride);
            RailPlatforms.boarded(world, car, seat.part());
            if (player != null && lead.parked && lead.phase == 0 && !hasCab(train)) train.brake(false);
            if (player != null) message(player, "seated");
            return true;
        }
        return false;
    }

    static boolean inspect(World world, long pos, @Nullable Wagon car, List<String> lines) {
        var seats = of(world);
        if (car == null) {
            var seat = RailSeat.stationary(world, pos);
            if (seat == null) return false;
            if (seat.cab()) lines.add("Fit to a parked wagon or glue to a carriage");
            else lines.add(seats.stationary.containsKey(pos) ? "Occupied" : "F to sit · Crouch to leave");
            return true;
        }
        if (RailSeat.bare(car)) {
            if (occupied(world, car)) lines.add("Cart occupied · Crouch to leave");
            else if (car.parked && at(world, pos).kind() != Rail.ASSEMBLER) lines.add("F empty-handed to ride the cart");
            else return false;
            return true;
        }
        var options = RailSeat.in(car);
        if (options.isEmpty()) return false;
        int occupied = seats.riders(car).size();
        int chairs = 0;
        RailSeat panel = null;
        for (var seat : options) {
            if (isChair(seat.id())) chairs++;
            else if (panel == null) panel = seat;
        }
        if (chairs > 0) {
            lines.add("Seats · " + occupied + " of " + chairs + " occupied");
            if (chairs > occupied) lines.add("F on a free chair to board, even while moving");
        }
        if (panel != null) {
            var train = Train.find(world, pos, at(world, pos));
            var cruise = seats.running.get(car);
            if (train == null) {
                lines.add("Waiting for the whole train to load");
            } else if (cruise != null && cruise.valid(train, seats.running)) {
                lines.add("Controls · " + (cruise.indicated(car, panel) > 0 ? "Ahead" : "Reverse")
                    + (Math.abs(cruise.setting) == 2 ? " · Fast" : " · Cruise"));
                if (cruise.power() < 0) lines.add("Changing ends at the next rail centre");
                if (cruise.schedule != null) lines.add("Timetable paused");
            } else if (car.parked) {
                lines.add(car.phase == 0 ? "Brake set · F on rail to resume service" : "Braking to the next centre");
            } else if (train.head().wagon().schedule != null) {
                lines.add("Timetable running · Brake before taking control");
            }
            lines.add("F on red to reverse · Gold to brake · Green to go ahead");
            lines.add("Crouch for fast travel · White sounds the horn");
        }
        if (car.fitting != null && occupied == 0) lines.add("Park and crouch-F on the rail empty-handed to remove");
        return true;
    }
}
