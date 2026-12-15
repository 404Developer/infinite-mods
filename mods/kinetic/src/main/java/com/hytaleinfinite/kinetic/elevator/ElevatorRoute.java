package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
    private boolean multiple;
    private boolean changed;

    ElevatorRoute(World world, long pulley, Elevator lift) {
        this.world = world;
        this.pulley = pulley;
        this.lift = lift;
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
        for (long pos : contacts) {
            ElevatorStop stop = ElevatorStop.at(world, pos);
            if (stop == null) {
                continue;
            }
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
            boolean here = docked(floor);
            String light = lift.requests.contains(floor) ? floor > lift.height() ? "Up" : "Down" : Blocks.DEFAULT_STATE;
            showState(world, pos, here ? "On" : light);
        }
        for (long pos : indicators) {
            int floor = BlockPos.y(pos) - 1;
            boolean up = lift.requests.isEmpty() ? lift.height() > floor : lift.requests.getFirst() > lift.height();
            String light = !lift.connected || lift.number(floor) == 0 ? Blocks.DEFAULT_STATE
                : docked(floor) ? "On" : up ? "Up" : "Down";
            showState(world, pos, light);
        }
    }

    private boolean docked(int y) {
        return lift.here(y) && lift.number(y) > 0 && lift.locked == 0;
    }

    /** Never close through a person standing in the doorway. */
    private boolean doors(boolean departing) {
        boolean clear = true;
        for (long pos : gates) {
            boolean open = !departing && docked(BlockPos.y(pos));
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

    void tick(ElevatorView view) {
        ElevatorDeck deck = null;
        if (!multiple && cabin != ElevatorStop.NONE) {
            deck = ElevatorDeck.find(world, pulley, cabin);
        }
        lift.connected = deck != null;
        if (deck != null) {
            int actual = BlockPos.y(cabin) * 4 + ElevatorDeck.height(state(world, cabin));
            if (actual != lift.quarter) {
                lift.phase = 0;
                lift.quarter = actual;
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
            if (!clear || lift.locked != 0 && deck.mask() != lift.locked) {
                stop(clear ? "Restore the missing floor panels or reset with a crouching wrench" : "Clear the cable above the cabin");
                doors(false);
            } else {
                dispatch(deck);
            }
            long center = BlockPos.pack(BlockPos.x(cabin), ElevatorDeck.cell(lift.quarter), BlockPos.z(cabin));
            int visible = lift.locked == 0 ? deck.mask() : deck.mask() & lift.locked;
            view.show(new ElevatorDeck(world, pulley, center, visible), lift, clear);
        }
        lights();
        if (changed) {
            dirty(world, pulley);
        }
    }

    private boolean cableClear() {
        int x = BlockPos.x(pulley), z = BlockPos.z(pulley);
        for (int y = BlockPos.y(cabin) + 1; y < BlockPos.y(pulley); y++) {
            if (!air(world, x, y, z)) {
                return false;
            }
        }
        return true;
    }

    /** A missing landing may be in an unloaded adjoining chunk. Keep its request until it is known. */
    private boolean loaded(int floor) {
        int x = BlockPos.x(pulley), z = BlockPos.z(pulley);
        for (int d : new int[]{-2, -1, 1, 2}) {
            if (Blocks.section(world, x + d, floor, z) == null || Blocks.section(world, x, floor, z + d) == null) {
                return false;
            }
        }
        return true;
    }

    private void stop(String reason) {
        lift.velocity = 0;
        lift.status = reason;
    }

    private void dispatch(ElevatorDeck deck) {
        int x = BlockPos.x(pulley), y = BlockPos.y(pulley), z = BlockPos.z(pulley);
        double dt = 1.0 / Math.max(1, world.getTps());
        boolean brake = lift.brake || SignalInputs.level(world, x, y, z) > 0;
        float rpm = KineticNetworks.of(world).speed(x, y, z);
        while (!lift.requests.isEmpty() && lift.destination() == 0) {
            int floor = lift.requests.getFirst();
            if (floor <= y - 3 && floor >= y - Elevator.RANGE && !loaded(floor)) {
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
        if (brake || lift.requests.isEmpty() || lift.dwell > 0 || !Float.isFinite(rpm) || rpm == 0) {
            doors(false);
            stop(brake ? (lift.brake ? "Emergency brake · use pulley to release" : "Signal brake")
                : lift.stops() == 0 ? "Fit call contacts one block above the floor panels"
                : lift.dwell > 0 ? "Boarding" : rpm == 0 ? "Connect a turning shaft"
                : lift.floor() == 0 ? "Call to a landing" : "At floor " + lift.floor());
            return;
        }
        int target = lift.requests.getFirst();
        boolean departing = lift.locked == 0 && !lift.here(target);
        if (!loaded(target) || departing && !loaded(ElevatorDeck.cell(lift.quarter) + 1)) {
            doors(false);
            stop("Waiting for the landing to load");
            return;
        }
        if (departing) {
            // Keep a safe way out when a passenger straddles the threshold or the shaft is blocked.
            int direction = target > lift.height() ? 1 : -1;
            String jam = deck.advance(lift.quarter, lift.quarter + direction, false);
            if (jam != null) {
                doors(false);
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
        if (!lift.here(target)) {
            double diff = target - lift.height();
            double speed = lift.nextSpeed(rpm, dt, Math.abs(diff));
            double delta = Math.copySign(Math.min(Math.min(.25, speed * dt), Math.abs(diff)), diff);
            double phase = lift.phase + delta;
            int direction = delta > 0 ? 1 : -1;
            int next = lift.quarter;
            // Round the actual supporting surface to the nearest quarter. Keep the picture continuous.
            boolean advance = phase * direction >= .125;
            if ((advance || !departing && lift.velocity == 0) && lift.quarter != target * 4) {
                String jam = deck.advance(lift.quarter, lift.quarter + direction, advance);
                if (jam != null) {
                    if (jam.equals(Passengers.WAITING)) {
                        lift.status = jam;
                    } else {
                        stop(jam);
                    }
                    return;
                }
                if (advance) {
                    next += direction;
                    phase -= direction * .25;
                }
            }
            lift.quarter = next;
            lift.phase = Math.abs(phase) < 1e-8 ? 0 : phase;
            lift.velocity = speed;
            lift.descending = direction < 0;
            lift.locked = deck.mask();
            lift.status = direction > 0 ? "Ascending" : "Descending";
            changed = true;
        }
        if (lift.here(target)) {
            lift.requests.removeFirst();
            lift.dwell = Elevator.DWELL;
            lift.locked = 0;
            lift.selected = -1;
            stop("Arrived at floor " + lift.floor());
            doors(false);
            sound(world, BlockPos.offset(cabin, 0, target - BlockPos.y(cabin), 0), "SFX_Kinetic_Elevator_Arrive");
            changed = true;
        }
    }
}
