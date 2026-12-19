package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** The same slot transactions are used for player actions and factory checks. */
public final class RailOrders {
    public enum Result {
        PLACED, COUPLED, PARKED, RELEASED, RECOVERED, LOADED, COLLECTED, REVERSED, CONTROLLER_FLIPPED, LINE, SWITCH_LINE,
        WORKS_BOOST, WORKS_EXCHANGE, WORKS_RELEASE, WORKS_SPEED,
        DOORS_BOTH, DOORS_LEFT, DOORS_RIGHT, DOORS_CLOSED,
        THROUGH, TURN, LEFT, RIGHT, SWITCH_ROOM, FREE_JUNCTION, LEVEL_CROSSING, FIXED_CROSSING, AUTO, POWER, ALL, LADEN, LOAD, UNLOAD, WAIT, FUELED, FUEL_FULL,
        HOLD, CLEAR, BLOCK_POST, CHAIN_POST, ONE_WAY, ONE_WAY_CHAIN, RED_OUTPUT, RED_OFF, SIGNAL_EXIT,
        FILTERED, INCOMPLETE_FILTER, CLAMPED, THROUGH_WORKS, FITTED, UNFITTED, BLOCKED_WORKS, UNLINKED,
        CART_ROTATE, CART_PAUSE, CART_LOCK, PACKED, PACK_SPLIT, PACK_FULL, PACK_INVALID, PACK_DISABLED,
        SIGNAL_POWERED, SIGNAL_OCCUPIED, SIGNAL_GAP, SIGNAL_RANGE,
        DERAILED, RERAILED, BROKEN_TRACK,
        MOVE_CANCEL, MOVE_SELECT, MOVE_RANGE, MOVE_BLOCKED, MOVED,
        NEED_STOP, NO_RAIL, NO_WAGON, BUSY, NO_ROOM, NO_HAND, FULL, NO_TRACK, BODY
    }

    private RailOrders() {}

    /** Rotate only free sockets of an unused crossing. Connected and reserved approaches stay put. */
    public static int alignCrossing(World world, long pos) {
        if (!world.isInThread()) return -1;
        Rail rail = at(world, pos);
        if (rail == null || rail.kind() != CROSSING || rail.layered() || rail.wreck() || rail.occupied()
                || TrackPath.reserved(world, pos, pos) || RailSections.claimed(world, pos, null)) return -1;
        var current = rail.flex();
        int mode = RailAngles.layout(current);
        for (int i = 1; i < 6; i++) {
            int next = (mode + i) % 6;
            var span = RailAngles.crossing(pos, next);
            boolean free = true;
            for (var side : TrackRoute.SIDES) {
                int ports = RailAngles.sockets(span);
                if (RailAngles.turn(ports, side) == RailAngles.turn(RailAngles.sockets(current), side)) continue;
                long target = offset(pos, RailAngles.dx(ports, side), 0, RailAngles.dz(ports, side));
                Rail approach = at(world, target);
                if (!loaded(world, target) || RailGrade.pending(world, pos, side) || TrackPath.connects(world, pos, side)
                    || approach != null && approach.occupied()) {
                    free = false;
                    break;
                }
            }
            if (free && TrackBeds.canCross(world, pos, span) && rail.setFlex(world, pos, span)) return next;
        }
        return -1;
    }

    public static Result use(World world, int x, int y, int z, ItemContainer hand, short slot, boolean crouching) {
        return use(world, x, y, z, hand, slot, crouching, null);
    }

    public static Result use(World world, int x, int y, int z, ItemContainer hand, short slot, boolean crouching,
                             @Nullable PlayerRef builder) {
        long pos = pack(x, y, z);
        Rail rail = at(world, pos);
        if (rail == null) return Result.NO_RAIL;
        if (hand == null || slot < 0 || slot >= hand.getCapacity()) return Result.NO_HAND;
        if (rail.wreck()) return Result.BROKEN_TRACK;
        if (rail.derailed()) return Result.DERAILED;
        if (rail.car != null && rail.car.spacer) return Result.NO_WAGON;
        ItemStack held = hand.getItemStack(slot);
        boolean empty = ItemStack.isEmpty(held);
        if (crouching && !empty && rail.kind() == STOP && TrainDoors.panel(held.getItemId())) {
            rail.doorSide = (rail.doorSide + 1) % 4;
            changed(world, pos, rail);
            return switch (rail.doorSide) {
                case 1 -> Result.DOORS_LEFT;
                case 2 -> Result.DOORS_RIGHT;
                case 3 -> Result.DOORS_CLOSED;
                default -> Result.DOORS_BOTH;
            };
        }
        if (!empty && PackedCart.ID.equals(held.getItemId())) return PackedCart.place(world, pos, rail, hand, slot, held);
        if (!empty && CartWorks.CASING.equals(held.getItemId())) {
            if (rail.kind() != STOP && rail.kind() != ASSEMBLER
                    && (builder == null || !TrackBuilder.marked(world, builder, pos))) return Result.NEED_STOP;
            if (rail.occupied()) return Result.BUSY;
            Result fitted = place(world, pos, rail, hand, slot, held, true);
            if (builder != null && fitted == Result.PARKED) TrackBuilder.rememberBogie(world, builder, pos, rail);
            return fitted;
        }
        boolean wagon = !empty && CartWorks.frame(held.getItemId());
        if (wagon && !CartWorks.matches(held.getItemId(), rail.gauge())) return Result.NO_ROOM;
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
            if (!empty && rail.kind() == DETECTOR) {
                var selection = RailDetector.sample(held);
                if (selection == null) return Result.INCOMPLETE_FILTER;
                rail.detector = selection;
                rail.mode = true;
                rail.passingName = "";
                rail.passingUntil = 0;
                changed(world, pos, rail);
                return Result.FILTERED;
            }
            if (crouching && rail.kind() == ASSEMBLER && !empty && "Kinetic_Paper".equals(held.getItemId()))
                return CartWorks.program(world, pos, rail);
            if (!empty) return Result.NO_WAGON;
            if (crouching && rail.kind() == SIGNAL) {
                if (TrackPath.reserved(world, pos, pos) || RailSections.claimed(world, pos, null)) return Result.BUSY;
                rail.signalMode = (rail.signalMode + 1) & 3;
                changed(world, pos, rail);
                return switch (rail.signalMode) {
                    case 1 -> Result.CHAIN_POST;
                    case 2 -> Result.ONE_WAY;
                    case 3 -> Result.ONE_WAY_CHAIN;
                    default -> Result.BLOCK_POST;
                };
            }
            if (crouching && rail.kind() == CROSSING) {
                if (rail.layered()) return Result.FIXED_CROSSING;
                if (TrackPath.reserved(world, pos, pos) || RailSections.claimed(world, pos, null)) return Result.BUSY;
                rail.junction = !rail.junction;
                changed(world, pos, rail);
                return rail.junction ? Result.FREE_JUNCTION : Result.LEVEL_CROSSING;
            }
            if (crouching && rail.kind() == SWITCH) {
                if (TrackPath.reserved(world, pos, pos) || RailSections.claimed(world, pos, null)) return Result.BUSY;
                if (!TrackBeds.canMirror(world, pos)) return Result.SWITCH_ROOM;
                rail.left = !rail.left;
                changed(world, pos, rail);
                RailBends.changed(world, pos);
                return rail.left ? Result.LEFT : Result.RIGHT;
            }
            if (crouching && rail.kind() == STOP) {
                rail.delay = (rail.delay + 1) % DELAYS.length;
                changed(world, pos, rail);
                return Result.WAIT;
            }
            return toggle(world, pos, rail);
        }

        Train train = Train.find(world, pos, rail);
        if (train == null || (empty && !crouching ? RailRiders.playersAboard(train) : RailDispatch.aboard(train)))
            return Result.BUSY;
        Wagon lead = train.head().wagon();
        if (empty && !crouching) {
            if (CouplerTakeup.active(train)) return Result.BUSY;
            if (rail.kind() == SIGNAL && rail.mode && train.head().pos() == pos && lead.phase == 0 && !lead.parked
                && TrackPath.at(world, pos).front() == lead.out) return toggle(world, pos, rail);
            if (rail.kind() == POWERED && train.head().pos() == pos && lead.phase == 0 && !lead.parked
                && !on(world, pos, rail)) return toggle(world, pos, rail);
            train.brake(!lead.parked);
            return lead.parked ? Result.PARKED : Result.RELEASED;
        }
        if (!centered(train)) return Result.BUSY;
        if (empty) return collect(train, pos, rail.car, hand, slot);
        if (crouching && "Kinetic_Paper".equals(held.getItemId()) && CartWorks.cart(rail.car)) {
            if (!CartWorks.stopped(train) || rail.car.body != null || rail.car.buddy != 0) return Result.BUSY;
            rail.car.cycleTurnMode();
            changed(world, pos, rail);
            return switch (rail.car.turnMode) {
                case Wagon.PAUSE -> Result.CART_PAUSE;
                case Wagon.LOCK -> Result.CART_LOCK;
                default -> Result.CART_ROTATE;
            };
        }
        if (wagon) return couple(train, pos, hand, slot, held, crouching);
        if (line > 0) {
            train.line(line);
            return Result.LINE;
        }
        if (crouching && "Ingredient_Charcoal".equals(held.getItemId())) {
            if (!lead.parked) return Result.BUSY;
            int charge = Wagon.charge();
            if (rail.car.fuel > Wagon.MAX_CHARGE - charge) return Result.FUEL_FULL;
            if (!hand.removeItemStackFromSlot(slot, held, 1, true, true).succeeded()) return Result.NO_HAND;
            rail.car.fuel += charge;
            changed(world, pos, rail);
            return Result.FUELED;
        }
        if (!crouching && rail.car.chest != null) {
            if (!RailService.freight(held)) return Result.NO_HAND;
            var supplies = rail.car.chest.port(null);
            if (supplies == null || com.hytaleinfinite.api.item.Containers.move(hand, slot, supplies, Wagon.LIMIT) == 0)
                return Result.FULL;
            restart(train);
            return Result.LOADED;
        }
        if (rail.car.cargo != null) return Result.FULL;
        if (!RailService.freight(held)) return Result.NO_HAND;
        int count = Math.min(Wagon.LIMIT, held.getQuantity());
        if (!hand.removeItemStackFromSlot(slot, held, count, true, true).succeeded()) return Result.NO_HAND;
        rail.car.cargo = held.withQuantity(count);
        restart(train);
        return Result.LOADED;
    }

    /** True on either shared pivot when its drawbar will remain after setting the deck down. */
    public static boolean bodyCoupled(@Nullable Rail rail) {
        return rail != null && rail.coupled() && !rail.spacer() && rail.buddy() != 0 && rail.car.bodyCoupled;
    }

    public static Result wrench(World world, int x, int y, int z, boolean crouching) {
        return wrench(world, x, y, z, crouching, false);
    }

    /** A direct drawbar hit identifies its leading frame or a spacer, never a free outside socket. */
    public static Result wrench(World world, int x, int y, int z, boolean crouching, boolean joint) {
        long pos = pack(x, y, z);
        Rail rail = at(world, pos);
        if (rail == null) return Result.NO_RAIL;
        if (joint && !rail.occupied()) return Result.NO_WAGON;
        if (rail.derailed()) {
            var train = Train.find(world, pos, rail);
            if (train == null || !centered(train) || RailDispatch.aboard(train)) return Result.BUSY;
            if (train.cars().stream().anyMatch(car -> car.rail().wreck())) return Result.BROKEN_TRACK;
            if (crouching) return Result.DERAILED;
            train.restore();
            return Result.RERAILED;
        }
        if (!joint && rail.kind() == CONTROLLER && !crouching) {
            rail.mode = !rail.mode;
            changed(world, pos, rail);
            return Result.CONTROLLER_FLIPPED;
        }
        if (rail.kind() == ASSEMBLER && rail.car == null) return CartWorks.operate(world, pos, rail);
        if (rail.car != null) {
            if (rail.car.spacer && !crouching && !joint) return Result.NO_WAGON;
            Train train = Train.find(world, pos, rail);
            if (train == null || !centered(train) || RailDispatch.aboard(train)) return Result.BUSY;
            // A standing wrench on the post releases a manual hold, leaving the brake alone.
            if (!joint && !crouching && rail.kind() == SIGNAL && rail.mode) return toggle(world, pos, rail);
            if (crouching) return adjustJoint(train, pos, rail.car, joint);
            train.reverse();
            return Result.REVERSED;
        }
        if (rail.kind() == SIGNAL && crouching) {
            rail.redOutput = !rail.redOutput;
            changed(world, pos, rail);
            return rail.redOutput ? Result.RED_OUTPUT : Result.RED_OFF;
        }
        if (rail.kind() == STOP || rail.kind() == SWITCH) {
            int first = rail.kind() == STOP ? 1 : 0;
            int next = first + Math.floorMod(rail.line() - first + (crouching ? -1 : 1), LINES + 1 - first);
            return setLine(world, pos, rail, next);
        }
        return toggle(world, pos, rail);
    }

    private static boolean centered(Train train) {
        if (CouplerTakeup.active(train)) return false;
        for (var car : train.cars()) {
            if (car.wagon().phase != 0 || car.wagon().manual) return false;
        }
        return true;
    }

    private static Result adjustJoint(Train train, long pos, Wagon selected, boolean joint) {
        boolean end = train.head().pos() == pos || train.last().pos() == pos;
        if (!joint && end && selected.parked) {
            Result result = CartWorks.couple(train.world(), pos);
            if (result != Result.NO_ROOM) return result;
        }
        if (train.tail() == null) {
            if (joint) return Result.NO_ROOM;
            train.line(selected.line % LINES + 1);
            return Result.LINE;
        }
        if (!selected.parked) return Result.BUSY;
        if (!joint && selected.buddy != 0) return RollingCouplers.toggleBody(train, selected);
        // A gap addresses the joint after the previous real frame. The tail has no joint behind it.
        boolean before = selected.spacer || !joint && train.last().pos() == pos;
        Train.Car cut = before ? train.previous(pos) : train.car(pos);
        if (cut == null) return Result.BUSY;
        if (cut.wagon().buddy > 0) return RollingCouplers.toggleBody(train, cut.wagon());
        if (!train.split(cut.pos())) return Result.BUSY;
        sound(train.world(), pos, "Couple");
        return Result.UNLINKED;
    }

    private static Result setLine(World world, long pos, Rail rail, int line) {
        rail.line = line;
        changed(world, pos, rail);
        return rail.kind() == SWITCH ? Result.SWITCH_LINE : Result.LINE;
    }

    private static Result toggle(World world, long pos, Rail rail) {
        if (rail.kind() < SWITCH || rail.kind() >= ASSEMBLER) return Result.NO_WAGON;
        if (rail.kind() == DETECTOR) {
            rail.detector = null;
            rail.passingUntil = 0;
            rail.passingName = "";
        }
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
                    case EXIT_BLOCKED, WRONG_WAY -> Result.SIGNAL_EXIT;
                    case CLEAR, APPROACH -> Result.CLEAR;
                };
            }
            default -> rail.mode ? Result.UNLOAD : Result.LOAD;
        };
    }

    private static Result place(World world, long pos, Rail rail, ItemContainer hand, short slot,
                                ItemStack held, boolean park) {
        return place(world, pos, rail, held, park,
            () -> hand.removeItemStackFromSlot(slot, held, 1, true, true).succeeded());
    }

    /** A physical kart and a held frame pass the same reservation and loading-gauge tests before payment. */
    static Result place(World world, long pos, Rail rail, ItemStack held, boolean park, BooleanSupplier pay) {
        park |= rail.kind() == ASSEMBLER;
        if (TrackPath.reserved(world, pos, pos) || RailSections.reserved(world, pos, rail, null)) return Result.BUSY;
        TrackPath path = TrackPath.at(world, pos);
        int line = rail.kind() == STOP ? rail.line() : 1;
        Direction from = rail.shape() == CURVE ? path.right() : path.front().opposite();
        Direction to = TrackPath.route(world, pos, rail, from, line);
        if (to == null) return Result.NO_TRACK;
        if (!TrackPath.connects(world, pos, to) && TrackPath.connects(world, pos, from)) {
            Direction swap = from;
            from = to;
            to = swap;
        }
        // A station gauges the boxed kit before installation. Payment still checks the original held stack.
        var item = CartWorks.CASING.equals(held.getItemId()) ? new ItemStack(CartWorks.bogie(rail.gauge())) : held;
        var frame = chassis(world, pos, item, from, to, line, park);
        if (!WagonClearance.fits(world, pos, rail, frame, pos)) return Result.NO_ROOM;
        if (!pay.getAsBoolean()) return Result.NO_HAND;
        rail.car = frame;
        changed(world, pos, rail);
        return park ? Result.PARKED : Result.PLACED;
    }

    private static Wagon chassis(World world, long pos, ItemStack item, Direction in, Direction out,
                                 int line, boolean park) {
        var car = new Wagon();
        car.installFrame(item.withQuantity(1));
        car.extended = CartWorks.longBogie(item.getItemId());
        car.in = in;
        car.out = out;
        car.grade = RailGrade.grade(world, pos, out);
        car.line = line;
        car.parked = park;
        return car;
    }

    private static Result couple(Train train, long selected, ItemContainer hand, short slot, ItemStack item,
                                 boolean crouching) {
        World world = train.world();
        Wagon head = train.head().wagon();
        if (!CartWorks.stopped(train)) return Result.BUSY;
        if (train.count() >= Train.frameLimit() || train.cars().size() >= Train.lengthLimit()) return Result.FULL;
        boolean front = crouching && train.head().pos() == selected;
        Train.Car end = front ? train.head() : train.last();
        Direction toward = front ? head.out : end.wagon().in;
        long target = RailGrade.step(world, end.pos(), toward);
        // At a dead-end platform, keep the first wagon on the stop as the lead for loading.
        boolean terminal = !front && train.tail() == null && end.rail().kind() == STOP
            && !RailGrade.pending(world, end.pos(), toward) && endOfLine(world, target);
        if (terminal) {
            front = true;
            toward = head.out;
            target = RailGrade.step(world, end.pos(), toward);
        }
        int spacing = 1 + (end.wagon().extended ? 1 : 0) + (CartWorks.longBogie(item.getItemId()) ? 1 : 0);
        if (train.cars().size() + spacing > Train.lengthLimit()) return Result.FULL;
        for (int i = 1; i < spacing; i++) target = RailGrade.step(world, target, toward);
        Rail rail = at(world, target);
        if (rail == null || rail.gauge() != train.gauge() || rail.occupied()) return Result.NO_ROOM;
        Direction near = toward.opposite();
        Direction far = TrackPath.route(world, target, rail, near, head.line);
        if (far == null || !CartWorks.canCouple(train, target)) return Result.NO_ROOM;

        Wagon added = chassis(world, target, item, front ? near : far, front ? far : near, head.line, true);
        // The terminal exchange reverses the whole train. Install its new trailer facing the platform.
        added.reversed = terminal;
        if (!TrainFormation.append(train, target, rail, added, front, false)) return Result.NO_ROOM;
        if (!hand.removeItemStackFromSlot(slot, item, 1, true, true).succeeded()) return Result.NO_HAND;
        if (!TrainFormation.append(train, target, rail, added, front, true)) {
            returnFrame(world, selected, hand, slot, added.frame);
            return Result.BUSY;
        }
        Train extended = Train.find(world, target, rail);
        if (terminal && extended != null) {
            extended.reverse();
            extended = Train.find(world, target, rail);
        }
        if (extended != null) restart(extended);
        sound(world, end.pos(), "Couple");
        return Result.COUPLED;
    }

    private static Result collect(Train train, long pos, Wagon car, ItemContainer hand, short slot) {
        if (car.cargo == null && car.chest != null && car.chest.filled()) {
            var boxes = com.hytaleinfinite.kinetic.mobile.TrainJobs.cargo(java.util.List.of(car.chest));
            for (var box : boxes.outOf()) for (short s = 0; s < box.getCapacity(); s++) {
                if (com.hytaleinfinite.api.item.Containers.move(box, s, hand, slot, Wagon.LIMIT) > 0) {
                    train.brake(true);
                    restart(train);
                    return Result.COLLECTED;
                }
            }
            return Result.NO_HAND;
        }
        if (car.cargo == null && !car.mail.isEmpty()) {
            var paid = hand.addItemStackToSlot(slot, car.mail.getFirst(), true, true);
            if (!paid.succeeded() || !ItemStack.isEmpty(paid.getRemainder())) return Result.NO_HAND;
            car.mail.removeFirst();
            train.brake(true);
            restart(train);
            return Result.COLLECTED;
        }
        if (car.cargo == null) {
            if (car.body != null || car.fitting != null || car.buddy != 0) return Result.BODY;
            if (!train.canRemove(pos)) return Result.BUSY;
            if (!hand.canAddItemStackToSlot(slot, car.frameItem(), true, true)) return Result.NO_HAND;
            ItemStack frame = car.frameItem();
            if (!train.remove(pos)) return Result.BUSY;
            returnFrame(train.world(), pos, hand, slot, frame);
            return Result.RECOVERED;
        }

        var added = hand.addItemStackToSlot(slot, car.cargo);
        if (!added.succeeded()) return Result.NO_HAND;
        ItemStack remainder = added.getRemainder();
        if (!ItemStack.isEmpty(remainder) && remainder.getQuantity() >= car.cargo.getQuantity()) return Result.NO_HAND;
        car.cargo = ItemStack.isEmpty(remainder) ? null : remainder;
        train.brake(true);
        restart(train);
        return Result.COLLECTED;
    }

    private static void returnFrame(World world, long pos, ItemContainer hand, short slot, ItemStack frame) {
        // A slot may have changed during the world edit. Never overwrite it or lose a paid frame.
        if (!hand.addItemStackToSlot(slot, frame, true, true).succeeded()) {
            DroppedItems.scatter(world, x(pos), y(pos), z(pos), List.of(frame));
        }
    }

    private static void restart(Train train) {
        Wagon lead = train.head().wagon();
        lead.dwell = Wagon.ARRIVING;
        lead.retry = 0;
        if (lead.schedule != null) lead.schedule.restart();
        train.save();
    }
}
