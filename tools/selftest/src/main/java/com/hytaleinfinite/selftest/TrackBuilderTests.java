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
import com.hytaleinfinite.kinetic.rail.TrackLaying;
import java.util.ArrayList;
import java.util.Arrays;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** Run both rail sizes through the same permission, inventory and placement path as a player. */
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
        test.step(14, this::refusals);
        test.step(20, this::permission);
        test.step(28, this::build);
        test.step(40, this::check);
        test.step(48, this::clear);
        return 52;
    }

    private long p(int i, int j, int k) { return offset(origin, i, j, k); }
    private Rail rail(long pos) { return Rail.at(world, x(pos), y(pos), z(pos)); }

    private void clear() {
        for (int i = 3; i <= 13; i++) {
            for (int j = 2; j <= 6; j++) {
                erase(p(i, j, 4));
                erase(p(i, j, 20));
            }
            erase(p(i, 2, 26));
        }
        for (int k = 5; k <= 12; k++) erase(p(13, 4, k));
        erase(p(3, 2, 10));
        erase(p(3, 2, 14));
    }

    private void erase(long pos) { Blocks.place(world, x(pos), y(pos), z(pos), "air", RotationTuple.NONE); }

    private void track(long pos, String id, Direction face) {
        var turn = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Blocks.rotate(r, 0, 1, 0).y == 1 && Direction.of(Blocks.rotate(r, 0, 0, -1)) == face)
            .findFirst().orElseThrow();
        test.expect(Blocks.place(world, x(pos), y(pos), z(pos), id, turn), "place builder anchor " + id);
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
    }

    private SimpleItemContainer supply(int count) {
        var items = new SimpleItemContainer((short) 4);
        items.setItemStackForSlot((short) 0, new ItemStack(TRACK.getFirst(), count));
        items.setItemStackForSlot((short) 1, new ItemStack(WIDE_TRACK.getFirst(), 7));
        items.setItemStackForSlot((short) 2, new ItemStack(WIDE_TRACK.getFirst(), 9));
        items.setItemStackForSlot((short) 3, new ItemStack(TRACK.getFirst(), 1).withMetadata("Lot", Codec.INTEGER, 5));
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
        expect(TrackLaying.lay(world, p(3, 2, 10), p(3, 2, 14), false, items, event -> {}), "gauge", 0);
        expect(TrackLaying.lay(world, start, p(6, 5, 26), true, items, event -> {}), "steep", 0);
        expect(TrackLaying.lay(world, p(4, 5, 20), p(11, 3, 20), true, items, event -> {}), "stock", 7);
        test.expect(items.getItemStack((short) 0).getQuantity() == 6 && rail(p(5, 5, 20)) == null,
            "an insufficient supply cannot borrow wide or marked rails");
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
        var detector = rail(p(9, 4, 4));
        test.expect(detector != null && detector.kind() == DETECTOR && detector.wide(), "the existing detector survives");
        var empty = new SimpleItemContainer((short) 1);
        expect(TrackLaying.lay(world, p(11, 3, 20), p(4, 5, 20), false, empty,
            event -> test.expect(false, "an existing rail must never need another placement")), "joined", 0);
        expect(TrackLaying.lay(world, p(9, 4, 20), p(4, 5, 20), false, empty, event -> {}), "joined", 0);
    }
}
