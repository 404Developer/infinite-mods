package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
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
        return 52;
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
