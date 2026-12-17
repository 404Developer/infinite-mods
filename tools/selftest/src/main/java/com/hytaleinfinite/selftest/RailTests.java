package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Two freight lines, opposing traffic and an interrupted coupling in independent parts of the yard. */
final class RailTests {
    private static final String DEPOT = "Kinetic_Depot";
    private static final String CONSTANT = "Signals_Constant";
    private static final String BAR = "Ingredient_Bar_Copper";
    private static final String IRON = "Ingredient_Bar_Iron";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private int maximum;
    private boolean detected;
    private int farEnd;
    private ItemStack waitingLoad;

    RailTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(6, this::build);
        test.step(16, this::dispatch);
        test.step(19, this::reservation);
        test.step(21, this::extend);
        test.step(26, this::divide);
        test.step(28, this::held);
        test.step(35, () -> use(23, 20, null, false, RELEASED));
        test.step(38, () -> put(23, 20, "air"));
        test.step(46, this::recover);
        test.step(47, this::recoverPulledCars);
        test.step(52, this::nearestCar);
        test.step(53, this::contention);
        test.step(58, this::detector);
        test.step(68, this::switching);
        for (int i = 73; i <= 93; i++) test.step(i, this::observe);
        test.step(102, this::bend);
        test.step(120, this::boost);
        test.step(139, this::partial);
        test.step(195, this::delivered);
        test.step(270, this::again);
        test.step(332, this::returned);
        test.step(503, this::finish);
        test.step(510, this::clear);
        test.step(516, this::sweep);
        return 517;
    }

    private void clear() {
        for (int i = 1; i <= 24; i++) {
            for (int k = 1; k <= 22; k++) {
                if (i <= 3 && k <= 10 || i == 5 && k >= 2 && k <= 7 || i >= 8 && i <= 13 && k >= 5 && k <= 14
                    || i >= 16 && i <= 19 && k <= 16 || i >= 21 && k >= 18
                    || i >= 20 && i <= 22 && k >= 5 && k <= 11) {
                    if (i == 5) {
                        // The loaded car now sweeps the siding and its headroom, including any fluid.
                        Blocks.place(world, x + i, y + 1, z + k, "air", RotationTuple.NONE);
                        for (int h = y; h <= y + 1; h++) {
                            if (Fluids.fluid(world, x + i, h, z + k) != null) Fluids.set(world, x + i, h, z + k, null, 0);
                        }
                    }
                    Blocks.place(world, x + i, y, z + k, "air", RotationTuple.NONE);
                    Blocks.place(world, x + i, y - 1, z + k, "air", RotationTuple.NONE);
                }
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 1, z), new Vector3d(x + 27, y + 5, z + 27),
            ContainerPort.of(new SimpleItemContainer((short) 48)));
    }

    private void put(int i, int k, String id) {
        test.place(x + i, y, z + k, id, UP);
    }

    private void track(int i, int k, int kind, Direction face) {
        var turn = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == face)
            .findFirst().orElseThrow();
        test.expect(Blocks.place(world, x + i, y, z + k, Railways.TRACK.get(kind), turn),
            "place rail " + kind + " facing " + face + " at " + i + ", " + k);
    }

    private Rail at(int i, int k) { return Rail.at(world, x + i, y, z + k); }
    private String state(int i, int k) { return Blocks.state(world, x + i, y, z + k); }
    private ItemPort port(int i, int k) { return ItemLookup.find(world, x + i, y, z + k, null); }
    private ItemStack take(int i, int k) { return port(i, k).extract(999, stack -> true, false); }

    private void supply(int i, int k, ItemStack stack) {
        test.expect(port(i, k).insert(stack, false) == stack.getQuantity(), "supply the platform at " + i + ", " + k);
    }

    private static ItemStack copper(int count) {
        return new ItemStack(BAR, count).withMetadata("RailLot", Codec.INTEGER, 37);
    }

    private static ItemStack wagon() { return new ItemStack(Railways.WAGON, 1); }

    private ItemStack use(int i, int k, ItemStack held, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (held != null) hand.setItemStackForSlot((short) 0, held);
        var result = RailOrders.use(world, x + i, y, z + k, hand, (short) 0, crouch);
        test.expect(result == expected, "rail control at " + i + ", " + k + " expected " + expected + ", got " + result);
        return hand.getItemStack((short) 0);
    }

    private void wrench(int i, int k, boolean crouch, RailOrders.Result expected) {
        var result = RailOrders.wrench(world, x + i, y, z + k, crouch);
        test.expect(result == expected, "wrench at " + i + ", " + k + " returned " + result);
    }

    private void saved(Rail rail) {
        var data = Rail.CODEC.encode(rail, new ExtraInfo());
        var copy = Rail.CODEC.decode(data, new ExtraInfo());
        test.expect(data.equals(Rail.CODEC.encode(copy, new ExtraInfo()))
            && data.equals(Rail.CODEC.encode(rail.clone(), new ExtraInfo())) && copy.contents().equals(rail.contents()),
            "rail save and copy preserve wagon, direction, step, coupling, cargo and settings");
    }

    private void visual(int i, int k, boolean laden) {
        var ids = WagonDisplays.shown(world, x + i, y, z + k).stream().map(ItemStack::getItemId).toList();
        test.expect(ids.equals(List.of("Kinetic_Cargo_Wagon_" + (laden ? "Loaded" : "Empty"),
            "Kinetic_Rail_Wheel", "Kinetic_Rail_Wheel")), "wagon body and two axles at " + i + ", " + k + " " + ids);
    }

    private void build() {
        sweep();
        for (String event : List.of("Arrive", "Depart", "Switch")) {
            test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Rail_" + event, -1) >= 0,
                "rail sound available for " + event);
        }
        // The northbound line has a load platform, an unrelated platform, a detector, a brake and an end stop.
        for (int k = 2; k <= 9; k++) {
            track(2, k, switch (k) { case 2, 8, 9 -> STOP; case 4 -> POWERED; case 6 -> DETECTOR; default -> STRAIGHT; }, NORTH);
        }
        put(1, 9, DEPOT);
        put(1, 2, DEPOT);
        put(3, 9, CONSTANT);
        put(3, 6, "Signals_Lamp");

        for (int k = 2; k <= 6; k++) track(5, k, STRAIGHT, NORTH);
        test.expect(Blocks.place(world, x + 5, y, z + 7, Railways.WIDE_TRACK.get(STRAIGHT), RotationTuple.NONE),
            "place wide rail at the end of the compact siding");

        // South stem of a turnout, east branch, west-to-north bend, terminal platform.
        for (int k = 10; k <= 14; k++) track(9, k, k == 10 ? SWITCH : k == 13 ? STOP : STRAIGHT, NORTH);
        track(9, 9, STRAIGHT, NORTH);
        track(10, 10, STRAIGHT, EAST);
        track(11, 10, STRAIGHT, EAST);
        track(12, 10, CURVE, WEST);
        for (int k = 6; k < 10; k++) track(12, k, k == 6 ? STOP : STRAIGHT, NORTH);
        for (int i : new int[]{8, 10}) put(i, 13, DEPOT);
        for (int i : new int[]{11, 13}) put(i, 6, DEPOT);

        for (int i = 17; i <= 19; i++) track(i, 4, STRAIGHT, i == 19 ? WEST : EAST);
        track(17, 13, DETECTOR, SOUTH);
        put(18, 13, "Signals_Lamp");
        track(17, 16, SWITCH, SOUTH);
        put(16, 16, CONSTANT);
        // A short shuttle assembled right at the terminal, without a spare rail behind it.
        for (int k = 6; k <= 10; k++) track(21, k, k == 6 || k == 10 ? STOP : STRAIGHT, NORTH);
        put(21, 5, "Rock_Stone");
        put(21, 11, "Rock_Stone");
        for (int i : new int[]{20, 22}) {
            put(i, 6, DEPOT);
            put(i, 10, DEPOT);
        }
        for (int i = 21; i <= 24; i++) {
            for (int k = 18; k <= 22; k++) test.place(x + i, y - 1, z + k, "Rock_Stone", UP);
        }
        for (int k = 19; k <= 21; k++) track(23, k, STRAIGHT, NORTH);
    }

    private void dispatch() {
        maximum = copper(1).getItem().getMaxStack();
        use(2, 2, null, false, UNLOAD);
        wrench(2, 8, false, LINE);
        use(2, 8, null, true, WAIT);
        test.expect(at(2, 8).line() == 2 && at(2, 8).dwell() == 60, "separate line and dwell settings");
        saved(at(2, 8));
        supply(1, 9, copper(5));
        supply(1, 2, copper(maximum - 2));
        test.expect(wagon().equals(use(2, 9, wagon().withQuantity(2), false, PLACED)), "placing consumes one wagon");

        var tag = Parcel.tune(new ItemStack(Parcel.TAG, 1), 2);
        test.expect(tag.equals(use(9, 10, tag, false, SWITCH_LINE)), "a line tag is reusable");
        wrench(9, 13, false, LINE);
        use(12, 6, tag, false, LINE);
        use(12, 6, null, false, UNLOAD);
        supply(8, 13, new ItemStack(IRON, 4));
        supply(10, 13, copper(7));
        use(9, 13, wagon(), true, PARKED);
        use(9, 13, wagon(), false, COUPLED);
        test.expect(wagon().equals(use(9, 13, wagon(), false, NO_ROOM)),
            "a third wagon stays in hand when the tail has no more track");
        use(9, 13, null, false, RELEASED);

        for (int i : new int[]{17, 19}) {
            use(i, 4, wagon(), true, PARKED);
            test.expect(ItemStack.isEmpty(use(i, 4, copper(i), false, LOADED)), "manual cargo leaves the hand");
            use(i, 4, null, false, RELEASED);
        }
        use(17, 13, null, false, LADEN);
        var card = new ItemStack(Handling.FILTER, 1);
        test.expect(card.equals(use(17, 13, card, false, INCOMPLETE_FILTER)), "unfinished detector cards stay in hand");
        test.expect(copper(2).equals(use(17, 13, copper(2), false, FILTERED)), "sample cargo without consuming it");
        use(17, 13, null, false, RailOrders.Result.ALL);
        var selector = RoutingTools.write(card, new HandlingFilter().sample(copper(1)));
        test.expect(selector.equals(use(17, 13, selector, false, FILTERED)), "the programmed detector returns the original card");
        saved(at(17, 13));
        use(17, 13, wagon(), true, PARKED);
        wrench(17, 13, true, LINE);
        wrench(17, 13, false, REVERSED);
        test.expect(at(17, 13).heading() == NORTH && at(17, 13).wagonLine() == 2, "wrench reverses a parked wagon on its new line");
        test.expect(state(17, 16).equals("Turn"), "a signal diverts the rotated switch");
        put(16, 16, "air");
        supply(22, 10, copper(2));
        supply(20, 10, new ItemStack(IRON, 3));
        use(21, 6, null, false, UNLOAD);
        use(21, 10, wagon(), true, PARKED);
        use(21, 10, wagon(), false, COUPLED);
        use(21, 10, null, false, RELEASED);
        use(23, 20, wagon(), true, PARKED);
        use(23, 20, wagon(), false, COUPLED);
        use(23, 20, copper(5), false, LOADED);
    }

    private void reservation() {
        test.expect(wagon().equals(use(18, 4, wagon(), false, BUSY)), "an approaching car reserves the joint before crossing");
    }

    private static ItemStack marked(int k) {
        return wagon().withMetadata("FrameLot", Codec.INTEGER, k);
    }

    private void extend() {
        test.expect(ItemStack.isEmpty(use(5, 4, marked(4), true, PARKED))
            && ItemStack.isEmpty(use(5, 4, marked(5), false, COUPLED)), "pay for the original pair");
        var type = ChunkStore.REGISTRY.getData().getComponentType("KineticRail");
        for (int k : new int[]{5, 4}) {
            // Before longer trains the sign of Coupling alone identified the lead and trailer.
            var legacy = Rail.CODEC.encode(at(5, k), new ExtraInfo()).asDocument();
            legacy.remove("Wide");
            var car = legacy.getDocument("Wagon");
            for (String field : List.of("TrainLength", "TrainIndex", "Spacer", "Buddy", "Grade")) car.remove(field);
            test.expect(CabinGlueTests.reload(world, BlockPos.pack(x + 5, y, z + k), type, legacy)
                && !at(5, k).wide() && at(5, k).index() == k - 4 && at(5, k).length() == 2,
                "restore a compact pair with only the signed coupling");
        }
        test.expect(marked(6).equals(use(5, 5, marked(6).withQuantity(2), false, COUPLED))
            && ItemStack.isEmpty(use(5, 4, marked(3), true, COUPLED)),
            "extend a restored pair at the rear and front, paying exactly one marked frame each time");
        test.expect(at(5, 7).wide() && !at(5, 6).wide()
            && marked(7).equals(use(5, 6, marked(7), false, NO_ROOM)) && !at(5, 7).occupied(),
            "an adjacent wide rail cannot take a compact train's next wagon");
        for (int k = 3; k <= 6; k++) {
            Rail rail = at(5, k);
            test.expect(rail.index() == k - 3 && rail.length() == 4 && marked(k).equals(rail.frame())
                && ItemStack.isEmpty(use(5, k, copper(k), false, LOADED)),
                "each numbered frame receives its own marked load at " + k);
            saved(rail);
        }
        test.expect(copper(8).equals(use(5, 4, copper(8), false, FULL)),
            "a full middle wagon cannot divert a payment to another car");
        for (int k : new int[]{5, 3, 6, 4}) {
            test.expect(CabinGlueTests.reload(world, BlockPos.pack(x + 5, y, z + k), type, null),
                "restore one member of a four-car train through the rail codec");
        }
    }

    private void divide() {
        wrench(5, 4, false, REVERSED);
        for (int k = 3; k <= 6; k++) {
            Rail rail = at(5, k);
            test.expect(rail.heading() == SOUTH && rail.index() == 6 - k && rail.length() == 4
                && rail.contents().equals(List.of(marked(k), copper(k))),
                "reversing from a middle wagon preserves its frame, freight and neighbours at " + k);
        }
        wrench(5, 5, true, UNLINKED);
        var tag = Parcel.tune(new ItemStack(Parcel.TAG, 1), 2);
        test.expect(tag.equals(use(5, 5, tag, false, LINE)), "retune the front section with a reusable tag");
        for (int k = 3; k <= 6; k++) {
            Rail rail = at(5, k);
            test.expect(rail.parked() && rail.length() == 2 && rail.index() == (6 - k) % 2
                && rail.wagonLine() == (k >= 5 ? 2 : 1), "the selected joint separates two independent pairs");
        }
        wrench(5, 5, true, COUPLED);
        test.expect(at(5, 4).length() == 4 && copper(5).equals(use(5, 5, null, true, COLLECTED))
            && marked(5).equals(use(5, 5, null, true, RECOVERED))
            && !at(5, 5).occupied() && at(5, 6).length() == 1 && at(5, 4).length() == 2,
            "recover only the selected middle car from a rejoined train");
        wrench(5, 6, true, COUPLED);
        test.expect(at(5, 6).length() == 3 && marked(6).equals(at(5, 6).frame())
            && marked(4).equals(at(5, 5).frame()) && marked(3).equals(at(5, 4).frame()) && !at(5, 3).occupied(),
            "pulling a pair closes the missing middle cell without moving the selected wagon");
        wrench(5, 6, true, BUSY);
        test.expect(marked(9).equals(use(5, 3, marked(9), true, BUSY)),
            "a moving tail reserves the rail it is leaving");
    }

    private void recoverPulledCars() {
        for (int k = 4; k <= 6; k++) {
            int lot = k == 6 ? k : k - 1;
            test.expect(copper(lot).equals(use(5, k, null, true, COLLECTED))
                && marked(lot).equals(use(5, k, null, true, RECOVERED)) && !at(5, k).occupied(),
                "recover the pulled car and its original freight at " + k);
        }
    }

    private void nearestCar() {
        // The rear socket sees a distant frame, but the nose already touches another wagon.
        for (int k : new int[]{2, 3, 6}) use(5, k, marked(k), true, PARKED);
        wrench(5, 3, true, COUPLED);
        test.expect(at(5, 2).coupled() && at(5, 3).coupled() && !at(5, 6).coupled()
            && !at(5, 4).occupied() && !at(5, 5).occupied(), "nearest socket takes priority on a single wagon");
        for (int k : new int[]{2, 3, 6}) {
            test.expect(marked(k).equals(use(5, k, null, true, RECOVERED)), "recover the frame at " + k);
        }
    }

    private void held() {
        test.expect(state(2, 9).equals("Waiting") && at(2, 9).cargo() == null
            && SignalInputs.level(world, x + 2, y, z + 9) == 15, "signalled platform holds the wagon before taking stock");
        put(3, 9, "air");
        test.expect(at(9, 13).coupled() && at(9, 14).coupled() && at(9, 13).wagonLine() == 2
            && copper(7).equals(at(9, 13).cargo()) && new ItemStack(IRON, 4).equals(at(9, 14).cargo()),
            "two numbered cars load separate real stacks from opposite sides");
        saved(at(9, 13));
        saved(at(9, 14));
        var occupancy = SignalReadings.read(world, x + 21, y, z + 10, SignalReadings.Kind.ACTIVITY);
        test.expect(occupancy != null && occupancy.level() == 15 && at(21, 9).coupled() && at(21, 10).coupled()
            && copper(2).equals(at(21, 10).cargo()), "terminal couples onto the free track in front and reports occupancy");
        visual(9, 13, true);
        visual(17, 13, false);
        test.expect(!state(18, 13).equals("On") && !state(17, 16).equals("Turn"), "laden sensor ignores empty wagons and switch resets");
        use(17, 13, copper(2), false, LOADED);
    }

    private void recover() {
        var drops = ContainerPort.of(new SimpleItemContainer((short) 6));
        int count = DroppedItems.collect(world, new Vector3d(x + 20, y - 1, z + 16), new Vector3d(x + 27, y + 5, z + 25), drops);
        test.expect(count == 6 && copper(5).equals(drops.extract(99, stack -> BAR.equals(stack.getItemId()), false))
            && wagon().equals(drops.extract(99, stack -> true, false)), "a broken moving wagon drops exactly one chassis and its marked load");
        test.expect(at(23, 21).parked() && !at(23, 21).coupled(), "the surviving car parks without another copy");
        test.expect(wagon().equals(use(23, 21, null, true, RECOVERED)), "the remaining car can be retrieved");
    }

    private void contention() {
        int occupied = 0, bars = 0;
        for (int i = 17; i <= 19; i++) {
            Rail r = at(i, 4);
            if (r.occupied()) occupied++;
            if (r.cargo() != null) bars += r.cargo().getQuantity();
        }
        test.expect(occupied == 2 && bars == 36 && at(18, 4).occupied(), "opposing cars share neither a block nor a manifest");
        farEnd = at(17, 4).occupied() ? 19 : 17;
        waitingLoad = at(farEnd == 19 ? 17 : 19, 4).cargo();
        test.expect(Inspector.inspect(world, x + 18, y, z + 4).stream().anyMatch(s -> s.contains("Track occupied")),
            "the Probe explains a deadlock");
        ItemStack cargo = at(18, 4).cargo();
        test.expect(cargo != null && cargo.equals(use(18, 4, null, true, COLLECTED))
            && wagon().equals(use(18, 4, null, true, RECOVERED)), "two deliberate clicks recover freight then wagon");
    }

    private void detector() {
        var level = SignalReadings.read(world, x + 17, y, z + 13, SignalReadings.Kind.ITEMS);
        test.expect(level != null && level.amount() == 2 && state(17, 13).equals("Active") && state(18, 13).equals("On"),
            "a loaded parked wagon lights the detector and adjacent lamp");
        test.expect(copper(2).equals(use(17, 13, null, true, COLLECTED)), "recover freight with metadata intact");
        var iron = new ItemStack(IRON, 3);
        use(17, 13, iron, false, LOADED);
        test.expect(!at(17, 13).detects(world, BlockPos.pack(x + 17, y, z + 13))
            && iron.equals(use(17, 13, null, true, COLLECTED)), "a full wagon with nonmatching cargo stays dark");
    }

    private void switching() {
        test.expect(at(9, 10).coupled() && at(9, 10).heading() == EAST && state(9, 10).equals("Turn"),
            "the matching line throws the points under the coupled train");
        saved(at(9, 10));
        test.expect(!state(18, 13).equals("On"), "the empty wagon releases a laden-only lamp");
        put(9, 14, "air");
    }

    private void observe() {
        if (!detected && at(2, 6).occupied() && state(2, 6).equals("Active") && state(3, 6).equals("On")) {
            detected = true;
            saved(at(2, 6));
            visual(2, 6, true);
        }
    }

    private void bend() {
        test.expect(detected && !state(3, 6).equals("On"), "a passing wagon supplies a finite detector signal");
        test.expect(at(12, 10).coupled() && at(12, 10).heading() == NORTH && at(11, 10).coupled(),
            "the two cars follow the same curved path");
        saved(at(12, 10));
        test.expect(!at(18, 4).occupied() && waitingLoad != null && waitingLoad.equals(at(farEnd, 4).cargo()),
            "the waiting car crosses the freed joint with its original load");
    }

    private void boost() {
        test.expect(at(2, 4).phase() == 0 && copper(5).equals(at(2, 4).cargo()) && !state(2, 4).equals("Active"),
            "an unpowered section holds the shipment after skipping the unrelated stop");
        saved(at(2, 4));
        put(3, 4, CONSTANT);
    }

    private void partial() {
        test.expect(state(2, 4).equals("Active") && state(2, 2).equals("Blocked") && copper(3).equals(at(2, 2).cargo()),
            "boost covers two blocks before normal speed could and a partial delivery retains exactly three bars");
        saved(at(2, 2));
        test.expect(copper(maximum).equals(take(1, 2)), "only the two bars that fit left the wagon");
    }

    private void delivered() {
        test.expect(copper(3).equals(take(1, 2)) && take(1, 2) == null, "the freed destination receives the remainder once");
        test.expect(copper(7).equals(take(13, 6)) && new ItemStack(IRON, 4).equals(take(11, 6))
            && take(8, 13) == null && take(10, 13) == null, "both wagons unload through a single stop");
        test.expect(copper(2).equals(take(20, 6)) && new ItemStack(IRON, 3).equals(take(22, 6))
            && at(21, 10).coupled() && at(21, 9).coupled(), "a train assembled at its terminal finishes the round trip");
    }

    private String location(int left, int top, int right, int bottom) {
        StringBuilder report = new StringBuilder();
        for (int i = left; i <= right; i++) {
            for (int k = top; k <= bottom; k++) {
                Rail r = at(i, k);
                if (r != null && r.occupied()) {
                    report.append(" · car at ").append(i).append(", ").append(k).append(" ")
                        .append(Inspector.inspect(world, x + i, y, z + k));
                }
            }
        }
        return report.toString();
    }

    private void again() {
        test.expect(at(2, 9).occupied() && at(2, 9).cargo() == null && state(2, 9).equals("Waiting"),
            "the terminal turned the empty car back toward its loading stop" + location(2, 2, 2, 9));
        supply(1, 9, copper(6));
    }

    private void returned() {
        test.expect(at(9, 13).coupled() && at(9, 12).coupled() && at(9, 13).cargo() == null && at(9, 12).cargo() == null,
            "the lead and trailer exchanged roles for the return through the turnout" + location(9, 6, 12, 13));
        test.expect(DroppedItems.within(world, new Vector3d(x, y - 1, z), new Vector3d(x + 15, y + 4, z + 15)).isEmpty(),
            "the moving displays never become loose stock");
    }

    private void finish() {
        test.expect(at(2, 9).occupied() && copper(6).equals(take(1, 2)) && take(1, 2) == null && take(1, 9) == null,
            "a second shipment completes without resetting the route");
        test.expect(take(11, 6) == null && take(13, 6) == null, "an idle train never repeats a delivery");
    }
}
