package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightAccess;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import com.hytaleinfinite.kinetic.workshop.ControlNotes;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.freight.Freight.*;

/** A two-store order line, a full mail stop and two small dispatches consolidated into one. */
final class FreightTests {
    private static final String COPPER = "Ingredient_Bar_Copper";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String SIGNAL = "Signals_Constant";
    private static final int NETWORK = 11;
    private static final int FILTERED_NETWORK = 15;
    // The lab's preloaded top section. A normal ten-block flight would peak above y=320.
    private static final int HIGH = 317;

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<ItemStack> manifest = new ArrayList<>();
    private ItemStack mail;
    private ItemStack highMail;
    private int frozen;
    private ItemPort cached;
    private int maximum;

    FreightTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(208, this::clear);
        test.step(212, this::build);
        test.step(220, this::stock);
        test.step(220, this::relayInput);
        test.step(235, this::relayPulse);
        test.step(243, () -> put(5, 8, "air"));
        test.step(314, this::relayOutput);
        test.step(390, this::redirectedRelay);
        test.step(220, this::stockFilteredChest);
        test.step(225, this::request);
        test.step(225, this::checkFilteredShortage);
        test.step(235, this::packed);
        test.step(235, this::checkFilteredDispatch);
        test.step(265, this::loadMail);
        test.step(272, this::stop);
        test.step(279, this::paused);
        test.step(294, this::resume);
        test.step(314, this::replace);
        new ReceiverTests(test, world, x, y + 1, z).schedule();
        test.step(348, this::redirected);
        test.step(390, this::mailbox);
        test.step(410, () -> test.expect(state(6, 4).equals("TintBlueLightIdle")
            && FreightSystem.paint(world, x + 6, y + 1, z + 4, new ItemStack("Cloth_Block_Wool_Red"))
            && Blocks.DEFAULT_STATE.equals(state(6, 4)), "empty mail keeps the enamel until the red finish is restored"));
        test.step(415, this::outgoing);
        test.step(447, this::partial);
        test.step(465, this::split);
        test.step(476, this::twoShipments);
        test.step(512, this::interrupt);
        test.step(518, this::recover);
        test.step(560, this::finish);
        test.step(570, this::clear);
        test.step(575, this::sweep);
        return 576;
    }

    /** A separate lane holds one press closed while a second supplies a private requester. */
    int busyPulses() {
        test.step(215, () -> {
            for (int i : new int[]{2, 6}) {
                put(i, 13, ItemVault.BLOCK);
                station(i, 12, PACKAGER);
            }
            station(9, 12, REQUESTER);
            station(13, 12, PACKAGER);
            put(13, 13, ItemVault.BLOCK);
            put(13, 11, ItemVault.BLOCK);
            test.place(x + 14, y, z + 12, "Rock_Stone", Direction.UP);
            test.place(x + 14, y + 1, z + 12, "Signals_Button", Direction.UP);
            test.place(x + 6, y + 2, z + 12, FreightSystem.BLOCKS.get(LINK), Direction.UP);
            put(6, 11, ItemVault.BLOCK);
        });
        test.step(224, () -> {
            supply(13, 13, Parcel.seal(List.of(batch(1)), 8));
            supply(13, 13, Parcel.seal(List.of(batch(2)), 8));
            test.expect(LeverInteraction.use(world, x + 14, y + 1, z + 12), "press a real button beside the packager");
            var owner = new java.util.UUID(39, 176);
            var request = at(9, 12);
            supply(2, 13, batch(3));
            supply(6, 13, batch(8));
            test.expect(link(6).pair(owner) && request.pair(owner) && link(6).togglePrivate(owner) && request.togglePrivate(owner)
                    && request.order(batch(2)) && press(2, 12) && press(9, 12),
                "start a direct press and a private request on independent supplies");
        });
        test.step(231, () -> {
            test.expect(at(2, 12).activity() > 0 && at(9, 12).activity() > 0 && at(9, 12).lastSuccess(),
                "both shipping strokes are in progress before a short pulse");
            supply(2, 13, Parcel.seal(List.of(batch(4)), 8));
            put(3, 12, SIGNAL);
            put(10, 12, SIGNAL);
        });
        test.step(235, () -> {
            test.expect(at(2, 12).powered() && at(9, 12).powered(), "both busy stations see the second rising edge");
            put(3, 12, "air");
            put(10, 12, "air");
        });
        test.step(242, () -> {
            for (int i : new int[]{2, 9}) {
                var saved = reload(at(i, 12));
                test.expect(!saved.powered() && saved.activity() > 0 && queued(saved),
                    "a short signal is saved once while the mechanism is busy at " + i);
            }
            supply(2, 13, Parcel.seal(List.of(batch(5)), 8));
            put(3, 12, SIGNAL);
            put(10, 12, SIGNAL);
        });
        test.step(247, () -> {
            for (int i : new int[]{2, 9}) {
                var saved = reload(at(i, 12).clone());
                test.expect(saved.powered() && saved.pendingPulses() == 2,
                    "two distinct pulses survive a save during a single stroke at " + i);
            }
            put(3, 12, "air");
            put(10, 12, "air");
        });
        test.step(265, () -> {
            var firstParcel = take(13, 11);
            test.expect(Parcel.box(firstParcel) && take(13, 11) == null && at(13, 12).contents().isEmpty()
                && !at(13, 12).powered() && Parcel.box(port(13, 13).extract(1, Parcel::box, true)),
                "one button pulse with an open output seals just one of two ready parcels");
            test.expect(LeverInteraction.use(world, x + 14, y + 1, z + 12), "press the button a second time");
            var press = reload(at(2, 12));
            test.expect(press.activity() == 0 && press.pendingPulses() == 2 && press.contents().size() == 1
                    && Parcel.contents(press.contents().getFirst()).equals(List.of(batch(3))),
                "the waiting parcel and two unspent pulses survive a blocked output");
            put(2, 11, ItemVault.BLOCK);
        });
        test.step(335, () -> {
            for (int i : new int[]{2, 6}) {
                var first = take(i, 11);
                var second = take(i, 11);
                var third = take(i, 11);
                test.expect(first != null && second != null && third != null && Parcel.contents(first).equals(List.of(batch(i == 2 ? 3 : 2)))
                        && Parcel.contents(second).equals(List.of(batch(i == 2 ? 4 : 2)))
                        && Parcel.contents(third).equals(List.of(batch(i == 2 ? 5 : 2))) && take(i, 11) == null
                        && at(i, 12).contents().isEmpty(),
                    "each pulse pays for one shipment after the obstruction clears at " + i);
            }
            test.expect(take(2, 13) == null && batch(2).equals(take(6, 13)) && !queued(at(2, 12))
                    && !queued(at(9, 12)) && at(9, 12).lastSuccess(),
                "the three orders leave enough stock for a fourth and never run it without a pulse");
            Blocks.place(world, x + 6, y + 2, z + 12, "air", Direction.UP);
            for (int i : new int[]{2, 6}) for (int k = 11; k <= 13; k++) put(i, k, "air");
            put(9, 12, "air");
            test.expect(Parcel.box(take(13, 11)) && take(13, 11) == null && take(13, 13) == null,
                "a new rising edge seals the second parcel without waiting for a held-signal repeat");
            put(14, 12, "air");
            for (int k = 11; k <= 13; k++) put(13, k, "air");
            test.place(x + 14, y, z + 12, "air", Direction.UP);
        });
        return 336;
    }

    private static boolean queued(Freight station) {
        var saved = Freight.CODEC.encode(station, new ExtraInfo()).asDocument();
        return saved.containsKey("Queued") && saved.getBoolean("Queued").getValue();
    }

    private void clear() {
        Blocks.place(world, x + 4, HIGH, z + 4, "air", Direction.UP);
        Blocks.place(world, x + 14, HIGH, z + 4, "air", Direction.UP);
        Blocks.place(world, x + 8, y + 2, z + 8, "air", Direction.UP);
        Blocks.place(world, x + 10, y + 2, z + 10, "air", Direction.UP);
        for (int[] cell : new int[][] {
            {4, 7}, {4, 8}, {4, 9}, {5, 8},
            {2, 13}, {2, 12}, {2, 11}, {1, 11}, {3, 11}, {3, 14}, {4, 14},
            {6, 13}, {6, 12}, {6, 11}, {12, 11}, {12, 10}, {12, 9},
            {2, 6}, {2, 5}, {4, 4}, {6, 4}, {6, 3}, {8, 6}, {8, 5}, {10, 6}, {10, 5},
            {13, 6}, {13, 5}, {15, 5}, {15, 6},
            {8, 10}, {8, 9}, {9, 10}, {8, 8}, {10, 10}, {9, 7},
            {13, 13}, {13, 14}, {14, 13}, {14, 14}, {15, 13}, {14, 12}
        }) {
            int i = cell[0], k = cell[1];
            if (k == 12 || i == 14) Blocks.place(world, x + i, y + 2, z + k, "air", Direction.UP);
            ItemPort output = port(i, k);
            if (output != null) {
                for (int slot = 0; slot < 24 && output.extract(999, stack -> true, false) != null; slot++) {
                    // Empty any interrupted job before removing its station.
                }
            }
            Blocks.place(world, x + i, y + 1, z + k, "air", Direction.UP);
        }
        floor("air");
    }

    private void floor(String block) {
        for (int i = 1; i <= 3; i++) {
            for (int k = 10; k <= 12; k++) {
                Blocks.place(world, x + i, y, z + k, block, Direction.UP);
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y, z + 3), new Vector3d(x + 17, y + 5, z + 16),
            ContainerPort.of(new SimpleItemContainer((short) 64)));
    }

    private void put(int i, int k, String block) {
        if (!Blocks.place(world, x + i, y + 1, z + k, block, RotationTuple.NONE)) {
            test.fail("Could not place " + block + " in the shipping yard at " + i + ", " + k);
        }
    }

    private void station(int i, int k, int kind) {
        put(i, k, FreightSystem.BLOCKS.get(kind));
    }

    private Freight at(int i, int k) {
        return Freight.at(world, x + i, y + 1, z + k);
    }

    private Freight link(int i) {
        return Freight.at(world, x + i, y + 2, z + 12);
    }

    private ItemPort port(int i, int k) {
        return ItemLookup.find(world, x + i, y + 1, z + k, null);
    }

    private String state(int i, int k) {
        return Blocks.state(world, x + i, y + 1, z + k);
    }

    private ItemStack take(int i, int k) {
        return port(i, k).extract(999, stack -> true, false);
    }

    private void supply(int i, int k, ItemStack stack) {
        test.expect(port(i, k).insert(stack, false) == stack.getQuantity(), "stock the shipping yard at " + i + ", " + k);
    }

    private boolean press(int i, int k) {
        return FreightSystem.trigger(world, x + i, y + 1, z + k);
    }

    private static ItemStack batch(int amount) {
        return new ItemStack(COPPER, amount).withMetadata("ShippingLot", Codec.INTEGER, 37);
    }

    private List<Stock> ledger() {
        return link(2).ledger(world, x + 2, y + 2, z + 12);
    }

    private Freight reload(Freight station) {
        var encoded = Freight.CODEC.encode(station, new ExtraInfo());
        Freight copy = Freight.CODEC.decode(encoded, new ExtraInfo());
        test.expect(encoded.equals(Freight.CODEC.encode(station.clone(), new ExtraInfo()))
            && copy.contents().equals(station.contents()), "freight saves and copies contain only their current load");
        return copy;
    }

    private void build() {
        sweep();
        var distribution = new java.util.HashMap<String, Integer>();
        for (int i = 0; i < Parcel.DRAWS; i++) distribution.merge(Parcel.wrapper(i), 1, Integer::sum);
        int special = Parcel.DRAWS / 7500;
        test.expect(distribution.size() == 14 && distribution.values().stream().filter(n -> n == special / 10).count() == 10
            && distribution.values().stream().filter(n -> n == (Parcel.DRAWS - special) / 4).count() == 4,
            "four ordinary sizes and ten equally rare postal seals share an exact one in 7500 special draw");
        for (String id : distribution.keySet()) {
            var paper = new ItemStack(id);
            var parcel = Parcel.seal(List.of(batch(4)), "Quay", paper);
            var lot = List.of(batch(4), new ItemStack(IRON, 3));
            var mixed = Parcel.seal(lot, "Depot", paper);
            test.expect(mixed != null && Parcel.contents(mixed).equals(lot) && mixed.getItemId().equals(id),
                "mixed contents survive the wrapper · " + id);
            test.expect(paper.isValid() && Parcel.box(paper) && paper.getItem().getMaxStack() == 1 && parcel != null
                && parcel.getItemId().equals(id) && Parcel.contents(parcel).equals(List.of(batch(4)))
                && Parcel.seal(List.of(parcel), "Nested") == null, "valid, non-nesting wrapper · " + id);
        }
        floor("Rock_Stone");
        test.expect(Blocks.place(world, x + 4, HIGH, z + 4, FreightSystem.BLOCKS.get(PORT), RotationTuple.NONE)
            && Blocks.place(world, x + 14, HIGH, z + 4, FreightSystem.BLOCKS.get(POSTBOX), RotationTuple.NONE),
            "place the ceiling route in the uppermost lab section");
        for (int i : new int[]{2, 6}) {
            put(i, 13, ItemVault.BLOCK);
            station(i, 12, PACKAGER);
            test.place(x + i, y + 2, z + 12, FreightSystem.BLOCKS.get(LINK), Direction.UP);
        }
        station(4, 8, REPACKAGER);
        put(4, 7, ItemVault.BLOCK);
        put(4, 9, ItemVault.BLOCK);
        test.expect(at(4, 8).toggleRelay() && reload(at(4, 8)).relay(), "an empty repackager remembers signal relay mode");
        station(3, 14, REQUESTER);
        station(2, 11, PORT);
        station(3, 11, POSTBOX);
        station(12, 11, POSTBOX);
        station(12, 10, REPACKAGER);
        put(12, 9, "Kinetic_Depot");
        put(6, 11, ItemVault.BLOCK);
        for (int i : new int[]{2, 8, 10, 15}) {
            station(i, 5, PACKAGER);
            put(i, 6, ItemVault.BLOCK);
        }
        station(4, 4, PORT);
        station(6, 4, POSTBOX);
        station(13, 5, REPACKAGER);
        put(13, 6, ItemVault.BLOCK);
        // Two rotated packagers point into two sections of the same vault.
        var east = java.util.Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == Direction.EAST)
            .findFirst().orElseThrow();
        for (int k : new int[]{13, 14}) {
            put(13, k, ItemVault.BLOCK);
            test.expect(Blocks.place(world, x + 14, y + 1, z + k, FreightSystem.BLOCKS.get(PACKAGER), east),
                "turn a packager east toward its output");
            test.place(x + 14, y + 2, z + k, FreightSystem.BLOCKS.get(LINK), Direction.UP);
        }
        put(15, 13, "Kinetic_Depot");

        // The same chest is visible through two filters. Only the farther route admits copper.
        put(8, 10, "Furniture_Crude_Chest_Small");
        test.place(x + 8, y + 1, z + 9, "Circuitry_Item_Filter", Direction.SOUTH);
        test.place(x + 9, y + 1, z + 10, "Circuitry_Item_Filter", Direction.WEST);
        station(8, 8, PACKAGER);
        test.expect(Blocks.place(world, x + 10, y + 1, z + 10, FreightSystem.BLOCKS.get(PACKAGER), east),
            "the second filtered packager faces away from the chest");
        test.place(x + 8, y + 2, z + 8, FreightSystem.BLOCKS.get(LINK), Direction.UP);
        test.place(x + 10, y + 2, z + 10, FreightSystem.BLOCKS.get(LINK), Direction.UP);
        station(9, 7, REQUESTER);
    }

    private void filteredCounts(int copper, String when) {
        var visible = at(9, 7).ledger(world, x + 9, y + 1, z + 7);
        var chest = port(8, 10);
        test.expect(visible.equals(List.of(new Stock(COPPER, copper), new Stock(IRON, 8)))
            && new ItemStack(IRON, 8).equals(chest.extract(64, stack -> IRON.equals(stack.getItemId()), true))
            && batch(copper).equals(chest.extract(64, stack -> COPPER.equals(stack.getItemId()), true)),
            "both filtered views count one chest exactly once " + when);
    }

    private void numbered(Freight station, int channel) {
        test.expect(station.pair(new java.util.UUID(13, 211)), "select numbered network " + channel);
        station.cycleNetwork(channel - 1);
    }

    private void stockFilteredChest() {
        numbered(Freight.at(world, x + 8, y + 2, z + 8), FILTERED_NETWORK);
        numbered(Freight.at(world, x + 10, y + 2, z + 10), FILTERED_NETWORK);
        numbered(at(9, 7), FILTERED_NETWORK);
        var near = ItemFilter.at(world, x + 8, y + 1, z + 9);
        var far = ItemFilter.at(world, x + 9, y + 1, z + 10);
        test.expect(near.remember(new ItemStack(IRON, 1)) && far.remember(new ItemStack(IRON, 1))
            && far.remember(batch(1)), "filters overlap on iron but only the second exposes copper");
        supply(8, 10, new ItemStack(IRON, 8));
        supply(8, 10, batch(3));
        filteredCounts(3, "before an oversized request");
        test.expect(at(9, 7).order(new ItemStack(IRON, 12)) && press(9, 7), "ask for twelve of the eight shared bars");
    }

    private void checkFilteredShortage() {
        filteredCounts(3, "after rejecting the request");
        test.expect(at(9, 7).status().equals("Stock short or busy")
            && at(8, 8).contents().isEmpty() && at(10, 10).contents().isEmpty(),
            "reject the shortage before withdrawing or returning any shared stock");
        test.expect(at(9, 7).order(batch(2)) && press(9, 7), "order copper through the more distant filter");
    }

    private void checkFilteredDispatch() {
        filteredCounts(1, "after the compatible route dispatches");
        var outgoing = at(10, 10).contents();
        test.expect(at(8, 8).contents().isEmpty() && outgoing.size() == 1
            && Parcel.contents(outgoing.getFirst()).equals(List.of(batch(2))),
            "the nearer filter cannot hide a second view of the same inventory");
    }

    private ItemStack sealedRelay;

    private void relayInput() {
        sealedRelay = Parcel.seal(List.of(batch(6)), "Old mill").withMetadata("RelayMark", Codec.INTEGER, 781);
        supply(4, 9, sealedRelay);
        supply(4, 9, Parcel.seal(List.of(batch(1)), "Old pier"));
    }

    private void relayPulse() {
        test.expect(at(4, 8).contents().isEmpty() && port(4, 9).extract(1, Parcel::box, true).equals(sealedRelay)
            && port(4, 8).insert(sealedRelay, true) == 0, "an idle relay waits for a signal before drawing stock");
        put(5, 8, SIGNAL);
    }

    private void relayOutput() {
        test.expect(sealedRelay.equals(take(4, 7)) && take(4, 7) == null
            && "Old pier".equals(Parcel.destination(port(4, 9).extract(1, Parcel::box, true))),
            "one short signal forwards one parcel with the original wrapper, stamp and address");
        at(4, 8).address("New quay");
        put(5, 8, SIGNAL);
    }

    private void redirectedRelay() {
        var box = take(4, 7);
        test.expect("New quay".equals(Parcel.destination(box)) && Parcel.contents(box).equals(List.of(batch(1)))
            && take(4, 9) == null && take(4, 7) == null, "a sustained signal forwards sealed goods to an override address");
        put(5, 8, "air");
    }

    private void stock() {
        for (int k : new int[]{13, 14}) {
            numbered(Freight.at(world, x + 14, y + 2, z + k), 12);
        }
        supply(13, 14, new ItemStack(IRON, 7));
        var joined = Freight.at(world, x + 14, y + 2, z + 13);
        test.expect(joined.ledger(world, x + 14, y + 2, z + 13).equals(List.of(new Stock(IRON, 7)))
            && ItemVault.at(world, x + 13, y + 1, z + 13).length() == 2,
            "two links on a joined vault advertise its stock only once");
        test.expect(!press(14, 13) && Inspector.inspect(world, x + 14, y + 1, z + 13).stream()
            .anyMatch(line -> line.contains("Stock orders only")), "a mounted link prevents empty-hand shipping");
        put(14, 12, SIGNAL);
        for (int i : new int[]{2, 6}) numbered(link(i), NETWORK);
        var order = at(3, 14);
        numbered(order, NETWORK);
        order.address(11);
        at(3, 11).address("*");
        at(12, 11).address(11);
        at(2, 11).address(11);
        var book = new ItemStack(WorkshopKit.CLIPBOARD);
        var porch = new org.joml.Vector3i(x + 3, y + 1, z + 11);
        var dock = new org.joml.Vector3i(x + 2, y + 1, z + 11);
        var first = ControlNotes.copy(world, porch, book);
        var second = first == null ? null : ControlNotes.copy(world, dock, first);
        var again = second == null ? null : ControlNotes.copy(world, porch, second);
        test.expect(again != null && ClipboardBook.lines(again, false).equals(List.of(new ClipboardBook.Line("#*", false),
                new ClipboardBook.Line("#11", false))) && ClipboardBook.lines(book, false).isEmpty(),
            "copying postboxes and delivery ports records a reusable address once, preserving existing notes");
        if (second != null && again != null) {
            var shared = ClipboardBook.share(second, book);
            test.expect(shared != null && ControlNotes.paste(world, porch, shared) && "11".equals(at(3, 11).destination()),
                "share the most recently copied address separately from all saved # lines");
            test.expect(ControlNotes.paste(world, porch, again) && "*".equals(at(3, 11).destination()),
                "recopy a duplicate address to select it without appending another note");
            var erased = ClipboardBook.profiles(again).getFirst().forget(again);
            test.expect(!ControlNotes.paste(world, dock, erased) && ClipboardBook.lines(erased, false).size() == 2,
                "forget the selected destination without losing notes");
            test.expect(!ControlNotes.paste(world, new org.joml.Vector3i(x + 3, y + 1, z + 14), again)
                && order.address() == 11, "an unauthenticated clipboard cannot change a requester");
        }
        supply(2, 13, new ItemStack(COPPER, 3));
        supply(2, 13, batch(6));
        maximum = batch(1).getItem().getMaxStack();
        supply(12, 9, batch(maximum - 2));
        test.expect(ledger().equals(List.of(new Stock(COPPER, 9)))
            && Inspector.inspect(world, x + 2, y + 2, z + 12).stream().anyMatch(line -> line.contains("9 ")),
            "the Probe and the ledger count both variants without withdrawing them");
        link(2).cycleNetwork(-1);
        test.expect(order.ledger(world, x + 3, y + 1, z + 14).isEmpty(), "stock stays on the selected network");
        link(2).cycleNetwork(1);
        test.expect(!order.order(new ItemStack(Parcel.SMALL, 1)) && order.order(batch(7)) && press(3, 14),
            "a sample describes an order and a shell cannot stand in for real stock");
        test.expect(order.contents().isEmpty() && port(3, 14) == null && port(2, 11).insert(batch(1), true) == 0
            && port(2, 11).insert(new ItemStack(Parcel.SMALL, 1), false) == 0,
            "no sample inventory or creative shell can be collected as freight");

        ItemStack fresh = new ItemStack(Parcel.TAG, 1);
        ItemStack tag = Parcel.tune(fresh, 14);
        test.expect(Parcel.address(fresh) == 1 && Parcel.address(tag) == 14, "tuning one address tag leaves other tags alone");
        tag = Parcel.tune(tag, "Workshop 14");
        test.expect("Workshop 14".equals(Parcel.destination(tag)) && "3".equals(Parcel.destination(Parcel.tune(tag, 3)))
            && Parcel.clean("X".repeat(26)).isEmpty() && Parcel.matches("W*shop *4", Parcel.destination(tag))
            && !Parcel.matches("W*SHOP *4", Parcel.destination(tag))
            && Parcel.matches("Shop 14", "*") && !Parcel.matches("W*p 1", Parcel.destination(tag)),
            "names can be reset to a number and both labels expand bounded wildcards");
        String pattern = "D?ck {East,West} [1-3]*";
        test.expect(pattern.equals(Parcel.destination(Parcel.tune(tag, pattern)))
            && Parcel.matches(pattern, "Dock East 3") && Parcel.matches("Deck West 17", pattern)
            && !Parcel.matches(pattern, "Dock East 47") && !Parcel.matches(pattern, "Dock 3")
            && Parcel.matches("*[!ab5-7]?", "Stock C1") && !Parcel.matches("*[!ab5-7]?", "Stock 61")
            && Parcel.matches("Bay ?", "Bay 𐐀") && !Parcel.matches("Bay ??", "Bay 𐐀"),
            "one-character wildcards, choices and inclusive and inverted sets work on either end");
        test.expect(Parcel.rank("Shop", "*") == 0 && Parcel.rank("?hop", "shop") == 1
            && Parcel.rank("*", "Shop") == 2 && Parcel.rank("Shop", "store") == -1
            && List.of("bad[", "[]", "x[!]", "[z-a]", "{one}", "{,two}", "{a,{b,c}}", "{a,*", "]", "a/b")
                .stream().allMatch(s -> Parcel.clean(s).isEmpty() && Parcel.tune(fresh, s) == fresh),
            "routing ranks concrete addresses first and refuses malformed expressions");
        at(2, 5).address(Parcel.destination(tag));
        at(6, 4).address("Work*");
        manifest.add(tag);
        manifest.add(new ItemStack("Tool_Hatchet_Iron", 1).withMaxDurability(60).withDurability(23));
        for (int i = 1; i <= 7; i++) {
            manifest.add(new ItemStack(IRON, i).withMetadata("ShippingLot", Codec.INTEGER, i));
        }
        for (ItemStack stack : manifest) supply(2, 6, stack);
        supply(2, 6, new ItemStack(COPPER, 1));
        test.expect(press(2, 5) && !press(2, 5), "two presses cannot withdraw the same batch");
        at(13, 5).address("Foundry");
        supply(8, 6, new ItemStack(IRON, 3));
        supply(10, 6, batch(4));
        test.expect(press(8, 5) && press(10, 5), "two independent dispatches can share one redirect station");
    }

    private void request() {
        var joined = Freight.at(world, x + 14, y + 2, z + 13);
        test.expect(SignalInputs.level(world, x + 14, y + 1, z + 13) == 15 && at(14, 13).powered()
            && at(14, 13).contents().isEmpty() && joined.ledger(world, x + 14, y + 2, z + 13).equals(List.of(new Stock(IRON, 7))),
            "a linked press ignores a stray rising edge and leaves its stock available");
        Blocks.place(world, x + 14, y + 2, z + 13, "air", Direction.UP);
        var order = at(3, 14);
        test.expect(ledger().equals(List.of(new Stock(COPPER, 9))) && at(2, 12).contents().isEmpty()
            && state(3, 14).equals("Blocked"), "too few matching lots leave all nine bars in storage");
        test.expect(order.order(batch(5)), "choose the exact lot and batch size for the requester");
        put(4, 14, SIGNAL);
    }

    private void packed() {
        var packed = at(2, 12);
        test.expect(at(3, 14).powered() && reload(at(3, 14)).powered() && reload(at(3, 14)).sample().equals(batch(5)),
            "a maintained signal and its exact order survive saving");
        test.expect(ledger().equals(List.of(new Stock(COPPER, 4))) && packed.activity() > 0
            && state(2, 12).equals("Active") && state(2, 5).equals("Active"), "one signal edge starts one shipment");
        if (test.expect(packed.contents().size() == 1, "the packager owns a single addressed item while sealing")) {
            var box = packed.contents().getFirst();
            test.expect(Parcel.box(box) && Parcel.address(box) == 11
                && Parcel.contents(box).equals(List.of(batch(5))) && packed.address() == 1,
                "a request overrides the destination for one package only");
        }
        var full = reload(at(2, 5));
        test.expect(full.contents().size() == 1 && Parcel.contents(full.contents().getFirst()).equals(manifest)
            && take(2, 5) == null && new ItemStack(COPPER, 1).equals(take(2, 6)),
            "nine stacks travel together, a tenth stays behind and a moving press locks its output");
    }

    private void loadMail() {
        var plain = Parcel.seal(List.of(batch(1)), Parcel.BLANK);
        at(3, 11).address(Parcel.BLANK);
        test.expect(plain != null && Parcel.BLANK.equals(Parcel.destination(plain))
            && Parcel.BLANK.equals(reload(at(3, 11)).destination()) && port(3, 11).insert(plain, true) == 1
            && port(3, 11).insert(Parcel.seal(List.of(batch(1)), 1), true) == 0
            && port(3, 11).insert(new ItemStack(Parcel.SMALL), true) == 0
            && Parcel.matches("*", Parcel.BLANK) && !Parcel.matches("?blank?", Parcel.BLANK)
            && !Parcel.matches(Parcel.BLANK, "*") && !Parcel.matches(Parcel.BLANK, ""),
            "a blank postbox accepts only intentional blank mail and a catch-all can collect the fallback");
        at(3, 11).address(12);
        var sideways = take(15, 13);
        test.expect(SignalInputs.level(world, x + 14, y + 1, z + 13) == 15
            && Parcel.contents(sideways).equals(List.of(new ItemStack(IRON, 7))),
            "after unlinking, the east-facing press resumes from a held signal despite a neighboring link");
        supply(13, 13, new ItemStack(IRON, 4));
        ItemPort outgoing = port(2, 5);
        var preview = outgoing.extract(1, Parcel::box, true);
        if (!test.expect(Parcel.box(preview) && Parcel.contents(preview).size() == 9, "a blocked large parcel can be inspected in place")) {
            return;
        }
        test.expect(outgoing.extract(1, stack -> false, false) == null && preview.equals(take(2, 5)) && take(2, 5) == null,
            "only one real extraction succeeds after a preview");
        mail = ItemStack.CODEC.decode(ItemStack.CODEC.encode(preview, new ExtraInfo()), new ExtraInfo());
        highMail = mail.withMetadata("ShippingTest", Codec.INTEGER, 23);
        var ceilingBox = Freight.at(world, x + 14, HIGH, z + 4);
        var ceilingPort = ItemLookup.find(world, x + 4, HIGH, z + 4, null);
        if (ceilingBox != null) ceilingBox.address(Parcel.destination(highMail));
        test.expect(ceilingBox != null && ceilingPort != null && ceilingPort.insert(highMail, false) == 1,
            "load one parcel for the flight under the build ceiling");
        test.expect(Parcel.contents(mail).equals(manifest) && "Workshop 14".equals(Parcel.destination(mail)),
            "saving an item alone preserves the address, the tuned tag, tool wear and seven separate lots");
        var fake = new ItemStack(Parcel.SMALL, 1).withMetadata("KineticDestination", Codec.INTEGER, 14)
            .withMetadata("KineticFreightItems", new ArrayCodec<>(ItemStack.CODEC, ItemStack[]::new), new ItemStack[]{mail});
        var delivery = port(4, 4);
        test.expect(delivery.insert(fake, false) == 0 && delivery.insert(mail.withQuantity(2), false) == 0
            && port(3, 11).insert(mail, false) == 0, "nested parcels, stacked shells and the wrong address are refused");
        at(4, 4).address(3);
        var access = FreightAccess.connect(world, x + 4, y + 1, z + 4, java.util.UUID.randomUUID());
        var source = new SimpleItemContainer((short) 1);
        source.setItemStackForSlot((short) 0, mail);
        test.expect(delivery.insert(mail, false) == 0 && !access.send(Direction.UP, source, (short) 0)
            && mail.equals(source.getItemStack((short) 0)), "the optional intake filter checks the destination");
        at(4, 4).address("*shop *");
        var stencil = com.hytaleinfinite.kinetic.handling.HandlingFilter.read(Parcel.tune(new ItemStack(Parcel.TAG), "Work*"));
        test.expect(delivery.insert(mail, true) == 1 && stencil.accepts(mail) && !stencil.accepts(batch(1))
            && !stencil.accepts(Parcel.seal(List.of(batch(1)), "Depot")), "ports and reusable sorting stencils accept only matching mail");
        at(4, 4).clearFilter();
        var post = port(6, 4);
        int count = 0;
        for (int n = 0; n < MAIL_SLOTS; n++) {
            count += post.insert(mail.withMetadata("ShippingTest", Codec.INTEGER, n), false);
        }
        test.expect(count == MAIL_SLOTS && post.insert(mail, true) == 0 && post.insert(mail, false) == 0,
            "a full mailbox reserves no extra space");
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, mail);
        test.expect(Containers.move(hand, (short) 0, post, 1) == 0 && mail.equals(hand.getItemStack((short) 0)),
            "a full mailbox leaves the original package in the hand");
        test.expect(delivery.insert(mail, true) == 1 && at(4, 4).contents().isEmpty()
            && access.send(Direction.UP, hand, (short) 0) && ItemStack.isEmpty(hand.getItemStack((short) 0))
            && Containers.move(hand, (short) 0, delivery, 1) == 0 && delivery.insert(mail, false) == 0 && take(4, 4) == null,
            "delivery consumes one real item and keeps undelivered cargo out of extraction pipes");
        for (int i : new int[]{8, 10}) {
            var box = take(i, 5);
            if (test.expect(Parcel.box(box), "retrieve a sealed shipment from packager " + i)) supply(13, 6, box);
        }
    }

    private void stop() {
        // Keep a loose stack and a damaged wrapper ahead of a marked parcel in the same store.
        var reused = Parcel.seal(List.of(batch(3), new ItemStack(IRON, 4)), "Old depot");
        at(8, 5).address("North dock");
        supply(8, 6, batch(2));
        supply(8, 6, new ItemStack(Parcel.SMALL));
        supply(8, 6, reused.withMetadata("TransitStamp", Codec.INTEGER, 511));
        test.expect(press(8, 5), "a packager takes a sealed shipment for forwarding");
        var port = at(2, 11);
        test.expect(port.flight() > 0 && port.elapsed() > 0 && port.contents().size() == 1
            && at(3, 11).contents().isEmpty(), "the dispatch prefers a named postbox to a nearer catch-all");
        put(1, 11, SIGNAL);
    }

    private void paused() {
        var port = at(2, 11);
        frozen = port.elapsed();
        Freight saved = reload(port);
        test.expect(port.powered() && state(2, 11).equals("Paused") && saved.elapsed() == frozen
            && saved.flight() == port.flight() && !port(2, 11).canInsert(),
            "the signal freezes the actual shipment, including saved travel ticks");
        test.expect(mail != null && at(4, 4).contents().equals(List.of(mail)) && state(4, 4).equals("Blocked")
            && SignalReadings.read(world, x + 6, y + 1, z + 4, SignalReadings.Kind.ITEMS).level() == 15,
            "mail stays at the origin when the addressed destination is full");
    }

    private void resume() {
        // A held input waits for its repeat interval and the subsequent packing stroke.
        test.later(34, () -> test.expect(take(13, 14) == null && Parcel.contents(take(15, 13)).equals(List.of(new ItemStack(IRON, 4)))
            && take(15, 13) == null, "a maintained signal sends the next shipment once after restocking"));
        test.expect(at(2, 11).elapsed() == frozen && DroppedItems.within(world, new Vector3d(x + 1, y + 2, z + 10),
            new Vector3d(x + 14, y + 6, z + 13)).isEmpty(), "a paused flight neither advances nor drops a collectable duplicate");
        cached = port(12, 11);
        put(12, 11, "air");
        put(1, 11, "air");
        test.expect(Parcel.box(take(6, 4)), "free a single mail slot");
    }

    private void replace() {
        var sent = take(8, 5);
        test.expect(Parcel.contents(sent).equals(List.of(batch(3), new ItemStack(IRON, 4)))
            && Parcel.destination(sent).equals("North dock")
            && Integer.valueOf(511).equals(sent.getFromMetadataOrNull("TransitStamp", Codec.INTEGER))
            && take(8, 5) == null, "forward one parcel with a fresh address, original contents and third-party stamp");
        test.expect(batch(2).equals(take(8, 6)) && new ItemStack(Parcel.SMALL).equals(take(8, 6)) && take(8, 6) == null,
            "forwarding leaves loose stock and damaged wrappers in storage");
        test.expect(at(2, 11).contents().size() == 1 && at(2, 11).flight() == 0 && !cached.canInsert(),
            "removing a destination returns ownership to the waiting port");
        station(12, 11, POSTBOX);
        at(12, 11).address(11);
        test.expect(!cached.canInsert() && !cached.canExtract(), "a new postbox never revives a stale port");
    }

    private void redirected() {
        var highSource = Freight.at(world, x + 4, HIGH, z + 4);
        var highTarget = Freight.at(world, x + 14, HIGH, z + 4);
        test.expect(highMail != null && highSource != null && highSource.contents().isEmpty() && highTarget != null
            && highTarget.contents().equals(List.of(highMail)), "a ceiling-clamped arc delivers exactly once (sender "
            + (highSource == null ? "missing" : highSource.status() + " at " + highSource.elapsed() + "/" + highSource.flight())
            + ", receiver " + (highTarget == null ? "missing" : highTarget.status() + " with " + highTarget.contents().size())
            + ", overhead section " + (Blocks.sectionRef(world, x + 4, HIGH + 3, z + 4) == null ? "absent" : "loaded") + ")");
        var output = ItemLookup.find(world, x + 14, HIGH, z + 4, null);
        test.expect(highMail != null && output != null && highMail.equals(output.extract(1, Parcel::box, false))
            && output.extract(1, Parcel::box, false) == null, "the ceiling delivery can be collected once");
        // One free slot cannot satisfy two different lines. A refusal must leave the
        // complete shipment outside the Packager, even on a real insert.
        var receiver = port(15, 5);
        var store = port(15, 6);
        int filled = 0;
        while (filled < 100 && store.insert(batch(maximum), false) == maximum) filled++;
        var crowded = Parcel.seal(List.of(batch(3), new ItemStack(IRON, 1)), 15);
        test.expect(filled > 1 && filled < 100 && batch(maximum).equals(take(15, 6)) && crowded != null
            && receiver.insert(crowded, true) == 0 && receiver.insert(crowded, false) == 0
            && at(15, 5).contents().isEmpty() && store.extract(1, s -> IRON.equals(s.getItemId()), true) == null,
            "the packager refuses the whole parcel when both products would claim one free slot");
        for (int i = 1; i < filled; i++) take(15, 6);
        var redirected = take(13, 5);
        test.expect("Foundry".equals(Parcel.destination(redirected)) && Parcel.contents(redirected).equals(List.of(new ItemStack(IRON, 3), batch(4)))
            && take(13, 6) == null && take(13, 5) == null, "a redirect consolidates two shipments into one new addressed package");
        if (redirected != null) {
            supply(15, 5, redirected);
        }
        test.expect(at(4, 4).contents().isEmpty() && at(6, 4).contents().size() == MAIL_SLOTS,
            "the waiting parcel uses exactly the one slot that opened");
    }

    private void mailbox() {
        test.expect(state(6, 4).equals("Loaded") && at(6, 4).contents().size() == MAIL_SLOTS,
            "the postbox flag stays raised after receipt");
        test.expect(FreightSystem.paint(world, x + 6, y + 1, z + 4, new ItemStack("Cloth_Block_Wool_Blue_Light"))
            && state(6, 4).equals("TintBlueLightLoaded") && "Blue_Light".equals(reload(at(6, 4)).enamel())
            && at(6, 4).destination().equals("Work*") && !FreightSystem.paint(world, x + 6, y + 1, z + 4, new ItemStack(IRON)),
            "a wool swatch changes the enamel without lowering a full mailbox flag");
        int all = 0, originals = 0;
        ItemStack original = null;
        for (int n = 0; n <= MAIL_SLOTS; n++) {
            var item = take(6, 4);
            if (item != null) {
                if (item.equals(mail)) {
                    originals++;
                    original = item;
                }
                if (Parcel.contents(item).equals(manifest)) all++;
            }
        }
        test.expect(all == MAIL_SLOTS && originals == 1, "eighteen complete loads come out, including one original");
        if (original != null) supply(13, 6, original.withMetadata("ShippingTest", Codec.INTEGER, 22));
        test.expect(new ItemStack(IRON, 3).equals(take(15, 6)) && batch(4).equals(take(15, 6)) && take(15, 6) == null,
            "a receiving packager opens the consolidated shipment into its rear storage");
    }

    private void outgoing() {
        var box = at(6, 4);
        var pos = com.hytaleinfinite.api.world.BlockPos.pack(x + 6, y + 1, z + 4);
        var top = ItemLookup.find(world, x + 6, y + 1, z + 4, Direction.UP);
        var shipped = Parcel.seal(List.of(batch(7)), "Dock");
        test.expect(shipped != null && port(6, 4).insert(shipped, false) == 0 && top.insert(shipped, true) == 1
            && box.outgoing().isEmpty(), "a direct delivery cannot post mail for another address");
        for (int i = 0; i < MAIL_SLOTS; i++) {
            var side = Direction.ALL[i % Direction.ALL.length];
            var connection = ItemLookup.find(world, x + 6, y + 1, z + 4, side);
            test.expect(connection.insert(shipped.withMetadata("Index", Codec.INTEGER, i), false) == 1,
                "addressed outgoing mail can be posted via " + side);
            var reading = SignalReadings.read(world, x + 6, y + 1, z + 4, SignalReadings.Kind.ITEMS);
            test.expect(reading.amount() == i + 1 && reading.capacity() == 2 * MAIL_SLOTS
                && reading.level() == 1 + 14 * (i + 1) / MAIL_SLOTS, "outgoing mail raises the signal at " + (i + 1));
        }
        test.expect(!box.canDismantle() && reload(box).outgoing().size() == MAIL_SLOTS && top.insert(shipped, false) == 0
            && take(6, 4) == null && port(6, 4).insert(mail, true) == 1, "eighteen outbound slots remain separate from incoming deliveries");
        test.expect(reload(box).collectMail(world, pos) == null, "a stale postbox cannot offer mail to a train");
        box.cyclePickup();
        test.expect(!reload(box).acceptsPickup(false) && box.collectMail(world, pos) == null
            && box.collectMail(world, pos, "Dock", true, true) != null
            && box.collectMail(world, pos, "Pier", true, true) == null, "reserve the outbox for matching Fetch calls");
        box.cyclePickup();
        test.expect(!reload(box).acceptsPickup(true) && box.collectMail(world, pos, "Dock", false, true) == null
            && port(6, 4).insert(mail, true) == 1 && box.outgoing().size() == MAIL_SLOTS,
            "hold all outgoing mail without blocking deliveries");
        box.cyclePickup();
        boolean ordered = true;
        for (int i = 0; i < MAIL_SLOTS; i++) ordered &= shipped.withMetadata("Index", Codec.INTEGER, i).equals(box.collectMail(world, pos));
        test.expect(ordered && box.collectMail(world, pos) == null && box.contents().isEmpty(), "outgoing mail leaves in posting order with all stamps intact");
    }

    private void partial() {
        var opener = at(12, 10);
        test.expect(reload(opener).contents().equals(List.of(batch(3))) && state(12, 10).equals("Blocked")
            && batch(maximum).equals(take(12, 9)), "a partly full target takes two bars and the saved remainder is exactly three");
        test.expect(at(12, 11).contents().isEmpty() && at(2, 11).contents().isEmpty()
            && at(3, 11).contents().isEmpty() && ledger().equals(List.of(new Stock(COPPER, 4))),
            "stock, mailboxes and delivery ports contain no second copy after a long high signal");
        put(4, 14, "air");
    }

    private void split() {
        var retagged = take(13, 5);
        test.expect("Foundry".equals(Parcel.destination(retagged)) && Parcel.contents(retagged).equals(manifest)
            && Integer.valueOf(22).equals(retagged.getFromMetadataOrNull("ShippingTest", Codec.INTEGER)),
            "redirecting a single package preserves even custom marks on its wrapper");
        test.expect(batch(3).equals(take(12, 9)) && take(12, 9) == null && at(12, 10).contents().isEmpty(),
            "unloading resumes with only the three remaining bars");
        supply(6, 13, batch(5));
        test.expect(!at(3, 14).powered() && at(3, 14).order(batch(6)) && press(3, 14),
            "one order can draw from two linked vaults");
    }

    private void twoShipments() {
        var first = at(2, 12).contents();
        var second = at(6, 12).contents();
        test.expect(first.size() == 1 && second.size() == 1
            && Parcel.contents(first.getFirst()).equals(List.of(batch(1)))
            && Parcel.contents(second.getFirst()).equals(List.of(batch(5)))
            && ledger().equals(List.of(new Stock(COPPER, 3))),
            "the closest linked packager contributes one and the other supplies precisely five");
    }

    private void interrupt() {
        cached = port(2, 11);
        test.expect(at(2, 11).elapsed() > 14 && at(2, 11).flight() > at(2, 11).elapsed(),
            "a second run has left the hood but has not reached the mailbox");
        put(2, 11, "air");
    }

    private void recover() {
        var drops = ContainerPort.of(new SimpleItemContainer((short) 4));
        int found = DroppedItems.collect(world, new Vector3d(x, y, z + 9), new Vector3d(x + 5, y + 5, z + 14), drops);
        ItemStack box = drops.extract(1, Parcel::box, false);
        test.expect(found == 1 && Parcel.contents(box).equals(List.of(batch(1))) && !cached.canInsert(),
            "breaking a delivery port mid-flight returns its one sealed package exactly once");
        test.expect(Parcel.contents(take(6, 11)).equals(List.of(batch(5))) && take(6, 11) == null,
            "the other supplier completes its dispatch independently");
    }

    private void finish() {
        var stray = take(12, 9);
        test.expect(stray == null && at(12, 11).contents().isEmpty() && at(12, 10).contents().isEmpty(),
            "an interrupted shipment cannot arrive after it was recovered" + (stray == null ? "" : ", found " + stray)
                + (at(12, 11).contents().isEmpty() ? "" : ", mailbox " + at(12, 11).contents())
                + (at(12, 10).contents().isEmpty() ? "" : ", opener " + at(12, 10).contents()));
        test.expect(new ItemStack(COPPER, 3).equals(take(2, 13)) && take(2, 13) == null && ledger().isEmpty(),
            "the three bars of a different lot remain untouched");
    }
}
