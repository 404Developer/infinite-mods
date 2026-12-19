package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** One loaded pulley and the devices facing its shaft, rebuilt from the block trackers each tick. */
final class ElevatorRoute {
    final long pulley;
    final Elevator lift;
    private final World world;
    private final List<Long> contacts = new ArrayList<>();
    private final List<Long> gates = new ArrayList<>();
    private final List<Long> indicators = new ArrayList<>();
    private long cabin = ElevatorStop.NONE;
    private ElevatorDeck deck;
    private final List<ElevatorRoute> helpers = new ArrayList<>();
    private ElevatorRoute assisting;
    private boolean missingPulley;
    private boolean roofCable;
    private boolean multiple;
    private boolean changed;

    ElevatorRoute(World world, long pulley, Elevator lift) {
        this.world = world;
        this.pulley = pulley;
        this.lift = lift;
        lift.primary = ElevatorStop.NONE;
        if (lift.locked != 0) lift.detached = false;
    }

    void add(long pos, String name) {
        switch (name) {
            case CONTROLS -> {
                multiple |= cabin != ElevatorStop.NONE;
                cabin = pos;
            }
            case CONTACT -> contacts.add(pos);
            case GATE -> gates.add(pos);
            case INDICATOR -> indicators.add(pos);
            default -> {}
        }
    }

    private void acceptCalls() {
        var levels = new TreeSet<Integer>();
        for (long pos : contacts) {
            levels.add(BlockPos.y(pos));
        }
        lift.floors = levels.stream().mapToInt(Integer::intValue).toArray();
        lift.names.clear();
        lift.codes.clear();
        for (long pos : contacts) {
            ElevatorStop stop = ElevatorStop.at(world, pos);
            if (stop == null) {
                continue;
            }
            // Contacts arrive in packed-position order. Multiple call buttons on one landing have one label.
            if (!stop.name.isEmpty()) lift.names.putIfAbsent(BlockPos.y(pos), stop.name);
            if (!stop.code.isEmpty()) lift.codes.putIfAbsent(BlockPos.y(pos), stop.code);
            boolean high = SignalInputs.level(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) > 0;
            if (high != stop.high) {
                stop.high = high;
                dirty(world, pos);
                if (high) {
                    changed |= lift.call(BlockPos.y(pos));
                }
            }
        }
    }

    private void lights() {
        for (long pos : contacts) {
            int floor = BlockPos.y(pos);
            boolean here = lift.docked(floor);
            String light = lift.requests.contains(floor) ? floor > lift.height() ? "Up" : "Down" : Blocks.DEFAULT_STATE;
            showState(world, pos, here ? "On" : light);
        }
        for (long pos : indicators) {
            int floor = BlockPos.y(pos) - 1;
            boolean up = lift.requests.isEmpty() ? lift.height() > floor : lift.requests.getFirst() > lift.height();
            String light = !lift.connected || lift.number(floor) == 0 ? Blocks.DEFAULT_STATE
                : lift.docked(floor) ? "On" : up ? "Up" : "Down";
            showState(world, pos, light);
        }
    }

    private boolean opens(long pos) {
        int y = BlockPos.y(pos);
        if (!lift.docked(y)) {
            if (!lift.docked(y - 1) || !GATE.equals(id(world, BlockPos.offset(pos, 0, -1, 0)))) return false;
            y--;
        }
        // A floor can have multiple call buttons. Default buttons don't override an explicit choice.
        for (long at : contacts) {
            if (BlockPos.y(at) != y) continue;
            ElevatorStop stop = ElevatorStop.at(world, at);
            if (stop != null && stop.doors != ElevatorStop.Doors.ALL) return stop.doors.opens(pulley, pos);
        }
        return true;
    }

    /** Never close through a person standing in the doorway. */
    private boolean doors(boolean departing) {
        boolean clear = true;
        for (long pos : gates) {
            // A cabin gate can have changed cells on this very step.
            if (!GATE.equals(id(world, pos))) continue;
            boolean open = !departing && opens(pos);
            if (open == "Open".equals(state(world, pos))) {
                continue;
            }
            if (!open && BlockMotion.occupied(world, pos)) {
                clear = false;
                continue;
            }
            if (showState(world, pos, open ? "Open" : Blocks.DEFAULT_STATE)) {
                sound(world, pos, "SFX_Kinetic_Elevator_Gate");
                lift.closing = Elevator.DOOR_TIME;
            } else {
                clear = false;
            }
        }
        return clear;
    }

    /** Resolve the footprint before looking for devices at a wider landing. */
    int findCabin() {
        if (!multiple && cabin != ElevatorStop.NONE) deck = ElevatorDeck.find(world, pulley, cabin);
        return deck == null ? 2 : deck.floor().radius() + 1;
    }

    /** A roof anchor requires a matching pulley. A spare pulley directly above a clear
     * floor column can also follow the main cable without taking over the shaft. */
    void linkPulleys(Map<Long, ElevatorRoute> shafts) {
        if (deck == null) return;
        var columns = deck.floor().columns();
        for (int bit = columns.nextSetBit(0); bit >= 0; bit = columns.nextSetBit(bit + 1)) {
            if (bit == 4) continue;
            long socket = BlockPos.offset(CabinCells.floor(cabin, bit), 0, 3, 0);
            boolean anchored = ElevatorDeck.ANCHOR.equals(id(world, socket));
            var other = shafts.get(CabinCells.floor(pulley, bit));
            if (other == null || other.lift.detached || other.cabin != ElevatorStop.NONE || other.lift.locked != 0 || other.assisting != null) {
                if (anchored) {
                    missingPulley = true;
                    if (other != null && other.assisting != null) other.assisting.missingPulley = true;
                }
                continue;
            }
            if (!anchored && !clearColumn(other.pulley, BlockPos.y(cabin) + 1)) continue;
            other.roofCable = anchored;
            other.assisting = this;
            other.lift.primary = pulley;
            other.lift.connected = false;
            helpers.add(other);
        }
    }

    boolean reaches(Direction toward, int distance, boolean gate) {
        if (assisting != null || lift.detached) return false;
        if (distance <= 2) return true;
        if (deck == null) return false;
        int x = -toward.dx, z = -toward.dz;
        if (deck.contains(x * distance, z * distance))
            return gate && !deck.contains(x * (distance + 1), z * (distance + 1));
        return deck.contains(x * (distance - 1), z * (distance - 1));
    }

    void tick(ElevatorView view, Passengers passengers) {
        if (assisting != null) return;
        if (lift.detached && lift.locked == 0) {
            lift.connected = false;
            lift.cableHeight = Double.NaN;
            stop("Released · F on the pulley to reassemble");
            return;
        }
        lift.connected = deck != null;
        if (deck != null) {
            int actual = BlockPos.y(cabin) * Elevator.STEPS + ElevatorDeck.height(state(world, cabin));
            if (actual != lift.step) {
                passengers.detach(pulley);
                lift.phase = 0;
                lift.step = actual;
                lift.velocity = 0;
                changed = true;
            }
        }
        acceptCalls();
        if (deck == null) {
            lift.cableHeight = Double.NaN;
            stop(multiple ? "Fit only one cabin panel per shaft" : "Fit cabin controls directly below the pulley");
            doors(false);
        } else {
            boolean clear = cableClear();
            var expected = lift.locked == 0 ? deck.floor() : CabinFloor.locked(lift.locked, lift.extension);
            boolean complete = deck.floor().equals(expected);
            if (missingPulley) {
                stop("Fit a pulley at the same height above each extra roof anchor");
                doors(false);
            } else if (!clear || !complete) {
                stop(clear ? "Restore the missing floor panels or reset with a crouching wrench" : "Clear the cable above the cabin");
                doors(false);
            } else {
                dispatch(deck, passengers);
            }
            if (lift.locked != 0 && complete) {
                passengers.follow(pulley, lift.height(), false);
            }
            long center = BlockPos.pack(BlockPos.x(cabin), ElevatorDeck.cell(lift.step), BlockPos.z(cabin));
            var visible = deck.floor().intersect(expected);
            view.show(new ElevatorDeck(world, pulley, center, visible, deck.joined()), lift, clear);
            for (var other : helpers) {
                other.lift.status = "Auxiliary pulley · " + lift.status;
                if (clear) view.cable(world, other.pulley, other.lift, lift.height() + (other.roofCable ? 2 : 0));
                else other.lift.cableHeight = Double.NaN;
            }
        }
        lights();
        if (changed) {
            dirty(world, pulley);
        }
    }

    private boolean clearColumn(long top, int first) {
        for (int h = first; h < BlockPos.y(top); h++) {
            if (!air(world, BlockPos.x(top), h, BlockPos.z(top))) return false;
        }
        return true;
    }

    private boolean cableClear() {
        for (var other : helpers) {
            if (other.roofCable && !clearColumn(other.pulley, BlockPos.y(cabin) + 4)) return false;
        }
        int x = BlockPos.x(pulley), z = BlockPos.z(pulley);
        for (int y = BlockPos.y(cabin) + 1; y < BlockPos.y(pulley); y++) {
            if (y == BlockPos.y(cabin) + 3 && ElevatorDeck.ANCHOR.equals(id(world, BlockPos.pack(x, y, z)))) {
                continue;
            }
            if (!air(world, x, y, z)) {
                return false;
            }
        }
        return true;
    }

    /** A missing landing may be in an unloaded adjoining chunk. Keep its request until it is known. */
    private boolean loaded(int floor) {
        int x = BlockPos.x(pulley), z = BlockPos.z(pulley);
        int range = deck == null ? 2 : deck.floor().radius() + 1;
        for (var d : Direction.ALL) {
            if (d.dy != 0) continue;
            for (int distance = 1; distance <= range; distance++) {
                if (reaches(d, distance, false)
                        && Blocks.section(world, x - d.dx * distance, floor, z - d.dz * distance) == null) return false;
            }
        }
        return true;
    }

    private void stop(String reason) {
        lift.velocity = 0;
        lift.status = reason;
    }

    private void dispatch(ElevatorDeck deck, Passengers passengers) {
        int x = BlockPos.x(pulley), y = BlockPos.y(pulley), z = BlockPos.z(pulley);
        double dt = 1.0 / Math.max(1, world.getTps());
        boolean brake = lift.brake || SignalInputs.level(world, x, y, z) > 0;
        double rpm = Math.abs(KineticNetworks.of(world).speed(x, y, z));
        for (var other : helpers) {
            int bx = BlockPos.x(other.pulley), bz = BlockPos.z(other.pulley);
            if (other.lift.brake || SignalInputs.level(world, bx, y, bz) > 0) {
                doors(false);
                stop("Auxiliary pulley braked");
                return;
            }
            double speed = Math.abs(KineticNetworks.of(world).speed(bx, y, bz));
            // A passive cable follows the main winch. A driven one still sets a speed limit.
            if (Double.isFinite(speed) && speed > 0)
                rpm = Math.min(rpm, Math.min(speed, 12.8 * other.lift.speedLimit()));
        }
        while (!lift.requests.isEmpty() && lift.destination() == 0) {
            int floor = lift.requests.getFirst();
            if (floor <= y - 3 && floor >= y - com.hytaleinfinite.kinetic.KineticSettings.current().elevatorRange() && !loaded(floor)) {
                stop("Waiting for the landing to load");
                return;
            }
            lift.requests.removeFirst();
            changed = true;
        }
        if (lift.requests.isEmpty() && lift.locked != 0 && lift.stops() > 0) {
            int nearest = Arrays.stream(lift.floors).boxed()
                .min(java.util.Comparator.comparingDouble(f -> Math.abs(f - lift.height()))).orElseThrow();
            lift.requests.add(nearest);
            changed = true;
        }
        if (lift.dwell > 0) {
            lift.dwell = Math.max(0, lift.dwell - dt);
            changed = true;
        }
        if (brake || lift.requests.isEmpty() || lift.dwell > 0 || !Double.isFinite(rpm) || rpm == 0) {
            doors(false);
            stop(brake ? (lift.brake ? "Emergency brake · use pulley to release" : "Signal brake")
                : lift.stops() == 0 ? "Fit call contacts one block above the floor panels"
                : lift.dwell > 0 ? "Boarding" : rpm == 0 ? "Connect a turning shaft"
                : lift.floor() == 0 ? "Call to a landing" : "At floor " + lift.floor());
            return;
        }
        int target = lift.requests.getFirst();
        boolean departing = lift.locked == 0 && !lift.here(target);
        if (!loaded(target) || departing && !loaded(ElevatorDeck.cell(lift.step) + 1)) {
            doors(false);
            stop("Waiting for the landing to load");
            return;
        }
        if (rpm * dt > 12.8 && CabinWorkshop.equipped(deck)) rpm = 12.8 / dt;
        var move = lift.plan(target, rpm, dt);
        int direction = target > lift.height() ? 1 : -1;
        boolean moving = !lift.here(target);
        if (moving && (departing || lift.velocity == 0 || move.step() == lift.step)) {
            // A moving support is checked in its commit below. At rest or between
            // support changes, check the next boundary before the first visible motion.
            int preview = move.step() != lift.step || lift.step == target * Elevator.STEPS
                ? move.step() : lift.step + direction;
            String jam = deck.advance(lift.step, preview, move.feet(), false);
            if (jam == null && departing) {
                jam = passengers.prepare(deck, lift.height(), move.feet(), false);
            }
            if (jam != null) {
                if (departing) {
                    doors(false);
                }
                stop(jam);
                return;
            }
        }
        if (!doors(true)) {
            lift.closing = Elevator.DOOR_TIME;
            stop("Clear the landing gate");
            return;
        }
        if (lift.closing > 0 && !gates.isEmpty()) {
            lift.closing -= dt;
            stop("Closing gates");
            return;
        }
        if (moving) {
            String jam = passengers.prepare(deck, lift.height(), move.feet(), true);
            if (jam == null && (move.step() != lift.step || lift.bonded < 0)) {
                jam = deck.advance(lift.step, move.step(), move.feet(), true);
            }
            if (jam != null) {
                stop(jam);
                return;
            }
            passengers.landed();
            lift.accept(move);
            lift.descending = direction < 0;
            lift.locked = deck.mask();
            lift.status = direction > 0 ? "Ascending" : "Descending";
            changed = true;
        }
        if (lift.here(target)) {
            lift.requests.removeFirst();
            lift.dwell = Elevator.DWELL;
            lift.unlock();
            lift.selected = -1;
            stop("Arrived at floor " + lift.floor());
            passengers.follow(pulley, lift.height(), true);
            doors(false);
            sound(world, BlockPos.offset(cabin, 0, target - BlockPos.y(cabin), 0), "SFX_Kinetic_Elevator_Arrive");
            changed = true;
        }
    }
}
