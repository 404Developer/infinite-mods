package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailGrade;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.TrackLaying;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Standard freight, an assembly shuttle, and a fitted cart on a grade between two incompatible lines. */
final class StandardTrainTests {
    private static final String PREFIX = "Kinetic_Standard_";
    private static final String WOOD = "Wood_Hardwood_Planks", BRICK = "Rock_Stone_Brick";
    private static final String STATION = "Copper Quay";
    private final SelfTest test;
    private final World world;
    private final long origin, yard, points, corner, detector, station, rival, lift, dock;
    private final ItemStack wagon = marked(Railways.WAGON, 1);
    private final ItemStack trailer = new ItemStack(CartWorks.bogie(STANDARD), 1).withMetadata("RailLot", Codec.INTEGER, 24);
    private final ItemStack bogie = marked(CartWorks.bogie(STANDARD, true), 1);
    private final ItemStack cart = marked(CartWorks.CART, 1);
    private final ItemStack cab = marked("Kinetic_Train_Controls", 1);
    private final ItemStack load = marked("Ingredient_Bar_Copper", 7);
    private List<Ref<EntityStore>> body = List.of();
    private boolean turned, followed, swept, detected, climbed, descended, crossed;
    private double firstX;
    private double returnPosition = Double.NaN;
    private boolean bodyMoved;

    StandardTrainTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        origin = pack(x, y + 2, z);
        yard = pos(5, 17);
        points = pos(5, 14);
        corner = pos(10, 14);
        detector = pos(10, 11);
        station = pos(10, 10);
        rival = pos(5, 12);
        lift = pos(4, 24);
        dock = pos(11, 24);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(6, this::build);
        test.step(14, this::connect);
        test.step(21, this::prepare);
        test.step(27, this::dispatch);
        for (int tick = 30; tick < 210; tick += 2) test.step(tick, this::observe);
        test.step(54, this::releaseSignal);
        test.step(122, this::reverse);
        // Change speed on the move. Each interval covers six steps on the same return trip.
        test.step(127, () -> sampleReturn(-1, -1));
        test.step(133, () -> sampleReturn(-1, -2));
        test.step(139, () -> sampleReturn(-2, -2));
        test.step(145, () -> sampleReturn(-2, -1));
        test.step(151, () -> sampleReturn(-1, -1));
        test.step(210, this::delivery);
        test.step(217, this::clear);
        test.step(224, () -> test.expect(sweep() == 0, "Standard yard left no loose frames, fittings or freight"));
        return 225;
    }

    private static ItemStack marked(String id, int count) {
        return new ItemStack(id, count).withMetadata("RailLot", Codec.INTEGER, 23);
    }

    private long pos(int i, int k) { return offset(origin, i, 0, k); }
    private long gradeCell(int i) { return offset(origin, i, i > 20 ? 1 : 0, 6); }
    private Rail rail(long p) { return Rail.at(world, x(p), y(p), z(p)); }
    private String state(long p) { return Blocks.state(world, x(p), y(p), z(p)); }
    private BlockType block(long p) { return Blocks.type(world, x(p), y(p), z(p)); }
    private void put(long p, String id) { test.place(x(p), y(p), z(p), id, UP); }

    private void clear() {
        clear(2, 13, 8, 19);
        clear(2, 13, 22, 26);
        clear(14, 26, 4, 8);
    }

    private void clear(int minX, int maxX, int minZ, int maxZ) {
        for (int i = minX; i <= maxX; i++) for (int k = minZ; k <= maxZ; k++) {
            for (int j = 5; j >= -1; j--) {
                long p = offset(origin, i, j, k);
                if (block(p) != BlockType.EMPTY) Blocks.place(world, x(p), y(p), z(p), "air", RotationTuple.NONE);
                if (Fluids.fluid(world, x(p), y(p), z(p)) != null) Fluids.set(world, x(p), y(p), z(p), null, 0);
            }
        }
    }

    private int sweep() {
        return DroppedItems.collect(world, new Vector3d(x(origin), y(origin) - 2, z(origin)),
            new Vector3d(x(origin) + 30, y(origin) + 6, z(origin) + 30),
            ContainerPort.of(new SimpleItemContainer((short) 32)));
    }

    private void track(long p, String id, Direction face) {
        var rotation = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == face).findFirst().orElseThrow();
        test.expect(Blocks.place(world, x(p), y(p), z(p), id, rotation), "lay " + id + " at " + BlockPos.toString(p));
    }

    private void build() {
        sweep();
        var ids = Railways.STANDARD_TRACK;
        var names = List.of("Rail", "Curved_Rail", "Switch_Rail", "Powered_Rail", "Detector_Rail",
            "Rail_Stop", "Rail_Signal", "Cart_Assembler", "Ramp_Rail", "Crossing_Rail", "Controller_Rail");
        test.expect(ids.equals(names.stream().map(n -> PREFIX + n).toList())
            && Railways.track(STANDARD).equals(ids), "all eleven Standard tracks registered in rail kind order");
        for (int kind : new int[]{SWITCH, POWERED, STOP, SIGNAL, ASSEMBLER, CONTROLLER}) {
            var type = BlockType.getAssetMap().getAsset(ids.get(kind));
            test.expect(type != null && SignalInputs.receiver(type) != null, "control input on " + ids.get(kind));
        }
        for (String name : List.of("Train_Bogie_Frame", "Workshop_Cart_Frame", "Bogie_Wheel", "Bogie_Riser",
                "Long_Bogie_Frame", "Long_Bogie_Wheel", "Cargo_Wagon_Empty", "Cargo_Wagon_Loaded", "Rail_Wheel")) {
            var item = Item.getAssetMap().getAsset(PREFIX + name);
            test.expect(item != null && item.isVariant(), "registered hidden rolling part " + PREFIX + name);
        }

        // A closer platform with the same name beyond the straight exit is on compact track.
        put(offset(station, DOWN), "Kinetic_Depot");
        track(rival, Railways.TRACK.get(STOP), NORTH);
        for (int k = 13; k <= 18; k++) track(pos(5, k), ids.get(k == 14 ? SWITCH : STRAIGHT), NORTH);
        for (int i = 6; i < 10; i++) track(pos(i, 14), ids.get(STRAIGHT), EAST);
        track(corner, ids.get(CURVE), WEST);
        for (int k = 10; k < 14; k++) track(pos(10, k), ids.get(k == 10 ? STOP : k == 11 ? DETECTOR : STRAIGHT), NORTH);

        // Leave a real gap for the player's endpoint builder between two clamps.
        for (int i = 4; i <= 11; i++) put(offset(pos(i, 24), DOWN), "Rock_Stone");
        track(lift, ids.get(ASSEMBLER), EAST);
        track(dock, ids.get(ASSEMBLER), EAST);

        track(gradeCell(16), Railways.TRACK.get(STRAIGHT), EAST);
        for (int i = 17; i <= 23; i++) {
            int kind = switch (i) { case 18 -> SIGNAL; case 19 -> POWERED; case 20 -> RAMP; default -> STRAIGHT; };
            track(gradeCell(i), ids.get(kind), EAST);
        }
        track(gradeCell(24), Railways.WIDE_TRACK.get(STRAIGHT), EAST);
    }

    private void connect() {
        var stock = hand(new ItemStack(Railways.STANDARD_TRACK.get(STRAIGHT), 6));
        var result = TrackLaying.lay(world, lift, dock, false, stock, event -> {});
        test.expect("built".equals(result.status()) && result.count() == 6 && ItemStack.isEmpty(stock.getItemStack((short) 0)),
            "six paid Standard rails link the assembly tracks, got " + result);
        for (int i = 5; i <= 10; i++) {
            var part = rail(pos(i, 24));
            test.expect(part != null && part.kind() == STRAIGHT && part.gauge() == STANDARD, "Standard infill " + i);
        }
        long[] samples = {yard, corner, points, gradeCell(19), detector, station, gradeCell(18), lift, gradeCell(20)};
        for (int kind = 0; kind < samples.length; kind++) {
            var track = rail(samples[kind]);
            test.expect(track != null && track.kind() == kind && saved(track), "Standard component, save and clone for kind " + kind);
        }
        for (int i = 16; i < 24; i++) {
            long a = gradeCell(i), b = gradeCell(i + 1);
            boolean open = i != 16 && i != 23;
            test.expect(RailGrade.joins(world, a, EAST, b) == open && RailGrade.joins(world, b, WEST, a) == open,
                "reciprocal gauge and grade joint " + i);
        }
        test.expect(RailDispatch.name(world, station, STATION) && RailDispatch.name(world, rival, STATION),
            "give the two competing platforms the same name");
    }

    private static boolean saved(Rail track) {
        var encoded = Rail.CODEC.encode(track, new ExtraInfo());
        var decoded = Rail.CODEC.decode(encoded, new ExtraInfo());
        var clone = track.clone();
        return track.gauge() == STANDARD && track.broad() && !track.wide()
            && decoded.gauge() == STANDARD && clone.gauge() == STANDARD
            && decoded.contents().equals(track.contents()) && clone.contents().equals(track.contents())
            && encoded.equals(Rail.CODEC.encode(decoded, new ExtraInfo()))
            && encoded.equals(Rail.CODEC.encode(clone, new ExtraInfo()));
    }

    private static SimpleItemContainer hand(ItemStack stack) {
        var hand = new SimpleItemContainer((short) 1);
        if (stack != null) hand.setItemStackForSlot((short) 0, stack);
        return hand;
    }

    private ItemStack use(long p, ItemStack stock, boolean crouch, RailOrders.Result expected) {
        var hand = hand(stock);
        var actual = RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, crouch);
        var left = hand.getItemStack((short) 0);
        test.expect(actual == expected && (stock == null || ItemStack.isEmpty(left)),
            "Standard control at " + BlockPos.toString(p) + " expected " + expected + ", got " + actual);
        return left;
    }

    private List<String> shown(long p) {
        return WagonDisplays.shown(world, x(p), y(p), z(p)).stream().map(ItemStack::getItemId).toList();
    }

    private boolean cargoProps(long p, boolean laden) {
        String axle = PREFIX + "Rail_Wheel";
        return shown(p).equals(List.of(PREFIX + "Cargo_Wagon_" + (laden ? "Loaded" : "Empty"), axle, axle));
    }

    private boolean fittedCart(long p) {
        String wheel = PREFIX + "Bogie_Wheel";
        return shown(p).equals(List.of(PREFIX + "Workshop_Cart_Frame", wheel, wheel, PREFIX + "Bogie_Riser"));
    }

    /** The paid frame determines the visible chassis and both axles throughout the trip. */
    private boolean bogieProps(long p, boolean large) {
        String wheel = PREFIX + (large ? "Long_Bogie_Wheel" : "Bogie_Wheel");
        return (large ? bogie : trailer).equals(rail(p).frame())
            && shown(p).equals(List.of(PREFIX + (large ? "Long_Bogie_Frame" : "Train_Bogie_Frame"), wheel, wheel));
    }

    private void prepare() {
        use(yard, wagon, true, PARKED);
        use(yard, trailer, false, COUPLED);
        use(detector, null, false, LADEN);
        var rear = rail(offset(yard, SOUTH));
        test.expect(rear.index() == 1 && trailer.equals(rear.frame()) && saved(rear),
            "couple a separately marked trailer to the Standard freight train");
        use(lift, bogie, false, PARKED);
        put(offset(lift, UP), WOOD);
        put(offset(lift, 0, 2, 0), BRICK);
        test.expect(Bonds.join(world, offset(lift, UP), offset(lift, 0, 2, 0)) == 1, "bond both workshop blocks");
        use(gradeCell(18), null, false, HOLD);
        use(gradeCell(19), null, false, POWER);
        long start = gradeCell(17);
        use(start, cart, true, PARKED);
        var hand = hand(cab);
        test.expect(RailRiders.fitting(world, x(start), y(start), z(start), hand, (short) 0)
            && ItemStack.isEmpty(hand.getItemStack((short) 0)) && cab.equals(rail(start).fitting()) && saved(rail(start)),
            "fit and save one marked control panel on a Standard workshop cart");
        test.expect(!RailRiders.operate(world, x(yard), y(yard), z(yard), 1) && rail(yard).parked(),
            "a cargo wagon without controls cannot take a driving command");
    }

    private void dispatch() {
        test.expect(cargoProps(yard, false) && fittedCart(gradeCell(17))
            && "On".equals(state(lift)) && "Active".equals(state(gradeCell(19))),
            "Standard cargo and cart displays, clamp and powered track respond before departure");
        test.expect(bogieProps(offset(yard, SOUTH), false) && bogieProps(lift, true),
            "the short Standard trailer and long Standard assembly bogie show their own running gear");
        test.expect("Sweep".equals(state(corner)) && state(offset(corner, WEST)).startsWith("Sweep")
            && state(offset(corner, NORTH)).startsWith("Sweep"), "Standard bend and both approaches share a sweep");
        use(yard, load, false, LOADED);
        var route = new RailSchedule(List.of(new RailSchedule.Visit(STATION, RailSchedule.Action.UNLOAD, 0)), false);
        test.expect(RailDispatch.program(world, yard, route) && saved(rail(yard)) && load.equals(rail(yard).cargo()),
            "dispatch marked freight with a persistent Standard timetable");
        use(yard, null, false, RELEASED);
        use(lift, null, false, FITTED);
        test.expect(rail(lift).body() != null && rail(lift).body().parts().size() == 2 && saved(rail(lift))
            && block(offset(lift, UP)) == BlockType.EMPTY && block(offset(lift, 0, 2, 0)) == BlockType.EMPTY,
            "clamp lifts both glued blocks into the bogie manifest");
        drive(gradeCell(17), 1);
    }

    private void drive(long p, int command) {
        test.expect(RailRiders.operate(world, x(p), y(p), z(p), command)
            && RailRiders.command(world, x(p), y(p), z(p)) == command && rail(p).parked() == (command == 0),
            "Standard panel accepts command " + command + " at " + BlockPos.toString(p));
    }

    /** Sample several ticks per joint, allowing for changes in speed. */
    private void observe() {
        crossed |= rail(rival).occupied() || rail(gradeCell(16)).occupied() || rail(gradeCell(24)).occupied();
        if (!turned && rail(points).index() == 0) {
            turned = rail(points).heading() == EAST && "Turn".equals(state(points)) && cargoProps(points, true);
        }
        if (!followed && rail(points).index() == 1) {
            followed = rail(points).heading() == EAST && "Turn".equals(state(points)) && bogieProps(points, false);
        }
        if (!swept && rail(corner).occupied()) {
            swept = rail(corner).heading() == NORTH && rail(corner).phase() != 0 && "Sweep".equals(state(corner))
                && load.equals(rail(corner).cargo()) && cargoProps(corner, true);
        }
        if (!detected && rail(detector).occupied()) {
            var output = SignalOutputs.source(block(detector));
            var items = SignalReadings.read(world, x(detector), y(detector), z(detector), SignalReadings.Kind.ITEMS);
            detected = output != null && output.sample(world, x(detector), y(detector), z(detector)).level() == 15
                && items != null && items.amount() == load.getQuantity() && "Active".equals(state(detector));
        }
        var ramp = rail(gradeCell(20));
        if (ramp.occupied() && cab.equals(ramp.fitting()) && fittedCart(gradeCell(20))) {
            climbed |= ramp.grade() == 1 && ramp.heading() == EAST;
            descended |= ramp.grade() == -1 && ramp.heading() == WEST;
        }

        // Follow the same native block displays as the bogie crosses the middle of the new line.
        long mid = pos(7, 24);
        var middle = rail(mid);
        if (!bodyMoved && middle != null && middle.body() != null && bogieProps(mid, true)) {
            var refs = WagonDisplays.bodyEntities(world, x(mid), y(mid), z(mid));
            if (refs.size() != 2) return;
            var first = refs.getFirst();
            var transform = first.getStore().getComponent(first, TransformComponent.getComponentType());
            if (transform == null) return;
            double currentX = transform.getPosition().x();
            if (body.isEmpty()) {
                body = refs;
                firstX = currentX;
            } else {
                bodyMoved = body.equals(refs) && currentX > firstX + .1;
            }
        }
    }

    private void releaseSignal() {
        long post = gradeCell(18);
        test.expect(rail(post).mode() && rail(post).phase() == 0 && cart.equals(rail(post).frame())
            && cab.equals(rail(post).fitting()) && Blocks.DEFAULT_STATE.equals(state(post))
            && RailRiders.command(world, x(post), y(post), z(post)) == 1,
            "a held Standard signal stops the fitted cart at the post");
        drive(post, 0);
        test.expect(RailOrders.wrench(world, x(post), y(post), z(post), false) == CLEAR && !rail(post).mode(),
            "release the signal without reversing the waiting cart");
        drive(post, 1);
    }

    private void reverse() {
        long end = gradeCell(23);
        var here = rail(end);
        test.expect(climbed && cart.equals(here.frame()) && here.phase() == 0 && here.heading() == EAST
            && cab.equals(here.fitting()) && !crossed, "fitted cart climbs and stops before Wide track");
        drive(end, -1);
    }

    private void sampleReturn(int previous, int next) {
        for (int i = 23; i >= 17; i--) {
            long cell = gradeCell(i);
            var here = rail(cell);
            if (!cart.equals(here.frame())) continue;
            double position = i + .5 + here.heading().dx * here.phase() / 12.0;
            int command = RailRiders.command(world, x(cell), y(cell), z(cell));
            test.expect(here.heading() == WEST && !here.parked() && cab.equals(here.fitting()) && command == previous,
                "the marked Standard cart keeps its panel and direction");
            if (Double.isFinite(returnPosition)) {
                double distance = position - returnPosition;
                test.expect(Math.abs(distance - previous / 2.0) < .001,
                    "Standard cart moves at setting " + previous + " for six ticks · travelled " + distance);
            }
            returnPosition = position;
            if (previous != next) drive(cell, next);
            return;
        }
        test.expect(false, "the marked Standard cart stays on the return grade during speed changes");
    }

    private void delivery() {
        var stop = rail(station);
        test.expect(turned && followed && swept && !crossed && stop.parked() && wagon.equals(stop.frame())
            && stop.length() == 2 && stop.cargo() == null && cargoProps(station, false),
            "Standard head and tail took the diverging switch (" + turned + ", " + followed + ") and sweep ("
                + swept + ") and stopped empty at the correct platform");
        var output = SignalOutputs.source(block(detector));
        test.expect(detected && rail(detector).index() == 1 && bogieProps(detector, false)
            && output != null && output.sample(world, x(detector), y(detector), z(detector)).level() == 0
            && Blocks.DEFAULT_STATE.equals(state(detector)),
            "laden-only detector lights for the load and turns off under the empty trailer");
        var depot = ItemLookup.find(world, x(station), y(station) - 1, z(station), null);
        test.expect(depot != null && load.equals(depot.extract(64, stack -> true, false))
            && ItemStack.isEmpty(depot.extract(64, stack -> true, false)), "one exact marked shipment arrived below the stop");

        long bottom = offset(dock, UP), top = offset(bottom, UP);
        test.expect(bodyMoved && body.stream().noneMatch(Ref::isValid) && bogieProps(dock, true)
            && rail(dock).parked() && rail(dock).body() == null && WOOD.equals(block(bottom).getId())
            && BRICK.equals(block(top).getId()) && Bonds.linked(world, bottom, top),
            "two moving native props retire as the destination clamp restores the glued structure");
        test.expect(Bonds.release(world, bottom) == 1, "remove the restored bond");

        long home = gradeCell(17);
        test.expect(descended && !crossed && cart.equals(rail(home).frame()) && rail(home).phase() == 0
            && rail(home).heading() == WEST && cab.equals(rail(home).fitting()),
            "Standard cart returns downhill and stops before compact track");
        drive(home, 0);
        var hand = hand(null);
        test.expect(RailRiders.fitting(world, x(home), y(home), z(home), hand, (short) 0)
            && cab.equals(hand.getItemStack((short) 0)) && rail(home).fitting() == null
            && !RailRiders.operate(world, x(home), y(home), z(home), 1),
            "recover the original panel and retire its controls");
        recover(home, cart);
        recover(dock, bogie);
        recover(detector, trailer);
        recover(station, wagon);
    }

    private void recover(long p, ItemStack frame) {
        var recovered = use(p, null, true, RECOVERED);
        test.expect(frame.equals(recovered) && !rail(p).occupied(), "recover exactly one paid " + frame.getItemId());
    }
}
