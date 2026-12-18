package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventItemMerging;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.FlexRails;
import com.hytaleinfinite.kinetic.rail.FlexSpan;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailGrade;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.TrackBeds;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hytaleinfinite.kinetic.rail.TrackBuilder;
import com.hytaleinfinite.kinetic.rail.TrackLaying;
import com.hytaleinfinite.kinetic.rail.TrackRoute;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.selftest.TrackBuilderTests.facing;

/** Drive the same paid, saved curves in both directions and follow the actual rolling stock. */
final class FlexTrackTests {
    private static final String CASING = "Kinetic_Riveted_Casing";
    private static final double EPS = 1e-6;
    private final SelfTest test;
    private final World world;
    private final long origin;
    private final List<Line> lines = new ArrayList<>();

    FlexTrackTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        origin = pack(x, y + 3, z);
        for (int gauge : List.of(COMPACT, STANDARD, WIDE)) {
            int lane = 2 + 10 * gauge;
            lines.add(new Line(gauge, offset(origin, lane, 0, 3), SOUTH));
            lines.add(new Line(gauge, offset(origin, lane, 0, 18), EAST));
        }
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(5, () -> {
            sweep();
            plans();
            lines.forEach(Line::anchors);
        });
        test.step(10, () -> lines.forEach(Line::refusals));
        test.step(16, () -> lines.forEach(Line::build));
        test.step(23, () -> lines.forEach(Line::reload));
        test.step(29, () -> lines.forEach(Line::park));
        test.step(35, () -> lines.forEach(Line::start));
        for (int tick = 36; tick <= 341; tick++) {
            if (tick == 188) test.step(tick, () -> lines.forEach(Line::reverse));
            else test.step(tick, () -> lines.forEach(Line::observe));
        }
        test.step(342, () -> lines.forEach(Line::recover));
        test.step(350, () -> {
            for (var line : lines) {
                test.expect(line.chassis == null || !line.chassis.isValid(), line.label + " retired the wagon display");
                if (line.exit == EAST) line.remove();
                else if (line.ready) erase(line.gap());
            }
        });
        test.step(355, () -> lines.forEach(Line::repair));
        test.step(359, () -> test.expect(sweep() == 0, "no loose wagons or duplicate refunds after six round trips"));
        // The three S curves stay for the player's inspection.
        return 360;
    }

    private Rail rail(long p) { return Rail.at(world, x(p), y(p), z(p)); }

    private static Vector3d center(long p) { return new Vector3d(x(p) + .5, y(p) + .5, z(p) + .5); }

    private static Vector3d axis(Direction side) { return new Vector3d(side.dx, side.dy, side.dz); }

    private static Vector3d forward(float yaw) { return new Vector3d(-Math.sin(yaw), 0, -Math.cos(yaw)); }

    private void track(long p, String id, Direction front) {
        test.expect(Blocks.place(world, x(p), y(p), z(p), id, facing(front)), "place " + id + " at " + BlockPos.toString(p));
    }

    private void erase(long p) {
        if (!Blocks.isClear(Blocks.type(world, x(p), y(p), z(p)))) {
            Blocks.place(world, x(p), y(p), z(p), "air", RotationTuple.NONE);
        }
    }

    private void clear() {
        for (int i = 0; i <= 30; i++) for (int k = 1; k <= 26; k++) {
            for (int j = 2; j >= -1; j--) erase(offset(origin, i, j, k));
        }
    }

    private int sweep() {
        return DroppedItems.collect(world, center(origin).add(-.5, -3, -.5), center(origin).add(30, 5, 28),
            ContainerPort.of(new SimpleItemContainer((short) 12)));
    }

    /** Each orientation also has a non-circular sweep and a climbing offset with the same mouths on return. */
    private void plans() {
        long start = offset(origin, 15, 0, 15);
        for (Direction first : List.of(NORTH, EAST, SOUTH, WEST)) {
            var anchor = new TrackRoute.End(start, List.of(first, first.opposite()), null);
            for (int sign : new int[]{-1, 1}) {
                var side = Direction.of(first.dz * sign, 0, -first.dx * sign);
                for (int rise : new int[]{0, 2}) {
                    int across = rise == 0 ? 5 : 3;
                    Direction exit = rise == 0 ? side : first;
                    long end = offset(start, first.dx * 8 + side.dx * across, rise, first.dz * 8 + side.dz * across);
                    var other = new TrackRoute.End(end, List.of(exit, exit.opposite()), null);
                    var out = TrackRoute.plan(anchor, other, false);
                    var back = TrackRoute.plan(other, anchor, false);
                    test.expect(out.spans().size() == 7 + across && out.spans().keySet().equals(back.spans().keySet())
                            && out.cells().stream().filter(c -> c.uphill() != null && !c.curve()).count() == rise
                            && continuous(out, start, first, end, exit)
                            && continuous(back, end, exit.opposite(), start, first.opposite()),
                        "freeform approach " + first + " toward " + side + " rising " + rise + " and back");
                }
            }
        }
    }

    private final class Line {
        final int gauge, cost;
        final long from, to;
        final Direction exit;
        final String stock, prefix, label;
        final ItemStack wagon;
        final Set<Long> visited = new HashSet<>();
        TrackRoute route;
        Ref<EntityStore> chassis;
        boolean ready, returning, drift;
        Vector3d previous;

        Line(int gauge, long from, Direction exit) {
            this.gauge = gauge;
            this.from = from;
            this.exit = exit;
            to = exit == SOUTH ? offset(from, 3, 0, 8) : offset(from, 6, 0, 6);
            cost = exit == SOUTH ? 10 : 11;
            stock = Railways.track(gauge).get(STRAIGHT);
            prefix = stock.substring(0, stock.length() - "Rail".length());
            label = stock + (exit == SOUTH ? " S curve" : " sweeping turn");
            wagon = new ItemStack(Railways.WAGON).withMetadata("Route", Codec.INTEGER, gauge * 2 + cost);
        }

        void anchors() {
            track(from, stock, SOUTH);
            track(to, stock, exit);
        }

        void remove() {
            erase(from);
            erase(to);
            if (route != null) for (var cell : route.cells()) erase(cell.pos());
        }

        private boolean report(TrackLaying.Report actual, String status, int count) {
            return test.expect(status.equals(actual.status()) && count == actual.count(),
                label + " expected " + status + " " + count + ", got " + actual);
        }

        private SimpleItemContainer supplies(int count) {
            var items = new SimpleItemContainer((short) 3);
            items.setItemStackForSlot((short) 0, new ItemStack(stock, count));
            items.setItemStackForSlot((short) 1, new ItemStack(stock).withMetadata("Lot", Codec.INTEGER, 7));
            items.setItemStackForSlot((short) 2, new ItemStack(Railways.track((gauge + 1) % 3).get(STRAIGHT), 12));
            return items;
        }

        private boolean intact(SimpleItemContainer items, int count) {
            return (count == 0 ? ItemStack.isEmpty(items.getItemStack((short) 0))
                    : new ItemStack(stock, count).equals(items.getItemStack((short) 0)))
                && new ItemStack(stock).withMetadata("Lot", Codec.INTEGER, 7).equals(items.getItemStack((short) 1))
                && new ItemStack(Railways.track((gauge + 1) % 3).get(STRAIGHT), 12).equals(items.getItemStack((short) 2));
        }

        // The neighbouring wide track lies outside the proposed route's occupied blocks.
        // Only its overhanging sleepers reach the approaching curve.
        long neighbour() { return offset(from, gauge == COMPACT ? -1 : -2, 0, 1); }

        private void overhang(SimpleItemContainer bag) {
            long other = neighbour();
            track(other, Railways.WIDE_TRACK.get(STRAIGHT), SOUTH);
            try {
                var quote = TrackLaying.preview(world, from, to, false);
                report(quote, "blocked", 0);
                var result = TrackLaying.lay(world, from, to, false, bag,
                    e -> test.fail(label + " requested permission across a neighbouring track"));
                report(result, "blocked", 0);
                test.expect(quote.point() == other && result.point() == other && intact(bag, cost)
                        && rail(other) != null && rail(other).gauge() == WIDE
                        && route.cells().stream().noneMatch(c -> rail(c.pos()) != null),
                    label + " cannot overlap another bed or consume its stock");
            } finally {
                erase(other);
            }
        }

        void refusals() {
            route = TrackLaying.route(world, from, to, false, gauge);
            if (!test.expect(route.problem() == null && route.cells().size() == cost && route.spans().size() == cost,
                    label + " planned " + route.cells().size() + " cells, " + route.spans().size() + " spans, "
                        + route.problem())) return;
            report(TrackLaying.preview(world, from, to, false), "ready", cost);
            var shortBag = supplies(cost - 1);
            report(TrackLaying.lay(world, from, to, false, shortBag, e -> test.fail(label + " short of stock")), "stock", cost);
            test.expect(intact(shortBag, cost - 1), label + " cannot spend a marked or mismatched rail");
            var bag = supplies(cost);
            overhang(bag);
            var remote = offset(from, 65536, 0, 0);
            report(TrackLaying.lay(world, from, remote, true, bag, e -> test.fail(label + " requested unloaded work")),
                "unloaded", 0);
            test.expect(Blocks.sectionRef(world, x(remote), y(remote), z(remote)) == null, label + " never loads remote chunks");

            long middle = route.cells().get(cost / 2).pos();
            track(middle, CASING, NORTH);
            report(TrackLaying.preview(world, from, to, false), "blocked", 0);
            report(TrackLaying.lay(world, from, to, false, bag, e -> test.fail(label + " approved a blocked route")),
                "blocked", 0);
            erase(middle);
            if (gauge != COMPACT) {
                // The outer ends of the sleepers cross into a block that owns no routing data.
                long shoulder = offset(from, -1, 0, 1);
                track(shoulder, CASING, NORTH);
                var blocked = TrackLaying.preview(world, from, to, false);
                report(blocked, "blocked", 0);
                test.expect(blocked.point() == shoulder, label + " the preview identifies the obstructed outer edge");
                report(TrackLaying.lay(world, from, to, false, bag, e -> test.fail(label + " crossed a wall")),
                    "blocked", 0);
                erase(shoulder);
            }
            report(TrackLaying.lay(world, from, to, false, bag, e -> {
                var target = e.getTargetBlock();
                if (pack(target.x, target.y, target.z) == route.cells().getLast().pos()) e.setCancelled(true);
            }), "denied", 0);
            test.expect(intact(bag, cost), label + " veto leaves every stack intact");

            // Obstruct a previously approved curve during the actual inventory debit.
            boolean[] paid = {false};
            var listener = bag.registerChangeEvent(event -> {
                if (!paid[0] && ItemStack.isEmpty(bag.getItemStack((short) 0))) {
                    paid[0] = true;
                    track(middle, CASING, NORTH);
                }
            });
            try {
                report(TrackLaying.lay(world, from, to, false, bag, e -> {}), "changed", 0);
                test.expect(paid[0] && intact(bag, cost) && CASING.equals(Blocks.type(world, x(middle), y(middle), z(middle)).getId())
                        && route.cells().stream().noneMatch(c -> rail(c.pos()) != null),
                    label + " late obstruction refunds all debited rails without a partial build");
            } finally {
                listener.unregister();
                erase(middle);
            }
            ready = true;
        }

        void build() {
            if (!ready) return;
            ready = false;
            test.expect(continuous(route, from, SOUTH, to, exit), label + " follows a smooth reversible line between its sockets");
            var items = supplies(cost);
            var approvals = new ArrayList<Long>();
            var result = TrackLaying.lay(world, from, to, false, items, event -> {
                var target = event.getTargetBlock();
                approvals.add(pack(target.x, target.y, target.z));
                test.expect(Railways.track(gauge).contains(event.getItemInHand().getItemId()),
                    label + " requests permission for its own gauge");
            });
            if (!report(result, "built", cost)) return;
            test.expect(intact(items, 0) && approvals.equals(route.cells().stream().map(TrackRoute.Cell::pos).toList()),
                label + " charges one ordinary rail for each previewed and approved position, once");
            report(TrackLaying.lay(world, from, to, false, items, e -> test.fail(label + " paid twice")), "joined", 0);
            ready = true;
        }

        void reload() {
            if (!ready) return;
            report(TrackLaying.lay(world, to, from, false, supplies(1), e -> test.fail(label + " reverse recharge")),
                "joined", 0);
            var type = ChunkStore.REGISTRY.getData().getComponentType("KineticRail");
            for (var cell : route.cells()) {
                long p = cell.pos();
                var span = route.spans().get(p);
                var before = rail(p);
                if (!test.expect(before != null && before.gauge() == gauge && span != null && span.equals(before.flex())
                        && "Flex".equals(Blocks.state(world, x(p), y(p), z(p))),
                        label + " expected a hidden proxy at " + BlockPos.toString(p))) {
                    ready = false;
                    return;
                }
                var data = Rail.CODEC.encode(before, new ExtraInfo());
                boolean loaded = CabinGlueTests.reload(world, p, type, null);
                var after = rail(p);
                test.expect(loaded && after != null && after != before && !before.setFlex(world, p, null)
                        && span.equals(after.flex())
                        && data.equals(Rail.CODEC.encode(after, new ExtraInfo()))
                        && data.equals(Rail.CODEC.encode(before.clone(), new ExtraInfo())),
                    label + " save, reload and clone preserve the exact curve at " + BlockPos.toString(p));
                test.expect(layout(span, gauge, prefix), label + " both running rails fit the gauge at " + BlockPos.toString(p));
            }
        }

        void park() {
            if (!ready) return;
            test.expect(!TrackBeds.canPlace(world, neighbour(), Railways.WIDE_TRACK.get(STRAIGHT), facing(SOUTH)),
                label + " saved curve blocks a new rail reaching into its sleepers");
            test.expect(rail(from).flex() == null && rail(to).flex() == null
                    && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x(from), y(from), z(from)))
                    && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x(to), y(to), z(to))),
                label + " leaves both original rails plain");
            long previous = from;
            Direction along = SOUTH;
            for (var cell : route.cells()) {
                checkJoint(previous, along, cell.pos());
                previous = cell.pos();
                along = cell.exit();
            }
            checkJoint(previous, along, to);
            var hand = new SimpleItemContainer((short) 1);
            hand.setItemStackForSlot((short) 0, wagon);
            var result = RailOrders.use(world, x(from), y(from), z(from), hand, (short) 0, true);
            ready = test.expect(result == RailOrders.Result.PARKED && ItemStack.isEmpty(hand.getItemStack((short) 0))
                && wagon.equals(rail(from).frame()), label + " park a marked wagon, got " + result);
        }

        private void checkJoint(long a, Direction d, long b) {
            test.expect(RailGrade.step(world, a, d) == b && RailGrade.joins(world, a, d, b)
                    && RailGrade.step(world, b, d.opposite()) == a && RailGrade.joins(world, b, d.opposite(), a),
                label + " reciprocal traffic sockets at " + BlockPos.toString(a) + " toward " + d);
        }

        void start() {
            if (!ready) return;
            // Find the actual rolling display while parked. The same entity must follow every joint.
            var center = center(from).sub(0, .25, 0);
            var query = Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType());
            world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    var at = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                    if (center.distanceSquared(at) > EPS * EPS) continue;
                    var item = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                    if (item != null && (prefix + "Cargo_Wagon_Empty").equals(item.getItemId())) {
                        test.expect(chassis == null, label + " has only one chassis");
                        chassis = chunk.getReferenceTo(i);
                    }
                }
            });
            test.expect(chassis != null, label + " shows its parked wagon");
            var hand = new SimpleItemContainer((short) 1);
            var result = RailOrders.use(world, x(from), y(from), z(from), hand, (short) 0, false);
            test.expect(result == RailOrders.Result.RELEASED, label + " start, got " + result);
        }

        void observe() {
            if (!ready) return;
            for (var cell : route.cells()) {
                long p = cell.pos();
                var here = rail(p);
                if (here == null || !here.occupied()) continue;
                if (visited.add(p)) {
                    test.expect(!here.setFlex(world, p, null), label + " cannot reshape track under a moving wagon");
                }
                if (drift) return;
                var span = route.spans().get(p);
                // The rail clock runs from -6 at entry through 0 at the middle to +6 at the next joint.
                // Reversing switches the travel direction but keeps the physical nose facing forward.
                double t = .5 + here.phase() / (returning ? -12.0 : 12.0);
                var expected = span.point(t).sub(0, .25, 0);
                var transform = chassis == null || !chassis.isValid() ? null
                    : chassis.getStore().getComponent(chassis, TransformComponent.getComponentType());
                var actual = transform == null ? null : new Vector3d(transform.getPosition());
                drift = !test.expect(wagon.equals(here.frame()) && here.heading() == (returning ? span.in() : span.out())
                        && here.reversed() == returning && actual != null && actual.distance(expected) < EPS
                        && forward(transform.getRotation().yaw()).distance(span.tangent(t)) < 1e-5
                        && (previous == null || previous.distance(actual) < .25),
                    label + " " + (returning ? "reverse" : "forward") + " at " + BlockPos.toString(p)
                        + " phase " + here.phase() + " expected " + expected + ", got " + actual);
                previous = actual;
                return;
            }
        }

        private boolean arrived(long end, Direction heading) {
            var last = rail(end);
            return test.expect(last != null && last.phase() == 0 && last.heading() == heading
                    && wagon.equals(last.frame()) && visited.equals(route.spans().keySet()),
                label + " arrived at " + BlockPos.toString(end) + " after " + visited.size() + "/" + cost + " spans");
        }

        void reverse() {
            if (!ready) return;
            ready = arrived(to, exit);
            if (!ready) return;
            var result = RailOrders.wrench(world, x(to), y(to), z(to), false);
            test.expect(result == RailOrders.Result.REVERSED, label + " reverse at the far end, got " + result);
            visited.clear();
            previous = null;
            drift = false;
            returning = true;
        }

        long gap() { return route.cells().get(cost / 2).pos(); }

        void repair() {
            if (!ready || exit != SOUTH) return;
            var hand = supplies(1);
            long hole = gap();
            test.expect(rail(hole) == null && FlexRails.parts(world, hole).isEmpty(), label + " removed a single span");
            report(TrackLaying.preview(world, from, to, false), "ready", 1);
            report(TrackLaying.lay(world, from, to, false, hand, event -> {
                var at = event.getTargetBlock();
                test.expect(pack(at.x, at.y, at.z) == hole, label + " requests only the missing rail");
            }), "built", 1);
            test.expect(intact(hand, 0) && rail(hole) != null && route.spans().get(hole).equals(rail(hole).flex()),
                label + " spends exactly one piece to restore the original curve");
        }

        void recover() {
            if (!ready || !arrived(from, NORTH)) return;
            var hand = new SimpleItemContainer((short) 1);
            var result = RailOrders.use(world, x(from), y(from), z(from), hand, (short) 0, true);
            test.expect(result == RailOrders.Result.RECOVERED && wagon.equals(hand.getItemStack((short) 0))
                    && !rail(from).occupied(), label + " returns the original frame with its mark, got " + result);
        }
    }

    /** Check the joins, derivative, reverse parameterization and actual lateral sweep of each cubic. */
    static boolean continuous(TrackRoute route, long from, Direction first, long to, Direction last) {
        var point = center(from).fma(.5, axis(first));
        var tangent = axis(first);
        int diagonal = 0;
        int bends = 0;
        for (var cell : route.cells()) {
            var span = route.spans().get(cell.pos());
            if (span == null || span.in() != cell.entry() || span.out() != cell.exit()
                    || point.distance(span.point(0)) > EPS || tangent.distance(span.tangent(0)) > EPS) return false;
            for (int i = 0; i <= 12; i++) {
                double t = i / 12.0;
                var here = span.point(t);
                var facing = span.tangent(t);
                if (!here.isFinite() || !facing.isFinite() || Math.abs(facing.length() - 1) > EPS
                        || here.distance(span.point(1 - t, span.out())) > EPS
                        || facing.distance(span.tangent(1 - t, span.out()).negate()) > EPS) return false;
                if (i > 0) {
                    var chord = new Vector3d(here).sub(point).normalize();
                    if (!(chord.dot(facing) > .98 && chord.dot(tangent) > .98)) return false;
                }
                double cross = first.dz * facing.x - first.dx * facing.z;
                if (Math.abs(cross) > .15 && Math.abs(facing.dot(axis(first))) > .15) diagonal++;
                double turn = tangent.z * facing.x - tangent.x * facing.z;
                if (turn > EPS) bends |= 1;
                if (turn < -EPS) bends |= 2;
                point = here;
                tangent = facing;
            }
        }
        return diagonal > 4 && (first != last || bends == 3) && point.distance(center(to).fma(-.5, axis(last))) < EPS
            && tangent.distance(axis(last)) < EPS;
    }

    /** Each rail bar is rounded to a whole texel. Even two rounded ends must meet within one texel. */
    static boolean layout(FlexSpan span, int gauge, String prefix) {
        var shapes = FlexRails.layout(span, gauge);
        double half = switch (gauge) { case COMPACT -> 4.5 / 32; case STANDARD -> 22.0 / 32; default -> 31.0 / 32; };
        String bars = (gauge == COMPACT ? "Kinetic_" : "Kinetic_Standard_") + "Flex_Rail_";
        int sleepers = 0;
        for (var piece : shapes) {
            boolean tie = piece.item().getItemId().equals(prefix + "Flex_Sleeper");
            double inset = span.point(0).y - .375 - piece.at().y;
            // Wide sleepers can be recessed by a sixteenth of a texel on the inside of a tight bend.
            if (piece.scale() != 2 || !piece.at().isFinite() || piece.pitch() != 0 || inset < -EPS
                    || inset > (tie && gauge == WIDE ? 1.0 / 512 : 0) + EPS) return false;
            if (tie) sleepers++;
        }
        if (sleepers == 0 || sleepers == shapes.size() || (shapes.size() - sleepers) % 2 != 0) return false;
        for (int side = 0; side < 2; side++) {
            int sign = side == 0 ? 1 : -1;
            var joint = wheel(span, 0, sign * half);
            for (int i = sleepers + side; i < shapes.size(); i += 2) {
                var piece = shapes.get(i);
                String id = piece.item().getItemId();
                if (!id.startsWith(bars)) return false;
                int length = Integer.parseInt(id.substring(bars.length()));
                if (length < 1 || length > 32) return false;
                var reach = forward(piece.yaw()).mul(sign * length / 64.0);
                if (joint.distance(new Vector3d(piece.at()).sub(reach)) > 1.0 / 32) return false;
                joint = new Vector3d(piece.at()).add(reach);
            }
            if (joint.distance(wheel(span, 1, sign * half)) > 1.0 / 32) return false;
        }
        return true;
    }

    private static Vector3d wheel(FlexSpan span, int t, double offset) {
        var tangent = span.tangent(t);
        return span.point(t).add(-offset * tangent.z, -.375, offset * tangent.x);
    }

    /** Match the renderer's plan to independent live entity positions and reject duplicated or collectible displays. */
    private void displays(boolean present) {
        var expected = new HashMap<Vector3d, ItemDisplays.Shown>();
        for (var line : lines) {
            if (line.route == null) continue;
            for (var entry : line.route.spans().entrySet()) {
                var wanted = present && (line.exit == SOUTH || line.gauge == STANDARD)
                    ? FlexRails.layout(entry.getValue(), line.gauge) : List.<ItemDisplays.Shown>of();
                var live = FlexRails.parts(world, entry.getKey());
                test.expect(wanted.equals(live), line.label + " expected " + wanted.size() + " visible pieces at "
                    + BlockPos.toString(entry.getKey()) + ", got " + live.size());
                for (var piece : wanted) test.expect(expected.put(piece.at(), piece) == null, "distinct rail pieces");
            }
        }
        var query = Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var pose = chunk.getComponent(i, TransformComponent.getComponentType());
                var p = pose.getPosition();
                if (p.x < x(origin) || p.x > x(origin) + 31 || Math.abs(p.y - y(origin)) > 1
                        || p.z < z(origin) || p.z > z(origin) + 27) continue;
                var item = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                if (item == null || !item.getItemId().contains("_Flex_")) continue;
                var wanted = expected.remove(p);
                var scale = chunk.getComponent(i, EntityScaleComponent.getComponentType());
                var type = chunk.getArchetype();
                test.expect(wanted != null && item.getItemId().equals(wanted.item().getItemId())
                        && Math.cos(wanted.yaw() - pose.getRotation().yaw()) > .99999
                        && scale != null && scale.getScale() == 2 && item.getOverrideDroppedItemAnimation()
                        && type.contains(PreventPickup.getComponentType()) && type.contains(PreventItemMerging.getComponentType())
                        && type.contains(Intangible.getComponentType()) && type.contains(EntityStore.REGISTRY.getNonSerializedComponentType()),
                    "one display-only " + item.getItemId() + " at " + p);
            }
        });
        test.expect(expected.isEmpty(), expected.size() + " missing freeform rail pieces");
    }

    private PlaceBlockEvent place(PretendPlayer visitor, long p, ItemStack held, Direction front) {
        var actor = visitor.ref().getReference();
        var event = new PlaceBlockEvent(world.getChunkStore(), held, new Vector3i(x(p), y(p), z(p)), facing(front));
        actor.getStore().invoke(actor, event);
        return event;
    }

    /** Place through the real event system without any selected builder anchor. */
    private void manual(PretendPlayer visitor, ItemContainer items, short slot) {
        long base = offset(origin, 15, 0, 15);
        long beside = offset(base, SOUTH);
        long joint = offset(base, EAST);
        for (long p : new long[]{base, beside, joint}) track(offset(p, DOWN), "Rock_Stone", NORTH);
        track(base, Railways.WIDE_TRACK.get(STRAIGHT), EAST);
        try {
            for (int gauge : List.of(COMPACT, STANDARD, WIDE)) {
                var held = new ItemStack(Railways.track(gauge).get(STRAIGHT), 3);
                items.setItemStackForSlot(slot, held, false);
                for (Direction front : List.of(NORTH, EAST)) {
                    var event = place(visitor, beside, held, front);
                    test.expect(event.isCancelled() && held.equals(items.getItemStack(slot)) && rail(beside) == null
                            && rail(base) != null && rail(base).gauge() == WIDE,
                        "manual " + held.getItemId() + " facing " + front + " cannot cross the wide sleeper ends");
                }
            }
            var next = new ItemStack(Railways.WIDE_TRACK.get(DETECTOR), 2);
            items.setItemStackForSlot(slot, next, false);
            test.expect(!place(visitor, joint, next, EAST).isCancelled() && next.equals(items.getItemStack(slot)),
                "an aligned detector remains available for native placement");
        } finally {
            erase(base);
            erase(beside);
            erase(joint);
            for (long p : new long[]{base, beside, joint}) erase(offset(p, DOWN));
        }
    }

    private void aimGround(PretendPlayer visitor, Line line, long end, ItemStack stock) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var eye = BlockHit.eye(store, actor);
        if (!test.expect(eye != null, "aim at a ground extension")) return;
        head.setRotation(Rotation3f.lookAt(eye, center(end).sub(0, .5, 0)));
        var hit = WorkshopAim.trace(world, eye, new Vector3d(head.getDirection()), WorkshopAim.REACH);
        var tile = new Vector3i(x(end), y(end) - 1, z(end));
        test.expect(tile.equals(hit) && BlockHit.of(world, store, actor, tile).face() == UP,
            "the player's ray reaches the top of " + tile + ", saw " + hit);
        visitor.forgetParticles();
        TrackBuilder.use(world, visitor.ref(), line.from, stock, false);
    }

    /** The player switches rolls with a build pending, cancels one selection and then accepts a new preview. */
    void use(PretendPlayer visitor, Runnable then) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var items = bar.getInventory();
        var player = store.getComponent(actor, Player.getComponentType());
        var mode = player.getGameMode();
        var movement = store.getComponent(actor, MovementStatesComponent.getComponentType());
        boolean wasSprinting = movement.getMovementStates().sprinting;
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var look = new Rotation3f(head.getRotation());
        var home = new Vector3d(store.getComponent(actor, TransformComponent.getComponentType()).getPosition());
        byte active = bar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var before = items.getItemStack(slot);
        var line = lines.stream().filter(l -> l.gauge == STANDARD && l.exit == EAST).findFirst().orElseThrow();
        line.anchors();
        var stand = offset(line.from, 3, 0, 1);
        track(offset(stand, DOWN), "Rock_Stone", NORTH);
        visitor.stand(x(stand) + .5, y(stand), z(stand) + .5);
        if (mode != GameMode.Adventure) Player.setGameMode(actor, GameMode.Adventure, store);
        if (active < 0) bar.setActiveSlot((byte) slot, actor, store);
        var stock = new ItemStack(line.stock, line.cost);
        var other = new ItemStack(Railways.WIDE_TRACK.get(STRAIGHT), line.cost);
        test.later(3, () -> {
            manual(visitor, items, slot);
            items.setItemStackForSlot(slot, stock, false);
            test.expect(TrackBuilder.use(world, visitor.ref(), line.from, stock, false)
                    && TrackBuilder.use(world, visitor.ref(), line.to, stock, false),
                "select two standard rails");
            items.setItemStackForSlot(slot, other, false);
        });
        test.later(6, () -> {
            test.expect(other.equals(items.getItemStack(slot)), "changing the selected gauge does not spend a stale hand");
            line.report(TrackLaying.preview(world, line.from, line.to, false), "ready", line.cost);
            items.setItemStackForSlot(slot, stock, false);
            TrackBuilder.use(world, visitor.ref(), line.from, stock, false);
            TrackBuilder.use(world, visitor.ref(), line.from, stock, true);
            var eye = BlockHit.eye(store, actor);
            if (test.expect(eye != null, "aim at the destination track")) {
                head.setRotation(Rotation3f.lookAt(eye, center(line.to).sub(0, .43, 0)));
            }
            // The reference line uses the broad arc, selected while sprinting.
            movement.getMovementStates().sprinting = true;
            visitor.forgetParticles();
            test.expect(place(visitor, offset(line.from, UP), stock, EAST).isCancelled()
                    && place(visitor, offset(line.from, UP), stock, EAST).isCancelled(),
                "right-click on the first rail picks it without stacking or cancelling on a held click");
        });
        test.later(11, () -> {
            test.expect(visitor.particles().stream().filter(s -> s.startsWith("Kinetic_Glue_Select_Z ")).count() == 5 * line.cost
                    && stock.equals(items.getItemStack(slot)), "a curved preview shows the path before charging");
            test.expect(place(visitor, offset(line.to, UP), stock, EAST).isCancelled(),
                "the second rail top accepts the preview without a native placement");
        });
        // Reuse the first anchor, this time aiming at the top of a real floor tile.
        long end = offset(line.from, 3, 0, 8);
        long obstacle = offset(end, 2, 0, 0);
        test.later(19, () -> {
            line.report(TrackLaying.preview(world, line.from, line.to, false), "joined", 0);
            test.expect(ItemStack.isEmpty(items.getItemStack(slot)), "the second rail click spends exactly the previewed hand");
            displays(true);
            for (var cell : line.route.cells()) erase(cell.pos());
            erase(line.to);
            for (int dx = -1; dx <= 6; dx++) for (int dz = 0; dz <= 8; dz++) {
                long below = offset(line.from, dx, -1, dz);
                if (below != offset(stand, DOWN)) track(below, "Rock_Stone", NORTH);
            }
            track(obstacle, Railways.WIDE_TRACK.get(STRAIGHT), SOUTH);
            items.setItemStackForSlot(slot, stock, false);
        });
        test.later(22, () -> aimGround(visitor, line, end, stock));
        test.later(26, () -> {
            line.report(TrackLaying.preview(world, line.from, end, true), "blocked", 0);
            test.expect(visitor.particles().stream().anyMatch(s -> s.startsWith("Infinite_Outline_In_The_Way "))
                    && stock.equals(items.getItemStack(slot)), "a ground preview warns of the neighbouring wide track");
            test.expect(place(visitor, end, stock, SOUTH).isCancelled(), "blocked extension suppresses native placement");
        });
        test.later(29, () -> {
            var path = TrackLaying.route(world, line.from, end, true, STANDARD);
            test.expect(path.spans().size() == 10 && path.cells().stream().noneMatch(c -> rail(c.pos()) != null)
                    && rail(obstacle) != null && stock.equals(items.getItemStack(slot)),
                "blocked ground click leaves all eleven cells and the player's hand unchanged");
            TrackBuilder.use(world, visitor.ref(), line.from, stock, true);
            erase(obstacle);
        });
        test.later(31, () -> aimGround(visitor, line, end, stock));
        test.later(35, () -> {
            line.report(TrackLaying.preview(world, line.from, end, true), "ready", 11);
            test.expect(visitor.particles().stream().filter(s -> s.startsWith("Kinetic_Glue_Select_Z ")).count() == 50
                    && visitor.particles().stream().noneMatch(s -> s.startsWith("Infinite_Outline_In_The_Way "))
                    && stock.equals(items.getItemStack(slot)), "the cleared ground preview shows ten spans and a straight end");
            test.expect(place(visitor, end, stock, SOUTH).isCancelled(), "one click requests the extension only once");
        });
        test.later(40, () -> {
            try {
                line.report(TrackLaying.preview(world, line.from, end, false), "joined", 0);
                var last = rail(end);
                test.expect(last != null && last.kind() == STRAIGHT && last.gauge() == STANDARD && last.flex() == null
                        && ItemStack.isEmpty(items.getItemStack(slot)) && "Rock_Stone".equals(
                            Blocks.type(world, x(end), y(end) - 1, z(end)).getId()),
                    "one paid ground extension leaves a plain new endpoint on the original stone");
            } finally {
                if (ItemStack.isEmpty(before)) items.removeItemStackFromSlot(slot, false);
                else items.setItemStackForSlot(slot, before, false);
                if (active < 0) bar.setActiveSlot(active, actor, store);
                if (player.getGameMode() != mode) Player.setGameMode(actor, mode, store);
                movement.getMovementStates().sprinting = wasSprinting;
                head.setRotation(look);
                visitor.stand(home.x, home.y, home.z);
                clear();
            }
        });
        test.later(48, () -> {
            displays(false);
            test.expect(sweep() == 0, "clearing the freeform lines leaves no loose display items");
            new TracksideTests(test, world, offset(origin, 12, 13, 6)).run(visitor, then);
        });
    }
}
