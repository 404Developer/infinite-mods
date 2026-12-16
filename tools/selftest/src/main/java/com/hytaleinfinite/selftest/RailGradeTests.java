package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailGrade;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Four climbs, each with a mismatched gauge beyond the crest, and two interrupted trains. */
final class RailGradeTests {
    private record Run(long base, Direction uphill, boolean wide, boolean pair) {
        long cell(int n) {
            return offset(base, n * uphill.dx, Math.clamp(n - 4, 0, 3), n * uphill.dz);
        }
    }

    private final SelfTest test;
    private final World world;
    private final long origin;
    private final List<Run> runs;
    private int climbed, descended, detected, reservedUp, reservedDown;

    RailGradeTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        origin = pack(x, y, z);
        runs = List.of(
            new Run(offset(origin, 4, 2, 16), NORTH, true, true),
            new Run(offset(origin, 10, 2, 4), SOUTH, false, true),
            new Run(offset(origin, 16, 2, 4), EAST, true, false),
            new Run(offset(origin, 28, 2, 11), WEST, false, false));
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(6, this::build);
        test.step(16, this::dispatch);
        test.step(24, this::breakTracks);
        test.step(34, this::recovery);
        for (int i = 19; i < 135; i += 4) test.step(i, () -> observe(false));
        test.step(140, this::reverse);
        for (int i = 144; i < 292; i += 4) test.step(i, () -> observe(true));
        test.step(300, this::returned);
        test.step(306, this::clear);
        test.step(312, this::sweep);
        return 313;
    }

    private long siding(int i) { return offset(origin, i, 2, 25); }
    private long bank(int i) { return offset(origin, 18 + i, 2 + Math.clamp(i - 2, 0, 2), 23); }
    private long lowJoint(int i) { return offset(origin, 18 + i, 2, 16); }
    private Rail rail(long p) { return Rail.at(world, x(p), y(p), z(p)); }

    private void erase(long p) {
        Blocks.place(world, x(p), y(p), z(p), "air", RotationTuple.NONE);
    }

    private void foundation(boolean place) {
        // The wide uphill sweep used to report the next sleeper's foundation as a wall.
        Run ramp = runs.getFirst();
        for (int n = 4; n <= 8; n++) {
            for (int side = -1; side <= 1; side++) {
                long p = offset(ramp.cell(n), side, -1, 0);
                if (place) test.place(x(p), y(p), z(p), "Rock_Stone", UP);
                else erase(p);
            }
        }
    }

    private void clear() {
        foundation(false);
        for (var run : runs) for (int i = 0; i <= 12; i++) erase(run.cell(i));
        for (int i = 3; i <= 14; i++) erase(siding(i));
        for (int i = 0; i <= 1; i++) erase(lowJoint(i));
        for (int i = 0; i <= 5; i++) erase(bank(i));
        floor(false);
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x(origin), y(origin), z(origin)),
            new Vector3d(x(origin) + 30, y(origin) + 12, z(origin) + 30),
            ContainerPort.of(new SimpleItemContainer((short) 32)));
    }

    private void track(long p, int kind, Direction front, boolean wide) {
        var turn = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == front)
            .findFirst().orElseThrow();
        String id = (wide ? Railways.WIDE_TRACK : Railways.TRACK).get(kind);
        test.expect(Blocks.place(world, x(p), y(p), z(p), id, turn), "place " + id + " at " + BlockPos.toString(p));
    }

    private void build() {
        sweep();
        foundation(true);
        for (var track : List.of(Railways.TRACK, Railways.WIDE_TRACK)) {
            for (int kind : new int[]{SWITCH, POWERED, STOP, SIGNAL, ASSEMBLER}) {
                var block = BlockType.getAssetMap().getAsset(track.get(kind));
                test.expect(block != null && SignalInputs.receiver(block) != null,
                    "signal input registered for " + track.get(kind));
            }
        }
        for (var run : runs) {
            for (int i = 0; i <= 12; i++) {
                int kind = switch (i) {
                    case 4, 5, 6 -> RAMP;
                    case 7 -> DETECTOR;
                    default -> STRAIGHT;
                };
                track(run.cell(i), kind, run.uphill, i == 12 ? !run.wide : run.wide);
            }
        }
        for (int i = 3; i <= 14; i++) track(siding(i), i == 9 ? DETECTOR : STRAIGHT, EAST, true);
        track(lowJoint(0), RAMP, EAST, false);
        track(lowJoint(1), STRAIGHT, EAST, false);
        floor(true);
        for (int i = 0; i <= 5; i++) track(bank(i), i == 2 || i == 3 ? RAMP : STRAIGHT, EAST, true);
    }

    /** Catch any drops from both breaks, including a spurious frame from the empty coupling. */
    private void floor(boolean build) {
        for (long p : new long[]{siding(8), bank(3)}) {
            for (int i = x(p) - 3; i <= x(p) + 3; i++) {
                for (int k = z(p) - 3; k <= z(p) + 3; k++) {
                    if (build) test.place(i, y(origin) + 1, k, "Rock_Stone", UP);
                    else erase(pack(i, y(origin) + 1, k));
                }
            }
        }
    }

    private static ItemStack frame() { return new ItemStack(Railways.WAGON, 1); }
    private static ItemStack load(int lot) {
        return new ItemStack("Ingredient_Bar_Copper", 3).withMetadata("RailLot", Codec.INTEGER, lot);
    }

    private ItemStack use(long p, ItemStack stack, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (stack != null) hand.setItemStackForSlot((short) 0, stack);
        var result = RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, crouch);
        test.expect(result == expected, "grade control " + BlockPos.toString(p) + " expected " + expected + ", got " + result);
        return hand.getItemStack((short) 0);
    }

    private void wrench(long p, boolean crouch, RailOrders.Result expected) {
        var result = RailOrders.wrench(world, x(p), y(p), z(p), crouch);
        test.expect(result == expected, "grade wrench " + BlockPos.toString(p) + " expected " + expected + ", got " + result);
    }

    private void saved(Rail source) {
        var data = Rail.CODEC.encode(source, new ExtraInfo());
        var copy = Rail.CODEC.decode(data, new ExtraInfo());
        test.expect(data.equals(Rail.CODEC.encode(copy, new ExtraInfo()))
            && data.equals(Rail.CODEC.encode(source.clone(), new ExtraInfo()))
            && copy.contents().equals(source.contents()) && copy.grade() == source.grade()
            && copy.wide() == source.wide() && copy.kind() == source.kind() && copy.spacer() == source.spacer(),
            "save and clone preserve track gauge, grade, occupancy and paid contents");
    }

    private int reading(long p, SignalReadings.Kind kind) {
        var value = SignalReadings.read(world, x(p), y(p), z(p), kind);
        return value == null ? -1 : (int) value.amount();
    }

    private int detector(long p) {
        var source = SignalOutputs.source(Blocks.type(world, x(p), y(p), z(p)));
        return source == null ? -1 : source.sample(world, x(p), y(p), z(p)).level();
    }

    private void dispatch() {
        test.expect(!RailGrade.joins(world, lowJoint(0), EAST, lowJoint(1))
            && !RailGrade.joins(world, lowJoint(1), WEST, lowJoint(0)),
            "a level rail one block below a ramp's high end cannot connect from either side");
        for (var run : runs) {
            var d = run.uphill;
            for (int i = 3; i < 7; i++) {
                long low = run.cell(i), high = run.cell(i + 1);
                test.expect(RailGrade.step(world, low, d) == high && RailGrade.step(world, high, d.opposite()) == low
                    && RailGrade.joins(world, low, d, high) && RailGrade.joins(world, high, d.opposite(), low)
                    && !RailGrade.pending(world, low, d) && !RailGrade.pending(world, high, d.opposite()),
                    "reciprocal loaded joint " + i + " uphill " + d);
            }
            test.expect(rail(run.cell(5)).kind() == RAMP && rail(run.cell(5)).wide() == run.wide
                && rail(run.cell(12)).wide() != run.wide
                && !RailGrade.joins(world, run.cell(11), d, run.cell(12))
                && !RailGrade.joins(world, run.cell(12), d.opposite(), run.cell(11)),
                "independent gauges on the " + d + " line");
            use(run.cell(5), null, false, NO_WAGON);
            long start = run.cell(run.pair ? 3 : 4);
            test.expect(ItemStack.isEmpty(use(start, frame(), true, PARKED)), "pay for the " + d + " wagon");
            if (run.pair) {
                test.expect(ItemStack.isEmpty(use(start, frame(), false, COUPLED)) && rail(run.cell(2)).index() == 1,
                    "couple the trailing wagon before the " + d + " climb");
            } else {
                test.expect(rail(start).grade() == 1 && rail(start).heading() == d, "placing on a ramp sets the grade");
                wrench(start, false, REVERSED);
                test.expect(rail(start).grade() == -1 && rail(start).heading() == d.opposite(), "reversal changes grade");
                saved(rail(start));
                wrench(start, false, REVERSED);
            }
            test.expect(ItemStack.isEmpty(use(start, load(d.ordinal()), false, LOADED)), "load the " + d + " wagon");
            use(start, null, false, RELEASED);
        }

        use(siding(7), frame(), true, PARKED);
        use(siding(11), frame(), true, PARKED);
        SavedTrain.spaced(world, siding(11), EAST, 5);
        use(bank(3), frame(), true, PARKED);
        use(bank(3), load(90), false, LOADED);
        use(bank(3), frame(), false, COUPLED);
    }

    private void breakTracks() {
        long gap = siding(9);
        Rail spacer = rail(gap);
        test.expect(spacer.occupied() && spacer.spacer() && spacer.length() == 5 && spacer.index() == 2
            && spacer.frame() == null && spacer.contents().isEmpty()
            && WagonDisplays.shown(world, x(gap), y(gap), z(gap)).isEmpty(),
            "the reserved gap has no display or recoverable items");
        saved(spacer);
        test.expect(detector(gap) == 15 && reading(gap, SignalReadings.Kind.ACTIVITY) == 1
            && reading(gap, SignalReadings.Kind.ITEMS) == 0, "the gap reserves its detector without phantom freight");
        test.expect(load(88).equals(use(gap, load(88), false, NO_WAGON)), "the empty space cannot absorb freight");
        erase(siding(8));
        test.expect(rail(bank(3)).coupled() && rail(bank(2)).grade() == 1, "both paid frames are on the slope");
        saved(rail(bank(3)));
        erase(bank(3));
    }

    private void recovery() {
        for (int i : new int[]{7, 11}) {
            var car = rail(siding(i));
            test.expect(car.parked() && !car.coupled() && car.contents().equals(List.of(frame())),
                "lost spacer parks its surviving frame " + i);
            test.expect(frame().equals(use(siding(i), null, true, RECOVERED)), "recover each frame once");
        }
        for (int i : new int[]{6, 9, 10, 12}) {
            test.expect(!rail(siding(i)).occupied(), "release stranded spacer " + i);
        }
        test.expect(detector(siding(9)) == 0, "broken linkage releases the detector");
        var survivor = rail(bank(2));
        test.expect(survivor.parked() && !survivor.coupled() && survivor.grade() == 1,
            "the lower wagon keeps its pitch after losing its uphill partner");
        test.expect(frame().equals(use(bank(2), null, true, RECOVERED)), "retrieve the lower frame once");
        var drops = ContainerPort.of(new SimpleItemContainer((short) 8));
        int count = DroppedItems.collect(world, new Vector3d(x(origin) + 1, y(origin), z(origin) + 18),
            new Vector3d(x(origin) + 28, y(origin) + 10, z(origin) + 30), drops);
        test.expect(count == 4 && load(90).equals(drops.extract(99, s -> s.getItemId().equals("Ingredient_Bar_Copper"), false))
            && frame().equals(drops.extract(99, s -> true, false)), "only the broken frame and its marked cargo drop");
    }

    private void observe(boolean returning) {
        for (var run : runs) {
            int flag = 1 << run.uphill.ordinal();
            long mid = run.cell(5);
            Rail r = rail(mid);
            if (r != null && r.index() == 0 && r.phase() > 0
                && ((returning ? reservedDown : reservedUp) & flag) == 0) {
                long next = run.cell(returning ? 4 : 6);
                test.expect(!rail(next).occupied() && frame().equals(use(next, frame(), true, BUSY)),
                    "another player keeps their wagon at a reserved ramp joint toward " + r.heading());
                if (returning) reservedDown |= flag;
                else reservedUp |= flag;
            }
            if (r != null && r.grade() == (returning ? -1 : 1) && load(run.uphill.ordinal()).equals(r.cargo())
                && reading(mid, SignalReadings.Kind.ACTIVITY) == 1 && reading(mid, SignalReadings.Kind.ITEMS) == 3) {
                if (returning) descended |= flag;
                else climbed |= flag;
            }
            if (detector(run.cell(7)) == 15) detected |= flag;
        }
    }

    private String positions(Run run) {
        var result = new StringBuilder();
        for (int i = 0; i <= 12; i++) {
            var r = rail(run.cell(i));
            if (r != null && r.occupied()) result.append(' ').append(i).append('/').append(r.phase());
        }
        return result.toString();
    }

    private void reverse() {
        for (var run : runs) {
            var d = run.uphill;
            int flag = 1 << d.ordinal();
            var leader = rail(run.cell(11));
            test.expect((climbed & detected & reservedUp & flag) != 0 && leader.heading() == d && leader.phase() == 0
                && leader.index() == 0 && leader.length() == (run.pair ? 2 : 1) && leader.grade() == 0
                && load(d.ordinal()).equals(leader.cargo()) && !rail(run.cell(12)).occupied(),
                "climb " + d + " through three ramps, trip the detector and stop at the gauge change, cars" + positions(run));
            saved(leader);
            wrench(run.cell(11), false, REVERSED);
        }
    }

    private void returned() {
        for (var run : runs) {
            var d = run.uphill;
            long loaded = run.cell(run.pair ? 1 : 0);
            test.expect((descended & reservedDown & (1 << d.ordinal())) != 0 && rail(run.cell(0)).heading() == d.opposite()
                && rail(run.cell(0)).index() == 0 && rail(loaded).phase() == 0 && rail(loaded).grade() == 0
                && !rail(run.cell(7)).occupied() && detector(run.cell(7)) == 0, "return downhill from " + d);
            test.expect(load(d.ordinal()).equals(use(loaded, null, true, COLLECTED)), "recover marked cargo after " + d);
            test.expect(frame().equals(use(loaded, null, true, RECOVERED)), "recover the loaded frame after " + d);
            if (run.pair) {
                test.expect(frame().equals(use(run.cell(0), null, true, RECOVERED)), "recover the other frame after " + d);
            }
        }
    }
}
