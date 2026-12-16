package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.concurrent.ThreadLocalRandom;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** The same slot transactions are used for player actions and factory checks. */
public final class RailOrders {
    public enum Result {
        PLACED, COUPLED, PARKED, RELEASED, RECOVERED, LOADED, COLLECTED, REVERSED, LINE, SWITCH_LINE,
        THROUGH, TURN, AUTO, POWER, ALL, LADEN, LOAD, UNLOAD, WAIT,
        HOLD, CLEAR, CLAMPED, THROUGH_WORKS, FITTED, UNFITTED, BLOCKED_WORKS, UNLINKED,
        SIGNAL_POWERED, SIGNAL_OCCUPIED, SIGNAL_GAP, SIGNAL_RANGE,
        NO_RAIL, NO_WAGON, BUSY, NO_ROOM, NO_HAND, FULL, NO_TRACK, BODY
    }

    private RailOrders() {}

    public static Result use(World world, int x, int y, int z, ItemContainer hand, short slot, boolean crouching) {
        long pos = pack(x, y, z);
        Rail rail = at(world, pos);
        if (rail == null) return Result.NO_RAIL;
        if (hand == null || slot < 0 || slot >= hand.getCapacity()) return Result.NO_HAND;
        ItemStack held = hand.getItemStack(slot);
        boolean empty = ItemStack.isEmpty(held);
        boolean wagon = !empty && CartWorks.frame(held.getItemId());
        int line = !empty && Parcel.TAG.equals(held.getItemId()) ? Parcel.address(held) : 0;

        if (rail.kind() == ASSEMBLER && empty && !crouching && (rail.car == null || rail.car.parked)) {
            if (rail.occupied()) {
                Train train = Train.find(world, pos, rail);
                if (train == null || RailDispatch.aboard(train)) return Result.BUSY;
            }
            return CartWorks.operate(world, pos, rail);
        }
        if (rail.car == null) {
            if (wagon) return place(world, pos, rail, hand, slot, held, crouching);
            if (line > 0 && (rail.kind() == STOP || rail.kind() == SWITCH)) return setLine(world, pos, rail, line);
            if (!empty) return Result.NO_WAGON;
            if (crouching && rail.kind() == STOP) {
                rail.delay = (rail.delay + 1) % DELAYS.length;
                changed(world, pos, rail);
                return Result.WAIT;
            }
            return toggle(world, pos, rail);
        }

        Train train = Train.find(world, pos, rail);
        if (train == null || RailDispatch.aboard(train)) return Result.BUSY;
        Wagon lead = train.head().wagon();
        if (empty && !crouching) {
            if (rail.kind() == SIGNAL && rail.mode && train.head().pos() == pos && lead.phase == 0 && !lead.parked
                && TrackPath.at(world, pos).front() == lead.out) return toggle(world, pos, rail);
            if (rail.kind() == POWERED && train.head().pos() == pos && lead.phase == 0 && !lead.parked
                && !on(world, pos, rail)) return toggle(world, pos, rail);
            train.brake(!lead.parked);
            return lead.parked ? Result.PARKED : Result.RELEASED;
        }
        if (lead.phase != 0) return Result.BUSY;
        if (empty) return collect(train, rail.car, hand, slot);
        if (wagon) return couple(train, hand, slot, held);
        if (line > 0) {
            train.line(line);
            return Result.LINE;
        }
        if (rail.car.cargo != null) return Result.FULL;
        if (!RailService.freight(held)) return Result.NO_HAND;
        int count = Math.min(Wagon.LIMIT, held.getQuantity());
        if (!hand.removeItemStackFromSlot(slot, count).succeeded()) return Result.NO_HAND;
        rail.car.cargo = held.withQuantity(count);
        restart(train);
        return Result.LOADED;
    }

    public static Result wrench(World world, int x, int y, int z, boolean crouching) {
        long pos = pack(x, y, z);
        Rail rail = at(world, pos);
        if (rail == null) return Result.NO_RAIL;
        if (rail.kind() == ASSEMBLER && rail.car == null) return CartWorks.operate(world, pos, rail);
        if (rail.car != null) {
            Train train = Train.find(world, pos, rail);
            if (train == null || rail.car.phase != 0 || RailDispatch.aboard(train)) return Result.BUSY;
            // Empty-hand use on a fitted car boards it. Release the post separately, leaving the brake alone.
            if (!crouching && rail.kind() == SIGNAL && rail.mode) return toggle(world, pos, rail);
            if (crouching && CartWorks.separate(train)) return Result.UNLINKED;
            if (crouching && CartWorks.join(train)) return Result.COUPLED;
            if (crouching) {
                train.line(rail.car.line % LINES + 1);
                return Result.LINE;
            }
            train.reverse();
            return Result.REVERSED;
        }
        if (rail.kind() == STOP || rail.kind() == SWITCH) {
            int first = rail.kind() == STOP ? 1 : 0;
            int next = first + Math.floorMod(rail.line() - first + (crouching ? -1 : 1), LINES + 1 - first);
            return setLine(world, pos, rail, next);
        }
        return toggle(world, pos, rail);
    }

    private static Result setLine(World world, long pos, Rail rail, int line) {
        rail.line = line;
        changed(world, pos, rail);
        return rail.kind() == SWITCH ? Result.SWITCH_LINE : Result.LINE;
    }

    private static Result toggle(World world, long pos, Rail rail) {
        if (rail.kind() < SWITCH || rail.kind() == ASSEMBLER) return Result.NO_WAGON;
        rail.mode = !rail.mode;
        changed(world, pos, rail);
        return switch (rail.kind()) {
            case SWITCH -> rail.mode ? Result.TURN : Result.THROUGH;
            case POWERED -> rail.mode ? Result.POWER : Result.AUTO;
            case DETECTOR -> rail.mode ? Result.LADEN : Result.ALL;
            case SIGNAL -> {
                sound(world, pos, "Switch");
                yield switch (RailSections.lamp(world, pos, rail)) {
                    case HELD -> Result.HOLD;
                    case POWERED -> Result.SIGNAL_POWERED;
                    case STOPPED -> Result.SIGNAL_OCCUPIED;
                    case DISCONNECTED -> Result.SIGNAL_GAP;
                    case UNKNOWN -> Result.SIGNAL_RANGE;
                    case CLEAR, APPROACH -> Result.CLEAR;
                };
            }
            default -> rail.mode ? Result.UNLOAD : Result.LOAD;
        };
    }

    private static Result place(World world, long pos, Rail rail, ItemContainer hand, short slot,
                                ItemStack held, boolean park) {
        park |= rail.kind() == ASSEMBLER;
        if (TrackPath.reserved(world, pos, pos) || RailSections.reserved(world, pos, rail, null)) return Result.BUSY;
        TrackPath path = TrackPath.at(world, pos);
        int line = rail.kind() == STOP ? rail.line() : 1;
        Direction from = rail.kind() == CURVE ? path.right() : path.front().opposite();
        Direction to = TrackPath.route(world, pos, rail, from, line);
        if (to == null) return Result.NO_TRACK;
        if (!TrackPath.connects(world, pos, to) && TrackPath.connects(world, pos, from)) {
            Direction swap = from;
            from = to;
            to = swap;
        }
        if (!hand.removeItemStackFromSlot(slot, 1).succeeded()) return Result.NO_HAND;
        rail.car = chassis(held, from, to, line, park);
        changed(world, pos, rail);
        return park ? Result.PARKED : Result.PLACED;
    }

    private static Wagon chassis(ItemStack item, Direction in, Direction out, int line, boolean park) {
        var car = new Wagon();
        car.frame = item.withQuantity(1);
        car.in = in;
        car.out = out;
        car.line = line;
        car.parked = park;
        return car;
    }

    private static Result couple(Train train, ItemContainer hand, short slot, ItemStack item) {
        Wagon head = train.head().wagon();
        if (train.tail() != null) return Result.FULL;
        if (!head.parked) return Result.BUSY;
        long behind = offset(train.head().pos(), head.in);
        // At the end of the line the only spare track is in front. Let the stop load both
        // cars there, then exchange ends for departure as on any other return journey.
        boolean terminal = train.head().rail().kind() == STOP && endOfLine(train.world(), behind);
        if (terminal) behind = offset(train.head().pos(), head.out);
        Rail rail = at(train.world(), behind);
        if (rail == null || rail.occupied() || TrackPath.reserved(train.world(), behind, behind)) return Result.NO_ROOM;
        Direction out = (terminal ? head.out : head.in).opposite();
        Direction in = TrackPath.route(train.world(), behind, rail, out, head.line);
        if (in == null || !CartWorks.canCouple(train, behind)
            || RailSections.reserved(train.world(), behind, rail, train)) return Result.NO_ROOM;
        if (!hand.removeItemStackFromSlot(slot, 1).succeeded()) return Result.NO_HAND;
        if (terminal) head.reverse();
        rail.car = chassis(item, in, out, head.line, true);
        head.link = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        rail.car.link = -head.link;
        changed(train.world(), behind, rail);
        restart(train);
        sound(train.world(), train.head().pos(), "Couple");
        return Result.COUPLED;
    }

    private static Result collect(Train train, Wagon car, ItemContainer hand, short slot) {
        if (car.cargo == null && (car.body != null || car.fitting != null)) return Result.BODY;
        ItemStack stack = car.cargo == null ? car.frame : car.cargo;
        var added = hand.addItemStackToSlot(slot, stack);
        if (!added.succeeded()) return Result.NO_HAND;
        ItemStack remainder = added.getRemainder();
        if (!ItemStack.isEmpty(remainder) && remainder.getQuantity() >= stack.getQuantity()) return Result.NO_HAND;
        if (car.cargo != null) {
            car.cargo = ItemStack.isEmpty(remainder) ? null : remainder;
            train.brake(true);
            restart(train);
            return Result.COLLECTED;
        }
        Train.Car here = train.head().wagon() == car ? train.head() : train.tail();
        Train.Car other = train.head().wagon() == car ? train.tail() : train.head();
        here.rail().car = null;
        if (other != null) {
            other.wagon().link = 0;
            other.wagon().parked = true;
            if (car.schedule != null) other.wagon().schedule = car.schedule;
        }
        train.save();
        return Result.RECOVERED;
    }

    private static void restart(Train train) {
        Wagon lead = train.head().wagon();
        lead.dwell = Wagon.ARRIVING;
        lead.retry = 0;
        if (lead.schedule != null) lead.schedule.restart();
        train.save();
    }
}
