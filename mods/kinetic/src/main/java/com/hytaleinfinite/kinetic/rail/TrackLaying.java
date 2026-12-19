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
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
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

    public enum Shape {
        TIGHT, SWEEP, DIAGONAL;

        static Shape turn(boolean sweeping) { return sweeping ? SWEEP : TIGHT; }
    }

    public record Report(String status, int count, long point) {}

    record Drawing(TrackRoute route, Report quote, TrackPaving bed) {}

    record Layer(Rail owner, @Nullable FlexSpan before, FlexSpan combined) {}

    record Piece(long pos, String id, RotationTuple rotation, @Nullable FlexSpan span, @Nullable BlockMotion.Surface surface,
                 @Nullable Layer layer) {
        Piece(long pos, String id, RotationTuple rotation, @Nullable FlexSpan span, @Nullable BlockMotion.Surface surface) {
            this(pos, id, rotation, span, surface, null);
        }
        Vector3i target() { return new Vector3i(x(pos), y(pos), z(pos)); }

        boolean installed(World world) {
            var type = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
            return type != null && id.equals(type.getId())
                && rotation.index() == Blocks.rotation(world, x(pos), y(pos), z(pos)).index();
        }
    }

    private record Written(Piece piece, @Nullable Rail owner) {}

    static RotationTuple rotation(Direction front) {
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
        return new TrackRoute.End(pos, sides, rail.shape() == RAMP ? path.front() : null);
    }

    public static TrackRoute route(World world, long start, long end, boolean extend, int gauge) {
        return route(world, start, end, extend, gauge, true);
    }

    public static TrackRoute route(World world, long start, long end, boolean extend, int gauge, boolean sweeping) {
        return route(world, start, end, extend, gauge, Shape.turn(sweeping));
    }

    public static TrackRoute route(World world, long start, long end, boolean extend, int gauge, Shape shape) {
        if (!world.isInThread()) return new TrackRoute(List.of(), "changed");
        if (!loaded(world, start) || !loaded(world, end)) return new TrackRoute(List.of(), "unloaded");
        Rail first = at(world, start), last = at(world, end);
        if (first == null || !extend && last == null) return new TrackRoute(List.of(), "changed");
        if (first.gauge() != gauge || last != null && last.gauge() != gauge) return new TrackRoute(List.of(), "gauge");
        if (extend && last != null) return new TrackRoute(List.of(), "changed");
        if (first.shape() == RAMP && !loaded(world, offset(start, UP))
                || last != null && last.shape() == RAMP && !loaded(world, offset(end, UP))) {
            return new TrackRoute(List.of(), "unloaded");
        }
        if (first.shape() == RAMP && at(world, offset(start, UP)) != null
                || last != null && last.shape() == RAMP && at(world, offset(end, UP)) != null) {
            return new TrackRoute(List.of(), "blocked");
        }
        if (first.flex() != null && !AngledTrack.angled(first)
                || last != null && last.flex() != null && !AngledTrack.angled(last)) return new TrackRoute(List.of(), "align");
        if (AngledTrack.angled(first) || AngledTrack.angled(last)
                || shape == Shape.DIAGONAL && Math.abs(x(start) - x(end)) != Math.abs(z(start) - z(end))) {
            if (!AngledTrack.angled(first) && !AngledTrack.angled(last)
                    && (x(start) == x(end) || z(start) == z(end)
                        || extend && Math.abs(Math.abs(x(start) - x(end)) - Math.abs(z(start) - z(end))) != 1))
                return new TrackRoute(List.of(), "diagonal");
            return AngledTrack.plan(world, start, end, first, last);
        }
        var from = endpoint(world, start, first);
        var to = extend ? new TrackRoute.End(end, TrackRoute.SIDES, null) : endpoint(world, end, last);
        if (shape == Shape.DIAGONAL) return FlexPlan.diagonal(from, to, extend);
        boolean sweeping = shape == Shape.SWEEP;
        var plan = TrackRoute.plan(from, to, extend, sweeping);
        // Recognise existing diagonal beds for repairs from either end even without the paper selection.
        if (Math.abs(x(start) - x(end)) == Math.abs(z(start) - z(end))) {
            var diagonal = FlexPlan.diagonal(from, to, extend);
            for (var entry : diagonal.spans().entrySet()) {
                Rail present = at(world, entry.getKey());
                if (present != null && present.gauge() == gauge && sameSpan(present.flex(), entry.getValue())) return diagonal;
            }
        }
        if (plan.spans().isEmpty()) return plan;
        // A repair must reuse the installed bend, even if the builder has since changed pace.
        var alternative = TrackRoute.plan(from, to, extend, !sweeping);
        for (var entry : alternative.spans().entrySet()) {
            Rail present = at(world, entry.getKey());
            if (present != null && present.gauge() == gauge && sameSpan(present.flex(), entry.getValue())
                && !sameSpan(present.flex(), plan.spans().get(entry.getKey()))) return alternative;
        }
        // Never bend through a fitted line or divert a repair around its surviving spans.
        for (var cell : plan.cells()) {
            Rail existing = at(world, cell.pos());
            if (existing != null && existing.flex() != null) return plan;
        }
        var fixed = TrackRoute.fixed(from, to, extend);
        for (var cell : fixed.cells()) {
            Rail existing = at(world, cell.pos());
            if (existing != null && existing.gauge() == gauge && existing.flex() == null
                    && matches(world, cell, existing)) return fixed;
        }
        return plan;
    }

    /** The same cubic can be planned from either end. Four samples determine the entire polynomial. */
    private static boolean sameSpan(@Nullable FlexSpan existing, @Nullable FlexSpan expected) {
        if (existing == null || expected == null) return existing == expected;
        if (existing.equals(expected)) return true;
        if (existing.sockets() != expected.sockets()) return false;
        if (existing.in() != expected.out() || existing.out() != expected.in()) return false;
        for (int i = 0; i <= 3; i++) {
            if (existing.point(i / 3.0).distanceSquared(expected.point(1 - i / 3.0)) > 1e-12) return false;
        }
        return true;
    }

    /** A compatible track may be a station, turnout or signal. Preserve its state, stock and occupants. */
    static boolean matches(World world, TrackRoute.Cell cell, Rail rail) {
        var path = TrackPath.at(world, cell.pos());
        if (rail.shape() == RAMP && at(world, offset(cell.pos(), UP)) != null) return false;
        if (cell.uphill() != (rail.shape() == RAMP ? path.front() : null)) return false;
        return path.allows(rail, cell.entry(), cell.exit());
    }

    private static boolean samePath(Rail rail, TrackRoute.Cell cell, @Nullable FlexSpan span) {
        if (rail.layered()) {
            var selected = rail.flex().path(cell.pos(), cell.entry(), cell.exit()).first();
            return sameSpan(selected, path(cell, span));
        }
        if (rail.flex() == null || !rail.flex().crossing()) return sameSpan(rail.flex(), span);
        if (cell.entry() != cell.exit().opposite() || span != null && !span.angled()) return false;
        int current = rail.flex().sockets(), requested = RailAngles.sockets(span);
        return RailAngles.turn(current, cell.entry()) == RailAngles.turn(requested, cell.entry())
            && RailAngles.turn(current, cell.exit()) == RailAngles.turn(requested, cell.exit());
    }

    private static FlexSpan path(TrackRoute.Cell cell, @Nullable FlexSpan span) {
        return span != null ? span : RailAngles.span(cell.pos(), cell.entry(), cell.exit(), 0);
    }

    /** A second paid line may share an ordinary level rail only through its two unused ports. */
    @Nullable private static Layer crossing(World world, TrackRoute.Cell cell, Rail existing, @Nullable FlexSpan span, int gauge) {
        long pos = cell.pos();
        if (cell.uphill() != null || existing.kind() != STRAIGHT && existing.kind() != CURVE
                || existing.post != 0 || existing.wreck() || existing.occupied()
                || existing.flex() == null && RailBends.curved(world, pos)
                || TrackPath.reserved(world, pos, pos) || RailSections.claimed(world, pos, null)
                || Railways.intersects(world, LongSet.of(), LongSet.of(pos))) return null;
        var axes = TrackPath.at(world, pos);
        if (axes.front() == null || axes.front().dy != 0 || axes.right() == null || axes.right().dy != 0) return null;
        var main = existing.flex() != null ? existing.flex() : RailAngles.span(pos, axes.entry(existing), axes.front(), 0);
        var combined = main.cross(path(cell, span), gauge, existing.flex() == null);
        return combined != null && existing.accepts(world, pos, combined) ? new Layer(existing, existing.flex(), combined) : null;
    }

    static boolean clear(World world, long pos, boolean ramp) {
        if (BlockMotion.surface(world, pos) == null || at(world, pos) != null) return false;
        if (ramp && !BlockMotion.openWater(world, offset(pos, UP))) return false;
        // A downhill joint must continue to resolve to its lower root, even when building from the other end.
        Rail below = y(pos) > 0 ? at(world, offset(pos, Direction.DOWN)) : null;
        return below == null || below.shape() != RAMP;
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
            FlexSpan span = route.spans().get(pos);
            if (existing != null) {
                boolean sameGauge = existing.gauge(cell.entry()) == gauge;
                if (!sameGauge || !matches(world, cell, existing) || !samePath(existing, cell, span)) {
                    var layer = pos == start || pos == end ? null : crossing(world, cell, existing, span, gauge);
                    if (layer == null) return new Report(sameGauge ? "blocked" : "gauge", 0, pos);
                    work.add(new Piece(pos, ids.get(cell.kind()), rotation(cell.front()), span, null, layer));
                    previous = pos;
                    onTrack = false;
                    continue;
                }
                // Check reused joints with the same rules as a moving train, including the high side of ramps.
                if (onTrack && !RailGrade.joins(world, previous, cell.entry().opposite(), pos))
                    return new Report("blocked", 0, pos);
            } else {
                if (!clear(world, pos, cell.uphill() != null)) return new Report("blocked", 0, pos);
                var surface = BlockMotion.surface(world, pos);
                if (surface == null) return new Report("blocked", 0, pos);
                if (surface.covered()) {
                    for (var face : Direction.ALL) {
                        if (com.hytaleinfinite.kinetic.glue.Bonds.linked(world, pos, offset(pos, face)))
                            return new Report("blocked", 0, pos);
                    }
                }
                work.add(new Piece(pos, ids.get(cell.kind()), rotation(cell.front()), span, surface));
            }
            previous = pos;
            onTrack = existing != null;
        }
        if (onTrack && previous != end) {
            var rail = at(world, previous);
            Direction exit = rail == null ? null : AngledTrack.socket(world, previous, rail,
                x(end) - x(previous), z(end) - z(previous));
            if (exit == null || !RailGrade.joins(world, previous, exit, end)) {
                return new Report("blocked", 0, end);
            }
        }
        if (!work.isEmpty()) {
            Report obstacle = TrackBeds.check(world, work);
            if (obstacle == null && !route.spans().isEmpty()) {
                obstacle = clearance(world, route, work, start, end, gauge);
            }
            if (obstacle != null) return obstacle;
        }
        return new Report(work.isEmpty() ? "joined" : "ready", work.size(), end);
    }

    /** Lateral distance from the centreline to either running head, in blocks. */
    static double halfGauge(int gauge) {
        return switch (gauge) {
            case COMPACT -> 4.5 / 32;
            case STANDARD -> 22 / 32.0;
            case WIDE -> 31 / 32.0;
            default -> throw new IllegalArgumentException("Unknown track gauge");
        };
    }

    /** A smooth rail may leave the blocks that own its routing data. Check the actual bed as well. */
    @Nullable
    private static Report clearance(World world, TrackRoute route, List<Piece> work, long start, long end, int gauge) {
        var checked = new LongOpenHashSet();
        checked.add(start);
        checked.add(end);
        for (var cell : route.cells()) {
            checked.add(cell.pos());
            if (cell.uphill() != null) checked.add(offset(cell.pos(), UP));
        }
        double rail = halfGauge(gauge);
        double edge = (gauge == COMPACT ? 11 : gauge == STANDARD ? 32 : 44) / 32.0;
        double[] widths = {-edge, -rail, -rail * .5, 0, rail * .5, rail, edge};
        var cells = new java.util.HashMap<Long, TrackRoute.Cell>();
        for (var cell : route.cells()) cells.put(cell.pos(), cell);
        for (var piece : work) {
            var cell = cells.get(piece.pos);
            for (int i = 0; i <= (piece.span == null ? 0 : 8); i++) {
                var pose = piece.span == null ? WagonPose.at(piece.pos, cell.entry(), cell.exit(), 0)
                    : piece.span.sample(i / 8.0);
                for (double across : widths) {
                    var p = pose.center(across, 4 / 32.0 - .5, 0, Direction.NORTH);
                    long pos = pack((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
                    if (!checked.add(pos)) continue;
                    if (!loaded(world, pos)) return new Report("unloaded", 0, pos);
                    // TrackBeds already compared both outlines. A nearby compact rail can share
                    // a block's remaining margin with a sleeper without touching it.
                    if (at(world, pos) == null && !BlockMotion.openWater(world, pos)) return new Report("blocked", 0, pos);
                }
            }
        }
        return null;
    }

    /** Quote the exact number of new rails without changing the world or firing placement events. */
    public static Report preview(World world, long start, long end, boolean extend) {
        if (!world.isInThread()) return new Report("changed", 0, start);
        Rail first = at(world, start);
        if (first == null) return new Report(loaded(world, start) ? "changed" : "unloaded", 0, start);
        return draw(world, start, end, extend, first.gauge(), null, Shape.SWEEP, null).quote;
    }

    static Drawing draw(World world, long start, long end, boolean extend, int gauge, @Nullable ItemContainer stock,
                        Shape shape, @Nullable String material) {
        var route = route(world, start, end, extend, gauge, shape);
        var work = new ArrayList<Piece>();
        Report quote;
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) quote = new Report("denied", 0, end);
        else if (route.problem() != null) quote = new Report(route.problem(), 0, end);
        else quote = inspect(world, start, end, route, gauge, work);
        var bed = TrackPaving.plan(world, work, quote.status.equals("ready") ? material : null);
        if (bed.issue() != null) quote = bed.issue();
        if (stock != null && quote.count > 0 && !enough(stock, track(gauge).get(STRAIGHT), quote.count)) {
            quote = new Report("stock", quote.count, end);
        }
        if (stock != null && quote.status.equals("ready") && bed.cost() > 0 && !enough(stock, material, bed.cost()))
            quote = new Report("paving", quote.count, end);
        return new Drawing(route, quote, bed);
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

    static void refund(World world, ItemContainer stock, String id, int amount, long near) {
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
        return lay(world, start, end, extend, stock, true, permission);
    }

    public static Report lay(World world, long start, long end, boolean extend, ItemContainer stock,
                             boolean sweeping, Consumer<PlaceBlockEvent> permission) {
        return lay(world, start, end, extend, stock, sweeping, null, permission);
    }

    public static Report lay(World world, long start, long end, boolean extend, ItemContainer stock,
                             boolean sweeping, @Nullable String material, Consumer<PlaceBlockEvent> permission) {
        return lay(world, start, end, extend, stock, Shape.turn(sweeping), material, permission);
    }

    public static Report lay(World world, long start, long end, boolean extend, ItemContainer stock,
                             Shape shape, @Nullable String material, Consumer<PlaceBlockEvent> permission) {
        if (!world.isInThread() || stock == null) return new Report("changed", 0, start);
        Rail first = at(world, start);
        if (first == null) return new Report(loaded(world, start) ? "changed" : "unloaded", 0, start);
        return lay(world, start, end, extend, first.gauge(), stock, shape, material, null, permission, () -> true);
    }

    static Report lay(World world, long start, long end, boolean extend, int gauge, @Nullable ItemContainer stock,
                      Shape shape, @Nullable String material, @Nullable Drawing shown, Consumer<PlaceBlockEvent> permission, BooleanSupplier live) {
        if (!world.isInThread() || !live.getAsBoolean()
                || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return new Report("denied", 0, end);
        var route = route(world, start, end, extend, gauge, shape);
        if (route.problem() != null) return new Report(route.problem(), 0, end);
        List<Piece> work = new ArrayList<>();
        var report = inspect(world, start, end, route, gauge, work);
        if (!report.status.equals("ready")) return report;
        var ids = track(gauge);
        String id = ids.get(STRAIGHT);
        int cost = work.size();
        var bed = TrackPaving.plan(world, work, material);
        if (bed.issue() != null) return bed.issue();
        // A neighbour can edit the site between the last preview and the click.
        if (shown != null && (!shown.route.equals(route) || cost > shown.quote.count || bed.cost() > shown.bed.cost())) {
            return new Report("changed", 0, end);
        }
        if (stock != null && !enough(stock, id, cost)) return new Report("stock", cost, end);

        if (stock != null && bed.cost() > 0 && !enough(stock, material, bed.cost())) return new Report("paving", bed.cost(), end);
        var placements = new ArrayList<>(bed.pieces());
        placements.addAll(work);
        for (Piece piece : placements) {
            var event = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(piece.id, 1), piece.target(), piece.rotation);
            permission.accept(event);
            if (event.isCancelled() || !piece.target().equals(event.getTargetBlock())
                    || !piece.rotation.equals(event.getRotation()) || !live.getAsBoolean()) {
                return new Report("denied", 0, piece.pos);
            }
        }
        // Permission handlers can edit the route or inventory. Never pay for a changed drawing.
        if (!unchanged(world, start, end, extend, gauge, shape, route, work)) return new Report("changed", 0, end);
        if (stock != null && !enough(stock, id, cost)) return new Report("stock", cost, end);
        if (!bed.equals(TrackPaving.plan(world, work, material))) return new Report("changed", 0, end);
        if (stock != null && bed.cost() > 0 && !enough(stock, material, bed.cost())) return new Report("paving", bed.cost(), end);
        int paid = stock == null ? 0 : spend(stock, id, cost);
        int paved = 0;
        var installed = new ArrayList<Piece>();
        var written = new ArrayList<Written>(cost);
        boolean committed = false;
        long stopped = end;
        int retained = 0;
        try {
            if (stock != null && paid != cost) return new Report("stock", cost, end);
            if (stock != null && bed.cost() > 0) {
                paved = spend(stock, material, bed.cost());
                if (paved != bed.cost()) return new Report("paving", bed.cost(), end);
            }
            if (!live.getAsBoolean() || !unchanged(world, start, end, extend, gauge, shape, route, work)
                || !bed.equals(TrackPaving.plan(world, work, material))) {
                return new Report("changed", 0, end);
            }
            if (!bed.lay(world, installed, live)) return new Report("interrupted", 0, end);
            boolean complete = true;
            for (Piece piece : work) {
                long pos = piece.pos;
                stopped = pos;
                if (!live.getAsBoolean() || piece.layer == null && !clear(world, pos, piece.id.equals(ids.get(RAMP)))
                        || !write(world, piece, written)) {
                    complete = false;
                    break;
                }
            }
            if (complete && live.getAsBoolean() && installed.stream().allMatch(p -> p.installed(world))
                && world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                    && inspect(world, start, end, route, gauge, new ArrayList<>()).status.equals("joined")) {
                committed = true;
                for (var entry : written) if (entry.piece.surface != null) entry.piece.surface.complete(world);
                return new Report("built", cost, end);
            }
        } finally {
            if (!committed) {
                retained = rollback(world, written);
                int kept = TrackPaving.rollback(world, installed);
                if (stock != null && paved > kept) refund(world, stock, material, paved - kept, end);
                if (stock != null && paid > retained) refund(world, stock, id, paid - retained, end);
            }
        }
        return new Report("interrupted", retained, stopped);
    }

    private static boolean write(World world, Piece piece, List<Written> written) {
        long pos = piece.pos;
        if (piece.layer != null) {
            var layer = piece.layer;
            var rail = at(world, pos);
            if (rail != layer.owner || rail.flex() != layer.before || rail.occupied() || rail.wreck()
                    || TrackPath.reserved(world, pos, pos) || RailSections.claimed(world, pos, null)) return false;
            try {
                return rail.setFlex(world, pos, layer.combined);
            } finally {
                if (rail.flex() == layer.combined) written.add(new Written(piece, rail));
            }
        }
        boolean placed, installed;
        Rail owner;
        try {
            placed = piece.surface.clear(world) && Blocks.place(world, x(pos), y(pos), z(pos), piece.id, piece.rotation)
                && piece.surface.preserveWater(world);
        } finally {
            // Record even a setter that failed after changing the block.
            owner = at(world, pos);
            installed = piece.installed(world);
            if (installed) written.add(new Written(piece, owner));
            else piece.surface.restore(world);
        }
        return placed && installed && owner != null && (piece.span == null || owner.setFlex(world, pos, piece.span));
    }

    /** Undo in reverse order. Never erase another owner's work or refund a rail still in use. */
    private static int rollback(World world, List<Written> written) {
        int retained = 0;
        for (var entry : written.reversed()) {
            Piece piece = entry.piece;
            long pos = piece.pos;
            if (!loaded(world, pos)) {
                retained++;
                continue;
            }
            if (piece.layer != null) {
                if (!piece.layer.owner.undoLayer(world, pos, piece.layer.combined, piece.layer.before)) retained++;
                continue;
            }
            if (piece.installed(world) && at(world, pos) == entry.owner && (entry.owner == null || !entry.owner.occupied())) {
                Blocks.place(world, x(pos), y(pos), z(pos), "air", RotationTuple.NONE);
                RailBends.changed(world, pos);
            }
            if (piece.installed(world) || entry.owner != null && at(world, pos) == entry.owner) {
                retained++;
                piece.surface.complete(world);
            } else piece.surface.restore(world);
        }
        return retained;
    }

    private static boolean unchanged(World world, long start, long end, boolean extend, int gauge,
                                     Shape shape, TrackRoute previous, List<Piece> work) {
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                || !previous.equals(route(world, start, end, extend, gauge, shape))) return false;
        var current = new ArrayList<Piece>();
        return inspect(world, start, end, previous, gauge, current).status.equals("ready") && work.equals(current);
    }
}
