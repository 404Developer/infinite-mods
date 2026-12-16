package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** Validate the entire line, ask permission for every change, then spend one straight rail per new block. */
public final class TrackLaying {
    private TrackLaying() {}

    public record Report(String status, int count, long point) {}

    private record Piece(long pos, String id, RotationTuple rotation) {
        Vector3i target() { return new Vector3i(x(pos), y(pos), z(pos)); }
    }

    private static RotationTuple rotation(Direction front) {
        for (var turn : RotationTuple.VALUES) {
            if (Blocks.rotate(turn, 0, 1, 0).y == 1 && Direction.of(Blocks.rotate(turn, 0, 0, -1)) == front) return turn;
        }
        throw new IllegalArgumentException("Not a horizontal rail");
    }

    private static TrackRoute.End endpoint(World world, long pos, Rail rail) {
        var path = TrackPath.at(world, pos);
        var sides = new ArrayList<Direction>();
        if (path.front() != null && path.front().dy == 0) {
            sides.add(path.front());
            for (Direction side : TrackRoute.SIDES) {
                if (side != path.front() && path.touches(rail, side)) sides.add(side);
            }
        }
        return new TrackRoute.End(pos, sides, rail.kind() == RAMP ? path.front() : null);
    }

    static TrackRoute route(World world, long start, long end, boolean extend, int gauge) {
        if (!loaded(world, start) || !loaded(world, end)) return new TrackRoute(List.of(), "unloaded");
        Rail first = at(world, start), last = at(world, end);
        if (first == null || !extend && last == null) return new TrackRoute(List.of(), "changed");
        if (first.gauge() != gauge || last != null && last.gauge() != gauge) return new TrackRoute(List.of(), "gauge");
        if (extend && last != null) return new TrackRoute(List.of(), "changed");
        if (first.kind() == RAMP && !loaded(world, offset(start, UP))
                || last != null && last.kind() == RAMP && !loaded(world, offset(end, UP))) {
            return new TrackRoute(List.of(), "unloaded");
        }
        if (first.kind() == RAMP && at(world, offset(start, UP)) != null
                || last != null && last.kind() == RAMP && at(world, offset(end, UP)) != null) {
            return new TrackRoute(List.of(), "blocked");
        }
        return TrackRoute.plan(endpoint(world, start, first), extend
            ? new TrackRoute.End(end, TrackRoute.SIDES, null) : endpoint(world, end, last), extend);
    }

    /** A compatible track may be a station, turnout or signal. Preserve its state, stock and occupants. */
    static boolean matches(World world, TrackRoute.Cell cell, Rail rail) {
        var path = TrackPath.at(world, cell.pos());
        if (rail.kind() == RAMP && at(world, offset(cell.pos(), UP)) != null) return false;
        if (cell.uphill() != (rail.kind() == RAMP ? path.front() : null)) return false;
        return path.exit(rail, cell.entry(), false) == cell.exit() || path.exit(rail, cell.entry(), true) == cell.exit();
    }

    static boolean clear(World world, long pos, boolean ramp) {
        if (!BlockMotion.clear(world, pos) || at(world, pos) != null) return false;
        if (ramp && !BlockMotion.clear(world, offset(pos, UP))) return false;
        // A downhill joint must continue to resolve to its lower root, even when building from the other end.
        Rail below = y(pos) > 0 ? at(world, offset(pos, Direction.DOWN)) : null;
        return below == null || below.kind() != RAMP;
    }

    static boolean available(World world, TrackRoute.Cell cell) {
        return loaded(world, cell.pos()) && (cell.uphill() == null || loaded(world, offset(cell.pos(), UP)));
    }

    private static Report inspect(World world, long start, long end, TrackRoute route, int gauge, List<Piece> work) {
        var ids = track(gauge);
        long previous = start;
        boolean onTrack = true;
        for (var cell : route.cells()) {
            long pos = cell.pos();
            if (!available(world, cell)) return new Report("unloaded", 0, pos);
            Rail existing = at(world, pos);
            if (existing != null) {
                if (existing.gauge() != gauge) return new Report("gauge", 0, pos);
                // Check reused joints with the same rules as a moving train, including the high side of ramps.
                if (!matches(world, cell, existing)
                        || onTrack && !RailGrade.joins(world, previous, cell.entry().opposite(), pos)) {
                    return new Report("blocked", 0, pos);
                }
            } else {
                if (!clear(world, pos, cell.uphill() != null)) return new Report("blocked", 0, pos);
                work.add(new Piece(pos, ids.get(cell.kind()), rotation(cell.front())));
            }
            previous = pos;
            onTrack = existing != null;
        }
        if (onTrack && previous != end) {
            Direction exit = Direction.of(x(end) - x(previous), 0, z(end) - z(previous));
            if (exit == null || !RailGrade.joins(world, previous, exit, end)) {
                return new Report("blocked", 0, end);
            }
        }
        return new Report(work.isEmpty() ? "joined" : "ready", work.size(), end);
    }

    private static boolean plain(@Nullable ItemStack stack, String id) {
        return !ItemStack.isEmpty(stack) && id.equals(stack.getItemId()) && stack.equals(new ItemStack(id, stack.getQuantity()));
    }

    private static boolean enough(ItemContainer stock, String id, int cost) {
        for (short slot = 0; slot < stock.getCapacity() && cost > 0; slot++) {
            var stack = stock.getItemStack(slot);
            if (plain(stack, id)) cost -= stack.getQuantity();
        }
        return cost <= 0;
    }

    private static int spend(ItemContainer stock, String id, int cost) {
        int paid = 0;
        for (short slot = 0; slot < stock.getCapacity() && paid < cost; slot++) {
            var item = stock.getItemStack(slot);
            if (!plain(item, id)) continue;
            int take = Math.min(cost - paid, item.getQuantity());
            if (stock.removeItemStackFromSlot(slot, item, take, true, true).succeeded()) paid += take;
        }
        return paid;
    }

    private static void refund(World world, ItemContainer stock, String id, int amount, long near) {
        var unit = new ItemStack(id, 1);
        while (amount > 0) {
            int count = Math.min(amount, unit.getItem().getMaxStack());
            int left = count - ContainerPort.of(stock).insert(unit.withQuantity(count), false);
            if (left > 0) DroppedItems.scatter(world, x(near), y(near), z(near), List.of(unit.withQuantity(left)));
            amount -= count;
        }
    }

    /** Server-side construction from a supplied inventory. The caller dispatches each actual placement event. */
    public static Report lay(World world, long start, long end, boolean extend, ItemContainer stock,
                             Consumer<PlaceBlockEvent> permission) {
        if (!world.isInThread() || stock == null) return new Report("changed", 0, start);
        Rail first = at(world, start);
        if (first == null) return new Report(loaded(world, start) ? "changed" : "unloaded", 0, start);
        return lay(world, start, end, extend, first.gauge(), stock, permission, () -> true);
    }

    static Report lay(World world, long start, long end, boolean extend, int gauge, @Nullable ItemContainer stock,
                      Consumer<PlaceBlockEvent> permission, BooleanSupplier live) {
        if (!world.isInThread() || !live.getAsBoolean()
                || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return new Report("denied", 0, end);
        var route = route(world, start, end, extend, gauge);
        if (route.problem() != null) return new Report(route.problem(), 0, end);
        List<Piece> work = new ArrayList<>();
        var report = inspect(world, start, end, route, gauge, work);
        if (!report.status.equals("ready")) return report;
        var ids = track(gauge);
        String id = ids.get(STRAIGHT);
        int cost = work.size();
        if (stock != null && !enough(stock, id, cost)) return new Report("stock", cost, end);

        for (Piece piece : work) {
            var event = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(piece.id, 1), piece.target(), piece.rotation);
            permission.accept(event);
            if (event.isCancelled() || !piece.target().equals(event.getTargetBlock())
                    || !piece.rotation.equals(event.getRotation()) || !live.getAsBoolean()) {
                return new Report("denied", 0, piece.pos);
            }
        }
        // Permission handlers can edit the route or inventory. Never pay for a changed drawing.
        if (!unchanged(world, start, end, extend, gauge, route, work)) return new Report("changed", 0, end);
        if (stock != null && !enough(stock, id, cost)) return new Report("stock", cost, end);
        int paid = stock == null ? 0 : spend(stock, id, cost);
        int built = 0;
        try {
            if (stock != null && paid != cost) return new Report("stock", cost, end);
            if (!live.getAsBoolean() || !unchanged(world, start, end, extend, gauge, route, work)) {
                return new Report("changed", 0, end);
            }
            for (Piece piece : work) {
                long pos = piece.pos;
                if (!live.getAsBoolean() || !clear(world, pos, piece.id.equals(ids.get(RAMP)))) {
                    return new Report("interrupted", built, pos);
                }
                boolean placed = false;
                try {
                    placed = Blocks.place(world, x(pos), y(pos), z(pos), piece.id, piece.rotation);
                } finally {
                    // A setter can report failure after writing. A visible rail is never also refunded.
                    var type = placed ? null : Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
                    if (placed || type != null && piece.id.equals(type.getId())) built++;
                }
                if (!placed) return new Report("interrupted", built, pos);
            }
            return new Report("built", built, end);
        } finally {
            if (stock != null && paid > built) refund(world, stock, id, paid - built, end);
        }
    }

    private static boolean unchanged(World world, long start, long end, boolean extend, int gauge,
                                     TrackRoute previous, List<Piece> work) {
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                || !previous.equals(route(world, start, end, extend, gauge))) return false;
        var current = new ArrayList<Piece>();
        return inspect(world, start, end, previous, gauge, current).status.equals("ready") && work.equals(current);
    }
}
