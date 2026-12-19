package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.OrderLabel;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.ui.AttributePage;
import com.hytaleinfinite.kinetic.ui.AddressPage;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.handling.HandlingFilter.Trait.*;

/** Two staggered suppliers, an owner and a guest, and four independent chute runs. */
final class LogisticsCompletionTests {
    private static final String ROCK = "Rock_Stone";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String LOCK = "Signals_Constant";
    private static final String PLAIN = "Kinetic_Chute";
    private static final String SMART = "Kinetic_Smart_Chute";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String FAN = "Kinetic_Fan";
    private static final String COPPER = "Ingredient_Bar_Copper";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final UUID OWNER = new UUID(15, 11);
    private static final UUID BUYER = new UUID(15, 12);
    private static final int RUN = 19;
    private static final int MAIL = 8;
    private static final int NETWORK = 9;

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Vector3i> cells = new ArrayList<>();
    private UUID order;
    private ItemStack sheet;
    private ItemPort retained;

    LogisticsCompletionTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(6, this::build);
        test.step(14, this::configure);
        test.step(24, this::shortage);
        test.step(28, this::sent);
        test.step(33, this::shop);
        test.step(40, this::loadChutes);
        test.step(74, this::release);
        test.step(170, this::partial);
        test.step(234, this::sorted);
        test.step(343, this::unblock);
        test.step(381, this::arrived);
        test.step(391, this::remove);
        test.step(399, this::sweep);
        return 400;
    }

    private void place(int i, int h, int k, String id, Direction face) {
        cells.add(new Vector3i(x + i, y + h, z + k));
        test.place(x + i, y + h, z + k, id, face);
    }

    private void station(int i, int k, String id) {
        place(i, 0, k, ROCK, UP);
        cells.add(new Vector3i(x + i, y + 1, z + k));
        test.expect(Blocks.place(world, x + i, y + 1, z + k, id, RotationTuple.NONE), "install " + id);
    }

    private void lane(int i, int h, String id) { place(i, h, RUN, id, UP); }

    private ItemContainer chest(int i, int h, int k) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + i, y + h, z + k).getItemContainer();
    }

    private static void block(ItemContainer container) {
        for (short i = 0; i < container.getCapacity(); i++) container.setItemStackForSlot(i, new ItemStack(ROCK, 1));
    }

    private ItemPort port(int i, int h, int k) { return ItemLookup.find(world, x + i, y + h, z + k, null); }
    private Chute chute(int i, int h) { return Chutes.at(world, x + i, y + h, z + RUN); }
    private Freight freight(int i, int k) { return Freight.at(world, x + i, y + 1, z + k); }
    private static ItemStack copper(int n) { return new ItemStack(COPPER, n).withMetadata("Mill", Codec.INTEGER, 11); }
    private static ItemStack iron(int n) { return new ItemStack(IRON, n); }
    private static ItemStack tool() { return new ItemStack("Tool_Hatchet_Iron", 1).withMaxDurability(60).withDurability(13); }
    private static ItemStack paper() { return new ItemStack(ShoppingListUse.ITEM, 1); }
    private static ItemStack reload(ItemStack stack) {
        return ItemStack.CODEC.decode(ItemStack.CODEC.encode(stack, new ExtraInfo()), new ExtraInfo());
    }

    private void build() {
        for (int i : new int[]{3, 7}) {
            station(i, 8, CHEST);
            station(i, 7, "Kinetic_Packager");
            place(i, 2, 7, "Kinetic_Stock_Link", UP);
            station(i, 6, "Kinetic_Delivery_Port");
        }
        station(8, 6, LOCK);
        station(5, 10, "Kinetic_Stock_Requester");
        station(16, 6, "Kinetic_Postbox");
        station(16, 5, "Kinetic_Repackager");
        station(16, 4, CHEST);
        station(21, 7, "Kinetic_Sale_Table");
        station(21, 8, CHEST);

        for (int i : new int[]{3, 4, 9, 11, 14, 15, 21, 22}) lane(i, 0, ROCK);
        lane(3, 1, CHEST);
        lane(3, 2, SMART);
        lane(3, 3, PLAIN);
        lane(3, 4, CHEST);
        lane(4, 3, LOCK);
        for (int i : new int[]{11, 14, 22}) {
            lane(i, 1, ROCK);
            lane(i, 2, ROCK);
            lane(i, 3, CHEST);
        }
        lane(9, 1, CHEST);
        lane(9, 2, PLAIN);
        lane(10, 3, SMART);
        lane(21, 3, PLAIN);
        for (int i : new int[]{10, 21}) {
            place(i, 5, RUN, MOTOR, DOWN);
            place(i, 4, RUN, FAN, DOWN);
        }
        lane(15, 1, MOTOR);
        lane(15, 2, FAN);
        lane(15, 3, PLAIN);
        lane(15, 4, PLAIN);
        lane(15, 5, CHEST);
    }

    private void configure() {
        for (int i : new int[]{3, 7}) {
            var link = Freight.at(world, x + i, y + 2, z + 7);
            test.expect(link.pair(OWNER), "connect the supplier to numbered stock");
            link.cycleNetwork(NETWORK - 1);
        }
        var requester = freight(5, 10);
        test.expect(requester.pair(OWNER), "connect the requester to numbered stock");
        requester.cycleNetwork(NETWORK - 1);
        requester.address(MAIL);
        freight(16, 6).address(MAIL);
        freight(16, 5).address(10);
        block(chest(16, 1, 4));
        var list = List.of(copper(7), iron(3), tool());
        sheet = reload(ShoppingListUse.write(paper(), list));
        test.expect(ShoppingListUse.read(sheet).equals(list) && !requester.order(paper()) && requester.order(sheet)
            && requester.orderLines().equals(list), "a written list becomes a reusable three-line requester template");
        chest(3, 1, 8).addItemStack(copper(3));
        chest(7, 1, 8).addItemStack(copper(4));
        chest(7, 1, 8).addItemStack(iron(3));
        test.expect(FreightSystem.trigger(world, x + 5, y + 1, z + 10), "order a list with a missing tool");
        test.expect(Chutes.aim(world, x + 10, y + 3, z + RUN, WEST), "connect a reverse incline for suction");
        for (int i : new int[]{10, 21}) {
            test.expect(KineticSource.set(world, x + i, y + 5, z + RUN, -128), "power a drawing fan above a chute");
        }
        test.expect(KineticSource.set(world, x + 15, y + 1, z + RUN, 128), "power the lifting fan below a chute");
    }

    private void shortage() {
        test.expect(freight(5, 10).status().startsWith("Short 1 ") && freight(3, 7).contents().isEmpty()
            && freight(7, 7).contents().isEmpty()
            && copper(3).equals(port(3, 1, 8).extract(64, s -> true, true))
            && Containers.stacks(chest(7, 1, 8)).equals(List.of(copper(4), iron(3))),
            "a missing final line leaves the goods at both suppliers");
        chest(7, 1, 8).addItemStack(tool());
        test.expect(FreightSystem.trigger(world, x + 5, y + 1, z + 10), "submit the complete list");
    }

    private void sent() {
        var a = freight(3, 7).contents();
        var b = freight(7, 7).contents();
        if (!test.expect(a.size() == 1 && b.size() == 1, "two suppliers seal two real parcels")) return;
        var first = OrderLabel.read(reload(a.getFirst()));
        var second = OrderLabel.read(reload(b.getFirst()));
        if (test.expect(first != null && second != null && first.id().equals(second.id())
            && first.total() == 2 && second.total() == 2 && first.part() != second.part()
            && Parcel.address(a.getFirst()) == MAIL && Parcel.address(b.getFirst()) == MAIL,
            "both saved address labels agree on the order and identify different parts")) order = first.id();
    }

    private void partial() {
        Freight station = freight(16, 5);
        var saved = Freight.CODEC.decode(Freight.CODEC.encode(station, new ExtraInfo()), new ExtraInfo());
        if (!test.expect(station.waiting() == 1 && saved.waiting() == 1 && saved.contents().equals(station.contents())
            && station.clone().contents().equals(saved.contents()) && freight(7, 6).powered()
            && freight(7, 7).contents().size() == 1, "one delivered part survives a save while the second port is paused")) return;
        ItemStack first = station.contents().getFirst();
        ItemStack other = freight(7, 7).contents().getFirst();
        var receiver = port(16, 1, 5);
        var wrong = other.withMetadata("KineticDestination", Codec.INTEGER, MAIL + 1);
        test.expect(receiver.insert(first, true) == 0 && receiver.insert(wrong, true) == 0 && receiver.insert(other, true) == 1
            && station.waiting() == 1 && receiver.extract(1, s -> true, false) == null
            && Inspector.inspect(world, x + 16, y + 1, z + 5).stream().anyMatch(line -> line.contains("1 / 2")),
            "reject duplicate part numbers and changed destinations without consuming the missing part");
        test.place(x + 8, y + 1, z + 6, "air", UP);
    }

    private void unblock() {
        var station = freight(16, 5);
        test.expect(station.waiting() == 0 && station.contents().size() == 1 && "Output blocked".equals(station.status()),
            "a full outlet holds one complete redirected package");
        chest(16, 1, 4).clear();
    }

    private void arrived() {
        ItemPort out = port(16, 1, 4);
        ItemStack box = out.extract(1, Parcel::box, false);
        var label = OrderLabel.read(box);
        test.expect(label != null && label.id().equals(order) && label.total() == 1 && Parcel.address(box) == 10
            && Parcel.contents(box).equals(ShoppingListUse.read(sheet)) && out.extract(1, s -> true, false) == null
            && freight(16, 5).contents().isEmpty() && freight(16, 6).contents().isEmpty(),
            "the two deliveries become one retrievable package with the original quantities, marks and wear");
    }

    private String act(ItemContainer bar, int slot, UUID player, String button, int quote) {
        return StockMarket.at(world, x + 21, y + 1, z + 7)
            .act(world, x + 21, y + 1, z + 7, bar, (short) slot, player, button, quote);
    }

    private void shop() {
        var shop = StockMarket.at(world, x + 21, y + 1, z + 7);
        var seller = new SimpleItemContainer((short) 3);
        seller.setItemStackForSlot((short) 0, sheet);
        seller.setItemStackForSlot((short) 1, iron(4));
        var customer = new SimpleItemContainer((short) 3);
        customer.setItemStackForSlot((short) 0, paper());
        customer.setItemStackForSlot((short) 1, iron(6));
        act(seller, 0, OWNER, "Read", 0);
        act(seller, 1, OWNER, "Price", 0);
        act(seller, 1, OWNER, "Enable", 0);
        act(customer, 0, BUYER, "Copy", shop.quote());
        var receipt = reload(customer.getItemStack((short) 0));
        var saved = StockMarket.CODEC.decode(StockMarket.CODEC.encode(shop, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.bundle() && saved.enabled() && saved.list().equals(ShoppingListUse.read(receipt))
            && iron(4).equals(ShoppingListUse.cost(receipt)) && saved.price().equals(iron(4)),
            "a guest can save the whole bundle and its quoted total price");
        var stock = chest(21, 1, 8);
        stock.setItemStackForSlot((short) 0, copper(2));
        stock.setItemStackForSlot((short) 1, copper(5));
        stock.setItemStackForSlot((short) 2, iron(3));
        stock.setItemStackForSlot((short) 3, new ItemStack(COPPER, 7));
        var before = Containers.stacks(stock);
        test.expect(act(customer, 0, BUYER, "Buy", shop.quote()).startsWith("Short 1 ")
            && before.equals(Containers.stacks(stock)) && shop.contents().isEmpty(),
            "show the exact tool shortage before moving change or taking the split copper stock");
        stock.setItemStackForSlot((short) 4, tool());
        int old = shop.quote();
        seller.setItemStackForSlot((short) 1, iron(3));
        act(seller, 1, OWNER, "Price", 0);
        act(seller, 1, OWNER, "Enable", 0);
        test.expect(act(customer, 1, BUYER, "Buy", old).startsWith("Offer changed")
            && act(customer, 0, BUYER, "Buy", shop.quote()).startsWith("Price changed")
            && customer.getItemStack((short) 1).equals(iron(6)) && shop.sales() == 0,
            "reject both a stale click and an old written quote");
        act(customer, 0, BUYER, "Copy", shop.quote());
        customer.setItemStackForSlot((short) 1, iron(2));
        test.expect(act(customer, 0, BUYER, "Buy", shop.quote()).startsWith("Need 3 ")
            && shop.sales() == 0 && Containers.stacks(stock).size() == 5, "short payment leaves all five slots intact");
        customer.setItemStackForSlot((short) 1, iron(6));
        act(customer, 0, BUYER, "Buy", shop.quote());
        ItemStack purchase = customer.getItemStack((short) 1);
        test.expect(ShoppingListUse.read(sheet).equals(Parcel.contents(purchase))
            && customer.getItemStack((short) 2).equals(iron(3)) && shop.contents().equals(List.of(iron(3)))
            && Containers.stacks(stock).equals(List.of(new ItemStack(COPPER, 7))),
            "checkout seals only the matching paid goods, leaves a different variant and returns exact change");
        act(customer, 0, BUYER, "Buy", shop.quote());
        act(customer, 0, BUYER, "Collect", shop.quote());
        act(seller, 2, OWNER, "Collect", shop.quote());
        test.expect(shop.sales() == 1 && shop.contents().isEmpty() && seller.getItemStack((short) 2).equals(iron(3))
            && purchase.equals(customer.getItemStack((short) 1)) && customer.getItemStack((short) 2).equals(iron(3)),
            "a second checkout cannot reuse the goods or collect a second payment");
    }

    private void loadChutes() {
        new AttributeTests(test).check();
        var card = new ItemStack(Handling.ATTRIBUTE, 1);
        var rule = HandlingFilter.read(card).toggleAll().cycle(PLACEABLE).cycle(PLACEABLE);
        var written = reload(RoutingTools.write(card, rule));
        var loaded = HandlingFilter.read(written);
        var rock = new ItemStack(ROCK, 2);
        test.expect(loaded.count() == 2 && loaded.all() && loaded.inverted(PLACEABLE)
            && loaded.accepts(copper(3)) && !loaded.accepts(rock) && !loaded.accepts(tool())
            && loaded.change(true).accepts(rock) && !loaded.change(true).accepts(copper(1)),
            "allow stackable non-blocks and invert the entire saved rule");
        var worn = loaded.resetProperties().cycle(DAMAGED);
        test.expect(worn.accepts(tool()) && !worn.accepts(tool().withDurability(60))
            && !worn.resetProperties().cycle(QUALITY).ready()
            && worn.resetProperties().cycle(QUALITY).sample(tool()).accepts(tool()),
            "test current wear and a sampled quality without taking either item");
        for (var smart : List.of(chute(3, 2), chute(10, 3))) {
            smart.sample(written);
            smart.toggleExact();
            smart.amount(smart == chute(3, 2) ? 4 : 23);
            var saved = Chute.CODEC.decode(Chute.CODEC.encode(smart, new ExtraInfo()), new ExtraInfo());
            test.expect(saved.filter() != null && saved.filter().accepts(copper(1)) && !saved.filter().accepts(rock)
                && saved.contents().isEmpty(), "save an installed filter without turning samples into cargo");
        }
        retained = ItemLookup.find(world, x + 3, y + 3, z + RUN, NORTH);
        var gravity = chest(3, 4, RUN);
        gravity.setItemStackForSlot((short) 0, rock);
        gravity.setItemStackForSlot((short) 1, copper(2));
        gravity.setItemStackForSlot((short) 2, new ItemStack(COPPER, 3));
        gravity.setItemStackForSlot((short) 3, copper(3));
        var lift = chest(9, 1, RUN);
        lift.addItemStack(rock);
        lift.addItemStack(copper(24));
        block(chest(11, 3, RUN));
        chest(14, 3, RUN).addItemStack(copper(35));
        DroppedItems.drop(world, x + 21.5, y + 1.2, z + RUN + .5, copper(5));
    }

    private void release() {
        test.expect(!chute(3, 3).powered() && retained.canInsert() && retained.canExtract()
            && Containers.stacks(chest(3, 4, RUN)).size() == 3,
            "ordinary chute ports keep moving cargo past a live signal");
        test.expect(chute(9, 2).rising() && chute(10, 3).rising() && chute(15, 4).rising()
            && chute(9, 2).isEmpty() && chute(10, 3).isEmpty()
            && Containers.stacks(chest(9, 1, RUN)).contains(copper(24)),
            "a pulling fan reverses an incline but a full side outlet prevents any withdrawal");
        test.place(x + 4, y + 3, z + RUN, "air", UP);
        chest(11, 3, RUN).clear();
    }

    private void sorted() {
        var source = Containers.stacks(chest(3, 4, RUN));
        test.expect(retained.canInsert() && source.size() == 3 && source.contains(copper(1))
            && source.contains(new ItemStack(COPPER, 3)) && source.contains(new ItemStack(ROCK, 2))
            && Containers.stacks(chest(3, 1, RUN)).equals(List.of(copper(4))),
            "collect an exact four over two slots while keeping incompatible grades and blocked items upstairs");
        test.expect(Containers.stacks(chest(9, 1, RUN)).equals(List.of(new ItemStack(ROCK, 2), copper(1)))
            && Containers.stacks(chest(11, 3, RUN)).equals(List.of(copper(23)))
            && chute(9, 2).isEmpty() && chute(10, 3).isEmpty(),
            "sixteen plus seven travel up the reverse bend and leave the smart chute as one exact batch");
        test.expect(Containers.stacks(chest(14, 3, RUN)).isEmpty()
            && Containers.stacks(chest(15, 5, RUN)).equals(List.of(copper(35)))
            && chute(15, 3).isEmpty() && chute(15, 4).isEmpty(),
            "a bottom fan lifts two full chute loads and a remainder from side storage");
        test.expect(Containers.stacks(chest(22, 3, RUN)).equals(List.of(copper(5)))
            && DroppedItems.within(world, new Vector3d(x + 21, y, z + RUN),
                new Vector3d(x + 22, y + 3, z + RUN + 1)).isEmpty(),
            "suction collects the real loose stack below an open mouth once");
    }

    private void remove() {
        for (var at : cells.reversed()) {
            var chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, at.x, at.y, at.z);
            if (chest != null) chest.getItemContainer().clear();
            Blocks.place(world, at.x, at.y, at.z, "air", UP);
        }
        test.expect(!retained.canInsert(), "removed chute ports cannot accept a late load");
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 1, z), new Vector3d(x + 27, y + 10, z + 27),
            ContainerPort.of(new SimpleItemContainer((short) 64)));
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var hotbar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var bar = hotbar.getInventory();
        var saved = new SimpleItemContainer(bar.getCapacity());
        Containers.copy(bar, saved);
        byte active = hotbar.getActiveSlot();
        bar.clear();
        hotbar.setActiveSlot((byte) 0, ref, ref.getStore());
        bar.setItemStackForSlot((short) 0, new ItemStack(Handling.ATTRIBUTE, 1));
        bar.setItemStackForSlot((short) 1, copper(7));
        bar.setItemStackForSlot((short) 2, new ItemStack(ROCK, 4));
        test.expect(AttributePage.open(visitor.ref(), world, null), "open the card editor in the active hand");
        test.later(4, () -> {
            test.expect("Require".equals(visitor.text("State0")) && "1 / 6".equals(visitor.text("Page")),
                "the editor opens on the stackable rule and a real sample");
            visitor.click("Sample");
            visitor.click("Logic");
            visitor.click("Rule1");
            visitor.click("Rule1");
        });
        test.later(10, () -> {
            var rule = HandlingFilter.read(bar.getItemStack((short) 0));
            test.expect(rule.all() && rule.inverted(PLACEABLE) && rule.samples().equals(List.of(COPPER))
                && visitor.text("Status").contains("Passes") && "Exclude".equals(visitor.text("State1")),
                "the preview tests a combined rule edited through the actual page");
            visitor.click("Later");
            visitor.click("Next");
        });
        test.later(15, () -> {
            test.expect(visitor.text("Status").contains("Blocked") && "2 / 6".equals(visitor.text("Page"))
                && copper(7).equals(bar.getItemStack((short) 1)), "changing the preview never transfers the sample");
            visitor.click("Previous");
            visitor.click("Previous");
            visitor.click("Rule1");
        });
        test.later(18, () -> {
            var card = HandlingFilter.read(bar.getItemStack((short) 0));
            test.expect("6 / 6".equals(visitor.text("Page")) && !card.tags().isEmpty() && card.tags().getFirst().equals(card.tagChoice())
                    && "Require".equals(visitor.text("State1")), "the real card page offers the saved sample's first exact tag · "
                    + visitor.text("Page") + " · " + card.tags() + " · " + card.tagChoice() + " · " + visitor.text("State1"));
            bar.setItemStackForSlot((short) 0, iron(3));
            visitor.click("Policy");
        });
        test.later(20, () -> {
            test.expect(!visitor.hasPage() && iron(3).equals(bar.getItemStack((short) 0)),
                "switching cards invalidates the editor and a late click cannot rewrite the slot");
            if (visitor.hasPage()) visitor.click(BlockScreen.CLOSE);
            bar.setItemStackForSlot((short) 0, new ItemStack(Parcel.TAG, 1));
            bar.setItemStackForSlot((short) 1, ClipboardBook.write(new ItemStack(WorkshopKit.CLIPBOARD), false,
                List.of(new ClipboardBook.Line("# Workshop 5", false), new ClipboardBook.Line("Dock 5", false),
                    new ClipboardBook.Line("#workshop 5", true), new ClipboardBook.Line("#Bad/name", false))));
            bar.setItemStackForSlot((short) 2, Parcel.tune(new ItemStack(Parcel.TAG), "Upper Yard"));
            test.expect(AddressPage.open(visitor.ref(), world, null), "open the address editor on a reusable tag");
        });
        test.later(24, () -> visitor.type("Entry", "   Foundry 2  "));
        test.later(28, () -> {
            test.expect("1".equals(visitor.text("Current")), "typing a destination only changes the draft");
            visitor.click("Save");
        });
        test.later(32, () -> {
            var tag = bar.getItemStack((short) 0);
            test.expect("Foundry 2".equals(visitor.text("Current")) && "Foundry 2".equals(Parcel.destination(tag))
                && Parcel.address(tag) == 0, "the editor trims and saves a named tag without selecting a train line");
            visitor.type("Entry", "West\nFake");
        });
        test.later(36, () -> visitor.click("Save"));
        test.later(40, () -> {
            test.expect("Foundry 2".equals(Parcel.destination(bar.getItemStack((short) 0))),
                "malformed input leaves the existing address untouched");
            visitor.click("Blank");
        });
        test.later(44, () -> {
            test.expect(Parcel.BLANK.equals(visitor.text("Current"))
                && Parcel.BLANK.equals(Parcel.destination(bar.getItemStack((short) 0))),
                "the Blank button gives the same tag an explicit unaddressed destination");
            visitor.type("Entry", "");
        });
        test.later(48, () -> {
            test.expect("Use Workshop 5  ·  1 / 2".equals(visitor.text("SuggestText")),
                "only valid # lines and other tags appear once each in inventory order");
            visitor.click("Back");
        });
        test.later(52, () -> {
            test.expect("Use Upper Yard  ·  2 / 2".equals(visitor.text("SuggestText")),
                "cycling suggestions wraps without overwriting the tag");
            visitor.type("Entry", "SHOP");
        });
        test.later(56, () -> {
            test.expect("Use Workshop 5  ·  1 / 1".equals(visitor.text("SuggestText"))
                && Parcel.BLANK.equals(visitor.text("Current")), "typing narrows addresses and preserves the current tag");
            visitor.click("Suggest");
        });
        test.later(60, () -> {
            test.expect("Workshop 5".equals(Parcel.destination(bar.getItemStack((short) 0)))
                && "Upper Yard".equals(Parcel.destination(bar.getItemStack((short) 2))),
                "the chosen suggestion writes only the edited tag");
            visitor.dismiss();
        });
        test.later(63, () -> {
            bar.clear();
            Containers.copy(saved, bar);
            hotbar.setActiveSlot(active, ref, ref.getStore());
            then.run();
        });
    }
}
