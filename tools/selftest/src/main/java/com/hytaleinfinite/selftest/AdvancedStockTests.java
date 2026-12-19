package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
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
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.freight.StockMarketSystem;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.freight.StockMarket.*;

/** One closed restocking loop, one two-store shopping trip, a shop and two independent gates. */
final class AdvancedStockTests {
    private static final String COPPER = "Ingredient_Bar_Copper";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String SIGNAL = "Signals_Constant";
    private static final UUID OWNER = new UUID(11, 1);
    private static final UUID CUSTOMER = new UUID(11, 2);
    private static final int[][] CELLS = {
        {2, 5}, {2, 8}, {3, 5}, {3, 6}, {3, 7}, {3, 8}, {3, 9}, {3, 10},
        {8, 5}, {9, 5}, {9, 6}, {11, 5}, {13, 5}, {13, 6}, {16, 5}, {16, 6},
        {19, 5}, {19, 6}, {19, 7}, {20, 5}, {23, 5}, {23, 6}, {23, 7}
    };

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final SimpleItemContainer owner = new SimpleItemContainer((short) 9);
    private ItemStack parcel;
    private ItemStack firstTopUp;
    private ItemPort cached;
    private int maximum;

    AdvancedStockTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(114, this::clear);
        test.step(119, this::build);
        test.step(126, this::configure);
        test.step(127, this::shop);
        test.step(128, this::shoppingList);
        test.step(129, this::gate);
        test.step(138, this::sealing);
        test.step(145, this::cashUp);
        test.step(149, () -> put(2, 5, SIGNAL));
        test.step(162, this::release);
        test.step(168, this::breakage);
        test.step(181, this::passing);
        test.step(184, this::watchStock);
        test.step(218, this::requestParts);
        test.step(254, this::finishProduct);
        test.step(274, this::spendProduct);
        test.step(294, this::finishBatch);
        test.step(317, this::checkProduct);
        test.step(321, this::largeRestock);
        test.step(365, this::firstRestock);
        test.step(398, this::restockDelay);
        test.step(509, this::secondRestock);
        test.step(554, this::receiveLast);
        test.step(571, this::checkLooseDelivery);
        test.step(600, this::receiveFirst);
        test.step(246, this::partial);
        test.step(273, this::pulse);
        test.step(285, this::single);
        test.step(391, this::delivered);
        test.step(435, this::manual);
        test.step(490, this::replacement);
        test.step(538, this::lateArrival);
        test.step(598, this::reset);
        test.step(606, this::clear);
        test.step(613, this::sweep);
        return 614;
    }

    private void clear() {
        for (int[] cell : CELLS) {
            int i = cell[0], k = cell[1];
            Blocks.place(world, x + i, y + 2, z + k, "air", Direction.UP);
            ItemPort port = port(i, k);
            if (port != null) {
                for (int n = 0; n < 24 && port.extract(999, stack -> true, false) != null; n++) {
                    // Empty stores before removing their supports.
                }
            }
            Blocks.place(world, x + i, y + 1, z + k, "air", Direction.UP);
            Blocks.place(world, x + i, y, z + k, "air", Direction.UP);
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 1, z + 1), new Vector3d(x + 27, y + 5, z + 13),
            ContainerPort.of(new SimpleItemContainer((short) 64)));
    }

    private void put(int i, int k, String block) {
        if (!Blocks.place(world, x + i, y + 1, z + k, block, RotationTuple.NONE)) {
            test.fail("Cannot place " + block + " in the market at " + i + ", " + k);
        }
    }

    private void build() {
        sweep();
        for (int[] cell : CELLS) test.place(x + cell[0], y, z + cell[1], "Rock_Stone", Direction.UP);
        put(3, 5, StockMarketSystem.BLOCKS.get(GAUGE));
        put(3, 6, "Kinetic_Depot");
        put(3, 7, FreightSystem.BLOCKS.get(Freight.REPACKAGER));
        put(3, 8, StockMarketSystem.BLOCKS.get(FILTER));
        put(2, 8, SIGNAL);
        put(3, 10, ItemVault.BLOCK);
        put(9, 5, StockMarketSystem.BLOCKS.get(TABLE));
        put(9, 6, ItemVault.BLOCK);
        put(11, 5, StockMarketSystem.BLOCKS.get(GAUGE));
        put(19, 5, StockMarketSystem.BLOCKS.get(GAUGE));
        put(19, 6, ItemVault.BLOCK);
        put(19, 7, FreightSystem.BLOCKS.get(Freight.REPACKAGER));
        put(20, 5, StockMarketSystem.BLOCKS.get(FILTER));
        put(23, 5, StockMarketSystem.BLOCKS.get(GAUGE));
        for (int i : new int[]{13, 16, 23}) put(i, 6, ItemVault.BLOCK);
        var south = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == Direction.SOUTH)
            .findFirst().orElseThrow();
        for (int[] cell : new int[][]{{3, 9}, {13, 5}, {16, 5}, {23, 7}}) {
            int i = cell[0], k = cell[1];
            test.expect(Blocks.place(world, x + i, y + 1, z + k, FreightSystem.BLOCKS.get(Freight.PACKAGER),
                i == 23 ? south : RotationTuple.NONE), "place stock supply " + i);
            test.place(x + i, y + 2, z + k, FreightSystem.BLOCKS.get(Freight.LINK), Direction.UP);
        }
    }

    private StockMarket station(int i) {
        return StockMarket.at(world, x + i, y + 1, z + 5);
    }

    private Freight machine(int i, int k) {
        return Freight.at(world, x + i, y + 1, z + k);
    }

    private ItemPort port(int i, int k) {
        return ItemLookup.find(world, x + i, y + 1, z + k, null);
    }

    private void supply(int i, int k, ItemStack stack) {
        test.expect(port(i, k).insert(stack, false) == stack.getQuantity(), "supply the market at " + i + ", " + k);
    }

    private ItemStack take(int i, int k, int amount) {
        return port(i, k).extract(amount, stack -> true, false);
    }

    private static ItemStack copper(int amount) {
        return new ItemStack(COPPER, amount).withMetadata("ShopLot", Codec.INTEGER, 47);
    }

    private static ItemStack iron(int amount) {
        return new ItemStack(IRON, amount);
    }

    private static SimpleItemContainer wallet(ItemStack stack, int slots) {
        var hand = new SimpleItemContainer((short) slots);
        hand.setItemStackForSlot((short) 0, stack);
        return hand;
    }

    private String act(int i, int slot, String action) {
        StockMarket m = station(i);
        return m.act(world, x + i, y + 1, z + 5, owner, (short) slot, OWNER, action, m.quote());
    }

    private String customer(SimpleItemContainer hand, String action, int quote) {
        return station(9).act(world, x + 9, y + 1, z + 5, hand, (short) 0, CUSTOMER, action, quote);
    }

    private StockMarket reload(StockMarket market) {
        var saved = StockMarket.CODEC.encode(market, new ExtraInfo());
        var loaded = StockMarket.CODEC.decode(saved, new ExtraInfo());
        test.expect(saved.equals(StockMarket.CODEC.encode(market.clone(), new ExtraInfo()))
            && saved.equals(StockMarket.CODEC.encode(loaded, new ExtraInfo())), "save and clone a " + market.mode() + " station");
        return loaded;
    }

    private void configure() {
        var idle = new org.bson.BsonDocument("Owner", new org.bson.BsonString(""))
            .append("Order", new org.bson.BsonString(""));
        var fresh = StockMarket.CODEC.decode(idle, new ExtraInfo());
        test.expect(fresh.editable(CUSTOMER) && fresh.pending() == 0,
            "a saved market with blank owner and order IDs is unclaimed with no pending order");
        owner.setItemStackForSlot((short) 0, copper(2));
        owner.setItemStackForSlot((short) 1, iron(3));
        owner.setItemStackForSlot((short) 2, new ItemStack("Tool_Hatchet_Iron", 1).withMaxDurability(60).withDurability(23));
        for (int[] link : new int[][]{{3, 9, 16}, {13, 5, 14}, {16, 5, 14}, {23, 7, 13}}) {
            var source = Freight.at(world, x + link[0], y + 2, z + link[1]);
            test.expect(source.pair(OWNER), "share stock on a numbered channel");
            source.cycleNetwork(link[2] - 1);
        }
        for (int i : new int[]{3, 11, 19, 23}) {
            test.expect(station(i).leaveGroup(OWNER), "watch the numbered supplies");
        }
        maximum = copper(1).getItem().getMaxStack();
        supply(3, 10, copper(12));
        supply(3, 10, new ItemStack(COPPER, 4));
        supply(3, 6, copper(1));
        var filter = StockMarket.at(world, x + 3, y + 1, z + 8);
        filter.act(world, x + 3, y + 1, z + 8, owner, (short) 0, OWNER, "PrevAddress", filter.quote());
        act(3, 0, "Sample");
        act(3, 0, "PrevNetwork");
        act(3, 0, "PrevAddress");
        for (int n = 0; n < 4; n++) act(3, 0, "Less");
        for (int n = 0; n < 5; n++) act(3, 0, "Higher");
        act(3, 0, "Enable");
        test.expect(station(3).target() == 6 && station(3).enabled() && station(3).address() == 16
            && filter.address() == 16 && filter.powered() && port(3, 5) == null, "configure the paused restocking lane");
        supply(23, 6, copper(2));
        act(23, 0, "Sample");
        for (int n = 0; n < 4; n++) act(23, 0, "PrevNetwork");
        act(23, 0, "Enable");
    }

    private void shop() {
        supply(9, 6, copper(4));
        act(9, 0, "Sample");
        act(9, 1, "Price");
        act(9, 1, "Enable");
        StockMarket shop = station(9);
        int oldPrice = shop.quote();
        var exact = wallet(iron(3), 1);
        customer(exact, "Sample", oldPrice);
        test.expect(shop.enabled() && !shop.editable(CUSTOMER) && shop.sample().equals(copper(2))
            && shop.price().equals(iron(3)) && shop.contents().isEmpty() && port(9, 5) == null,
            "display samples stay in the owner's hand and the shop cannot be drained by pipes");
        act(9, 1, "Enable");
        act(9, 1, "Enable");
        customer(exact, "Buy", oldPrice);
        var full = wallet(iron(5), 1);
        customer(full, "Buy", shop.quote());
        var wrong = wallet(iron(3).withMetadata("ShopLot", Codec.INTEGER, 9), 1);
        customer(wrong, "Buy", shop.quote());
        test.expect(shop.sales() == 0 && shop.contents().isEmpty() && exact.getItemStack((short) 0).equals(iron(3))
            && full.getItemStack((short) 0).equals(iron(5)) && copper(4).equals(port(9, 6).extract(64, s -> true, true)),
            "stale quotes, wrong variants and no room for change leave payment and stock in place");

        var first = wallet(iron(5), 2);
        customer(first, "Buy", shop.quote());
        test.expect(Containers.stacks(first).equals(List.of(copper(2), iron(2))) && shop.sales() == 1
            && shop.contents().equals(List.of(iron(3))), "give the buyer change and keep only the price");
        customer(exact, "Buy", shop.quote());
        var late = wallet(iron(3), 1);
        customer(late, "Buy", shop.quote());
        var restored = reload(shop);
        test.expect(exact.getItemStack((short) 0).equals(copper(2)) && late.getItemStack((short) 0).equals(iron(3))
            && restored.contents().equals(List.of(iron(3), iron(3))) && restored.sales() == 2
            && restored.editable(OWNER) && !restored.editable(CUSTOMER) && take(9, 6, 1) == null,
            "only one buyer can receive the last lot, even with the same displayed price");
        var empty = new SimpleItemContainer((short) 1);
        customer(empty, "Collect", shop.quote());
        customer(empty, "Outlet", shop.quote());
        test.expect(shop.contents().size() == 2 && Containers.stacks(empty).isEmpty() && !shop.outlet()
            && ItemLookup.find(world, x + 9, y + 1, z + 5, Direction.DOWN) == null,
            "guests cannot take the cash drawer or open its outlet");
        shop.act(world, x + 9, y + 1, z + 5, empty, (short) 0, OWNER, "Collect", shop.quote());
        test.expect(shop.contents().isEmpty() && iron(6).equals(empty.getItemStack((short) 0)),
            "one click collects both exact payments into one slot");
        supply(9, 6, copper(58));
        put(8, 5, SIGNAL);
    }

    private void shoppingList() {
        var tool = owner.getItemStack((short) 2);
        var paper = new ItemStack(ShoppingListUse.ITEM, 1).withMetadata("Binder", Codec.INTEGER, 7);
        var guest = wallet(paper, 1);
        for (int n : new int[]{0, 1, 2, 1}) act(9, n, "Add");
        customer(guest, "Copy", station(9).quote());
        var written = guest.getItemStack((short) 0);
        var sheet = ItemStack.CODEC.decode(ItemStack.CODEC.encode(written, new ExtraInfo()), new ExtraInfo());
        List<ItemStack> wanted = List.of(copper(2), iron(3), tool);
        test.expect(ShoppingListUse.read(sheet).equals(wanted) && station(9).list().equals(wanted)
            && Integer.valueOf(7).equals(sheet.getFromMetadataOrNull("Binder", Codec.INTEGER)),
            "a customer can copy nine-line paper without duplicating a repeated variant or losing custom marks");
        act(9, 0, "Clear");
        owner.setItemStackForSlot((short) 3, sheet);
        act(11, 3, "Read");
        act(11, 3, "Add");
        for (int n = 0; n < 3; n++) act(11, 0, "PrevNetwork");
        for (int n = 0; n < 2; n++) act(11, 0, "PrevAddress");
        test.expect(reload(station(11)).list().equals(wanted) && station(9).list().isEmpty()
            && sheet.equals(owner.getItemStack((short) 3)), "read a reusable list without nesting it or turning samples into goods");
        supply(13, 6, copper(3));
        supply(13, 6, iron(4));
        test.expect("Stock short or busy".equals(act(11, 0, "Order")) && machine(13, 5).contents().isEmpty()
            && copper(3).equals(port(13, 6).extract(64, s -> true, true)),
            "an unavailable third line stops the first two withdrawals");
        supply(16, 6, tool);
        act(11, 0, "Order");
        var first = machine(13, 5).contents();
        var second = machine(16, 5).contents();
        test.expect(first.size() == 1 && second.size() == 1 && Parcel.address(first.getFirst()) == 15
            && Parcel.address(second.getFirst()) == 15 && Parcel.contents(first.getFirst()).equals(wanted.subList(0, 2))
            && Parcel.contents(second.getFirst()).equals(List.of(tool)) && "Busy".equals(act(11, 0, "Order")),
            "one supplier packs two lines and another ships the correct tool wear only once");
        act(11, 0, "Clear");
        for (int n = 0; n < 10; n++) {
            owner.setItemStackForSlot((short) 5, iron(1).withMetadata("Grade", Codec.INTEGER, n));
            act(11, 5, "Add");
        }
        test.expect(reload(station(11)).list().size() == 9, "only nine distinct shopping lines fit on one sheet");
    }

    private void gate() {
        var gate = station(20);
        ItemStack box = Parcel.seal(List.of(copper(1)), 2);
        if (!test.expect(box != null, "prepare an addressed parcel for the gate")) return;
        parcel = box.withMetadata("Binder", Codec.INTEGER, 8);
        cached = port(20, 5);
        var rear = ItemLookup.find(world, x + 20, y + 1, z + 5, Direction.SOUTH);
        var front = ItemLookup.find(world, x + 20, y + 1, z + 5, Direction.NORTH);
        test.expect(!rear.canExtract() && !front.canInsert() && rear.insert(parcel, false) == 0,
            "a one-way gate refuses the wrong address");
        act(20, 0, "Mode");
        test.expect(rear.insert(new ItemStack(Parcel.SMALL, 1), false) == 0 && rear.insert(iron(1), false) == 0
            && rear.insert(parcel, true) == 1 && gate.contents().isEmpty() && rear.insert(parcel, false) == 1
            && rear.insert(parcel, false) == 0 && front.extract(1, Parcel::box, false) == null,
            "deny mode passes only real parcels outside the selected address and holds exactly one");
        act(20, 0, "NextAddress");
        test.expect(reload(gate).contents().equals(List.of(parcel)) && gate.address() == 1,
            "an occupied gate keeps both its route and its complete wrapper");
    }

    private void sealing() {
        var gauge = reload(station(3));
        var packed = machine(3, 9).contents();
        test.expect(gauge.pending() == 5 && gauge.current() == 0 && station(3).current() == 1 && packed.size() == 1
            && Parcel.contents(packed.getFirst()).equals(List.of(copper(5))) && Parcel.address(packed.getFirst()) == 16
            && "Awaiting delivery".equals(act(3, 0, "Request")),
            "the gauge orders exactly the deficit and keeps one saved pending quantity");
        test.expect(station(23).pending() == 0 && station(23).current() == 2 && machine(23, 7).contents().isEmpty()
            && "Stock short or busy".equals(station(23).status()), "a gauge cannot borrow from the store it is refilling");
        act(23, 0, "Enable");
        var denied = wallet(iron(3), 1);
        customer(denied, "Buy", station(9).quote());
        test.expect(station(9).powered() && station(9).sales() == 2 && denied.getItemStack((short) 0).equals(iron(3)),
            "a steady signal closes sales without taking payment");
        put(8, 5, "air");
    }

    private void cashUp() {
        var shop = station(9);
        int max = iron(1).getItem().getMaxStack();
        owner.setItemStackForSlot((short) 4, iron(Math.min(99, max)));
        act(9, 4, "Price");
        for (int n = Math.min(99, max); n <= 100; n++) act(9, 4, "PriceUp");
        test.expect(iron(100).equals(shop.price()) && !shop.enabled(), "a hundred-unit price is capped and requires reopening");
        act(9, 4, "Enable");
        var purse = wallet(iron(10), 13);
        for (short i = 1; i <= 8; i++) purse.setItemStackForSlot(i, iron(10));
        purse.setItemStackForSlot((short) 9, iron(10).withMetadata("Different", Codec.INTEGER, 1));
        test.expect(customer(purse, "Buy", shop.quote()).startsWith("Need 100 ") && shop.contents().isEmpty(),
            "a similar stack with a different lot cannot complete the price");
        purse.setItemStackForSlot((short) 12, iron(13));
        customer(purse, "Buy", shop.quote());
        test.expect(copper(2).equals(purse.getItemStack((short) 0)) && iron(3).equals(purse.getItemStack((short) 12))
            && Containers.stacks(purse).size() == 3 && shop.contents().stream().mapToInt(ItemStack::getQuantity).sum() == 100
            && shop.contents().stream().allMatch(s -> s.getQuantity() <= max),
            "take the price across ten slots, leave change and keep only legal payments");
        var till = new SimpleItemContainer((short) 12);
        shop.act(world, x + 9, y + 1, z + 5, till, (short) 0, OWNER, "Collect", shop.quote());
        act(9, 1, "Price");
        act(9, 1, "Enable");
        for (int n = 0; n < 27; n++) {
            var paid = wallet(iron(3), 1);
            customer(paid, "Buy", shop.quote());
            test.expect(copper(2).equals(paid.getItemStack((short) 0)), "trade number " + (n + 4) + " exchanges a full lot");
        }
        var refused = wallet(iron(3), 1);
        customer(refused, "Buy", shop.quote());
        test.expect(shop.sales() == 30 && reload(shop).contents().size() == 27
            && refused.getItemStack((short) 0).equals(iron(3)) && copper(2).equals(take(9, 6, 64))
            && SignalReadings.read(world, x + 9, y + 1, z + 5, SignalReadings.Kind.ITEMS).level() == 15,
            "a full payment drawer leaves the last sale in both original inventories");
        act(9, 0, "Outlet");
        var outlet = ItemLookup.find(world, x + 9, y + 1, z + 5, Direction.DOWN);
        test.expect(reload(shop).outlet() && outlet != null && !outlet.canInsert() && outlet.insert(copper(1), false) == 0
            && ItemLookup.find(world, x + 9, y + 1, z + 5, Direction.NORTH) == null && port(9, 5) == null
            && iron(1).equals(outlet.extract(1, s -> true, true)) && shop.contents().size() == 27
            && iron(3).equals(outlet.extract(3, s -> true, false)) && shop.contents().size() == 26,
            "a pipe extracts through only the underside of an opted-in drawer");
        act(9, 0, "Outlet");
        test.expect(outlet != null && !outlet.canExtract() && outlet.extract(3, s -> true, false) == null,
            "closing the drawer also disconnects retained pipe handles");

        int needed = 25 * 3;
        int slots = Math.ceilDiv(needed, max);
        var bag = new SimpleItemContainer((short) slots);
        if (max * slots > needed) bag.setItemStackForSlot((short) 0, iron(max * slots - needed));
        shop.act(world, x + 9, y + 1, z + 5, bag, (short) 0, OWNER, "Collect", shop.quote());
        test.expect(shop.contents().equals(List.of(iron(3))) && Containers.stacks(bag).stream()
            .mapToInt(ItemStack::getQuantity).sum() == max * slots,
            "take all fills the available space and preserves the last payment to recover on break");
    }

    private void release() {
        test.expect(station(3).pending() == 5 && machine(3, 9).contents().size() == 1
            && !port(3, 8).canInsert() && "Paused".equals(Blocks.state(world, x + 3, y + 1, z + 8)),
            "a paused gate leaves the order with its sender");
        test.expect(station(3).powered(), "pause stock readings while temporarily filling the receiving depot");
        supply(3, 6, copper(maximum - 3));
        put(2, 8, "air");

        test.expect(Parcel.contents(take(13, 5, 1)).equals(List.of(copper(2), iron(3)))
            && copper(1).equals(take(13, 6, 64)) && iron(1).equals(take(13, 6, 64))
            && Parcel.contents(take(16, 5, 1)).equals(List.of(owner.getItemStack((short) 2)))
            && take(16, 6, 1) == null, "all shopping list lines have a single matching withdrawal");
        test.expect("Output blocked".equals(station(20).status()) && parcel.equals(cached.extract(1, Parcel::box, true)),
            "a blocked filter keeps the exact package until a real extraction");
        StockMarket old = station(9);
        put(9, 5, "air");
        put(20, 5, "air");
        test.expect(!cached.canExtract() && !cached.canInsert()
            && "Station unavailable".equals(old.act(world, x + 9, y + 1, z + 5, owner, (short) 8, OWNER, "Collect", old.quote())),
            "a detached menu cannot collect dropped payments and a detached gate cannot release mail");
    }

    private void breakage() {
        var dropped = new SimpleItemContainer((short) 12);
        int collected = DroppedItems.collect(world, new Vector3d(x + 6, y - 1, z + 2),
            new Vector3d(x + 22, y + 5, z + 8), ContainerPort.of(dropped));
        var found = Containers.stacks(dropped);
        test.expect(collected == 4 && found.size() == 2 && found.contains(parcel) && found.contains(iron(3)),
            "breaking the shop and gate drops one real payment and parcel, no order samples");
        put(20, 5, StockMarketSystem.BLOCKS.get(FILTER));
        test.expect(!cached.canExtract() && !cached.canInsert() && station(20).contents().isEmpty(),
            "installing a new gate cannot revive a cached port");
    }

    private void passing() {
        var filter = StockMarket.at(world, x + 3, y + 1, z + 8);
        test.expect(filter.activity() > 0 && filter.contents().size() == 1
            && Parcel.contents(filter.contents().getFirst()).equals(List.of(copper(5)))
            && machine(3, 9).contents().isEmpty() && station(3).pending() == 5,
            "a restarted gate carries the order without prematurely acknowledging it");
    }

    private void watchStock() {
        act(11, 0, "Clear");
        act(11, 0, "PrevNetwork");
        act(11, 0, "Sample");
        act(11, 0, "Scope");
        act(11, 0, "Expiry");
        act(11, 0, "Enable");
        test.expect(station(11).network() == 13 && "Network".equals(reload(station(11)).scope())
            && "3m".equals(reload(station(11)).timeout()), "save a linked gauge and its custom promise timeout");
    }

    private void requestParts() {
        test.expect(station(11).current() == 2 && station(11).pending() == 0 && machine(23, 7).contents().isEmpty(),
            "a network gauge counts the exact variant without a rear inventory or a withdrawal");
        owner.setItemStackForSlot((short) 6, new ItemStack("Kinetic_Shaft", 1));
        act(11, 6, "Sample");
        act(11, 0, "Scope");
        act(11, 0, "Stamp");
        test.expect(!reload(station(11)).stamped(), "save an opt-out from layout stamps");
        act(11, 0, "Stamp");
        supply(23, 6, new ItemStack(IRON, 3));
        act(11, 0, "Request");
        test.expect("Recipe".equals(station(11).scope()) && reload(station(11)).pending() == 12
            && machine(23, 7).contents().size() == 3 && "Awaiting delivery".equals(act(11, 0, "Request")),
            "three available sets order three shaft recipes, track twelve products and block a duplicate");
    }

    private void finishProduct() {
        var sent = new java.util.HashSet<ItemStack>();
        for (int i = 0; i < 3; i++) {
            var parcel = take(23, 7, 1);
            test.expect(Parcel.contents(parcel).equals(List.of(new ItemStack(IRON, 1))) && Parcel.address(parcel) == 15
                && sent.add(parcel) && station(11).pending() == 12
                && com.hytaleinfinite.kinetic.freight.OrderLabel.read(parcel).pattern()
                    .equals(List.of(IRON, "", "", "", "", "", "", "", "")),
                "one distinct sealed shipment per craft and no premature acknowledgement · " + i);
        }
        test.expect(take(23, 7, 1) == null, "no fourth craft without a fourth ingredient");
        supply(23, 6, new ItemStack("Kinetic_Shaft", 4));
    }

    private void spendProduct() {
        test.expect(station(11).current() == 4 && reload(station(11)).pending() == 8
            && new ItemStack("Kinetic_Shaft", 4).equals(port(23, 6).extract(4, item -> item.getItemId().equals("Kinetic_Shaft"), false)),
            "save credit for the first finished batch and consume it before the rest arrives");
    }

    private void finishBatch() {
        test.expect(station(11).current() == 0 && station(11).pending() == 8,
            "spending the first four shafts does not undo receipt of that batch");
        supply(23, 6, new ItemStack("Kinetic_Shaft", 8));
    }

    private void checkProduct() {
        test.expect(station(11).current() == 8 && station(11).pending() == 0
            && station(11).receipt().equals("Product received"), "products in linked storage finish the recipe promise");
    }

    private int topUpSize() { return Math.min(maximum, Parcel.LIMIT) * Parcel.SLOTS; }

    private void largeRestock() {
        act(19, 0, "Sample");
        for (int n = 0; n < 4; n++) act(19, 0, "PrevNetwork");
        int target = topUpSize() + 16;
        for (int i = station(19).target(); i + 16 <= target; i += 16) act(19, 0, "More");
        for (int i = station(19).target(); i < target; i++) act(19, 0, "Higher");
        for (int i = 0; i < Parcel.SLOTS; i++) supply(23, 6, copper(Math.min(maximum, Parcel.LIMIT)));
        supply(23, 6, copper(32));
        act(19, 0, "Enable");
        test.expect(station(19).target() == target && station(19).network() == 13,
            "set up a restock larger than a single shipment");
        var old = new org.bson.BsonDocument("Order", new org.bson.BsonString(UUID.randomUUID().toString()))
            .append("Pending", new org.bson.BsonInt32(41)).append("Waiting", new org.bson.BsonInt32(4));
        var upgraded = reload(StockMarket.CODEC.decode(old, new ExtraInfo()));
        test.expect(upgraded.pending() == 41 && upgraded.shipments() == 1 && upgraded.waiting() == 4,
            "retain the existing ticket and age from a single-order save");
        var craft = new org.bson.BsonDocument("Scope", new org.bson.BsonInt32(2))
            .append("Pending", new org.bson.BsonInt32(400)).append("Expected", new org.bson.BsonInt32(412));
        test.expect(reload(StockMarket.CODEC.decode(craft, new ExtraInfo())).pending() == 400,
            "a large production promise is never clipped to a single stack on reload");
    }

    private void firstRestock() {
        firstTopUp = take(23, 7, 1);
        var gauge = reload(station(19));
        test.expect(gauge.pending() == topUpSize() && gauge.shipments() == 1 && firstTopUp != null
            && Parcel.contents(firstTopUp).size() == Parcel.SLOTS
            && Parcel.contents(firstTopUp).stream().allMatch(copper(topUpSize() / Parcel.SLOTS)::equals),
            "the first restock fills all nine slots with the exact sample variant · " + gauge.pending());
    }

    private void restockDelay() {
        test.expect(station(19).shipments() == 1 && machine(23, 7).contents().isEmpty(),
            "no second automatic restock during the five-second interval");
    }

    private void secondRestock() {
        var gauge = reload(station(19));
        var box = take(23, 7, 1);
        test.expect(gauge.pending() == gauge.target() && gauge.shipments() == 2 && box != null
            && Parcel.contents(box).equals(List.of(copper(16))) && "Awaiting delivery".equals(act(19, 0, "Request")),
            "the second shipment fills only the remaining deficit with the first parcel still away · " + gauge.pending());
        if (box != null) supply(19, 7, box);
    }

    private void receiveLast() {
        var gauge = reload(station(19));
        test.expect(gauge.pending() == topUpSize() && gauge.shipments() == 1,
            "receive the later delivery first and keep the older ticket intact · " + gauge.pending());
        supply(19, 6, copper(3));
        supply(19, 6, new ItemStack(COPPER, 1));
        if (firstTopUp != null) supply(19, 7, firstTopUp);
    }

    private void checkLooseDelivery() {
        var gauge = reload(station(19));
        test.expect(gauge.pending() == topUpSize() - 3 && gauge.shipments() == 1,
            "three matching loose bars count once alongside the labelled shipment, the other variant does not");
        var store = port(19, 6);
        test.expect(copper(3).equals(store.extract(3, item -> item.equals(copper(item.getQuantity())), false))
            && new ItemStack(COPPER, 1).equals(store.extract(1, item -> item.equals(new ItemStack(COPPER, item.getQuantity())), false)),
            "consume those loose bars before the first parcel arrives");
    }

    private void receiveFirst() {
        var gauge = station(19);
        test.expect(gauge.pending() == 0 && gauge.shipments() == 0 && machine(23, 7).contents().isEmpty()
            && ItemVault.at(world, x + 19, y + 1, z + 6).contents().stream().mapToInt(ItemStack::getQuantity).sum() == gauge.target(),
            "both deliveries settle exactly once without a third order · " + gauge.pending());
        act(19, 0, "Higher");
        act(19, 0, "Request");
        test.expect(gauge.pending() == 1 && "Old orders may arrive".equals(act(19, 0, "Reset"))
            && gauge.pending() == 0 && gauge.enabled(), "clear a promise directly with the gauge still running");
        act(19, 0, "Enable");
    }

    private void partial() {
        var gauge = reload(station(3));
        var unpacker = machine(3, 7);
        var saved = Freight.CODEC.encode(unpacker, new ExtraInfo());
        var restored = Freight.CODEC.decode(saved, new ExtraInfo());
        test.expect(saved.equals(Freight.CODEC.encode(restored, new ExtraInfo())) && restored.contents().equals(List.of(copper(3)))
            && gauge.pending() == 3 && gauge.receipt().contains("3 due") && copper(maximum).equals(port(3, 6).extract(999, s -> true, true)),
            "a partly filled store confirms only the two items it actually accepted");
        test.expect(copper(maximum - 3).equals(take(3, 6, maximum - 3)), "leave three units and reopen room for the remainder");
        put(2, 5, "air");
    }

    private void pulse() {
        var gauge = station(3);
        test.expect(gauge.current() == 6 && gauge.pending() == 0 && gauge.receipt().startsWith("Delivered")
            && machine(3, 7).contents().isEmpty() && "Loaded".equals(Blocks.state(world, x + 3, y + 1, z + 5))
            && SignalReadings.read(world, x + 3, y + 1, z + 5, SignalReadings.Kind.ITEMS).level() == 15
            && Inspector.inspect(world, x + 3, y + 1, z + 5).stream().anyMatch(line -> line.contains("Target 6")),
            "the resumed unpacker satisfies the target and updates the Probe and comparator");
        act(3, 0, "Mode");
        test.expect("Pulse".equals(gauge.mode()) && copper(2).equals(take(3, 6, 2)), "consume stock before a fresh pulse");
        put(2, 5, SIGNAL);
    }

    private void single() {
        var gauge = reload(station(3));
        test.expect(gauge.powered() && gauge.pending() == 2 && machine(3, 9).contents().size() == 1
            && SignalReadings.read(world, x + 3, y + 1, z + 5, SignalReadings.Kind.ACTIVITY).level() == 15,
            "a rising edge dispatches one top-up while the line is powered");
    }

    private void delivered() {
        test.expect(station(3).current() == 6 && station(3).pending() == 0 && copper(2).equals(take(3, 6, 2)),
            "the pulse restores exactly two bars before a second consumption");
    }

    private void manual() {
        var gauge = station(3);
        test.expect(gauge.powered() && gauge.current() == 4 && gauge.pending() == 0 && machine(3, 9).contents().isEmpty(),
            "a long signal never repeats the order");
        put(2, 5, "air");
        act(3, 0, "Request");
        test.expect(gauge.pending() == 2, "manually request one more shipment");
        act(3, 0, "Enable");
        act(3, 0, "Reset");
        act(3, 0, "Mode");
        test.expect(gauge.pending() == 0 && !gauge.enabled() && "Manual".equals(gauge.mode()),
            "reset releases a missed delivery record");
    }

    private void replacement() {
        test.expect("Tracking cleared".equals(station(3).receipt()) && machine(3, 9).contents().isEmpty(),
            "the cleared parcel is off the press and still in transit");
        act(3, 0, "Request");
        test.expect(station(3).pending() == 2 && machine(3, 9).contents().size() == 1,
            "a manual replacement draws two more bars and has its own receipt");
    }

    private void lateArrival() {
        test.expect(copper(6).equals(port(3, 6).extract(64, stack -> true, true)) && station(3).pending() == 2,
            "a late arrival cannot acknowledge a replacement with the same product, quantity and address");
    }

    private void reset() {
        test.expect(station(3).pending() == 0 && station(3).receipt().startsWith("Delivered")
            && copper(8).equals(take(3, 6, 64)) && copper(1).equals(take(3, 10, 64))
            && new ItemStack(COPPER, 4).equals(take(3, 10, 64)) && take(3, 10, 64) == null,
            "both real shipments arrived, only the newer one confirmed the order and all other variants remain");
    }
}
