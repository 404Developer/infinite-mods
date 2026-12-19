package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** World-thread train orders. The same service and section rules apply after a reload. */
public final class RailDispatch {
    public static final String TIMETABLE = "Kinetic_Rail_Timetable";
    private static final String NAME_PAGE = TIMETABLE + "_Stop";

    private RailDispatch() {}

    static void setup(JavaPlugin plugin) {
        for (var track : TRACKS) SignalInputs.register(track.get(SIGNAL));
        Inspector.register(RailDispatch::inspect);
        BlockScreen.register(TIMETABLE, (player, world, pos) -> TimetablePage.open(player, world, pos, false));
        BlockScreen.register(NAME_PAGE, (player, world, pos) -> TimetablePage.open(player, world, pos, true));
    }

    static boolean open(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i pos,
                        @Nullable ItemStack held, boolean crouching) {
        if (ItemStack.isEmpty(held) || !TIMETABLE.equals(held.getItemId())) return false;
        Rail rail = at(world, RailPost.target(world, pack(pos.x, pos.y, pos.z)));
        if (rail == null) return false;
        boolean naming = rail.kind() == STOP && (crouching || !rail.occupied());
        if (!BlockScreen.open(naming ? NAME_PAGE : TIMETABLE, entity, entities.getStore(), world, pos)) {
            PlayerRef player = entities.getComponent(entity, PlayerRef.getComponentType());
            if (player != null) player.sendMessage(Message.translation("kinetic.rail.timetableHelp"));
        }
        return true;
    }

    static boolean aboard(Train train) {
        for (var car : train.cars()) {
            if (!car.wagon().spacer && RailRiders.occupied(train.world(), car.wagon())) return true;
        }
        return false;
    }

    @Nullable
    static Train editable(World world, long pos) {
        return editable(world, pos, false);
    }

    /** Schedule edits leave the train assembled and all passengers in place. */
    @Nullable
    static Train editable(World world, long pos, boolean allowCreatures) {
        Rail rail = at(world, pos);
        if (rail == null || !rail.parked() || rail.car.spacer) return null;
        Train train = Train.find(world, pos, rail);
        if (train == null) return null;
        for (var car : train.cars()) {
            Wagon wagon = car.wagon();
            if (!wagon.spacer && (!wagon.parked || wagon.phase != 0 || wagon.manual)) return null;
        }
        return (allowCreatures ? RailRiders.playersAboard(train) : aboard(train)) ? null : train;
    }

    public static boolean name(World world, long pos, String label) {
        if (!world.isInThread()) return false;
        Rail rail = at(world, pos);
        String name = RailSchedule.clean(label);
        if (rail == null || rail.kind() != STOP || name.isEmpty() || rail.gate()
            || rail.occupied() && editable(world, pos) == null) return false;
        rail.name = name;
        changed(world, pos, rail);
        return true;
    }

    public static boolean renameTrain(World world, long pos, String label) {
        if (!world.isInThread() || label == null || label.length() > 64) return false;
        String name = RailSchedule.trainName(label);
        if (name.isEmpty() && !label.isBlank()) return false;
        Train train = editable(world, pos, true);
        if (train == null) return false;
        for (var car : train.cars()) car.wagon().trainName = name;
        train.save();
        return true;
    }

    /** Keep a clean route template at a stop. Each departing service owns its own progress. */
    public static boolean automatic(World world, long pos, @Nullable RailSchedule sheet) {
        if (!world.isInThread() || sheet != null && sheet.next() == null) return false;
        Rail stop = at(world, pos);
        if (stop == null || stop.kind() != STOP || stop.occupied() && editable(world, pos) == null) return false;
        stop.automatic = sheet == null ? null : sheet.startingAt(0);
        changed(world, pos, stop);
        return true;
    }

    static void assign(Train train) {
        var head = train.head();
        var car = head.wagon();
        var station = head.rail();
        if (station.automatic == null || car.issued || car.dwell != Wagon.ARRIVING || RailRiders.driven(train)) return;
        // An express passes other platforms without accepting their schedules. An explicit
        // call can hand the train to a different service, even if it was already scheduled.
        if (car.schedule != null) {
            var call = car.schedule.next();
            if (call == null || !RailMail.matches(train, head.pos(), station, call)) return;
        }
        car.issued = true;
        car.schedule = station.automatic.startingAt(0);
        car.retry = 0;
        train.save();
    }

    /** Install a fresh copy on the head. A null order restores numbered-line service. */
    public static boolean program(World world, long pos, @Nullable RailSchedule schedule) {
        return program(world, pos, schedule, 0);
    }

    static boolean program(World world, long pos, @Nullable RailSchedule schedule, int row) {
        if (!world.isInThread() || schedule != null && schedule.next() == null) return false;
        Train train = editable(world, pos, true);
        if (train == null) return false;
        Wagon head = train.head().wagon();
        head.schedule = schedule == null ? null : schedule.startingAt(row);
        head.issued = schedule != null;
        head.dwell = Wagon.ARRIVING;
        head.retry = 0;
        for (var car : train.cars()) {
            if (car.wagon() != head) car.wagon().schedule = null;
        }
        train.brake(true);
        return true;
    }

    @Nullable
    public static RailSchedule order(World world, long pos) {
        Rail rail = at(world, pos);
        Train train = rail == null || rail.car == null || rail.car.spacer ? null : Train.find(world, pos, rail);
        return train == null ? null : train.head().wagon().schedule;
    }

    static String aspect(World world, long pos, Rail rail) {
        return RailSections.lamp(world, pos, rail).state;
    }

    @Nullable
    static String blocked(Train train, RailSections.Aspect aspect) {
        return switch (aspect) {
            case CLEAR, APPROACH -> null;
            case HELD -> RailRiders.driven(train) ? "Red · Wrench the signal to release it" : "Red · Manual hold on signal";
            default -> aspect.description;
        };
    }

    /** A powered platform always holds a train. A pulse order also remembers seeing that power. */
    static void pulse(Train train) {
        Wagon lead = train.head().wagon();
        var order = lead.schedule;
        if (order == null || order.remaining >= 0 || lead.dwell == Wagon.SERVED) return;
        var call = order.next();
        if (call != null && lead.dwell != Wagon.ARRIVING && call.timed()) {
            // Power can hold the train in place, but a competing timeout is already running.
            order.elapse();
            train.head().save(train.world());
        }
        if (call != null && call.pulse() && call.matches(train.head().rail().name)) {
            if (lead.dwell == Wagon.ARRIVING && call.postal() && !RailMail.matches(train, train.head().pos(), train.head().rail(), call))
                return;
            if (call.checks().isEmpty()) order.remaining = call.waitTicks(train.world().getTps());
            else if (order.pulsed) return;
            else order.pulsed = true;
            lead.retry = 0;
            train.save();
        }
    }

    static final String NO_CREW = "Conductor needed · Place a Burner or seat a creature behind Train Controls";

    /** Null gives permission to leave. Empty text holds the train during ordinary platform dwell. */
    @Nullable
    static String service(Train train) {
        Wagon lead = train.head().wagon();
        RailSchedule order = lead.schedule;
        var call = order.next();
        if (call == null) return "Invalid timetable · Park and replace the route";
        if (order.requiresConductor() && !RailRiders.conductor(train)) return NO_CREW;
        var rail = train.head().rail();
        // Keep an accepted stop during the timer even after its outbox has been emptied.
        if (rail.kind() == STOP && lead.dwell != Wagon.SERVED && (lead.dwell == Wagon.ARRIVING
                ? RailMail.matches(train, train.head().pos(), rail, call) : call.matches(rail.name))) {
            boolean arriving = lead.dwell == Wagon.ARRIVING;
            if (arriving) {
                if (RailMail.awaitingOutbox(train, call)) return "Waiting for the outgoing Postbox to load";
                order.arrive(train.world().getTick(), train.world().getTps());
                RailMail.exchange(train, call.mail(), call.action() == RailSchedule.Action.FETCH);
                lead.dwell = 0;
                for (var car : train.cars()) car.wagon().boost = 0;
                train.save();
                lead.effects.song.arrive(train);
            } else if (RailMail.due(train, order.remaining == 0)) {
                RailMail.exchange(train, call.mail(), call.action() == RailSchedule.Action.FETCH);
            }
            // An active socket must finish on platform time. At low speed there can be
            // several world ticks between attempts to take the first movement step.
            boolean docking = RailWait.cargo(call.checks()) && TrainWorkshop.platform(train, order);
            if (order.remaining < 0) {
                if (!arriving && call.timed()) {
                    order.elapse();
                    train.head().save(train.world());
                }
                if (lead.retry > 0) {
                    lead.retry--;
                    return lead.status;
                }
                String waiting = order.taskDone() || order.pulsed && call.action() == RailSchedule.Action.SIGNAL
                    ? null : exchange(train, call.action());
                if (RailWait.ready(train, order, call.checks(), waiting == null)) waiting = null;
                else if (waiting == null) {
                    waiting = call.checks().size() == 1 ? "Waiting · " + call.checks().getFirst().label()
                        : "Waiting for departure conditions · " + call.checks().size() + " checks";
                }
                if (waiting != null) {
                    if (order.stepsChanged) train.head().save(train.world());
                    lead.retry = order.retryChecks;
                    return waiting;
                }
                order.starts = null;
                order.remaining = call.waitTicks(train.world().getTps());
                train.save();
            }
            if (order.remaining > 0) {
                order.remaining--;
                train.head().save(train.world());
                return "";
            }
            if (docking) return "";
            lead.dwell = Wagon.SERVED;
            lead.retry = 0;
            if (!order.advance()) {
                lead.dwell = Wagon.ARRIVING;
                train.brake(true);
                return "Timetable complete · F to repeat";
            }
            order.depart(train.world().getTick());
            // Consecutive tasks can unload and then take on another cargo at the same platform.
            if (order.visits().size() > 1 && RailMail.matches(train, train.head().pos(), rail, order.next())) {
                lead.dwell = Wagon.ARRIVING;
                train.save();
                return "";
            }
            train.save();
        }
        return GateTransit.crossing(train) ? null : navigate(train, order);
    }

    @Nullable
    private static String exchange(Train train, RailSchedule.Action action) {
        if (action == RailSchedule.Action.VISIT || action == RailSchedule.Action.FETCH
                || action == RailSchedule.Action.DELIVER) return null;
        if (action == RailSchedule.Action.SIGNAL) return "Waiting for a pulse at the stop";
        boolean unload = action == RailSchedule.Action.UNLOAD;
        int laden = RailService.transfer(train, unload);
        if (unload) return laden != 0 ? "Output blocked · Make room beside or below the stop" : null;
        if (action == RailSchedule.Action.FILL) {
            return laden == train.count() ? null : "Waiting for cargo in every car";
        }
        return laden != 0 ? null : Train.NO_SUPPLY;
    }

    /** Choose the nearer reachable platform once, then retain that path across the intervening turns. */
    @Nullable
    private static String navigate(Train train, RailSchedule order) {
        World world = train.world();
        var head = train.head();
        var front = head.wagon().out;
        String station = order.next().station();
        if (order.plan != null) {
            long next = RailGrade.step(world, head.pos(), front);
            Direction to = order.plan.exit(next, front.opposite());
            Rail track = at(world, next);
            if (track != null && to != null && order.plan.gauge() == head.rail().gauge()
                && RailGrade.joins(world, head.pos(), front, next)
                && order.plan.reaches(train, order.next())) {
                TrackPath path = TrackPath.at(world, next);
                if (track.junction() && path.allows(track, front.opposite(), to)) return null;
                if (to == path.exit(track, front.opposite(), true)
                    || to == path.exit(track, front.opposite(), false) && !high(world, next)) return null;
            }
            order.plan = null;
        }
        var last = train.last();
        // A long train may already have its rear frame centred on the next platform.
        // A path search starts one joint beyond it and would miss that zero-distance call.
        if (last.pos() != head.pos() && RailMail.matches(train, last.pos(), last.rail(), order.next())) {
            order.retry = 0;
            train.reverse();
            return "";
        }
        String missing = switch (order.next().action()) {
            case FETCH -> "Waiting for outgoing mail at " + station;
            case DELIVER -> "Waiting for a matching postbox at " + station;
            default -> "No loaded route to " + station + " · Check the track and points";
        };
        if (world.getTick() < order.retry) return missing;
        var forward = TrackPath.plan(train, head.pos(), front, order.next());
        var back = TrackPath.plan(train, last.pos(), last.wagon().in, order.next());
        var ahead = forward.plan();
        var behind = back.plan();
        if (ahead == null && behind == null) {
            if (order.next().postal() && !forward.loading() && !back.loading()) {
                // An empty mail leg has no dwell or wait conditions. Advance at most one row per tick.
                head.wagon().dwell = Wagon.ARRIVING;
                head.wagon().retry = 0;
                if (!order.advance()) {
                    train.brake(true);
                    return "Timetable complete · F to repeat";
                }
                if (order.index() == 0 && order.next().postal()) order.retry = world.getTick() + 15;
                train.save();
                return "";
            }
            order.retry = world.getTick() + 15;
            return missing;
        }
        if (behind != null && (ahead == null || behind.cost() < ahead.cost())) {
            order.plan = behind;
            train.reverse();
            return "";
        }
        order.plan = ahead;
        return null;
    }

    static void inspect(World world, int x, int y, int z, List<String> lines) {
        long pos = pack(x, y, z);
        Rail rail = at(world, pos);
        if (rail == null) return;
        if (rail.kind() == SIGNAL) {
            var aspect = RailSections.lamp(world, pos, rail);
            var path = TrackPath.at(world, pos);
            lines.add(path.front() + " · " + aspect.description);
            lines.add((rail.oneWay() ? "One-way " : "Two-way ") + (rail.chain() ? "chain" : "block") + " signal"
                + (rail.reportsRed() ? " · red output " + path.right() : ""));
            if (!rail.occupied()) lines.add("Crouch-F cycles modes · Crouch-wrench toggles red output");
            if (rail.mode) {
                lines.add(rail.occupied() ? "Exit the train, then wrench the signal to release the hold"
                    : "Empty hand · F on the signal to release the hold");
                if (high(world, pos)) lines.add("Also switch off power to release this signal");
            } else if (aspect != RailSections.Aspect.POWERED) {
                lines.add("Empty signal · F with an empty hand to hold red");
            }
        }
        if (rail.kind() == STOP) {
            lines.add((rail.name.isEmpty() ? "Unnamed stop" : rail.name) + " · Crouch-F with timetable to edit");
            lines.add("Doors · " + switch (rail.doorSide) {
                case 1 -> "Left";
                case 2 -> "Right";
                case 3 -> "Closed";
                default -> "Both";
            } + " · Crouch-F with a Workshop Door to change");
            if (rail.automatic != null) lines.add("Automatic route · " + rail.automatic.visits().size()
                + " stops · " + rail.automatic.next().station());
        }
        if (!rail.occupied() || rail.car.spacer) return;
        if (!rail.trainName().isEmpty()) lines.add("Train · " + rail.trainName());
        var timetable = order(world, pos);
        if (timetable != null && timetable.next() != null) {
            var call = timetable.next();
            if (!timetable.title().isEmpty()) lines.add("Service · " + timetable.title());
            if (timetable.requiresConductor()) {
                var consist = Train.find(world, pos, rail);
                lines.add(consist != null && RailRiders.conductor(consist) ? "Conductor aboard" : NO_CREW);
            }
            lines.add((timetable.repeat() ? "Loop " : "Trip ") + (timetable.index() + 1) + "/" + timetable.visits().size()
                + " · " + call.station() + " · " + call.action().label + (call.speed() == 100 ? "" : " · " + call.speed() + "%")
                + (timetable.remaining < 0 ? "" : " · " + Math.ceilDiv(timetable.remaining, world.getTps()) + " s"));
        }
        if (rail.parked()) lines.add("F with timetable to edit a route");
    }
}
