package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors;
import com.hytaleinfinite.kinetic.conveyor.ChainNode;
import com.hytaleinfinite.kinetic.conveyor.ChainUse;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailReports;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailGrade;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.RailSchedule.Visit;
import com.hytaleinfinite.kinetic.rail.RailWait;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.TimetablePage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;
import static com.hytaleinfinite.kinetic.rail.RailSchedule.Action.FILL;
import static com.hytaleinfinite.kinetic.rail.RailSchedule.Action.VISIT;

/** Scheduled freight on both gauges, a turnout, converging trains and a manually held directional lamp. */
final class RailScheduleTests {
    private static final String DEPOT = "Kinetic_Depot";
    private static final String CONSTANT = "Signals_Constant";
    private static final String COPPER = "Ingredient_Bar_Copper", IRON = "Ingredient_Bar_Iron";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private boolean overlap;
    private int departures;

    RailScheduleTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(6, this::build);
        test.step(14, () -> {
            // The three display links stay local until the dispatcher programs them.
            for (int k : new int[]{7, 9}) {
                com.hytaleinfinite.kinetic.instruments.InstrumentUse.adjust(world, x + 3, y, z + k, false, null, false);
            }
        });
        test.step(19, this::dispatch);
        oval();
        hillside();
        alternatePlatforms();
        // At 3 blocks/s² the first twelfth is committed after seven ticks.
        test.step(29, this::entry);
        test.step(29, this::reload);
        test.step(46, this::reports);
        for (int i = 20; i < 327; i++) test.step(i, this::observe);
        test.step(75, () -> {
            test.expect(!overlap && (present(17, 7) || present(21, 12)),
                "the second train stays outside the occupied junction");
        });
        // The shuttle now brakes to a standstill at the red post, then starts from rest.
        test.step(86, this::held);
        test.step(143, () -> {
            test.expect(rail(21, 2).parked(), "first service clears the shared junction");
            use(21, 2, false, true, RECOVERED);
        });
        test.step(166, this::rear);
        test.step(184, this::deliver);
        test.step(189, () -> place(16, 8, CONSTANT));
        test.step(204, this::pulse);
        test.step(226, this::returnTrip);
        test.step(224, () -> checkDelivery(7, 5));
        test.step(326, this::waitForBoth);
        test.step(330, this::postal);
        test.step(355, () -> {
            test.expect(rail(9, 25).occupied() && rail(9, 25).parked(),
                "empty Fetch and Deliver calls skip their long delays and finish the route");
            var edge = BlockPos.pack(x + 9, y + 5, z + 18);
            var gap = BlockPos.offset(edge, 1, 0, 0);
            var overlap = BlockPos.pack(x + 9, y + 3, z + 22);
            test.expect(Railways.mailStop(world, edge) == pos(9, 18) && Railways.mailStop(world, gap) == gap
                && Railways.mailStop(world, overlap) == pos(9, 25),
                "Postbox range includes five blocks, excludes a diagonal beyond five and selects the closer of two stops");
            var office = Freight.at(world, x + 9, y + 5, z + 18);
            var gallery = Freight.at(world, x + 9, y + 5, z + 25);
            office.address("Office");
            gallery.address("Gallery");
            var upstairs = ItemLookup.find(world, x + 9, y + 5, z + 18, DOWN);
            test.expect(upstairs.insert(Parcel.seal(List.of(bars(COPPER, 5)), "Gallery"), false) == 1,
                "post a sealed shipment five blocks above the first stop");
            var pier = Freight.at(world, x + 10, y, z + 18);
            pier.cyclePickup();
            test.expect(!pier.acceptsPickup(false) && pier.acceptsPickup(true),
                "reserve the far Postbox for scheduled Fetch calls");
            var top = ItemLookup.find(world, x + 10, y, z + 18, UP);
            var parcel = Parcel.seal(List.of(bars(IRON, 11)), "Arch 3");
            var other = Parcel.seal(List.of(bars(IRON, 1)), "Another train");
            test.expect(top.insert(other, false) == 1 && top.insert(parcel, false) == 1,
                "post a matching letter behind an unrelated parcel at the far end of the shuttle");
            var packet = Parcel.seal(List.of(bars(IRON, 7)), "Spur 4");
            test.expect(depot(11, 18).insert(packet, false) == 1
                && depot(11, 18).insert(bars(IRON, 2), false) == 0, "post a second sealed parcel directly from a Chain Station");
            for (int i = 0; i < 23; i++) shuttle(bars(IRON, 1).withMetadata("Bin", Codec.INTEGER, i), false, LOADED);
            shuttle(Parcel.seal(List.of(bars(COPPER, 3)), "Island"), false, LOADED);
            send(9, 25, false, new Visit("*", RailSchedule.Action.FETCH, 1).address("{Arch 3,Spur 4,Gallery}"),
                new Visit("Br*", RailSchedule.Action.DELIVER, 0));
            test.when(() -> rail(9, 18).cartSupplies().size() == 26 && rail(9, 18).cartSupplies().stream()
                .filter(Parcel::box).noneMatch(p -> "Island".equals(Parcel.destination(p))), 160, () -> {
                var saved = Rail.CODEC.decode(Rail.CODEC.encode(rail(9, 18), new ExtraInfo()), new ExtraInfo());
                test.expect(saved.mail().isEmpty() && saved.cartSupplies().equals(rail(9, 18).cartSupplies())
                    && saved.cartSupplies().stream().filter(Parcel::box).count() == 3
                    && saved.clone().cartSupplies().equals(saved.cartSupplies()),
                    "sealed train mail shares the real Chest Cart inventory and survives save and clone");
                var late = Parcel.seal(List.of(bars(COPPER, 9)), "Gallery");
                test.expect(office.outgoing().isEmpty() && upstairs.insert(late, false) == 1,
                    "a second parcel arrives during the scheduled pickup wait");
                test.expect(upstairs.insert(Parcel.seal(List.of(bars(COPPER, 10)), "Gallery"), false) == 1,
                    "offer one parcel more than the cart can carry");
            });
        });
        test.step(635, () -> {
            var gallery = ItemLookup.find(world, x + 9, y + 5, z + 25, null);
            var letter = gallery.extract(1, Parcel::box, false);
            var late = gallery.extract(1, Parcel::box, false);
            test.expect("Gallery".equals(Parcel.destination(letter)) && List.of(bars(COPPER, 5)).equals(Parcel.contents(letter))
                && "Gallery".equals(Parcel.destination(late)) && List.of(bars(COPPER, 9)).equals(Parcel.contents(late))
                && gallery.extract(1, Parcel::box, true) == null,
                "train collects and delivers exactly once at both five-block boundaries");
            var left = Freight.at(world, x + 9, y + 5, z + 18).outgoing();
            test.expect(left.size() == 1 && List.of(bars(COPPER, 10)).equals(Parcel.contents(left.getFirst()))
                && rail(9, 25).cartSupplies().size() == 23 && rail(9, 25).cartSupplies().stream().noneMatch(Parcel::box),
                "a full cart leaves the excess parcel at its source without using hidden space or taking supplies");
            var manual = take(10, 18);
            test.expect("Island".equals(Parcel.destination(manual)) && List.of(bars(COPPER, 3)).equals(Parcel.contents(manual)),
                "deliver a hand-loaded parcel from the same chest while fetching the next batch");
            var parcel = take(10, 25);
            test.expect(rail(9, 25).parked() && rail(9, 25).mail().isEmpty() && "Arch 3".equals(Parcel.destination(parcel))
                && List.of(bars(IRON, 11)).equals(Parcel.contents(parcel)) && take(10, 25) == null,
                "wildcard Fetch and Deliver find the two live platforms, wait after collection and finish once");
            var remaining = Freight.at(world, x + 10, y, z + 18).outgoing();
            test.expect(remaining.size() == 1 && "Another train".equals(Parcel.destination(remaining.getFirst())),
                "Fetch searches the tray by parcel address and leaves unrelated mail in place");
            var packet = take(11, 25);
            test.expect("Spur 4".equals(Parcel.destination(packet)) && List.of(bars(IRON, 7)).equals(Parcel.contents(packet))
                && take(11, 25) == null && ChainNode.at(world, x + 11, y, z + 18).loadCount() == 0,
                "train exchanges addressed parcels with two Chain Stations independently of adjacent Postboxes");
            var timeout = new RailWait(RailWait.Kind.DELAY, RailWait.Comparison.AT_LEAST, 1, "", true);
            send(9, 25, false, new Visit("Bridge", FILL, 0, 100, List.of(timeout)));
        });
        test.step(366, this::fill);
        test.step(410, this::lostStop);
        test.step(442, this::rename);
        test.step(540, () -> checkDelivery(3, 4));
        test.step(661, this::finish);
        test.step(646, () -> test.expect(!rail(9, 25).parked() && rail(9, 25).cargo() == null,
            "an empty platform waits until the alternative delay expires"));
        int expired = 650 + world.getTps();
        test.step(expired, () -> {
            test.expect(rail(9, 25).parked() && rail(9, 25).cargo() == null,
                "the train can finish a Fill call after its OR delay without inventing freight");
            var zero = new RailWait(RailWait.Kind.DELAY, RailWait.Comparison.AT_LEAST, 0, "", false);
            var pulse = new RailWait(RailWait.Kind.PULSE, RailWait.Comparison.EXACT, 0, "", false);
            send(9, 25, false, new Visit("Bridge", VISIT, 0, 100, List.of(zero, pulse)));
        });
        test.step(expired + 8, () -> {
            test.expect(!rail(9, 25).parked(), "an AND pulse condition still needs a powered stop");
            place(8, 25, CONSTANT);
        });
        test.step(expired + 15, () -> {
            test.expect(!rail(9, 25).parked(), "the station pulse stays latched until power is released");
            place(8, 25, "air");
        });
        test.step(expired + 27, () -> test.expect(rail(9, 25).parked(), "a pulse can finish a plain Visit call"));
        test.step(expired + 32, this::clear);
        test.step(expired + 39, this::sweep);
        return expired + 40;
    }

    private long pos(int i, int k) { return BlockPos.pack(x + i, y, z + k); }
    private Rail rail(int i, int k) { return Rail.at(world, x + i, y, z + k); }
    private String state(int i, int k) { return Blocks.state(world, x + i, y, z + k); }
    private boolean present(int i, int k) { return rail(i, k) != null && rail(i, k).occupied(); }
    private void place(int i, int k, String id) { test.place(x + i, y, z + k, id, UP); }

    private void clear() {
        for (int k : new int[] {4, 12}) test.place(x + 4, y - 1, z + k, "air", UP);
        for (int k : new int[] {18, 25}) test.place(x + 9, y + 5, z + k, "air", UP);
        for (int k = 14; k <= 26; k++) for (int h = 2; h >= -1; h--) {
            if (Blocks.type(world, x + 4, y + h, z + k) != BlockType.EMPTY) {
                test.place(x + 4, y + h, z + k, "air", UP);
            }
        }
        for (int i = 2; i <= 25; i++) for (int k = 1; k <= 26; k++) {
            if (i <= 6 && k <= 13 || i >= 8 && i <= 11 || i >= 12 && i <= 22 && k <= 14
                || i >= 19 && k >= 16 && k <= 24 || i == 13 && k >= 17 && k <= 25
                || i >= 14 && i <= 18 && k == 21) {
                if (Blocks.type(world, x + i, y, z + k) != BlockType.EMPTY) place(i, k, "air");
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 1, z), new Vector3d(x + 27, y + 6, z + 27),
            ContainerPort.of(new SimpleItemContainer((short) 48)));
    }

    private void track(int i, int k, int kind, Direction direction) {
        track(i, 0, k, kind, direction, false);
    }

    private void track(int i, int h, int k, int kind, Direction direction, boolean wide) {
        var turn = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == direction).findFirst().orElseThrow();
        var tracks = wide ? Railways.WIDE_TRACK : Railways.TRACK;
        if (!Blocks.place(world, x + i, y + h, z + k, tracks.get(kind), turn)) {
            test.expect(false, "place timetable rail at " + i + ", " + k);
        }
    }

    private void build() {
        sweep();
        for (int k : new int[] {4, 12}) test.place(x + 4, y - 1, z + k, "Kinetic_Postbox", UP);
        for (int k = 4; k <= 12; k++) {
            track(4, k, switch (k) { case 4, 12 -> STOP; case 7, 9 -> SIGNAL; default -> STRAIGHT; }, NORTH);
        }
        for (int i : new int[]{3, 5}) {
            place(i, 4, DEPOT);
            place(i, 12, DEPOT);
        }
        for (int k = 4; k <= 14; k++) track(10, k, k == 4 || k == 14 ? STOP : k == 9 ? SWITCH : STRAIGHT, NORTH);
        for (int i = 11; i <= 16; i++) track(i, 9, i == 16 ? STOP : STRAIGHT, EAST);
        // South and west face the same northbound stem. Each has a post outside the junction.
        for (int k = 2; k <= 12; k++) {
            int kind = k == 2 ? STOP : k == 4 || k == 12 ? SIGNAL : k == 7 ? SWITCH : STRAIGHT;
            track(21, k, kind, k == 7 ? SOUTH : NORTH);
        }
        for (int i = 17; i < 21; i++) track(i, 7, i == 17 ? SIGNAL : STRAIGHT, EAST);
        for (int k : new int[] {18, 25}) {
            place(10, k, "Kinetic_Postbox");
            test.place(x + 9, y + 5, z + k, "Kinetic_Postbox", UP);
            place(11, k, ChainConveyors.STATION);
        }
        for (int k = 18; k <= 25; k++) track(9, k, k == 18 || k == 25 ? STOP : k == 22 ? SIGNAL : k == 20 ? DETECTOR : STRAIGHT, NORTH);
        place(4, 3, Instruments.LINK);
        place(4, 13, Instruments.LINK);
        place(8, 20, Instruments.LINK);
        place(8, 22, Instruments.TUBE);
        place(3, 9, Instruments.TUBE);
        place(3, 7, Instruments.TUBE);
    }

    private void use(int i, int k, boolean wagon, boolean crouch, RailOrders.Result result) {
        var hand = new SimpleItemContainer((short) 1);
        if (wagon) hand.setItemStackForSlot((short) 0, new ItemStack(Railways.WAGON, 1));
        var actual = RailOrders.use(world, x + i, y, z + k, hand, (short) 0, crouch);
        test.expect(actual == result && (!wagon || (result == BUSY) != ItemStack.isEmpty(hand.getItemStack((short) 0))),
            "dispatch control at " + i + ", " + k + " expects " + result + ", got " + actual);
    }

    private void name(int i, int k, String value) {
        test.expect(RailDispatch.name(world, pos(i, k), value) && rail(i, k).name().equals(value.strip()),
            "name the station " + value.strip());
    }

    private void send(int i, int k, boolean loop, Visit... visits) {
        var order = new RailSchedule(List.of(visits), loop);
        test.expect(RailDispatch.program(world, pos(i, k), order) && RailDispatch.order(world, pos(i, k)) != order,
            "copy the timetable onto the parked lead car at " + i + ", " + k);
        use(i, k, false, false, RELEASED);
    }

    private ItemPort depot(int i, int k) { return ItemLookup.find(world, x + i, y, z + k, null); }
    private ItemStack take(int i, int k) { return depot(i, k).extract(999, item -> true, false); }
    private ItemStack bars(String id, int amount) { return new ItemStack(id, amount).withMetadata("Trip", Codec.INTEGER, 15); }
    private void give(int i, int k, ItemStack item) {
        test.expect(depot(i, k).insert(item, false) == item.getQuantity(), "supply timetable platform " + i + ", " + k);
    }

    private Freight post(int k) { return Freight.at(world, x + 4, y - 1, z + k); }

    private void post(int k, String name, String destination, int count) {
        post(k).address(name);
        var top = ItemLookup.find(world, x + 4, y - 1, z + k, UP);
        for (int i = 1; i <= count; i++) {
            var item = Parcel.seal(List.of(bars(COPPER, i)), destination);
            test.expect(top.insert(item, false) == 1, "post sealed lot for " + destination + " · " + i);
        }
    }

    private void collectPost(int k, String name, int count) {
        var port = ItemLookup.find(world, x + 4, y - 1, z + k, null);
        boolean exact = post(k).outgoing().isEmpty() && post(k).contents().size() == count;
        for (int i = 1; i <= count; i++) {
            var parcel = port.extract(1, Parcel::box, false);
            exact &= name.equals(Parcel.destination(parcel)) && List.of(bars(COPPER, i)).equals(Parcel.contents(parcel));
        }
        test.expect(exact && post(k).contents().isEmpty(), "exchange at " + name + " leaves all " + count
            + " received parcels in the Postbox independently of the cargo action");
    }

    private void dispatch() {
        post(4, "Waterfront", "Factory", 2);
        post(12, "Factory", "Waterfront", Freight.MAIL_SLOTS);
        name(4, 12, "  Foundry  ");
        test.expect(Instruments.configure(world, x + 4, y, z + 3, 14, Instrument.Port.FRONT, Instrument.Mode.ARRIVALS, 0, "NOR*47", "")
            && Instruments.configure(world, x + 4, y, z + 13, 15, Instrument.Port.REAR, Instrument.Mode.TRAIN_STATUS, 0, "", "")
            && Instruments.configure(world, x + 8, y, z + 20, 16, Instrument.Port.RIGHT, Instrument.Mode.PASSING, 0, "", ""),
            "read arrivals, current train and passing train with three physical display links");
        name(4, 4, "Harbour");
        test.expect(!RailDispatch.name(world, pos(4, 12), "a\nb") && !RailDispatch.name(world, pos(4, 12), "1".repeat(RailSchedule.NAME_LIMIT + 1))
            && rail(4, 12).name().equals("Foundry"), "reject malformed and oversized station signs without replacing valid names");
        test.expect("Clear".equals(state(4, 9)) && "Approach".equals(state(4, 7)),
            "a green section leads to an amber station approach");
        test.expect("ValueGreen".equals(state(3, 9)) && "ValueAmber".equals(state(3, 7)),
            "tubes beside green and approach posts reproduce the two aspects · " + state(3, 9) + " / " + state(3, 7));
        give(3, 12, bars(COPPER, 7));
        give(5, 12, bars(IRON, 5));
        for (int i : new int[]{3, 5}) give(i, 4, new ItemStack("Rock_Stone", 1));
        use(4, 12, true, true, PARKED);
        test.expect(RailDispatch.renameTrain(world, pos(4, 12), "  Northern   Passenger and Cargo No. 47  "),
            "give a parked train a 35-character name");
        use(4, 12, true, false, COUPLED);
        test.expect(!RailDispatch.renameTrain(world, pos(4, 12), "a|b")
            && !RailDispatch.renameTrain(world, pos(4, 12), "a".repeat(36))
            && "Northern Passenger and Cargo No. 47".equals(rail(4, 12).trainName()),
            "forming a longer train preserves the name and invalid input cannot overwrite it");
        send(4, 12, true, new Visit("Foundry", FILL, 1), new Visit("Harbour", RailSchedule.Action.UNLOAD, 0));
        name(10, 14, "Quarry");
        name(10, 4, "Workshop");
        use(10, 4, true, true, PARKED);
        name(16, 9, "Workshop");
        use(10, 14, true, true, PARKED);
        send(10, 14, false, new Visit("Workshop", RailSchedule.Action.SIGNAL, 0));
        name(21, 2, "Landing");
        for (int[] first : List.of(new int[]{17, 7}, new int[]{21, 12})) {
            use(first[0], first[1], true, true, PARKED);
            send(first[0], first[1], false, new Visit("Landing", VISIT, 0));
        }
        name(9, 18, "Ferry");
        name(9, 25, "Bridge");
        use(9, 22, false, false, HOLD);
        shuttle(new ItemStack(CartWorks.CHEST), true, PARKED);
        test.expect(RailDispatch.renameTrain(world, pos(9, 25), "River Run"), "name the passing shuttle");
        send(9, 25, false, new Visit("Ferry", VISIT, 0));
    }

    private void entry() {
        test.expect((rail(17, 7).phase() > 0) != (rail(21, 12).phase() > 0),
            "only one of two trains can reserve the same junction before either enters");
        use(21, 6, true, true, BUSY);
        test.expect(!RailDispatch.renameTrain(world, pos(4, 12), "Moving"), "unparked cars cannot change names");
        test.expect(!RailDispatch.program(world, pos(4, 12), null), "an unparked train refuses route replacement");
    }

    private Rail summit(int k) { return Rail.at(world, x + 4, y + 1, z + k); }

    private void supply(ItemStack stack) {
        var source = ItemLookup.find(world, x + 4, y - 1, z + 26, null);
        test.expect(source != null && source.insert(stack, false) == stack.getQuantity(),
            "one marked load fits the single depot under the wide stop");
    }

    /** Three paid frames with a one-cell gap. A single-stack depot forces separate retries in both directions. */
    private void hillside() {
        var a = bars(IRON, 2);
        var b = bars(COPPER, 3);
        var c = bars(IRON, 5).withMetadata("Trip", Codec.INTEGER, 16);
        test.step(7, () -> {
            test.place(x + 4, y - 1, z + 26, DEPOT, UP);
            place(4, 15, DEPOT);
            track(4, 1, 14, SIGNAL, SOUTH, false);
            for (int k = 15; k <= 26; k++) {
                if (k == 22) continue; // Open siding for assembly. Install the protecting post afterwards.
                int kind = switch (k) {
                    case 15, 23, 26 -> STOP;
                    case 21 -> RAMP;
                    default -> STRAIGHT;
                };
                track(4, k < 21 ? 1 : 0, k, kind, NORTH, true);
            }
        });
        test.step(19, () -> {
            name(4, 26, "Valley Dock");
            name(4, 23, "Yard Gate");
            test.expect(RailDispatch.name(world, BlockPos.pack(x + 4, y + 1, z + 15), "Hilltop"),
                "name the wide platform above the ramp");
            use(4, 26, true, true, PARKED);
            use(4, 26, true, false, COUPLED);
            use(4, 23, true, true, PARKED);
            SavedTrain.spaced(world, pos(4, 26), SOUTH, 4);
            test.expect(rail(4, 24).spacer() && rail(4, 24).contents().isEmpty()
                && rail(4, 26).length() == 4 && rail(4, 25).index() == 1,
                "the saved freight siding retains three paid frames across an empty cell");
            track(4, 0, 22, SIGNAL, NORTH, true);
        });
        test.step(32, () -> {
            long post = BlockPos.pack(x + 4, y + 1, z + 14);
            test.expect(summit(14).gauge() == COMPACT && summit(15).gauge() == WIDE
                && !RailGrade.joins(world, post, SOUTH, BlockPos.offset(post, SOUTH)),
                "a compact post rejects the adjacent wide platform");
            var advice = Inspector.inspect(world, x + 4, y + 1, z + 14);
            test.expect(advice.stream().anyMatch(s -> s.contains("Connect track")),
                "the disconnected post explains how to connect track · " + advice);
            String uphill = state(4, 22);
            test.expect("Approach".equals(uphill), "a wide post sees the uphill station · " + uphill);
            supply(a);
            test.expect(!RailDispatch.program(world, pos(4, 24), null), "a gap cannot edit the train's timetable");
            send(4, 25, false, new Visit("Valley Dock", FILL, 1),
                new Visit("Hilltop", RailSchedule.Action.UNLOAD, 0), new Visit("Valley Dock", VISIT, 0));
        });
        test.step(52, () -> {
            test.expect(a.equals(rail(4, 26).cargo()) && rail(4, 25).cargo() == null && rail(4, 23).cargo() == null,
                "load all waits for the two missing manifests");
            supply(b);
        });
        test.step(72, () -> {
            test.expect(b.equals(rail(4, 25).cargo()) && rail(4, 24).cargo() == null && rail(4, 23).cargo() == null,
                "the middle wagon takes the second load before the last wagon");
            supply(c);
        });
        test.step(91, () -> {
            var order = RailDispatch.order(world, pos(4, 25));
            test.expect(order != null && order == RailDispatch.order(world, pos(4, 23)) && order.remaining() > 0
                && c.equals(rail(4, 23).cargo()) && rail(4, 24).cargo() == null,
                "three real loads start the timer, and the spacer carries nothing");
        });
        test.step(246, () -> {
            test.expect(summit(15).index() == 0 && summit(16).spacer() && b.equals(summit(17).cargo())
                && a.equals(summit(18).cargo()) && Blocks.DEFAULT_STATE.equals(state(4, 22)),
                "a reversed freight train above the ramp holds the uphill signal while its output is full");
            use(4, 21, true, true, BUSY);
            test.expect(c.equals(take(4, 15)), "the new leading car delivers its marked load first");
        });
        test.step(268, () -> test.expect(b.equals(take(4, 15)), "a blocked middle car retries its exact delivery"));
        test.step(290, () -> test.expect(a.equals(take(4, 15)), "the last car leaves exactly its original stack"));
        test.step(432, () -> {
            var order = RailDispatch.order(world, pos(4, 25));
            test.expect(order != null && order.index() == 0 && rail(4, 26).parked() && rail(4, 26).index() == 0
                && rail(4, 24).spacer() && rail(4, 26).cargo() == null && rail(4, 25).cargo() == null
                && rail(4, 23).cargo() == null && ItemStack.isEmpty(take(4, 15)),
                "the whole train comes back down empty with its gap and single timetable intact");
            send(4, 25, false, new Visit("Yard Gate", VISIT, 0));
        });
        test.step(446, () -> test.expect(rail(4, 23).parked() && rail(4, 23).index() == 0
            && rail(4, 23).heading() == NORTH && rail(4, 26).index() == 3,
            "a stop already under the rear frame is served by changing ends in place"));
    }

    /** The branch platform costs one more joint than the straight route, before accounting for traffic. */
    private void alternatePlatforms() {
        test.step(6, () -> {
            for (int j = 17; j <= 25; j++) {
                int kind = j == 17 || j == 23 || j == 25 ? STOP : j == 19 ? SIGNAL : j == 21 ? SWITCH : STRAIGHT;
                track(13, j, kind, NORTH);
            }
            for (int i = 14; i <= 18; i++) track(i, 21, i == 18 ? STOP : STRAIGHT, EAST);
        });
        test.step(19, () -> {
            name(13, 17, "Northern Wharf, Port No 1");
            name(13, 23, "Shed");
            var siding = new RailSchedule(List.of(new Visit("Shed", VISIT, 0)), false);
            test.expect(RailDispatch.automatic(world, pos(13, 23), siding),
                "install a timetable at a stop the express only passes");
            name(18, 21, "Northern Wharf, Port No 1");
            use(13, 19, false, false, HOLD);
            use(13, 25, true, true, PARKED);
            send(13, 25, false, new Visit("Northern Wharf, Port No 1", VISIT, 0));
        });
        test.step(225, () -> {
            test.expect(rail(18, 21).parked() && !present(13, 17) && rail(13, 19).mode(),
                "choose the clear branch ahead of a shorter route behind a held signal");
            use(18, 21, false, true, RECOVERED);
            use(13, 19, false, false, CLEAR);
            use(13, 18, true, true, PARKED);
            use(13, 25, true, true, PARKED);
            send(13, 25, false, new Visit("Northern *, Port *", VISIT, 0));
        });
        test.step(430, () -> {
            test.expect(rail(18, 21).parked() && rail(13, 18).parked() && !present(13, 17),
                "avoid a queue before a free matching platform without disturbing the waiting train");
            use(18, 21, false, true, RECOVERED);
            use(13, 18, false, true, RECOVERED);
            var harbour = new RailSchedule(List.of(new Visit("Northern Wharf, Port No 1", VISIT, 1)), false, "Harbour Spur");
            test.expect(RailDispatch.automatic(world, pos(13, 17), harbour),
                "set a new service at the scheduled destination");
            use(13, 25, true, true, PARKED);
            send(13, 25, false, new Visit("Northern Wharf, Port No 1", VISIT, 0));
        });
        test.step(630, () -> {
            test.expect(rail(13, 17).parked() && !present(18, 21),
                "a fresh order takes the shorter route after the queue clears");
            var order = RailDispatch.order(world, pos(13, 17));
            test.expect(order != null && order != rail(13, 17).stationRoute() && "Harbour Spur".equals(order.title()),
                "only the destination replaces an existing schedule, and the assigned dwell can finish");
        });
    }

    /** A smaller version of the two-car driving oval. A lone post must not count its own approach twice. */
    private void oval() {
        test.step(7, () -> {
            for (int i = 20; i <= 24; i++) {
                track(i, 17, i == 22 ? SIGNAL : STRAIGHT, WEST);
                track(i, 24, STRAIGHT, EAST);
            }
            for (int k = 18; k <= 23; k++) {
                track(19, k, STRAIGHT, SOUTH);
                track(25, k, STRAIGHT, NORTH);
            }
            track(19, 17, CURVE, EAST);
            track(25, 17, CURVE, SOUTH);
            track(19, 24, CURVE, NORTH);
            track(25, 24, CURVE, WEST);
        });
        test.step(18, () -> {
            use(23, 17, true, true, PARKED);
            use(23, 17, true, false, COUPLED);
        });
        test.step(27, () -> {
            lamp("Clear", "one coupled train can approach its own signal on a closed loop");
            use(22, 24, true, true, BUSY);
            use(22, 17, false, false, HOLD);
        });
        test.step(34, () -> {
            lamp(Blocks.DEFAULT_STATE, "manual hold turns the oval red");
            test.expect(probe("Manual hold"), "the probe identifies a manual hold");
            use(23, 17, false, false, RELEASED);
        });
        test.step(58, () -> {
            test.expect(present(22, 17) && rail(22, 17).phase() == 0 && !rail(22, 17).parked(),
                "the facing signal stops the loop train without applying its brake");
            use(23, 17, false, false, PARKED);
            var release = RailOrders.wrench(world, x + 22, y, z + 17, false);
            test.expect(release == CLEAR && rail(22, 17).parked() && rail(22, 17).heading() == WEST,
                "the wrench releases a held post underneath a train without releasing or reversing it");
        });
        test.step(66, () -> {
            lamp("Clear", "a trailer behind the signal does not hold its own train");
            use(22, 17, false, false, RELEASED);
        });
        test.step(80, () -> lamp(Blocks.DEFAULT_STATE, "the passing train occupies the signal"));
        test.step(113, () -> {
            lamp("Clear", "the oval clears after its last car passes");
            place(22, 16, CONSTANT);
        });
        test.step(129, () -> {
            lamp(Blocks.DEFAULT_STATE, "external power holds the oval signal");
            test.expect(probe("Switch off power"), "the powered signal explains what keeps it red");
            use(22, 17, false, false, HOLD);
            use(22, 17, false, false, SIGNAL_POWERED);
            place(22, 16, "air");
        });
        test.step(146, () -> {
            lamp("Clear", "switching power off restores automatic operation");
            place(22, 24, "air");
        });
        test.step(155, () -> {
            lamp(Blocks.DEFAULT_STATE, "an open line cannot ignore an occupied section");
            use(22, 17, false, false, HOLD);
            use(22, 17, false, false, SIGNAL_OCCUPIED);
            test.expect(probe("Wait for the train"), "releasing a hold cannot clear another train's reservation");
            track(22, 24, SIGNAL, EAST);
        });
        test.step(167, () -> lamp(Blocks.DEFAULT_STATE, "a second signal divides the oval into real sections"));
        test.step(271, () -> lamp("Clear", "the divided section clears once the second post releases the tail"));
    }

    private void lamp(String expected, String reason) {
        String actual = state(22, 17);
        test.expect(expected.equals(actual), reason + " · " + actual);
    }

    private boolean probe(String expected) {
        return Inspector.inspect(world, x + 22, y, z + 17).stream().anyMatch(line -> line.contains(expected));
    }

    private void reload() {
        long stop = pos(4, 12);
        var before = RailDispatch.order(world, stop);
        var entity = BlockModule.getBlockEntity(world, x + 4, y, z + 12);
        if (!test.expect(before != null && before.remaining() > 0 && entity != null && entity.isValid(),
            "loaded pair waits at the foundry before a timed departure")) return;
        var saved = Rail.CODEC.encode(rail(4, 12), new ExtraInfo());
        var copy = Rail.CODEC.decode(saved, new ExtraInfo());
        test.expect(copy.mail().size() == Freight.MAIL_SLOTS && copy.clone().mail().equals(copy.mail())
            && copy.contents().containsAll(copy.mail()) && post(12).contents().isEmpty(),
            "a full mailbag survives saving and remains recoverable with the separate cargo");
        test.expect(saved.equals(Rail.CODEC.encode(copy, new ExtraInfo()))
            && saved.equals(Rail.CODEC.encode(copy.clone(), new ExtraInfo())), "save and clone include timetable and station sign");
        var type = ChunkStore.REGISTRY.getData().getComponentType("KineticRail");
        test.expect(CabinGlueTests.reload(world, stop, type, null), "restore the station through its registered component codec");
        var restored = RailDispatch.order(world, stop);
        test.expect("Northern Passenger and Cargo No. 47".equals(rail(4, 12).trainName())
            && "Northern Passenger and Cargo No. 47".equals(copy.clone().trainName()),
            "the train name survives saving, cloning and exact component reload");
        test.expect(restored != null && restored != before && restored.remaining() == before.remaining()
            && restored.visits().equals(before.visits()) && restored.repeat() && rail(4, 12).name().equals("Foundry"),
            "reloading a coupled train keeps both tasks and the exact departure countdown");
    }

    private void reports() {
        String current = Instrument.at(world, x + 4, y, z + 13).text();
        test.expect(current.startsWith("NORTHERN PASSENGER AND CARGO NO. 47|1/2 > FOUNDRY|"),
            "station reads the train name, current schedule row and live status · " + current);
        var future = RailReports.arrivals(world, pos(4, 4), "NOR*47", "FOU*");
        test.expect(future.number() == 1 && future.lines().startsWith("? Northern") && future.lines().contains("Foundry P1"),
            "an unlearned later stop lists the train and its onward call without inventing an ETA · " + future);
        var grouped = RailReports.arrivals(world, pos(4, 12), "NOR*47 / *", "");
        var single = RailReports.arrivals(world, pos(4, 12), "nor*/Har*", "Foun*");
        test.expect(grouped.number() == 2 && grouped.lines().contains("/ Foundry P1") && grouped.lines().contains("/ Harbour P1")
                && single.number() == 1 && single.lines().contains("/ Harbour P1"),
            "combine stops by name and keep independent train and onward filters · " + grouped);
        var busy = RailReports.arrivals(world, pos(10, 4), "*", "*");
        var selected = RailReports.arrivals(world, pos(16, 9), "*", "Work*");
        test.expect(busy.number() == 0 && selected.number() == 1 && selected.lines().contains("Workshop P1")
            && RailReports.arrivals(world, pos(16, 9), "*", "Qua*").number() == 0,
            "only the selected namesake lists the incoming service, with destination and platform · " + selected);
    }

    private void observe() {
        int count = 0;
        for (int i = 18; i < 21; i++) if (present(i, 7)) count++;
        for (int k = 5; k < 12; k++) if (present(21, k)) count++;
        if (count > 1) overlap = true;
        if (present(4, 8) && rail(4, 8).phase() > 0 && rail(4, 8).heading() == NORTH) departures++;
    }

    private void held() {
        test.expect(present(9, 22) && rail(9, 22).phase() == 0 && Blocks.DEFAULT_STATE.equals(state(9, 22)),
            "the facing manual red signal stops a scheduled train at its centre");
        test.expect("ValueRed".equals(state(8, 22)), "an adjacent tube repeats a red hold without the side output");
        use(9, 22, false, false, CLEAR);
    }

    private void rear() {
        var detector = Instrument.at(world, x + 8, y, z + 20);
        test.expect(!rail(9, 20).occupied() && detector.text().equals("RIVER RUN"),
            "the detector display retains the shuttle name after it has passed · " + detector.text());
        test.expect(rail(9, 18).parked(), "one-trip orders park at the destination without needing cargo");
        use(9, 22, false, false, HOLD);
        send(9, 18, false, new Visit("Bridge", VISIT, 0));
    }

    private void deliver() {
        collectPost(4, "Waterfront", Freight.MAIL_SLOTS);
        var travelled = RailDispatch.order(world, pos(4, 4));
        test.expect(travelled != null && travelled.journeySeconds(1) > 0
            && travelled.journeySeconds(0) == 0 && travelled.journeySeconds(2) == 0,
            "the first trip learns only its completed leg, excluding the initial stop");
        var encoded = Rail.CODEC.encode(rail(4, 4), new ExtraInfo());
        var saved = Rail.CODEC.decode(encoded, new ExtraInfo());
        test.expect(encoded.equals(Rail.CODEC.encode(saved.clone(), new ExtraInfo())),
            "learned journey times survive a save and a cloned carriage");
        var arrival = Instrument.at(world, x + 4, y, z + 3);
        test.expect(arrival.value() == 1 && arrival.text().equals("NOW NORTHERN PASSENGER AND CARGO NO. 47 > FOUNDRY P1"),
            "filter a stopping train by wildcard and show its following destination · " + arrival.text());
        test.expect(rail(4, 4).coupled() && rail(4, 4).cargo() != null && rail(4, 5).cargo() != null,
            "a full destination holds both marked cargoes until space opens");
        for (int i : new int[]{3, 5}) {
            var item = take(i, 4);
            test.expect(!ItemStack.isEmpty(item) && item.getItemId().equals("Rock_Stone"), "the platform keeps its existing stack");
        }
        test.expect(present(16, 9) && !rail(16, 9).parked() && !rail(10, 9).mode() && rail(10, 4).parked(),
            "the free Workshop wins over its nearer occupied namesake and waits for its pulse");
        use(10, 4, false, true, RECOVERED);
        name(10, 4, "Tunnel");
    }

    private void pulse() {
        test.expect(present(16, 9) && !rail(16, 9).parked(), "a powered stop holds the departure even after the pulse arrives");
        place(16, 8, "air");
    }

    private void returnTrip() {
        test.expect(rail(16, 9).parked(), "pulse release completes the named trip");
        send(16, 9, false, new Visit("Quarry", VISIT, 0));
    }

    private void checkDelivery(int copper, int iron) {
        ItemStack a = take(3, 4), b = take(5, 4);
        var first = bars(COPPER, copper);
        var second = bars(IRON, iron);
        test.expect(first.equals(a) && second.equals(b) || first.equals(b) && second.equals(a),
            "the repeated job delivers exact quantities and metadata for both cargoes · " + copper + " and " + iron
                + " · received " + a + ", " + b);
    }

    private void waitForBoth() {
        collectPost(12, "Factory", 2);
        test.expect(rail(9, 25).parked() && rail(9, 22).mode(), "a reverse train passes the unlit side of a held signal");
        test.expect(!overlap && rail(21, 2).parked(), "second service reaches the shared stop without entering an occupied section");
        test.expect(rail(4, 12).coupled() && rail(4, 11).coupled(), "empty pair reverses and returns to the loading station");
        test.expect("Northern Passenger and Cargo No. 47".equals(rail(4, 12).trainName())
            && rail(4, 11).trainName().equals(rail(4, 12).trainName()), "both cars carry the name after reversing");
        give(3, 12, bars(COPPER, 3));
    }

    private void shuttle(ItemStack item, boolean frame, RailOrders.Result result) {
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, item);
        var action = RailOrders.use(world, x + 9, y, z + 25, hand, (short) 0, frame);
        test.expect(action == result && ItemStack.isEmpty(hand.getItemStack((short) 0)),
            "load shuttle cart with " + item.getItemId() + " · " + action);
    }

    private void postal() {
        test.expect(ChainConveyors.anchor(world, pos(9, 25), pos(11, 18)).contains("five blocks"),
            "route only to a stop within the spool's reach");
        for (int k : new int[] {18, 25}) {
            var result = ChainConveyors.anchor(world, pos(9, k), pos(11, k));
            var tray = ChainNode.at(world, x + 11, y, z + k);
            var saved = ChainNode.CODEC.decode(ChainNode.CODEC.encode(tray, new ExtraInfo()), new ExtraInfo());
            test.expect(tray.atTrain() && saved.atTrain() && saved.clone().atTrain()
                && ChainUse.adjust(world, pos(11, k), true).contains("disconnect"), "keep train mode on the station · " + result);
        }
        ChainUse.adjust(world, pos(11, 18), false);
        ChainUse.address(world, pos(11, 25), "Spur *");
        Freight.at(world, x + 10, y, z + 18).address("Island");
        Freight.at(world, x + 10, y, z + 25).address("Arch *");
        use(9, 22, false, false, CLEAR);
        send(9, 25, false, new Visit("*", RailSchedule.Action.FETCH, 60), new Visit("Br*", RailSchedule.Action.DELIVER, 60));
    }

    private void fill() {
        test.expect(rail(4, 12).coupled() && (rail(4, 12).cargo() != null) != (rail(4, 11).cargo() != null),
            "load all waits for cargo in the second car");
        give(5, 12, bars(IRON, 4));
    }

    private void lostStop() {
        test.expect(rail(10, 14).parked(), "route returns through the trailing side of the switch");
        send(10, 14, false, new Visit("New Tunnel", VISIT, 0));
    }

    private void rename() {
        test.expect(present(10, 14) && !rail(10, 14).parked() && rail(10, 14).phase() == 0,
            "missing named platform holds safely instead of taking a default branch");
        name(10, 4, "New Tunnel");
    }

    private void finish() {
        test.expect(rail(10, 4).parked(), "the waiting train finds the renamed stop and takes the other route");
        var order = RailDispatch.order(world, pos(4, 12));
        test.expect(departures > 0 && order != null && order.index() == 0 && order.repeat()
            && rail(4, 12).coupled() && rail(4, 11).coupled() && rail(4, 12).cargo() == null && rail(4, 11).cargo() == null,
            "two full circuits preserve coupling, route and empty manifests");
    }

    void use(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        byte active = bar.getActiveSlot();
        short slot = active < 0 ? 0 : active;
        var old = bar.getInventory().getItemStack(slot);
        var tool = new ItemStack(RailDispatch.TIMETABLE, 1);
        if (active < 0) bar.setActiveSlot((byte) slot, ref, store);
        bar.getInventory().setItemStackForSlot(slot, tool, false);
        player.keepUp(true);
        for (int k = 19; k <= 23; k++) {
            Blocks.place(world, x + 14, y - 1, z + k, "Rock_Stone", UP);
            for (int h = 0; h <= 2; h++) {
                Blocks.place(world, x + 14, y + h, z + k, "air", UP);
                Blocks.place(world, x + 15, y + h, z + k, "air", UP);
            }
        }
        player.stand(x + 14.5, y, z + 22.5);
        Runnable finish = () -> {
            if (player.hasPage()) player.dismiss();
            var carried = RailSchedule.readCard(bar.getInventory().getItemStack(slot));
            test.expect(carried != null && carried.crew() && carried.index() == 0 && carried.visits().size() == 9
                && carried.title().equals("Copper Local"), "the copied timetable remains reusable with no train progress");
            bar.getInventory().setItemStackForSlot(slot, old, false);
            if (active < 0) bar.setActiveSlot(active, ref, store);
            player.stand(start.x, start.y, start.z);
            for (int k = 20; k <= 22; k++) place(15, k, "air");
            then.run();
        };
        test.later(3, () -> {
            for (int k = 19; k <= 23; k++) track(15, k, k == 22 ? STOP : STRAIGHT, NORTH);
        });
        test.later(9, () -> markedBogies(player, () -> edit(player, () -> {
            test.expect(tool.equals(bar.getInventory().getItemStack(slot)), "ordinary timetable edits leave the tool blank");
            portable(player, finish);
        })));
    }

    private void markedBogies(PretendPlayer player, Runnable then) {
        var block = new Vector3i(x + 15, y, z + 22);
        var page = TimetablePage.open(player.ref(), world, block, true);
        if (!test.expect(page != null, "prepare a bare station to gauge several casings")) {
            then.run();
            return;
        }
        player.open(page);
        long first = BlockPos.offset(pos(15, 22), UP);
        long second = BlockPos.offset(pos(15, 21), UP);
        long third = BlockPos.offset(pos(15, 19), UP);
        long middle = BlockPos.offset(pos(15, 20), UP);
        test.later(4, () -> player.click("Assembly"));
        test.later(9, () -> {
            player.dismiss();
            use(15, 23, true, true, PARKED);
            for (int k : new int[]{21, 22, 19}) {
                var kit = new SimpleItemContainer((short) 1);
                kit.setItemStackForSlot((short) 0, new ItemStack(CartWorks.CASING));
                var result = RailOrders.use(world, x + 15, y, z + k, kit, (short) 0, false, player.ref());
                test.expect(result == PARKED && kit.isEmpty(), "fit one marked case at " + k + " · " + result);
                test.place(x + 15, y + 1, z + k, "Wood_Hardwood_Planks", UP);
            }
            test.place(x + 15, y + 2, z + 22, "Rock_Stone_Brick", UP);
            test.expect(Bonds.join(world, first, BlockPos.offset(first, UP)) == 1, "prepare a short nose deck");
        });
        test.later(14, () -> {
            var fresh = TimetablePage.open(player.ref(), world, block, true);
            if (test.expect(fresh != null, "return to the station after fitting casings")) player.open(fresh);
        });
        test.later(19, () -> player.click("Assembly"));
        test.later(24, () -> {
            test.expect(player.text("Current").contains("3 marked"), "only our three paid kits are selected · " + player.text("Current"));
            player.click("Whole");
        });
        test.later(29, () -> {
            test.expect(rail(15, 22).length() == 1 && rail(15, 21).length() == 1 && rail(15, 19).length() == 1
                && !rail(15, 20).occupied() && rail(15, 22).body() == null && Bonds.group(world, first).length == 2,
                "a failed collective lift cancels every temporary coupling and gap · " + player.text("Notice"));
            test.place(x + 15, y + 1, z + 20, "Wood_Hardwood_Planks", UP);
            test.expect(Bonds.join(world, second, middle) == 1 && Bonds.join(world, middle, third) == 1,
                "bridge two reserved bogies with one glued deck");
            player.click("Whole");
        });
        test.later(34, () -> {
            test.expect(player.text("Notice").startsWith("Assembled 2 carriages") && rail(15, 22).length() == 4
                    && rail(15, 20).spacer() && Math.abs(rail(15, 21).buddy()) == 2 && rail(15, 22).body() != null
                    && rail(15, 23).length() == 1 && rail(15, 23).body() == null,
                "join three paid bogies under two decks without touching a neighbour · " + player.text("Notice"));
            player.click("Whole");
        });
        test.later(39, () -> {
            test.expect(player.text("Notice").startsWith("Returned 2 carriages") && !rail(15, 20).occupied()
                && rail(15, 19).buddy() == 0 && rail(15, 21).buddy() == 0 && Bonds.group(world, second).length == 3,
                "lowering both decks releases only the shared span · " + player.text("Notice"));
            player.click("Mark");
        });
        test.later(44, () -> {
            player.dismiss();
            Bonds.release(world, first);
            Bonds.release(world, second);
            for (int k = 19; k <= 23; k++) {
                for (int h = 2; h >= 1; h--) Blocks.place(world, x + 15, y + h, z + k, "air", UP);
                if (k != 20) use(15, k, false, true, RECOVERED);
                if (k <= 20 || k == 23) place(15, k, "air");
            }
        });
        test.later(49, () -> track(15, 20, STOP, NORTH));
        test.later(54, then);
    }

    private void portable(PretendPlayer player, Runnable finish) {
        RoutePatternTests.check(test, true);
        var blank = new ItemStack(RailDispatch.TIMETABLE, 1);
        var fetch = new Visit("P*er", RailSchedule.Action.FETCH, 0).address("River [2-5]").delayTicks(4);
        var roundTrip = RailSchedule.readCard(new RailSchedule(List.of(fetch), true).write(blank));
        test.expect(roundTrip != null && fetch.equals(roundTrip.next()) && fetch.matches("Pier"),
            "a timetable keeps independent station and parcel patterns through a portable edit");
        var clock = new RailWait(RailWait.Kind.TIME, RailWait.Comparison.EXACT, 7 * 60 + 30, "15", false);
        var late = new RailWait(RailWait.Kind.TIME, RailWait.Comparison.EXACT, 1439, "1440", true);
        test.expect(!clock.clockMatches(7 * 3600 + 29 * 60 + 59) && clock.clockMatches(7 * 3600 + 30 * 60)
            && clock.clockMatches(7 * 3600 + 45 * 60 + 143) && !clock.clockMatches(7 * 3600 + 45 * 60 + 144)
            && late.clockMatches(83) && !late.clockMatches(84),
            "repeating clock checks include the first forty day ticks, including a window across midnight");
        var clockChecks = new java.util.ArrayList<>(java.util.Collections.nCopies(24, clock));
        clockChecks.add(late);
        var extended = new Visit("Station", VISIT, 0, 100, clockChecks);
        var timed = RailSchedule.readCard(new RailSchedule(List.of(extended), true).write(blank));
        test.expect(timed != null && timed.next().equals(extended), "save and recall more than one page of departure checks");
        var max = new Visit("P*er", VISIT, RailSchedule.MAX_WAIT, 5);
        var route = new java.util.ArrayList<>(java.util.Collections.nCopies(2048, max));
        route.add(new Visit("Orchard", VISIT, 1));
        var full = new RailSchedule(route, false, "Long service");
        var card = RailSchedule.readCard(full.write(blank));
        test.expect(card != null && card.visits().equals(full.visits()) && !card.repeat()
            && card.next().matches("Pier") && !card.next().matches("PIER") && !card.next().matches("Prime") && !card.next().matches(""),
            "keep two hours, minimum speed and a case-sensitive wildcard on every card row");
        test.expect(card != null && card.visits().size() == 2049 && "Orchard".equals(card.visits().getLast().station()),
            "the final stop survives a card far beyond 64 rows");
        boolean rejected = false;
        try {
            new RailSchedule(java.util.Collections.nCopies(3000, new Visit("小駅小駅小駅小駅小駅小駅小駅小駅小駅", VISIT, 0)), true);
        } catch (IllegalArgumentException tooLarge) {
            rejected = true;
        }
        test.expect(rejected, "count multibyte station names before exceeding the saved route budget");
        var small = new Visit("A", RailSchedule.Action.LOAD, 0);
        var many = new RailSchedule(java.util.Collections.nCopies(3000, small), true);
        test.expect(RailSchedule.readCard(many.write(blank)).visits().size() == 3000,
            "the same number of shorter calls fits without truncation");
        test.expect(RailSchedule.readCard(blank.withMetadata("KineticTimetable", new BsonString("bad"))) == null,
            "a malformed card cannot install a partial route");
        long pos = pos(15, 22);
        var page = TimetablePage.open(player.ref(), world, new Vector3i(x + 15, y, z + 22), false);
        if (!test.expect(page != null, "open a clean draft to copy a service")) {
            finish.run();
            return;
        }
        player.ref().setLanguage("tr-TR");
        player.open(page);
        for (int i = 0; i < 8; i++) test.later(4 + 4 * i, () -> player.click("Add"));
        test.later(36, () -> {
            test.expect("Araçlar".equals(player.text("ToolsText")) && "Ziyaret".equals(player.text("Task0")),
                "Turkish train controls resolve their action and tools using the active viewer");
            player.ref().setLanguage("en-US");
            player.click("Tools");
        });
        test.later(40, () -> player.type("Title", "Copper Local"));
        test.later(44, () -> player.click("Rename"));
        test.later(46, () -> player.type("Title", "Marigold Express No. 4"));
        test.later(48, () -> player.click("TrainName"));
        test.later(50, () -> player.type("Target", "* Pi*r"));
        test.later(52, () -> player.click("Append"));
        test.later(56, () -> {
            test.expect("2/2".equals(player.text("Page")) && "9".equals(player.text("Number0"))
                && "* Pi*r".equals(player.text("Station0")) && !player.seen().contains("#Row1"),
                "typed wildcard creates page two and hides old rows");
            player.click("Tools");
        });
        test.later(58, () -> player.click("Crew"));
        test.later(60, () -> player.click("Slower"));
        test.later(64, () -> player.click("Write"));
        test.later(68, () -> {
            test.expect("Conductor required".equals(player.text("CrewText")), "the copied route requires a conductor");
            test.expect("95%".equals(player.text("Speed")) && RailDispatch.order(world, pos) == null,
                "copying the edited route to a card keeps the parked train unchanged");
            player.click("Tools");
        });
        test.later(72, () -> player.click("Remove"));
        test.later(76, () -> {
            test.expect("1/1".equals(player.text("Page")), "deleting the last row removes its page");
            player.click("Tools");
        });
        test.later(78, () -> player.click("Crew"));
        test.later(80, () -> player.click("Read"));
        test.later(84, () -> {
            test.expect("1/2".equals(player.text("Page")) && RailDispatch.order(world, pos) == null,
                "paste restores two pages without installing them");
            player.click("NextPage");
        });
        test.later(88, () -> player.click("Tools"));
        test.later(92, () -> player.click("Start"));
        test.later(96, () -> {
            var order = RailDispatch.order(world, pos);
            test.expect("Marigold Express No. 4".equals(rail(15, 22).trainName()),
                "editing the service, copying its card and choosing a starting row keep the independent train name");
            test.expect(order != null && order.crew() && order.requiresConductor(),
                "pasting the copied card and saving from another stop preserves the conductor rule");
            test.expect(order != null && order.title().equals("Copper Local") && order.index() == 8
                && order.next().equals(new Visit("* Pi*r", VISIT, 2, 95)) && rail(15, 22).parked(),
                "save from here keeps title, selected call, speed and parking brake");
            player.click("PrevPage");
        });
        test.later(100, () -> player.click("Save"));
        test.later(104, () -> {
            var order = RailDispatch.order(world, pos);
            test.expect(order != null && order.index() == 0 && order.visits().size() == 9,
                "ordinary save resets progress and keeps the copied ninth call");
            player.click("Tools");
        });
        test.later(108, () -> player.click("Checks"));
        test.later(112, () -> player.type("Threshold", "12"));
        test.later(116, () -> player.type("Match", "*Copper"));
        test.later(120, () -> player.click("AddCheck"));
        test.later(124, () -> player.click("Kind"));
        test.later(128, () -> player.click("Compare"));
        test.later(132, () -> player.click("Logic"));
        test.later(136, () -> player.click("AddCheck"));
        test.later(140, () -> {
            test.expect(player.seen().contains("#Check1") && player.text("Check1Text").contains("OR Full stacks")
                && "1/2".equals(player.text("Page")), "the check editor adds an alternative to the selected stop");
            player.click("Check0");
        });
        test.later(144, () -> player.click("RemoveCheck"));
        for (int tick = 148; tick <= 164; tick += 4) test.later(tick, () -> player.click("Kind"));
        test.later(168, () -> player.type("Threshold", "15"));
        test.later(172, () -> player.type("Match", "17"));
        test.later(176, () -> player.click("AddCheck"));
        test.later(180, () -> {
            test.expect(player.text("Notice").contains("Channel 1"), "a wireless check rejects channels outside the dial");
            player.type("Match", "8");
        });
        test.later(184, () -> player.click("AddCheck"));
        var entity = player.ref().getReference();
        var bar = entity.getStore().getComponent(entity, InventoryComponent.Hotbar.getComponentType());
        short left = (short) (bar.getActiveSlot() == 1 ? 3 : 1);
        short right = (short) (bar.getActiveSlot() == 2 ? 4 : 2);
        var first = bar.getInventory().getItemStack(left);
        var second = bar.getInventory().getItemStack(right);
        test.later(186, () -> {
            bar.getInventory().setItemStackForSlot(left, new ItemStack("Kinetic_Shaft"));
            bar.getInventory().setItemStackForSlot(right, new ItemStack("Kinetic_Cogwheel"));
            player.type("Match", "#" + (left + 1) + "|#" + (right + 1));
        });
        test.later(188, () -> player.click("AddCheck"));
        test.later(190, () -> {
            bar.getInventory().setItemStackForSlot(left, first);
            bar.getInventory().setItemStackForSlot(right, second);
            player.click("Tools");
        });
        test.later(193, () -> player.click("Tools"));
        test.later(196, () -> player.click("Save"));
        test.later(200, () -> {
            var order = RailDispatch.order(world, pos);
            var checks = order == null ? List.<com.hytaleinfinite.kinetic.rail.RailWait>of() : order.next().checks();
            test.expect(checks.size() == 3 && checks.getFirst().amount() == 12 && checks.getFirst().filter().equals("*Copper")
                && checks.getFirst().comparison() == com.hytaleinfinite.kinetic.rail.RailWait.Comparison.EXACT,
                "remove the selected check and install the other threshold without changing the held copy");
            test.expect(checks.size() == 3 && checks.getLast().filter().equals("Kinetic_Shaft|Kinetic_Cogwheel"),
                "sample both radio slots in order and retain them after the items leave the hotbar");
            test.expect(checks.size() == 3 && checks.get(1).kind() == RailWait.Kind.WIRELESS
                && checks.get(1).amount() == 15 && checks.get(1).filter().equals("8"),
                "the wireless threshold and channel survive the editor and the installed timetable");
            player.click("Tools");
        });
        test.later(204, () -> player.type("TimeValue", "121"));
        test.later(208, () -> player.click("SetDelay"));
        test.later(212, () -> {
            test.expect(player.text("Notice").contains("0 to 120"), "custom time rejects values above 120");
            player.type("TimeValue", "120");
        });
        test.later(216, () -> player.click("Unit"));
        test.later(220, () -> player.click("SetDelay"));
        test.later(224, () -> player.click("Skip"));
        test.later(228, () -> {
            var order = RailDispatch.order(world, pos);
            test.expect(order != null && order.index() == 1 && order.remaining() < 0
                && order.visits().getFirst().seconds() == 7200 && rail(15, 22).parked()
                && "120 m".equals(player.text("Delay0")), "skip the active stop and keep its two-hour delay");
            player.click("Tools");
        });
        test.later(232, () -> player.type("TimeValue", "17"));
        test.later(236, () -> player.click("Unit"));
        test.later(240, () -> player.click("SetDelay"));
        test.later(244, () -> player.click("Reset"));
        test.later(248, () -> {
            var order = RailDispatch.order(world, pos);
            var sheet = order == null ? null : RailSchedule.readCard(order.write(blank));
            test.expect(order != null && order.index() == 0 && order.remaining() < 0 && rail(15, 22).parked()
                && sheet != null && sheet.visits().get(1).waitTicks(30) == 17 && sheet.visits().get(1).waitTicks(60) == 17
                && sheet.next().waitTicks(30) == 216000 && "17 t".equals(player.text("Delay1")),
                "reset parks at stop one and preserves ticks and minutes when the timetable is reloaded");
            player.click("Tools");
        });
        var actor = player.ref().getReference();
        var hotbar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        short sample = (short) (hotbar.getActiveSlot() == 1 ? 2 : 1);
        var slots = hotbar.getInventory();
        var original = slots.getItemStack(sample);
        var water = new ItemStack(com.hytaleinfinite.api.fluid.LiquidMeasure.WATER);
        var liquidRule = new com.hytaleinfinite.kinetic.handling.HandlingFilter().sample(water);
        var cardSample = com.hytaleinfinite.kinetic.handling.RoutingTools.write(
            new ItemStack(com.hytaleinfinite.kinetic.handling.Handling.FILTER), liquidRule);
        test.later(252, () -> {
            slots.setItemStackForSlot(sample, new ItemStack("Ingredient_Bar_Copper"));
            player.click("Checks");
        });
        test.later(256, () -> player.click("Kind"));
        test.later(260, () -> player.click("Kind"));
        test.later(264, () -> player.type("Threshold", "2b"));
        test.later(268, () -> player.type("Match", "#" + (sample + 1)));
        test.later(272, () -> player.click("AddCheck"));
        test.later(276, () -> {
            test.expect(player.text("Notice").contains("filled container"), "an invalid fluid sample stays out of the timetable");
            slots.setItemStackForSlot(sample, cardSample);
            player.click("AddCheck");
        });
        test.later(280, () -> {
            test.expect(cardSample.equals(slots.getItemStack(sample)), "sampling a hotbar filter leaves its item in place");
            slots.setItemStackForSlot(sample, original);
            player.click("Tools");
        });
        test.later(284, () -> player.click("Tools"));
        test.later(288, () -> player.click("Save"));
        test.later(292, () -> {
            var order = RailDispatch.order(world, pos);
            var saved = order == null ? null : RailSchedule.readCard(order.write(blank));
            var checks = saved == null ? List.<com.hytaleinfinite.kinetic.rail.RailWait>of() : saved.next().checks();
            test.expect(checks.size() == 4 && checks.getLast().amount() == 2000 && checks.getLast().sample() != null
                && checks.getLast().sample().matches("Water") && !checks.getLast().sample().matches("Milk")
                && order.visits().equals(saved.visits()), "two buckets and the copied liquid list survive changing slots and saving the route");
            player.dismiss();
        });
        test.later(297, () -> {
            var station = TimetablePage.open(player.ref(), world, new Vector3i(x + 15, y, z + 20), true);
            if (test.expect(station != null, "open the neighbouring station's dispatch page")) player.open(station);
        });
        test.later(301, () -> player.click("Assembly"));
        test.later(304, () -> player.click("Assembly"));
        test.later(307, () -> player.click("Gate"));
        test.later(311, () -> player.click("Install"));
        test.later(314, () -> {
            var template = rail(15, 20).stationRoute();
            var gate = rail(15, 20);
            test.expect(gate.gate() && "Unlink".equals(player.text("GateText")),
                "link the named stop on Dispatch · " + gate.name() + " · " + gate.occupied()
                    + " · " + gate.gate() + " · " + player.text("GateText") + " · " + player.text("Notice"));
            test.expect(gate.clone().gate() && Rail.CODEC.decode(Rail.CODEC.encode(gate, new ExtraInfo()), new ExtraInfo()).gate(),
                "copy and save the selected gate owner");
            test.expect(gate.gate() && !RailDispatch.name(world, pos(15, 20), "Rename")
                && !com.hytaleinfinite.kinetic.rail.RailGates.configure(world, pos(15, 20), java.util.UUID.randomUUID(), false),
                "protect the operator's active gate from retargeting");
            test.expect(template != null && template.crew() && template.index() == 0 && "Copper Local".equals(template.title())
                && template.visits().size() == 9 && "9 stops".equals(player.text("Current"))
                && rail(15, 22).stationRoute() == null, "a copied timetable programs only this station");
            player.click("Uninstall");
        });
        test.later(317, () -> player.click("Gate"));
        test.later(321, () -> {
            test.expect(!rail(15, 20).gate() && rail(15, 20).stationRoute() == null && "No automatic route".equals(player.text("Current")),
                "clear the station template without consuming the route card");
            player.dismiss();
        });
        test.later(324, () -> {
            var schedule = TimetablePage.open(player.ref(), world, new Vector3i(x + 15, y, z + 22), false);
            if (test.expect(schedule != null, "open the train to test operator notifications")) player.open(schedule);
        });
        test.later(328, () -> player.click("Tools"));
        test.later(330, () -> player.click("Crew"));
        test.later(332, () -> player.type("Target", "Missing Depot"));
        test.later(336, () -> player.click("SetTarget"));
        test.later(340, () -> player.click("Save"));
        test.later(344, () -> {
            var order = RailDispatch.order(world, pos);
            test.expect(order != null && !order.crew() && order.next().station().equals("Missing Depot")
                    && !ItemStack.CODEC.encode(order.write(blank), new ExtraInfo()).toString().contains("Dispatcher"),
                "a portable timetable excludes the assigning operator's identity");
            player.dismiss();
            player.forgetMessages();
        });
        test.later(349, () -> use(15, 22, false, false, RELEASED));
        test.later(349 + 2 * world.getTps(), () -> test.expect(player.messages().stream()
            .noneMatch(message -> message.contains("dispatchFault")), "a brief path search does not alert the dispatcher"));
        test.later(349 + 5 * world.getTps(), () -> {
            var notices = player.messages().stream().filter(message -> message.contains("dispatchFault")).toList();
            test.expect(notices.size() == 1 && notices.getFirst().contains("Missing Depot")
                && notices.getFirst().contains("Marigold Express No. 4") && notices.getFirst().contains(BlockPos.toString(pos)),
                "one sustained fault reports the named train, destination and location · " + notices);
            use(15, 22, false, false, PARKED);
            finish.run();
        });
    }

    private void edit(PretendPlayer player, Runnable finish) {
        var block = new Vector3i(x + 15, y, z + 22);
        var sign = TimetablePage.open(player.ref(), world, block, true);
        if (!test.expect(sign != null, "a timetable opens the nearby station sign")) {
            finish.run();
            return;
        }
        player.open(sign);
        test.later(3, () -> {
            var edit = new BsonDocument("Button", new BsonString("Entry")).append("@Value", new BsonString("Parcel Pier"));
            player.ref().getPacketHandler().handle(new CustomPageEvent(CustomPageEventType.Data, edit.toJson()));
        });
        test.later(7, () -> player.click("Save"));
        test.later(11, () -> {
            test.expect("Parcel Pier".equals(player.text("Current")) && "Parcel Pier".equals(rail(15, 22).name()),
                "a typed station sign changes only on save");
            player.dismiss();
            name(15, 20, "West Pier");
            use(15, 22, true, true, PARKED);
        });
        test.later(15, () -> inspectStation(player, block, () -> route(player, block, finish)));
    }

    private void inspectStation(PretendPlayer player, Vector3i block, Runnable finish) {
        var page = TimetablePage.open(player.ref(), world, block, true);
        if (!test.expect(page != null, "a parked frame opens the station assembly controls")) {
            finish.run();
            return;
        }
        player.open(page);
        var kit = new SimpleItemContainer((short) 1);
        kit.setItemStackForSlot((short) 0, new ItemStack(CartWorks.CASING));
        test.later(4, () -> {
            test.expect(RailOrders.use(world, x + 15, y, z + 21, kit, (short) 0, false, player.ref()) == NEED_STOP,
                "an unmarked straight cannot gauge a train case");
            player.forgetParticles();
            player.click("Assembly");
        });
        test.later(9, () -> {
            test.expect("Clear marks".equals(player.text("MarkText"))
                && player.particles().stream().anyMatch(s -> s.startsWith("Kinetic_Blueprint_Outline ")),
                "assembly marks the free straight beside the station for its builder");
            var fitted = RailOrders.use(world, x + 15, y, z + 21, kit, (short) 0, false, player.ref());
            test.expect(fitted == PARKED && kit.isEmpty(), "station fits a second bogie on the highlighted straight · " + fitted);
            test.expect(RailOrders.use(world, x + 15, y, z + 21, kit, (short) 0, true) == RECOVERED
                && new ItemStack(CartWorks.BOGIE).equals(kit.getItemStack((short) 0)), "recover the second bogie");
            player.click("Mount");
        });
        long base = BlockPos.offset(pos(15, 22), UP);
        test.later(15, () -> {
            test.expect(player.text("Notice").contains("Glue") && rail(15, 22).body() == null,
                "station explains a missing glued body · " + player.text("Notice"));
            test.place(x + 15, y + 1, z + 22, "Wood_Hardwood_Planks", UP);
            test.place(x + 15, y + 2, z + 22, "Rock_Stone_Brick", UP);
            test.expect(Bonds.join(world, base, BlockPos.offset(base, UP)) == 1, "glue a mast over the platform wagon");
            player.click("Mount");
        });
        test.later(21, () -> {
            test.expect(rail(15, 22).body() != null && "Assembled 2 blocks".equals(player.text("Notice")),
                "station assembly carries the mast while parked · " + player.text("Notice"));
            player.click("Lower");
        });
        test.later(27, () -> {
            test.expect(rail(15, 22).body() == null && Bonds.group(world, base).length == 2,
                "station lowers the same two blocks with their glue");
            test.place(x + 16, y + 1, z + 22, "Wood_Hardwood_Planks", UP);
            test.place(x + 15, y + 3, z + 22, "Furniture_Crude_Chest_Small", UP);
        });
        test.later(32, () -> {
            var mast = BlockPos.offset(base, UP);
            var top = BlockPos.offset(mast, UP);
            var box = BlockMotion.storage(world, top);
            test.expect(box != null && ItemStack.isEmpty(box.addItemStack(new ItemStack("Ingredient_Stick", 7)).getRemainder())
                && Bonds.join(world, base, BlockPos.offset(base, Direction.EAST)) == 1 && Bonds.join(world, mast, top) == 1,
                "add a paid chest and an unobstructed deck section");
            player.click("Mount");
        });
        test.later(38, () -> {
            test.expect(rail(15, 22).body() != null && rail(15, 22).body().parts().size() == 4,
                "prepare a loaded return over an obstruction · " + player.text("Notice"));
            test.place(x + 15, y + 2, z + 22, "Rock_Stone", UP);
            player.click("Lower");
        });
        test.later(44, () -> {
            test.expect(rail(15, 22).body() != null && "Drop 2 blocked parts".equals(player.text("RecoverText")),
                "station keeps blocked goods on board until confirmed · " + player.text("Notice") + " " + player.text("RecoverText"));
            test.place(x + 16, y + 1, z + 22, "Rock_Stone", UP);
            player.click("Recover");
        });
        test.later(50, () -> {
            test.expect(rail(15, 22).body() != null && player.text("Notice").contains("again"),
                "an obstruction changed after the preview so no items can drop");
            test.place(x + 16, y + 1, z + 22, "air", UP);
            player.click("Lower");
        });
        test.later(56, () -> player.click("Recover"));
        test.later(62, () -> {
            test.expect(rail(15, 22).body() == null && Bonds.group(world, base).length == 2
                && "Rock_Stone".equals(Blocks.type(world, x + 15, y + 2, z + 22).getId())
                && player.text("Notice").contains("Dropped 2"),
                "return the deck with its valid glue and keep the obstruction · " + player.text("Notice"));
            var loot = new SimpleItemContainer((short) 48);
            DroppedItems.collect(world, new Vector3d(x, y - 4, z), new Vector3d(x + 27, y + 6, z + 27), ContainerPort.of(loot));
            var items = Containers.stacks(loot);
            test.expect(items.contains(new ItemStack("Ingredient_Stick", 7)) && items.contains(new ItemStack("Rock_Stone_Brick"))
                && items.contains(new ItemStack("Furniture_Crude_Chest_Small")),
                "recover the obstructed mast, its dependent chest and seven sticks exactly once · " + items);
            player.click("Mark");
        });
        test.later(67, () -> {
            test.expect("Mark rails".equals(player.text("MarkText")), "switch off the rail outlines");
            player.dismiss();
            Bonds.release(world, base);
            for (int h = 3; h >= 1; h--) Blocks.place(world, x + 15, y + h, z + 22, "air", UP);
            Blocks.place(world, x + 16, y + 1, z + 22, "air", UP);
            // The dismiss packet is consumed on the next tick, before opening the train editor.
            test.later(4, finish);
        });
    }

    private void wholeTrain(PretendPlayer player, Vector3i block, Runnable finish) {
        var page = TimetablePage.open(player.ref(), world, block, true);
        if (!test.expect(page != null, "inspect the whole train after the station reload")) {
            finish.run();
            return;
        }
        player.open(page);
        long first = BlockPos.offset(pos(15, 22), UP);
        long top = BlockPos.offset(first, UP);
        var load = new ItemStack("Ingredient_Stick", 17);
        test.later(4, () -> {
            player.click("Assembly");
            test.place(x + 15, y + 1, z + 22, "Wood_Hardwood_Planks", UP);
            test.place(x + 15, y + 2, z + 22, "Furniture_Crude_Chest_Small", UP);
        });
        test.later(9, () -> {
            var box = BlockMotion.storage(world, top);
            test.expect(box != null && ItemStack.isEmpty(box.addItemStack(load).getRemainder())
                && Bonds.join(world, first, top) == 1, "glue the loaded lead carriage");
            test.expect(player.text("WholeText").equals("Build all") && player.text("Current").contains("3 linked"),
                "the station names the complete linked selection");
            player.click("Whole");
        });
        test.later(15, () -> {
            var box = BlockMotion.storage(world, top);
            test.expect(player.text("Notice").startsWith("2 issues") && rail(15, 22).body() == null && box != null
                && Containers.stacks(box).equals(List.of(load)) && Bonds.group(world, first).length == 2,
                "report both missing decks without lifting the good chest · " + player.text("Notice"));
            for (int k = 20; k <= 21; k++) {
                test.place(x + 15, y + 1, z + k, "Wood_Hardwood_Planks", UP);
                test.place(x + 15, y + 2, z + k, "Rock_Stone_Brick", UP);
                var foot = BlockPos.offset(pos(15, k), UP);
                test.expect(Bonds.join(world, foot, BlockPos.offset(foot, UP)) == 1, "prepare the next linked carriage");
            }
        });
        test.later(19, () -> player.click("Whole"));
        test.later(25, () -> {
            test.expect(player.text("WholeText").equals("Lower all") && player.text("Notice").contains("3 carriages")
                && rail(15, 22).body() != null && rail(15, 21).body() != null && rail(15, 20).body() != null
                && BlockMotion.storage(world, top) == null,
                "one station action mounts three separate glued decks · " + player.text("Notice"));
            test.place(x + 15, y + 2, z + 20, "Rock_Stone", UP);
            player.click("Whole");
        });
        test.later(31, () -> {
            test.expect(rail(15, 22).body() != null && rail(15, 21).body() != null && rail(15, 20).body() != null
                    && BlockMotion.storage(world, top) == null && !player.seen().contains("#Recover"),
                "a blocked rear return cannot set down another carriage or offer to drop it · " + player.text("Notice"));
            test.place(x + 15, y + 2, z + 20, "air", UP);
            player.click("Whole");
        });
        test.later(37, () -> {
            var box = BlockMotion.storage(world, top);
            test.expect(player.text("Notice").startsWith("Returned 3 carriages") && box != null
                && Containers.stacks(box).equals(List.of(load)), "one lower action restores all three and the exact cargo · " + player.text("Notice"));
            for (int k = 20; k <= 22; k++) test.expect(rail(15, k).body() == null
                && Bonds.group(world, BlockPos.offset(pos(15, k), UP)).length == 2, "restore the independent glue on car " + k);
            var type = ChunkStore.REGISTRY.getData().getComponentType("KineticRail");
            test.expect(CabinGlueTests.reload(world, pos(15, 21), type, null), "replace an interior frame during station assembly");
            player.click("Whole");
        });
        test.later(43, () -> {
            test.expect(rail(15, 22).body() == null && player.text("Notice").contains("Train changed"),
                "the old station page cannot lift a different middle frame");
            for (int k = 20; k <= 22; k++) {
                Bonds.release(world, BlockPos.offset(pos(15, k), UP));
                for (int h = 2; h >= 1; h--) Blocks.place(world, x + 15, y + h, z + k, "air", UP);
            }
            finish.run();
        });
    }

    // An initial false may be omitted from the page packet, so the client must start with this label hidden.
    private void checkEmptyLabel() {
        String path = "/Common/UI/Custom/Pages/Infinite/Kinetic_Rail_Timetable.ui";
        try (var resource = TimetablePage.class.getResourceAsStream(path)) {
            if (!test.expect(resource != null, "the timetable layout is packaged with the rail module")) return;
            String layout = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
            var hidden = Pattern.compile("#Empty\\s*\\{[^{}]*\\bVisible\\s*:\\s*false\\s*;");
            test.expect(hidden.matcher(layout).find(), "the empty label starts hidden when reopening a saved route");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void route(PretendPlayer player, Vector3i block, Runnable finish) {
        checkEmptyLabel();
        var editor = TimetablePage.open(player.ref(), world, block, false);
        if (!test.expect(editor != null, "the parked train opens its own timetable")) {
            finish.run();
            return;
        }
        player.open(editor);
        long start = pos(15, 22);
        test.later(3, () -> {
            test.expect(player.seen().contains("#Empty") && !player.seen().contains("#Row0"),
                "only an empty timetable displays its empty label");
            player.click("Add");
        });
        test.later(7, () -> player.click("Mode"));
        test.later(11, () -> player.click("More"));
        test.later(15, () -> player.click("Add"));
        test.later(19, () -> {
            test.expect(!player.seen().contains("#Empty") && !player.seen().contains("#Mark0")
                && player.seen().contains("#Mark1"), "adding calls removes the empty label and moves the row marker");
            player.click("Repeat");
        });
        test.later(23, () -> {
            test.expect("Parcel Pier".equals(player.text("Station0")) && "Load".equals(player.text("Task0"))
                && "5 s".equals(player.text("Delay0")) && RailDispatch.order(world, start) == null,
                "editing a route changes only that visitor's draft");
            player.click("Save");
        });
        test.later(28, () -> {
            var order = RailDispatch.order(world, start);
            test.expect(order != null && !order.repeat() && order.visits().size() == 2
                && order.next().equals(new Visit("Parcel Pier", RailSchedule.Action.LOAD, 5)) && rail(15, 22).parked(),
                "saving installs two exact tasks without releasing the brake");
            player.click("Add");
        });
        test.later(32, () -> player.click("Add"));
        test.later(36, () -> player.click("Save"));
        test.later(40, player::dismiss);
        test.later(44, () -> {
            var saved = TimetablePage.open(player.ref(), world, block, false);
            if (test.expect(saved != null, "reopen the saved four-call timetable")) player.open(saved);
        });
        test.later(49, () -> {
            test.expect(player.seen().contains("#Row3") && !player.seen().contains("#Empty")
                && player.seen().contains("#Mark0") && !player.seen().contains("#Mark3"),
                "the fourth call remains visible without an empty label or stale marker after reopening");
            RailDispatch.program(world, start, null);
            if (player.hasPage()) player.click("Save");
        });
        test.later(56, () -> {
            test.expect(RailDispatch.order(world, start) == null && !player.hasPage(),
                "an older page cannot overwrite a timetable changed by someone else");
            use(15, 22, true, false, COUPLED);
            use(15, 22, true, false, COUPLED);
        });
        test.later(60, () -> {
            var fresh = TimetablePage.open(player.ref(), world, block, false);
            if (test.expect(fresh != null && rail(15, 21).index() == 1 && rail(15, 22).length() == 3,
                    "the original platform can program a longer train")) player.open(fresh);
        });
        test.later(64, () -> {
            if (player.hasPage()) player.click("Add");
        });
        test.later(68, () -> {
            var type = ChunkStore.REGISTRY.getData().getComponentType("KineticRail");
            test.expect(player.hasPage() && player.seen().contains("#Row0")
                && CabinGlueTests.reload(world, pos(15, 21), type, null),
                "reload just the middle frame while its route draft is open");
        });
        test.later(71, () -> {
            if (player.hasPage()) player.click("Save");
        });
        test.later(76, () -> {
            test.expect(!player.hasPage() && RailDispatch.order(world, start) == null
                && TimetablePage.open(player.ref(), world, block, false) != null,
                "unchanged end frames cannot authorize a stale draft after the middle frame is replaced");
            wholeTrain(player, block, finish);
        });
    }
}
