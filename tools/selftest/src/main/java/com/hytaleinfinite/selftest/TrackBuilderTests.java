package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.CurveRecovery;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailGrade;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.TrackBeds;
import com.hytaleinfinite.kinetic.rail.TrackLaying;
import java.util.ArrayList;
import java.util.Arrays;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** Run all three gauges through the same permission, inventory and placement path as a player. */
final class TrackBuilderTests {
    private final SelfTest test;
    private final World world;
    private final long origin;

    TrackBuilderTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        origin = pack(x, y, z);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::anchors);
        test.step(9, this::bedWidths);
        test.step(12, this::straightBeds);
        test.step(14, this::refusals);
        test.step(20, this::permission);
        test.step(28, this::build);
        test.step(40, this::check);
        test.step(48, this::clear);
        test.step(57, this::surfaceBed);
        for (boolean bend : new boolean[]{false, true}) {
            long center = p(bend ? 22 : 8, 8, 11);
            int shift = bend ? 2 : 0;
            test.step(60, () -> secondLine(center, bend));
            test.step(76, () -> crossingCart(offset(center, -6, 0, -shift), true));
            // The second S-bend is sixteen cells long. A coasting cart takes about seven seconds.
            test.step(123, () -> crossingCart(offset(center, shift, 0, bend ? -6 : -5), true));
            if (bend) test.step(288, () -> {
                boolean passed = false;
                String position = "";
                for (int i = -2; i <= 2; i++) for (int j = -6; j <= 6; j++) {
                    var here = rail(offset(center, i, 0, j));
                    if (here == null || !here.occupied() || here.gauge() != COMPACT) continue;
                    passed |= j > 0 && !here.derailed() && here.speed() > 0;
                    position = i + "/" + j + " speed " + here.speed();
                }
                test.expect(passed, "the second cart cleared the two-curve crossing at its own gauge · " + position);
            });
            test.step(350, () -> {
                var first = rail(offset(center, 6, 0, shift));
                test.expect(first.occupied() && !first.derailed() && (first.parked() || first.speed() > 0),
                    "the eastbound cart reached its receiver · parked=" + first.parked()
                        + " phase=" + first.phase() + " speed=" + first.speed());
            });
            test.step(370, () -> {
                crossingCart(offset(center, 6, 0, shift), false);
                crossingCart(offset(center, -shift, 0, bend ? 6 : 5), false);
                var refund = new SimpleItemContainer((short) 1);
                int denied = CurveRecovery.remove(world, center, null, refund, event -> event.setCancelled(true));
                test.expect(denied == 0 && refund.isEmpty() && rail(center).layered(), "a cancelled wrench action keeps both routes");
                int recovered = CurveRecovery.remove(world, center, null, refund, event -> {});
                test.expect(recovered == 1 && !rail(center).layered() && (rail(center).flex() != null) == bend
                    && RailGrade.joins(world, center, NORTH, offset(center, NORTH))
                    && RailGrade.joins(world, center, SOUTH, offset(center, SOUTH))
                    && new ItemStack(Railways.track(bend ? STANDARD : WIDE).get(STRAIGHT)).equals(refund.getItemStack((short) 0)),
                    "recover only the added gauge and keep both original joints · " + recovered);
                for (int i = -6; i <= 6; i++) for (int j = -6; j <= 6; j++) {
                    long pos = offset(center, i, 0, j);
                    if (rail(pos) != null) erase(pos);
                }
            });
        }
        test.step(67, this::waterTrack);
        test.step(78, this::launch);
        for (int i = 100; i < 269; i++) test.step(i, this::wetCart);
        // The loaded cart loses momentum over the sixteen-block crossing.
        test.step(301, this::ashore);
        test.step(304, this::clearBed);
        test.step(312, () -> {
            track(p(4, 3, 4), TRACK.get(STRAIGHT), EAST);
            track(p(14, 3, 14), TRACK.get(STRAIGHT), SOUTH);
        });
        test.step(320, this::sizeChoice);
        test.step(336, () -> {
            for (int i = 4; i <= 14; i++) for (int k = 4; k <= 14; k++)
                if (rail(p(i, 3, k)) != null) erase(p(i, 3, k));
        });
        test.step(343, this::bridges);
        test.step(358, this::pave);
        test.step(368, this::recoverBend);
        test.step(372, this::clearBridges);
        test.step(380, this::diagonal);
        test.step(382, this::corners);
        test.step(387, this::rollDiagonal);
        for (int g = COMPACT; g <= WIDE; g++) {
            int gauge = g;
            for (boolean diamond : new boolean[]{false, true}) {
                long cross = p(diamond ? 22 : 8, 8 + 2 * g, 11);
                test.step(377, () -> crossing(cross, gauge, diamond));
                test.step(390, () -> crossingCart(offset(cross, -5, 0, -4), true));
                test.step(490, () -> crossingCart(offset(cross, diamond ? 4 : 0, 0, -5), true));
                test.step(764, () -> {
                    crossingCart(offset(cross, 5, 0, 4), false);
                    crossingCart(offset(cross, diamond ? -4 : 0, 0, 5), false);
                    int removed = CurveRecovery.remove(world, offset(cross, -1, 0, -1),
                        new ItemStack("Infinite_Wrench"), new SimpleItemContainer((short) 7), event -> {});
                    test.expect(removed == 4 && rail(cross) != null && rail(cross).shape() == CROSSING
                        && rail(offset(cross, 1, 0, 1)) != null, "recover one diagonal approach up to the crossing · " + removed);
                    for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
                        long pos = offset(cross, dx, 0, dz);
                        if (rail(pos) != null) erase(pos);
                    }
                });
            }
        }
        for (int i = 388; i < 650; i++) test.step(i, this::diagonalDistance);
        test.step(680, () -> {
            test.expect(measured > 6 && Math.abs(measured - integrated) < .21,
                "wheel distance follows the speedometer across diagonal joints · " + measured + " / " + integrated);
            var receiver = rail(p(14, 4, 15));
            String location = "";
            for (int x = 4; x <= 14; x++) for (int z = 5; z <= 15; z++) {
                var track = rail(p(x, 4, z));
                if (track != null && track.occupied()) location = x + ", " + z + " heading " + track.heading();
            }
            test.expect(receiver != null && receiver.parked(), "cart ran the full diagonal into the far assembly clamp · " + location);
            if (receiver != null && receiver.parked()) RailOrders.use(world, x(origin) + 14, y(origin) + 4, z(origin) + 15,
                new SimpleItemContainer((short) 1), (short) 0, true);
            for (int g = COMPACT; g <= WIDE; g++) {
                var end = p(24, 2 + 2 * g, 14);
                var car = rail(end);
                test.expect(car != null && car.parked(), "a cart leaves the diagonal on gauge " + g + " and reaches the clamp");
                if (car != null && car.parked()) RailOrders.use(world, x(end), y(end), z(end),
                    new SimpleItemContainer((short) 1), (short) 0, true);
            }
            clearBridges();
        });
        return 765;
    }

    private void secondLine(long center, boolean bend) {
        var base = Railways.track(bend ? COMPACT : STANDARD);
        int added = bend ? STANDARD : WIDE;
        var ids = Railways.track(added);
        if (bend) {
            long start = offset(center, 2, 0, -6), end = offset(center, -2, 0, 6);
            track(start, base.get(STRAIGHT), SOUTH);
            track(end, base.get(ASSEMBLER), SOUTH);
            var stock = new SimpleItemContainer((short) 1);
            stock.setItemStackForSlot((short) 0, new ItemStack(base.get(STRAIGHT), 15));
            var laid = TrackLaying.lay(world, start, end, false, stock, event -> {});
            if (!test.expect(laid.status().equals("built") && rail(center) != null && rail(center).flex() != null,
                    "fit the original bend before the second curve · " + laid)) return;
        } else {
            for (int i = -5; i <= 5; i++)
                track(offset(center, 0, 0, i), base.get(i == 5 ? ASSEMBLER : STRAIGHT), SOUTH);
        }
        int shift = bend ? 2 : 0;
        long a = offset(center, -6, 0, -shift), b = offset(center, 6, 0, shift);
        track(a, ids.get(STRAIGHT), EAST);
        track(b, ids.get(ASSEMBLER), EAST);
        var plan = TrackLaying.route(world, a, b, false, added);
        int cost = plan.cells().size();
        if (!test.expect(cost >= 11 && (!bend || !plan.spans().isEmpty()),
                "plan a second line across live track · bend=" + bend + " · " + plan.problem())) return;
        var stock = new SimpleItemContainer((short) 1);
        var paid = new ItemStack(ids.get(STRAIGHT), cost);
        stock.setItemStackForSlot((short) 0, paid);
        var denied = TrackLaying.lay(world, a, b, false, stock, event -> {
            if (event.getTargetBlock().x == x(center)) event.setCancelled(true);
        });
        test.expect(denied.status().equals("denied") && paid.equals(stock.getItemStack((short) 0))
                && !rail(center).layered(), "protect the original rail and the whole held stack · " + denied);
        var laid = TrackLaying.lay(world, a, b, false, stock, event -> {});
        if (!test.expect(laid.status().equals("built") && rail(center).layered() && stock.isEmpty(),
                "pay once for each rail including the crossing · " + laid + " bend=" + bend)) return;
        var restored = Rail.CODEC.decode(Rail.CODEC.encode(rail(center), new ExtraInfo()), new ExtraInfo());
        test.expect(restored.layered() && restored.flex().equals(rail(center).flex())
                && restored.gauge(EAST) == added && restored.gauge(NORTH) == (bend ? COMPACT : STANDARD)
                && restored.contents().equals(java.util.List.of(new ItemStack(ids.get(STRAIGHT))))
                && RailOrders.alignCrossing(world, center) == -1,
            "save both paths and recover exactly the added rail on break");
        var again = TrackLaying.preview(world, a, b, false);
        test.expect(again.status().equals("joined") && again.count() == 0, "reuse a paid second path · " + again);
    }

    private void crossing(long center, int gauge, boolean diamond) {
        var ids = Railways.track(gauge);
        track(center, ids.get(CROSSING), NORTH);
        for (int mode = 1; mode <= (diamond ? 5 : 1); mode++) {
            int actual = RailOrders.alignCrossing(world, center);
            test.expect(mode == actual, "set free crossing layout " + mode + " on gauge " + gauge + " · " + actual);
        }
        var crossing = rail(center);
        if (!test.expect(crossing != null && crossing.flex() != null && crossing.flex().crossing(),
                "angled crossing has two paths")) return;
        var copy = Rail.CODEC.decode(Rail.CODEC.encode(crossing, new ExtraInfo()), new ExtraInfo());
        test.expect(copy.flex().equals(crossing.flex()) && com.hytaleinfinite.kinetic.rail.FlexRails.layout(copy.flex(), gauge)
            .stream().map(p -> p.yaw()).distinct().count() >= 4, "both pairs of rails render after loading a crossing");
        var stock = new SimpleItemContainer((short) 2);
        stock.setItemStackForSlot((short) 0, new ItemStack(ids.get(STRAIGHT), 16));
        for (int path = 0; path < 2; path++) {
            int dx = path == 0 ? 5 : diamond ? -4 : 0;
            int dz = path == 0 ? 4 : 5;
            Direction axis = path == 0 ? EAST : SOUTH;
            long start = offset(center, -dx, 0, -dz), end = offset(center, dx, 0, dz);
            track(start, ids.get(STRAIGHT), axis);
            track(end, ids.get(ASSEMBLER), axis);
            expect(TrackLaying.lay(world, start, center, false, stock, event -> {}), "built", 4);
            expect(TrackLaying.lay(world, center, end, false, stock, event -> {}), "built", 4);
        }
        test.expect(stock.isEmpty() && RailOrders.alignCrossing(world, center) == -1 && copy.flex().equals(crossing.flex()),
            "connected crossing refuses to rotate a live socket · " + gauge + "/" + diamond);
    }

    private void crossingCart(long pos, boolean launch) {
        var hand = new SimpleItemContainer((short) 1);
        if (launch) hand.setItemStackForSlot((short) 0, new ItemStack(CartWorks.CART));
        var result = RailOrders.use(world, x(pos), y(pos), z(pos), hand, (short) 0, true);
        if (launch && result == RailOrders.Result.PARKED) result = RailOrders.use(world, x(pos), y(pos), z(pos), hand, (short) 0, false);
        test.expect(result == (launch ? RailOrders.Result.RELEASED : RailOrders.Result.RECOVERED),
            (launch ? "launch" : "collect") + " a cart through angled crossing · " + x(pos) + "/" + y(pos) + "/" + z(pos)
                + " · " + result + (result != RailOrders.Result.BUSY ? "" : " phase " + rail(pos).phase()
                + " speed " + rail(pos).speed() + " brake " + rail(pos).parked() + " derailed " + rail(pos).derailed()));
    }

    private double begin = Double.NaN, measured, integrated;

    private void diagonalDistance() {
        for (int i = 18; i <= 23; i++) {
            Rail here = rail(p(i, 2, i - 12));
            if (here == null || !here.occupied()) continue;
            double distance = (i + here.phase() / 12.0) * Math.sqrt(2);
            if (Double.isNaN(begin)) begin = distance;
            else integrated += here.speed() / Math.max(1, world.getTps());
            measured = distance - begin;
        }
    }

    private void corners() {
        var stock = supply(10);
        for (int g = COMPACT; g <= WIDE; g++) {
            int h = 2 + 2 * g;
            var ids = Railways.track(g);
            long start = p(16, h, 5), a = p(20, h, 8), b = p(22, h, 10), end = p(24, h, 14);
            track(start, ids.get(STRAIGHT), EAST);
            track(end, ids.get(ASSEMBLER), SOUTH);
            expect(TrackLaying.lay(world, start, a, true, stock, TrackLaying.Shape.DIAGONAL, null, event -> {}), "built", 4);
            if (rail(a) == null) continue;
            expect(TrackLaying.lay(world, a, b, true, stock, event -> {}), "built", 2);
            if (rail(b) == null) continue;
            expect(TrackLaying.lay(world, b, end, false, stock, event -> {}), "built", 3);
            long middle = p(21, h, 9);
            var saved = Rail.CODEC.decode(Rail.CODEC.encode(rail(middle), new ExtraInfo()), new ExtraInfo());
            test.expect(saved.flex() != null && saved.flex().angled() && saved.flex().equals(rail(middle).flex())
                && RailGrade.step(world, a, EAST) == middle && RailGrade.step(world, b, WEST) == middle
                && RailGrade.joins(world, a, EAST, middle) && RailGrade.joins(world, middle, WEST, a)
                && !RailGrade.joins(world, a, EAST, offset(a, EAST)), "saved corner sockets agree across a full diagonal joint");
            erase(middle);
            expect(TrackLaying.lay(world, b, a, false, stock, event -> {}), "built", 1);
            test.expect(RailGrade.joins(world, a, EAST, middle) && RailGrade.joins(world, middle, EAST, b),
                "repair the angled track from the opposite end on gauge " + g);
        }
    }

    private void diagonal() {
        long first = p(4, 4, 5), last = p(14, 4, 15);
        track(first, TRACK.get(STRAIGHT), EAST);
        track(last, TRACK.get(ASSEMBLER), SOUTH);
        var shape = TrackLaying.Shape.DIAGONAL;
        var items = supply(20);
        expect(TrackLaying.lay(world, first, offset(last, 2, 0, 0), true, items, shape, null,
            event -> test.fail("skew target asked permission")), "diagonal", 0);
        var route = TrackLaying.route(world, first, last, false, COMPACT, shape);
        var back = TrackLaying.route(world, last, first, false, COMPACT, shape);
        if (!test.expect(route.spans().size() == 19 && route.spans().keySet().equals(back.spans().keySet()),
                "nineteen spans with the same owners both ways")) return;
        var spans = new ArrayList<>(route.spans().values());
        for (int i = 0; i < spans.size(); i++) {
            var span = spans.get(i);
            var opposite = back.spans().get(route.cells().get(i).pos());
            test.expect(span.point(.2).distance(opposite.point(.8)) < 1e-6
                && (i == 0 || span.point(0).distance(spans.get(i - 1).point(1)) < 1e-6
                    && span.tangent(0).normalize().distance(spans.get(i - 1).tangent(1).normalize()) < 1e-6),
                "a continuous reversible diagonal at joint " + i);
            if (i >= 2 && i < spans.size() - 2) {
                var tangent = span.tangent(.5).normalize();
                test.expect(Math.abs(tangent.x - tangent.z) < 1e-6 && tangent.x > .7
                    && tangent.distance(span.tangent(0).normalize()) < 1e-6
                    && tangent.distance(span.tangent(1).normalize()) < 1e-6, "constant 45 degree bearing at " + i);
            }
        }
        expect(TrackLaying.lay(world, first, last, false, items, shape, null, event -> {}), "built", 19);
        long middle = route.cells().get(9).pos();
        if (!test.expect(rail(middle) != null && rail(middle).flex() != null, "installed a diagonal bed")) return;
        var saved = Rail.CODEC.decode(Rail.CODEC.encode(rail(middle), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.flex().equals(spans.get(9)), "diagonal geometry survives a rail save");
        erase(middle);
        expect(TrackLaying.lay(world, last, first, false, items, event -> {}), "built", 1);
        test.expect(ItemStack.isEmpty(items.getItemStack((short) 0)), "repair from the far end needs one rail");
    }

    private void rollDiagonal() {
        long first = p(4, 4, 5);
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack(CartWorks.CART));
        test.expect(RailOrders.use(world, x(first), y(first), z(first), hand, (short) 0, true) == RailOrders.Result.PARKED
            && RailOrders.use(world, x(first), y(first), z(first), hand, (short) 0, false) == RailOrders.Result.RELEASED,
            "start a cart toward the diagonal");
        for (int g = COMPACT; g <= WIDE; g++) {
            long start = p(16, 2 + 2 * g, 5);
            hand.setItemStackForSlot((short) 0, new ItemStack(CartWorks.CART));
            test.expect(RailOrders.use(world, x(start), y(start), z(start), hand, (short) 0, true) == RailOrders.Result.PARKED
                && RailOrders.use(world, x(start), y(start), z(start), hand, (short) 0, false) == RailOrders.Result.RELEASED,
                "roll from a straight through two 45 degree transitions on gauge " + g);
        }
    }

    private void recoverBend() {
        long first = p(17, 4, 7), last = p(24, 4, 14);
        var wrench = new ItemStack("Infinite_Wrench");
        var bag = new SimpleItemContainer((short) 3);
        int[] calls = {0};
        int count = CurveRecovery.remove(world, first, wrench, bag, e -> {
            if (++calls[0] == 14) e.setCancelled(true);
        });
        test.expect(count == 0 && calls[0] == 14 && bag.isEmpty() && rail(first) != null && rail(last) != null,
            "a late protection veto preserves the entire bend and pays nothing · " + calls[0]);
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack(CartWorks.CART));
        test.expect(RailOrders.use(world, x(last), y(last), z(last), hand, (short) 0, true) == RailOrders.Result.PARKED
            && CurveRecovery.remove(world, first, wrench, bag, e -> test.fail("occupied removal asked permission")) == 0
            && rail(first) != null && bag.isEmpty(), "a parked frame at the far joint protects the bend");
        RailOrders.use(world, x(last), y(last), z(last), hand, (short) 0, true);
        count = CurveRecovery.remove(world, last, wrench, bag, e -> {});
        test.expect(count == 15 && rail(first) == null && rail(last) == null
            && rail(p(16, 4, 7)) != null && rail(p(24, 4, 15)) != null
            && is(p(17, 3, 7), "Rock_Stone_Brick") && new ItemStack(TRACK.getFirst(), 15).equals(bag.getItemStack((short) 0)),
            "recover fifteen straight rail items from the far end, leaving anchors and roadbed · " + count);
        test.expect(CurveRecovery.remove(world, first, wrench, bag, e -> {}) == 0
            && new ItemStack(TRACK.getFirst(), 15).equals(bag.getItemStack((short) 0)), "a stale end cannot repay a curve");
    }

    private void clearBridges() {
        for (int i = 2; i <= 26; i++) for (int j = 7; j >= 2; j--) for (int k = 4; k <= 20; k++) {
            long pos = p(i, j, k);
            if (Blocks.type(world, x(pos), y(pos), z(pos)) != com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY) erase(pos);
        }
    }

    private void bridges() {
        clearBridges();
        for (int lane : new int[]{6, 12, 18}) {
            track(p(3, 4, lane), TRACK.get(STRAIGHT), EAST);
            track(p(9, lane == 18 ? 6 : 4, lane), TRACK.get(STRAIGHT), EAST);
        }
        track(p(16, 4, 7), TRACK.get(STRAIGHT), EAST);
        track(p(24, 4, 15), TRACK.get(STRAIGHT), SOUTH);
        track(p(5, 3, 5), "Rock_Basalt", NORTH);
    }

    private SimpleItemContainer materials(String id, int count, int rails) {
        var items = supply(rails);
        items.setItemStackForSlot((short) 1, new ItemStack(id, count));
        return items;
    }

    private boolean is(long pos, String id) {
        return id.equals(Blocks.type(world, x(pos), y(pos), z(pos)).getId());
    }

    private void pave() {
        long a = p(3, 4, 6), b = p(9, 4, 6);
        String stone = "Rock_Stone_Brick", beam = "Kinetic_Steel_Girder", slab = "Rock_Stone_Brick_Half";
        var items = materials(stone, 13, 5);
        expect(TrackLaying.lay(world, a, b, false, items, false, stone, event -> test.fail("short order asked for a placement")), "paving", 14);
        items.setItemStackForSlot((short) 1, new ItemStack(stone, 14));
        expect(TrackLaying.lay(world, a, b, false, items, false, stone, event -> {
            if (event.getTargetBlock().x == x(a) + 5 && event.getTargetBlock().y == y(a) - 1) event.setCancelled(true);
        }), "denied", 0);
        test.expect(items.getItemStack((short) 1).getQuantity() == 14 && items.getItemStack((short) 0).getQuantity() == 5
            && rail(p(4, 4, 6)) == null && !is(p(4, 3, 6), stone), "an underlay veto leaves both stacks and both layers untouched");
        expect(TrackLaying.lay(world, a, b, false, items, false, stone, event -> {}), "built", 5);
        boolean exact = true;
        for (int i = 4; i <= 8; i++) for (int k = 5; k <= 7; k++)
            exact &= is(p(i, 3, k), i == 5 && k == 5 ? "Rock_Basalt" : stone);
        test.expect(exact && ItemStack.isEmpty(items.getItemStack((short) 0)) && ItemStack.isEmpty(items.getItemStack((short) 1)),
            "three-wide roadbed reuses existing support without charging for it");

        var girders = materials(beam, 5, 5);
        expect(TrackLaying.lay(world, p(3, 4, 12), p(9, 4, 12), false, girders, false, beam, event -> {}), "built", 5);
        long middle = p(6, 3, 12);
        test.expect(is(middle, beam) && !is(p(6, 3, 13), beam)
            && Math.abs(Blocks.rotate(Blocks.rotation(world, x(middle), y(middle), z(middle)), 0, 0, -1).x) == 1
            && ItemStack.isEmpty(girders.getItemStack((short) 1)), "one girder per rail runs along the bridge");

        var ramp = materials(slab, 15, 5);
        expect(TrackLaying.lay(world, p(3, 4, 18), p(9, 6, 18), false, ramp, false, slab, event -> {}), "built", 5);
        test.expect(ItemStack.isEmpty(ramp.getItemStack((short) 1)), "fifteen upper slabs follow five rising rails");

        var turn = materials(stone, 64, 15);
        var supports = new java.util.HashSet<Long>();
        expect(TrackLaying.lay(world, p(16, 4, 7), p(24, 4, 15), false, turn, true, stone, event -> {
            var t = event.getTargetBlock();
            if (t.y == y(origin) + 3) test.expect(supports.add(pack(t.x, t.y, t.z)), "each bend support requested once");
        }), "built", 15);
        test.expect(supports.size() > 15 && turn.getItemStack((short) 1).getQuantity() == 64 - supports.size()
            && supports.stream().allMatch(pos -> is(pos, stone)), "both bend shoulders are paved and shared cells are only paid once");
    }

    private void sizeChoice() {
        long a = p(4, 3, 4), b = p(14, 3, 14);
        var small = TrackLaying.route(world, a, b, false, COMPACT, false);
        var large = TrackLaying.route(world, a, b, false, COMPACT, true);
        var back = TrackLaying.route(world, b, a, false, COMPACT, false);
        test.expect(small.problem() == null && small.cells().size() == 19 && !small.spans().isEmpty()
            && small.spans().size() < large.spans().size() && large.spans().size() == 19
            && back.spans().keySet().equals(small.spans().keySet()), "a short bend leaves straight approaches in both directions · "
                + small.spans().size() + " / " + large.spans().size());
        expect(TrackLaying.lay(world, a, b, false, supply(19), false, event -> {}), "built", 19);
        test.expect(rail(p(6, 3, 4)) != null && rail(p(6, 3, 4)).flex() == null,
            "the actual line keeps a straight run to the tight corner");
        expect(TrackLaying.lay(world, b, a, false, supply(1), true, event -> test.fail("curve was redrawn")), "joined", 0);
    }

    private boolean crossed;

    private long bedCell(int i) { return p(i, 4, 14); }

    private void clearBed() {
        for (int i = 1; i <= 21; i++) for (int j = 7; j >= 2; j--) for (int k = 12; k <= 16; k++) {
            long pos = p(i, j, k);
            if (Fluids.fluid(world, x(pos), y(pos), z(pos)) != null) Fluids.set(world, x(pos), y(pos), z(pos), null, 0);
            if (Blocks.type(world, x(pos), y(pos), z(pos)) != com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY) erase(pos);
        }
    }

    private void surfaceBed() {
        clearBed();
        for (int i = 1; i <= 21; i++) {
            test.place(x(origin) + i, y(origin) + 3, z(origin) + 14, "Soil_Grass", UP);
            for (int edge : new int[] {13, 15}) for (int h = 4; h < 7; h++)
                test.place(x(origin) + i, y(origin) + h, z(origin) + edge, "Rock_Stone", UP);
        }
        for (int i : new int[] {1, 21}) for (int h = 4; h < 7; h++)
            test.place(x(origin) + i, y(origin) + h, z(origin) + 14, "Rock_Stone", UP);
        track(bedCell(3), TRACK.get(STRAIGHT), EAST);
        track(bedCell(19), TRACK.get(ASSEMBLER), EAST);
        test.place(x(origin) + 5, y(origin) + 4, z(origin) + 14, "Plant_Grass_Lush", UP);
        test.place(x(origin) + 6, y(origin) + 4, z(origin) + 14, "Plant_Flower_Common_White", UP);
        test.place(x(origin) + 7, y(origin) + 4, z(origin) + 14, "Soil_Snow_Half", UP);
    }

    private void waterTrack() {
        long first = bedCell(3), last = bedCell(19), water = bedCell(11);
        var items = supply(15);
        test.expect(Fluids.set(world, x(water), y(water), z(water), "Water_Source", 9), "flood the track bed");
        expect(TrackLaying.lay(world, first, last, false, items, event -> {
            if (event.getTargetBlock().x == x(origin) + 17) event.setCancelled(true);
        }), "denied", 0);
        test.expect("Plant_Grass_Lush".equals(Blocks.type(world, x(origin) + 5, y(first), z(first)).getId())
            && "Plant_Flower_Common_White".equals(Blocks.type(world, x(origin) + 6, y(first), z(first)).getId())
            && "Soil_Snow_Half".equals(Blocks.type(world, x(origin) + 7, y(first), z(first)).getId())
            && items.getItemStack((short) 0).getQuantity() == 15, "late veto leaves all three covers and all paid rails untouched");
        expect(TrackLaying.lay(world, first, last, false, items, event -> {}), "built", 15);
        test.expect(isTrack(bedCell(5), COMPACT, STRAIGHT) && isTrack(bedCell(6), COMPACT, STRAIGHT)
            && isTrack(bedCell(7), COMPACT, STRAIGHT) && isTrack(water, COMPACT, STRAIGHT)
            && Fluids.isWater(Fluids.fluid(world, x(water), y(water), z(water)))
            && Fluids.level(world, x(water), y(water), z(water)) == 9, "one continuous line replaces low cover and leaves source water");
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack(CartWorks.CART));
        test.expect(RailOrders.use(world, x(first), y(first), z(first), hand, (short) 0, true) == RailOrders.Result.PARKED,
            "park on the shore");
        test.place(x(first), y(first) + 1, z(first), "Wood_Hardwood_Planks", UP);
        test.place(x(first), y(first) + 2, z(first), "Rock_Stone_Brick", UP);
    }

    private void launch() {
        long first = bedCell(3), water = bedCell(11);
        test.expect(Bonds.join(world, offset(first, UP), offset(first, 0, 2, 0)) == 1
            && WagonBody.attach(world, first, false) == 2, "secure a two-block mast for the crossing");
        for (int h = 1; h <= 2; h++) test.expect(Fluids.set(world, x(water), y(water) + h, z(water), "Water_Source", 9),
            "submerge the whole moving mast");
        test.expect(RailOrders.use(world, x(first), y(first), z(first), new SimpleItemContainer((short) 1), (short) 0, false)
            == RailOrders.Result.RELEASED, "release toward the flooded section");
    }

    private void wetCart() {
        long water = bedCell(11);
        if (rail(water) != null && rail(water).body() != null && Fluids.isWater(Fluids.fluid(world, x(water), y(water) + 1, z(water))))
            crossed = true;
    }

    private void ashore() {
        long last = bedCell(19);
        var dest = rail(last);
        test.expect(crossed, "the two-block mast travelled submerged through the water source");
        test.expect(dest != null && dest.parked() && dest.body() == null
            && "Wood_Hardwood_Planks".equals(Blocks.type(world, x(last), y(last) + 1, z(last)).getId())
            && "Rock_Stone_Brick".equals(Blocks.type(world, x(last), y(last) + 2, z(last)).getId()),
            "the shore clamp stopped the coasting cart and restored both mast blocks");
        if (dest != null && dest.parked()) {
            if (dest.body() == null) Bonds.release(world, offset(last, UP));
            else com.hytaleinfinite.kinetic.rail.PackedCart.pickup(world, last, new SimpleItemContainer((short) 1));
        }
    }

    private long p(int i, int j, int k) { return offset(origin, i, j, k); }
    private Rail rail(long pos) { return Rail.at(world, x(pos), y(pos), z(pos)); }

    private boolean isTrack(long pos, int gauge, int kind) {
        var piece = rail(pos);
        return piece != null && piece.gauge() == gauge && piece.kind() == kind;
    }

    private void clear() {
        clearRun(3);
        clearRun(17);
        erase(p(3, 2, 10));
        erase(p(3, 2, 14));
        erase(p(3, 2, 18));
        for (int gauge = COMPACT; gauge <= WIDE; gauge++) {
            long start = bed(gauge);
            for (int i = 0; i <= 9; i++) erase(offset(start, i, 0, 0));
            for (int k = 1; k <= 3; k++) erase(offset(start, 4, 0, k));
        }
    }

    private void clearRun(int start) {
        for (int i = start; i <= start + 10; i++) {
            for (int j = 2; j <= 6; j++) {
                erase(p(i, j, 4));
                erase(p(i, j, 20));
            }
            erase(p(i, 2, 26));
        }
        for (int k = 5; k <= 12; k++) erase(p(start + 10, 4, k));
    }

    private void erase(long pos) { Blocks.place(world, x(pos), y(pos), z(pos), "air", RotationTuple.NONE); }

    static RotationTuple facing(Direction face) {
        return Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Blocks.rotate(r, 0, 1, 0).y == 1 && Direction.of(Blocks.rotate(r, 0, 0, -1)) == face)
            .findFirst().orElseThrow();
    }

    private void track(long pos, String id, Direction face) {
        test.expect(Blocks.place(world, x(pos), y(pos), z(pos), id, facing(face)), "place builder anchor " + id);
    }

    private long bed(int gauge) { return p(8, 10, 6 + gauge * 8); }

    /** Compact, standard and wide sleepers reach 11, 32 and 44 texels on either side. */
    private void bedWidths() {
        int[] half = {11, 32, 44};
        for (int gauge = COMPACT; gauge <= WIDE; gauge++) {
            var ids = Railways.track(gauge);
            long start = bed(gauge);
            track(start, ids.get(STRAIGHT), EAST);
            // Query immediately after the write, before the next traffic update.
            test.expect(!TrackBeds.canPlace(world, start, ids.get(STRAIGHT), facing(NORTH)),
                "a perpendicular rail cannot occupy the same space as " + ids.get(STRAIGHT));
            for (int kind : new int[]{STRAIGHT, DETECTOR, STOP}) {
                test.expect(TrackBeds.canPlace(world, offset(start, EAST), ids.get(kind), facing(WEST)),
                    "a matching " + ids.get(kind) + " fits end to end");
            }
            for (int next = COMPACT; next <= WIDE; next++) {
                String id = Railways.track(next).get(STRAIGHT);
                for (int distance = 1; distance <= 3; distance++) {
                    long beside = offset(start, 0, 0, distance);
                    boolean clear = distance * 32 >= half[gauge] + half[next];
                    test.expect(TrackBeds.canPlace(world, beside, id, facing(WEST)) == clear,
                        ids.get(STRAIGHT) + " beside " + id + " at " + distance + " expected clear=" + clear);
                }
            }
        }
    }

    private void straightBeds() {
        for (int gauge = COMPACT; gauge <= WIDE; gauge++) {
            var ids = Railways.track(gauge);
            long start = bed(gauge), end = offset(start, 8, 0, 0);
            var items = new SimpleItemContainer((short) 1);
            var stock = new ItemStack(ids.get(STRAIGHT), 8);
            items.setItemStackForSlot((short) 0, stock);
            // The extension's own eight cells are all clear. A neighbouring wide bed reaches into them.
            long parallel = offset(start, 4, 0, 1);
            long cross = offset(end, EAST);
            for (long conflict : new long[]{parallel, cross}) {
                track(conflict, WIDE_TRACK.get(STRAIGHT), conflict == parallel ? EAST : NORTH);
                var quote = TrackLaying.preview(world, start, end, true);
                expect(quote, "blocked", 0);
                var result = TrackLaying.lay(world, start, end, true, items,
                    event -> test.fail("an overlapping straight requested permission"));
                expect(result, "blocked", 0);
                test.expect(quote.point() == conflict && result.point() == conflict && isTrack(conflict, WIDE, STRAIGHT)
                        && stock.equals(items.getItemStack((short) 0)) && gapEmpty(start),
                    ids.get(STRAIGHT) + " overlap keeps the neighbour, the whole gap and the paid stack intact");
                erase(conflict);
            }

            // A conflicting neighbour arrives while the final placement is being approved.
            expect(TrackLaying.lay(world, start, end, true, items, event -> {
                if (event.getTargetBlock().x == x(end)) track(parallel, WIDE_TRACK.get(STRAIGHT), EAST);
            }), "changed", 0);
            test.expect(isTrack(parallel, WIDE, STRAIGHT) && gapEmpty(start) && stock.equals(items.getItemStack((short) 0)),
                "a late overhang cancels the entire " + ids.get(STRAIGHT) + " extension");
            erase(parallel);

            // The closest legal parallel track must leave a station connection buildable.
            long beside = offset(start, 4, 0, gauge + 1);
            long detector = offset(start, 4, 0, 0);
            track(beside, ids.get(STRAIGHT), WEST);
            track(detector, ids.get(DETECTOR), EAST);
            track(end, ids.get(STOP), EAST);
            expect(TrackLaying.preview(world, start, end, false), "ready", 6);
            expect(TrackLaying.lay(world, start, end, false, items, event -> {}), "built", 6);
            test.expect(stock.withQuantity(2).equals(items.getItemStack((short) 0)) && isTrack(beside, gauge, STRAIGHT)
                    && isTrack(detector, gauge, DETECTOR) && isTrack(end, gauge, STOP),
                "only the six missing pieces are paid for between the service rails");
            for (int i = 0; i < 8; i++) join(offset(start, i, 0, 0), EAST, offset(start, i + 1, 0, 0));
        }
    }

    private boolean gapEmpty(long start) {
        for (int i = 1; i <= 8; i++) {
            long pos = offset(start, i, 0, 0);
            if (rail(pos) != null || !Blocks.isClear(Blocks.type(world, x(pos), y(pos), z(pos)))) return false;
        }
        return true;
    }

    private void anchors() {
        track(p(3, 2, 4), WIDE_TRACK.get(STRAIGHT), EAST);
        track(p(9, 4, 4), WIDE_TRACK.get(DETECTOR), EAST);
        track(p(13, 4, 12), WIDE_TRACK.get(STRAIGHT), SOUTH);
        track(p(3, 2, 10), TRACK.get(STRAIGHT), SOUTH);
        track(p(3, 2, 14), WIDE_TRACK.get(STRAIGHT), SOUTH);
        track(p(4, 5, 20), TRACK.get(STRAIGHT), EAST);
        track(p(4, 2, 26), TRACK.get(STRAIGHT), EAST);
        track(p(8, 2, 26), "Kinetic_Riveted_Casing", NORTH);
        track(p(3, 2, 18), STANDARD_TRACK.get(STRAIGHT), SOUTH);
        track(p(17, 2, 4), STANDARD_TRACK.get(STRAIGHT), EAST);
        track(p(23, 4, 4), STANDARD_TRACK.get(DETECTOR), EAST);
        track(p(27, 4, 8), STANDARD_TRACK.get(STOP), SOUTH);
        track(p(27, 4, 12), STANDARD_TRACK.get(STRAIGHT), SOUTH);
        track(p(17, 5, 20), STANDARD_TRACK.get(STRAIGHT), EAST);
        track(p(17, 2, 26), STANDARD_TRACK.get(STRAIGHT), EAST);
        track(p(21, 2, 26), TRACK.get(STRAIGHT), EAST);
        track(p(25, 2, 26), STANDARD_TRACK.get(STRAIGHT), EAST);
    }

    private SimpleItemContainer supply(int count) {
        var items = new SimpleItemContainer((short) 7);
        items.setItemStackForSlot((short) 0, new ItemStack(TRACK.getFirst(), count));
        items.setItemStackForSlot((short) 1, new ItemStack(WIDE_TRACK.getFirst(), 7));
        items.setItemStackForSlot((short) 2, new ItemStack(WIDE_TRACK.getFirst(), 9));
        items.setItemStackForSlot((short) 3, new ItemStack(TRACK.getFirst(), 1).withMetadata("Lot", Codec.INTEGER, 5));
        items.setItemStackForSlot((short) 4, new ItemStack(STANDARD_TRACK.getFirst(), 6));
        items.setItemStackForSlot((short) 5, new ItemStack(STANDARD_TRACK.getFirst(), 9));
        items.setItemStackForSlot((short) 6, new ItemStack(STANDARD_TRACK.getFirst(), 1).withMetadata("Lot", Codec.INTEGER, 9));
        return items;
    }

    private void expect(TrackLaying.Report result, String status, int count) {
        test.expect(result.status().equals(status) && result.count() == count,
            "track laying expected " + status + " " + count + ", got " + result);
    }

    private void refusals() {
        var items = supply(6);
        long start = p(4, 2, 26);
        var blocked = TrackLaying.lay(world, start, p(11, 2, 26), true, items, event -> {});
        expect(blocked, "blocked", 0);
        test.expect(blocked.point() == p(8, 2, 26) && rail(p(5, 2, 26)) == null
            && "Kinetic_Riveted_Casing".equals(Blocks.type(world, x(origin) + 8, y(origin) + 2, z(origin) + 26).getId()),
            "a casing in the route survives without a partial build");
        erase(p(8, 2, 26));
        for (int from : new int[]{10, 14, 18}) {
            for (int to : new int[]{10, 14, 18}) {
                if (from == to) continue;
                expect(TrackLaying.lay(world, p(3, 2, from), p(3, 2, to), false, items,
                    event -> test.fail("mixed endpoints requested placement")), "gauge", 0);
            }
        }
        expect(TrackLaying.lay(world, p(3, 2, 18), p(3, 2, 14), true, items,
            event -> test.fail("extension over another gauge requested placement")), "gauge", 0);
        var mixed = TrackLaying.lay(world, p(17, 2, 26), p(25, 2, 26), false, items,
            event -> test.fail("mixed intermediate rail requested placement"));
        expect(mixed, "gauge", 0);
        test.expect(mixed.point() == p(21, 2, 26) && isTrack(mixed.point(), COMPACT, STRAIGHT)
            && rail(p(18, 2, 26)) == null && items.getItemStack((short) 4).getQuantity() == 6,
            "a compact rail in a Standard line is identified before any payment or work");
        erase(p(21, 2, 26));
        expect(TrackLaying.lay(world, start, p(6, 5, 26), true, items, event -> {}), "steep", 0);
        expect(TrackLaying.lay(world, p(4, 5, 20), p(11, 3, 20), true, items, event -> {}), "stock", 7);
        test.expect(items.getItemStack((short) 0).getQuantity() == 6 && rail(p(5, 5, 20)) == null,
            "an insufficient supply cannot borrow wide or marked rails");
        items.setItemStackForSlot((short) 5, new ItemStack(STANDARD_TRACK.getFirst(), 1));
        expect(TrackLaying.lay(world, p(17, 5, 20), p(25, 3, 20), true, items,
            event -> test.fail("insufficient Standard stock requested placement")), "stock", 8);
        test.expect(items.getItemStack((short) 0).getQuantity() == 6 && items.getItemStack((short) 1).getQuantity() == 7
            && items.getItemStack((short) 4).getQuantity() == 6 && items.getItemStack((short) 6).getQuantity() == 1
            && rail(p(18, 5, 20)) == null, "other gauges and a marked Standard rail cannot cover the missing piece");
    }

    private void permission() {
        var items = supply(7);
        long start = p(4, 2, 26), end = p(11, 2, 26);
        expect(TrackLaying.lay(world, start, end, true, items, event -> {
            if (event.getTargetBlock().x == x(end)) event.setCancelled(true);
        }), "denied", 0);
        expect(TrackLaying.lay(world, start, end, true, items, event ->
            event.setTargetBlock(new Vector3i(x(end), y(end) + 1, z(end)))), "denied", 0);
        var changing = supply(7);
        expect(TrackLaying.lay(world, start, end, true, changing, event -> {
            if (event.getTargetBlock().x == x(end)) changing.setItemStackForSlot((short) 0, new ItemStack(TRACK.getFirst(), 3));
        }), "stock", 7);
        test.expect(changing.getItemStack((short) 0).getQuantity() == 3 && rail(p(5, 2, 26)) == null,
            "stock spent elsewhere during permission checks cannot also pay for track");
        expect(TrackLaying.lay(world, start, end, true, items, event -> {
            if (event.getTargetBlock().x == x(end)) track(p(6, 2, 26), "Kinetic_Riveted_Casing", NORTH);
        }), "changed", 0);
        test.expect(rail(p(5, 2, 26)) == null && rail(end) == null && items.getItemStack((short) 0).getQuantity() == 7,
            "late veto, redirect and changed terrain all leave the original stack intact");
        expect(TrackLaying.lay(world, p(17, 2, 26), p(25, 2, 26), false, items, event -> {
            if (event.getTargetBlock().x == x(origin) + 24) track(p(21, 2, 26), WIDE_TRACK.get(STRAIGHT), EAST);
        }), "changed", 0);
        test.expect(items.getItemStack((short) 4).getQuantity() == 6 && items.getItemStack((short) 5).getQuantity() == 9
            && rail(p(18, 2, 26)) == null, "a wide track inserted while approving Standard work prevents the debit");
    }

    private void build() {
        var items = supply(7);
        var events = new ArrayList<String>();
        expect(TrackLaying.lay(world, p(3, 2, 4), p(13, 4, 12), false, items,
            event -> events.add(event.getItemInHand().getItemId())), "built", 16);
        test.expect(events.size() == 16 && events.stream().filter(WIDE_TRACK.get(RAMP)::equals).count() == 2
            && events.stream().filter(WIDE_TRACK.get(CURVE)::equals).count() == 1,
            "permission checks see the correct gauge, bends and slopes");
        test.expect(items.getItemStack((short) 0).getQuantity() == 7 && ItemStack.isEmpty(items.getItemStack((short) 1))
            && ItemStack.isEmpty(items.getItemStack((short) 2)), "the wide line spans two stacks at one rail per new piece");
        expect(TrackLaying.lay(world, p(4, 5, 20), p(11, 3, 20), true, items, event -> {}), "built", 7);
        test.expect(ItemStack.isEmpty(items.getItemStack((short) 0)) && !ItemStack.isEmpty(items.getItemStack((short) 3)),
            "building downhill includes the new endpoint and preserves the marked rail");
        events.clear();
        expect(TrackLaying.lay(world, p(17, 2, 4), p(27, 4, 12), false, items,
            event -> events.add(event.getItemInHand().getItemId())), "built", 15);
        test.expect(events.size() == 15 && events.stream().filter(STANDARD_TRACK.get(RAMP)::equals).count() == 2
            && events.stream().filter(STANDARD_TRACK.get(CURVE)::equals).count() == 1
            && events.stream().filter(STANDARD_TRACK.get(STRAIGHT)::equals).count() == 12,
            "Standard permissions use the exact shapes while preserving the detector and stop");
        test.expect(ItemStack.isEmpty(items.getItemStack((short) 4)) && ItemStack.isEmpty(items.getItemStack((short) 5))
            && items.getItemStack((short) 6).equals(new ItemStack(STANDARD_TRACK.getFirst(), 1).withMetadata("Lot", Codec.INTEGER, 9)),
            "only the two plain Standard stacks pay for missing pieces");
        var stock = supply(7);
        expect(TrackLaying.lay(world, p(17, 5, 20), p(25, 3, 20), true, stock, event -> {}), "built", 8);
        test.expect(stock.getItemStack((short) 0).getQuantity() == 7 && stock.getItemStack((short) 1).getQuantity() == 7
            && ItemStack.isEmpty(stock.getItemStack((short) 4)) && stock.getItemStack((short) 5).getQuantity() == 7,
            "the downhill extension pays for the new Standard end and leaves both other gauges alone");
    }

    private void join(long from, Direction side, long to) {
        test.expect(RailGrade.step(world, from, side) == to && RailGrade.joins(world, from, side, to)
            && RailGrade.step(world, to, side.opposite()) == from && RailGrade.joins(world, to, side.opposite(), from),
            "the finished line connects in both directions at " + x(from) + ", " + y(from) + ", " + z(from));
    }

    private void check() {
        for (int i = 3; i < 13; i++) join(p(i, Math.clamp(i - 2, 2, 4), 4), EAST, p(i + 1, Math.clamp(i - 1, 2, 4), 4));
        for (int k = 4; k < 12; k++) join(p(13, 4, k), SOUTH, p(13, 4, k + 1));
        for (int i = 4; i < 11; i++) join(p(i, Math.clamp(13 - i, 3, 5), 20), EAST, p(i + 1, Math.clamp(12 - i, 3, 5), 20));
        // A compact piece in the inside diagonal clears a Standard sweep. The longer wide ties reach it.
        test.expect(TrackBeds.canPlace(world, p(25, 4, 6), TRACK.get(STRAIGHT), facing(EAST))
                && !TrackBeds.canPlace(world, p(11, 4, 6), TRACK.get(STRAIGHT), facing(EAST)),
            "the inside of the finished turn respects the actual sleeper width");
        var detector = rail(p(9, 4, 4));
        test.expect(detector != null && detector.kind() == DETECTOR && detector.wide(), "the existing detector survives");
        var empty = new SimpleItemContainer((short) 1);
        expect(TrackLaying.lay(world, p(11, 3, 20), p(4, 5, 20), false, empty,
            event -> test.expect(false, "an existing rail must never need another placement")), "joined", 0);
        expect(TrackLaying.lay(world, p(9, 4, 20), p(4, 5, 20), false, empty, event -> {}), "joined", 0);
        for (int i = 17; i < 27; i++) {
            join(p(i, Math.clamp(i - 16, 2, 4), 4), EAST, p(i + 1, Math.clamp(i - 15, 2, 4), 4));
        }
        for (int k = 4; k < 12; k++) join(p(27, 4, k), SOUTH, p(27, 4, k + 1));
        for (int i = 17; i < 25; i++) {
            join(p(i, Math.clamp(27 - i, 3, 5), 20), EAST, p(i + 1, Math.clamp(26 - i, 3, 5), 20));
        }
        test.expect(isTrack(p(23, 4, 4), STANDARD, DETECTOR) && isTrack(p(27, 4, 8), STANDARD, STOP)
            && isTrack(p(27, 4, 4), STANDARD, CURVE) && isTrack(p(25, 3, 20), STANDARD, STRAIGHT)
            && isTrack(p(21, 2, 26), WIDE, STRAIGHT),
            "Standard service rails, corner, extension and intervening wide track survive independently");
        expect(TrackLaying.lay(world, p(18, 2, 4), p(19, 3, 4), false, empty,
            event -> test.fail("adjacent Standard ramps requested another placement")), "joined", 0);
        expect(TrackLaying.lay(world, p(27, 4, 12), p(17, 2, 4), false, empty,
            event -> test.fail("reverse Standard join requested another placement")), "joined", 0);
        expect(TrackLaying.lay(world, p(23, 4, 20), p(17, 5, 20), false, empty, event -> {}), "joined", 0);
    }
}
