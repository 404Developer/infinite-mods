package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.blueprint.RecipeBoard;
import com.hytaleinfinite.kinetic.freight.CraftOrder;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.OrderLabel;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.tutorial.FieldGuide;
import com.hytaleinfinite.kinetic.ui.FreightScreen;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.FittingProviders;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.Packed;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StorePage;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Two joined Adventure readers. A real guide writes a real list, and a real Stock Link has only one bill to sell. */
final class StowageRecipeTests {
    private static final long STOCK = pack(2055, 210, 2056), PRESS = offset(STOCK, NORTH), LINK = offset(PRESS, UP),
        DRAWER = offset(STOCK, -3, 0, 0), SAFE = offset(STOCK, 3, 0, 0), BOARD = offset(STOCK, 0, 0, 3);
    private static final String ADVANCED = "Stowage_Advanced_Deposit", GOLD = "Ingredient_Bar_Gold",
        CRYSTAL = "Ingredient_Crystal_Blue", SELECTOR = "Stowage_Tool_Selector";
    private static final ItemStack ORE = new ItemStack("Ore_Copper", 7).withMetadata("Origin", Codec.STRING, "Expedition");
    private static final int START = 110, GAP = 4;
    private final World world;
    private final PretendPlayer a, b;
    private final BiConsumer<Boolean,String> check;
    private final Consumer<String> log;
    private final StowageRecipeBook book;
    private ItemContainer bar, other;
    private ItemStack loaded, taped, configured, sheet;
    private String language;

    StowageRecipeTests(World world, PretendPlayer a, PretendPlayer b, BiConsumer<Boolean,String> check, Consumer<String> log) {
        this.world = world;
        this.a = a;
        this.b = b;
        this.check = check;
        this.log = log;
        book = new StowageRecipeBook(check);
    }

    private void test(boolean ok, String detail) { check.accept(ok, "Guide orders / " + detail); }
    private ItemPort port(long pos) { return ItemLookup.find(world, x(pos), y(pos), z(pos), SOUTH); }
    private Freight freight(long pos) { return Freight.at(world, x(pos), y(pos), z(pos)); }
    private void place(long pos, String item) {
        test(Blocks.place(world, x(pos), y(pos) - 1, z(pos), "Rock_Stone", UP)
            && Blocks.place(world, x(pos), y(pos), z(pos), item, UP), "Place " + item);
    }

    private static ItemContainer bag(PretendPlayer who) {
        var ref = who.ref().getReference();
        return InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
    }

    private static ItemContainer active(PretendPlayer who, int slot) {
        var ref = who.ref().getReference();
        var belt = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        belt.setActiveSlot((byte) slot, ref, ref.getStore());
        return belt.getInventory();
    }

    private void open(PretendPlayer who, long pos) {
        var page = StorePage.open(who.ref(), BlockModule.getBlockEntity(world, x(pos), y(pos), z(pos)));
        test(page != null, "Open physical store " + pos);
        who.open(page);
    }

    private static final long MIX = offset(STOCK, 7, 0, 0), STAMP = offset(MIX, 4, 0, 0),
        MATERIALS = offset(MIX, 0, 0, 3);
    private static final String BALE = "Stowage_Fibre_Bale", FELT = "Stowage_Pressed_Felt";
    private static final ItemStack OWNED = new ItemStack(BALE).withMetadata("Origin", Codec.STRING, "East");
    private boolean stirring, pressing;

    private void rigs() {
        place(MATERIALS, "Stowage_Field_Barrel");
        for (long pos : List.of(MIX, STAMP)) {
            place(pos, "Kinetic_Basin");
            test(Blocks.place(world, x(pos), y(pos) + 2, z(pos), pos == MIX ? "Kinetic_Mixer" : "Kinetic_Press", UP)
                && Blocks.place(world, x(pos) + (pos == MIX ? 0 : 1), y(pos) + (pos == MIX ? 3 : 2), z(pos),
                    "Kinetic_Creative_Motor", pos == MIX ? DOWN : WEST), "Build powered rig");
        }
    }

    private void feed(long target, ItemStack line) {
        var source = port(MATERIALS);
        test(source.insert(line, false) == line.getQuantity(), "Stage " + line);
        var goods = source.extract(line.getQuantity(), line::isStackableWith, false);
        test(line.equals(goods) && port(target).insert(goods, false) == line.getQuantity(), "Pay exact basin input " + line);
    }

    private List<ItemStack> bowl(long pos) { return Basins.at(world, x(pos), y(pos), z(pos)).contents(); }

    private void runMachines(int step) {
        var network = KineticNetworks.of(world);
        if (step == 0) {
            KineticSource.set(world, x(MIX), y(MIX) + 3, z(MIX), 128);
            KineticSource.set(world, x(STAMP) + 1, y(STAMP) + 2, z(STAMP), 128);
            test(Basins.configure(world, x(MIX), y(MIX), z(MIX), DOWN, new ItemStack(StoreKind.ECHO))
                && Basins.configure(world, x(STAMP), y(STAMP), z(STAMP), DOWN, new ItemStack(FELT)), "Select basin outputs");
            book.order(Packed.STRONG).unit().forEach(s -> feed(MIX, s));
            feed(STAMP, OWNED);
            feed(STAMP, new ItemStack(BALE, 3));
        }
        if (step == 170) {
            for (long pos : List.of(MIX, STAMP))
                test(Math.abs(network.speed(x(pos), y(pos) + 2, z(pos))) == 128, "128 RPM on " + pos);
            test(bowl(MIX).equals(book.order(Packed.STRONG).unit()) && bowl(STAMP).equals(List.of(OWNED, new ItemStack(BALE, 3))),
                "Wrong output filter and one paid bale prevent both batches");
            test(Basins.filter(world, x(MIX), y(MIX), z(MIX), new ItemStack(Packed.STRONG)), "Select tape");
            feed(STAMP, new ItemStack(BALE));
        }
        if (step > 170 && step <= 520) {
            stirring |= network.dip(x(MIX), y(MIX) + 2, z(MIX)) == KineticNetworks.Dip.DOWN;
            pressing |= network.stroke(x(STAMP), y(STAMP) + 2, z(STAMP)) >= 0;
        }
        if (step == 520) {
            test(stirring && pressing, "Both machines cycled at speed / " + stirring + " " + pressing);
            balances();
        }
    }

    private void balances() {
        test(bowl(MIX).equals(List.of(new ItemStack(Packed.STRONG, 4))) && bowl(STAMP).equals(List.of(OWNED, new ItemStack(FELT)))
            && Cabinet.at(world, MATERIALS).contents().isEmpty(), "Four seals, one felt, one reserved bale / "
            + bowl(MIX) + " and " + bowl(STAMP));
    }

    private void build() {
        rigs();
        for (var who : List.of(a, b)) {
            var ref = who.ref().getReference();
            Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
            bag(who).clear();
            who.stand(x(STOCK) + .5, y(STOCK), z(STOCK) + 1.5);
        }
        bar = active(a, 0);
        other = active(b, 0);
        language = b.ref().getLanguage();
        place(STOCK, "Stowage_Iron_Barrel");
        place(DRAWER, Cabinet.DRAWER);
        place(SAFE, "Furniture_Crude_Chest_Small");
        place(BOARD, "Kinetic_Blueprint_Printer");
        place(PRESS, "Kinetic_Packager");
        test(Blocks.place(world, x(LINK), y(LINK), z(LINK), "Kinetic_Stock_Link", UP), "Ledger");
        test(port(DRAWER).insert(ORE, false) == 7, "Fill the drawer before packing");
        other.setItemStackForSlot((short) 0, new ItemStack(Packed.TAPE), false);
        var blank = new ItemStack(Pack.IRON);
        var pack = Pack.read(blank);
        test(pack.fit(new ItemStack(Pack.DEPOSIT)) && pack.fit(new ItemStack(Pack.RESTOCK))
            && pack.target(ORE, 11), "Fit and set a target");
        pack.items().setItemStackForSlot((short) 0, ORE, false);
        bar.setItemStackForSlot((short) 2, pack.write(blank), false);
    }

    private ItemStack find(PretendPlayer who, String id) {
        return Containers.stacks(bag(who)).stream().filter(s -> id.equals(s.getItemId())).findFirst().orElseThrow(
            () -> new AssertionError("Missing " + id + " / " + who.text("Notice") + " " + Containers.stacks(bag(who))));
    }

    private void startGuide() {
        taped = find(b, Cabinet.DRAWER);
        configured = find(a, Pack.DEPOSIT);
        loaded = find(a, Pack.IRON);
        test(Packed.read(taped) != null && Packed.read(taped).contents().equals(List.of(ORE))
            && !configured.equals(new ItemStack(Pack.DEPOSIT)) && Pack.read(loaded).fitted(Pack.RESTOCK)
            && Pack.read(loaded).total(ORE) == 7, "Paid pack, fitting and sealed drawer");
        test(port(STOCK).insert(loaded, false) == 0 && port(STOCK).insert(taped, false) == 0,
            "Keep the two loaded inventories out of ingredient stock");
        bar.setItemStackForSlot((short) 8, new ItemStack(StowageRecipeBook.WOOD), false);
        book.index(a, bar);
        book.occupied(ADVANCED, configured);
        book.occupied(StoreKind.ECHO, taped);
        for (var belt : List.of(bar, other)) {
            test(ItemStack.isEmpty(belt.getItemStack((short) 0)) && ItemStack.isEmpty(belt.getItemStack((short) 1)),
                "Free guide and list slots");
            belt.setItemStackForSlot((short) 0, new ItemStack(FieldGuide.ITEM), false);
            belt.setItemStackForSlot((short) 1, new ItemStack(ShoppingListUse.ITEM), false);
        }
        b.ref().setLanguage("fr-FR");
        test(FieldGuide.recipes(world, a.ref()) && FieldGuide.recipes(world, b.ref()), "Independent recipe pages");
    }

    private void setup(int tick) {
        switch (tick) {
            case 0 -> build();
            case 5 -> {
                a.open(StorePage.carried(world, a.ref()));
                open(b, DRAWER);
            }
            case 10 -> { a.click("Rig"); b.click("Controls"); }
            case 15 -> { a.click("Cargo", 0, false); b.click("PackStore"); }
            case 20 -> { a.click("RigExit"); b.dismiss(); }
            case 25 -> a.click("Sockets", 0, false);
            case 30 -> a.dismiss();
            case 36 -> startGuide();
            case 42 -> { a.click("Unfocus"); b.click("Unfocus"); }
            case 48 -> { a.click("ProcessNext"); b.click("ProcessNext"); }
            case 54 -> { a.click("MatchMode"); b.click("MatchMode"); }
            case 60 -> { a.type("RecipeSearch", "@Stowage"); b.type("RecipeSearch", "@Stowage #TOOLS Advanced Deposit"); }
            case 66 -> {
                test(b.slots("Made").equals(List.of("1 " + ADVANCED)) && b.text("RecipePage").endsWith("1 recipes"),
                    "French reader selects by source and category / " + b.text("RecipeTitle") + " " + b.text("RecipePage"));
                b.click("Take0Trace");
            }
            case 72 -> {
                test(b.slots("Made").equals(List.of("1 " + Pack.DEPOSIT)) && b.text("MatchLabel").equals("Makes"),
                    "Trace a fitting to its source");
                b.click("Give0Trace");
            }
            case 78 -> {
                test(b.text("MatchLabel").equals("Uses") && b.slots("Made").equals(List.of("1 " + ADVANCED)),
                    "Uses returns to the upgrade");
                b.click("History");
            }
            case 84 -> b.click("History");
            case 90 -> {
                test(b.text("Process").equals("Workbench") && b.slots("Made").equals(List.of("1 " + ADVANCED)),
                    "History restores prior process and selection");
                b.click("RecipeList");
            }
            case 96 -> {
                sheet = other.getItemStack((short) 1);
                test(CraftOrder.read(sheet) != null && CraftOrder.read(sheet).product().equals(ADVANCED)
                    && book.order(ADVANCED).unit().equals(ShoppingListUse.read(sheet)), "Write one plain bill");
                b.click("RecipeList");
            }
            case 102 -> {
                test(other.getItemStack((short) 1) == sheet && b.text("RecipeNote0").startsWith("Put a blank"),
                    "Written list cannot be overwritten");
                b.dismiss();
            }
        }
    }

    int end() { return START + GAP * StowageRecipeBook.ingredientPages() + 300; }

    void play(int tick) {
        if (tick < START) { setup(tick); return; }
        int step = tick - START;
        if (step < GAP * book.viewCount()) {
            runMachines(step);
            if (step % GAP == 0) book.walk(step / GAP);
            return;
        }
        checkout(step - GAP * book.viewCount());
    }


    private void payBoard(PretendPlayer who, ItemStack paid, String product) {
        var station = BlueprintStation.at(world, x(BOARD), y(BOARD), z(BOARD));
        var at = new Vector3i(x(BOARD), y(BOARD), z(BOARD));
        var board = RecipeBoard.find(product);
        var stock = bag(who);
        var original = Containers.stacks(stock);
        String old = station.bookmark(0);
        test(board.pin(world, at, station, who.ref(), 0, old), "Pin " + product);
        test(!RecipeBoard.find(Packed.STRONG).pin(world, at, station, who == a ? b.ref() : a.ref(), 0, old)
            && station.bookmark(0).equals(product), "Competing bookmark lost on " + product);
        for (var cost : book.order(product).unit()) {
            if (!cost.getItemId().equals(paid.getItemId())) stock.addItemStack(cost);
        }
        var before = Containers.stacks(stock);
        test(before.contains(paid) && board.materials(world, at, who.ref(), station).stream()
            .anyMatch(m -> m.item().equals(paid.getItemId()) && m.needed() == 1 && m.available() == 0),
            "Quote excludes the occupied input " + product);
        board.craft(world, at, station, who.ref(), 0);
        test(before.equals(Containers.stacks(stock)), "Protected board payment " + product);
        stock.addItemStack(new ItemStack(paid.getItemId()));
        var result = board.craft(world, at, station, who.ref(), 0);
        var after = new java.util.ArrayList<>(Containers.stacks(stock));
        test(after.remove(new ItemStack(product)) && after.equals(original), "Exact clean craft " + product + " / " + result);
    }

    private void give(PretendPlayer who, ItemStack item, long target) {
        var from = bag(who);
        for (short slot = 0; slot < from.getCapacity(); slot++) {
            if (!item.equals(from.getItemStack(slot))) continue;
            test(Containers.move(from, slot, port(target), item.getQuantity()) == item.getQuantity(),
                "Transfer one real " + item.getItemId());
            return;
        }
        throw new AssertionError("Missing inventory payment " + item);
    }

    private List<Freight.Offer> stock(PretendPlayer who) {
        return freight(LINK).offers(world, x(LINK), y(LINK), z(LINK), who.ref().getUuid());
    }

    private void waitForStock(PretendPlayer who, CraftOrder order, String reason) {
        var before = Cabinet.at(world, STOCK).contents();
        var result = freight(LINK).dispatchAsync(world, x(LINK), y(LINK), z(LINK), who.ref().getUuid(),
            "Workshop", order.lines(), false, order).getNow(null);
        test(result != null && result.count() == 0 && !result.problem().isBlank() && freight(PRESS).contents().isEmpty()
            && before.equals(Cabinet.at(world, STOCK).contents()), reason + " / " + result);
    }

    private void load() {
        var link = freight(LINK);
        var owner = a.ref().getUuid();
        test(link.pair(owner), "Join public stock");
        give(a, configured, STOCK);
        var stock = port(STOCK);
        test(stock.insert(new ItemStack(GOLD), false) == 1 && stock.insert(new ItemStack(CRYSTAL), false) == 1,
            "Two raw materials beside a configured fitting");
        var order = CraftOrder.read(sheet);
        test(order.available(stock(b)) == 0 && stock(b).stream().anyMatch(o -> o.sample().equals(configured) && o.count() == 1),
            "One configured fitting cannot stand in for a plain one");
        waitForStock(b, order, "No silent substitution");
        test(stock.insert(new ItemStack(Pack.DEPOSIT), false) == 1 && order.available(stock(b)) == 1,
            "One clean spare");
        waitForStock(a, order.times(2), "One craft short");
        test(link.togglePrivate(owner) && stock(b).isEmpty(), "Private list is private");
        waitForStock(b, order, "Wrong owner");
        test(link.togglePrivate(owner), "Rejoin public ledger");
        var denied = MachinePermissions.register(c -> c.world() == world && pack(c.x(), c.y(), c.z()) == STOCK
            && c.builder() == null ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        try {
            test(order.available(stock(b)) == 0, "Machine claim masks the bill");
            waitForStock(a, order, "No automated debit inside a denied store");
        } finally { denied.close(); }
        test(order.available(stock(b)) == 1, "Claim restoration");
        bar.setItemStackForSlot((short) 3, new ItemStack("Stowage_Output_Filter"), false);
        bar.setItemStackForSlot((short) 4, new ItemStack(CRYSTAL), false);
        open(a, STOCK);
    }

    private void orderPage(PretendPlayer who) {
        active(who, 1);
        var page = FreightScreen.open(who.ref(), BlockModule.getBlockEntity(world, x(LINK), y(LINK), z(LINK)));
        test(page != null, "Access stock link");
        who.open(page);
    }

    private void parcel() {
        var remaining = Cabinet.at(world, STOCK).contents();
        var boxes = freight(PRESS).contents();
        test(boxes.size() == 1 && remaining.equals(List.of(configured)), "One paid bill, one configured spare / "
            + remaining + " boxes " + boxes + " / " + a.text("Notice") + " / " + b.text("Notice"));
        var box = boxes.getFirst();
        var label = OrderLabel.read(box);
        test(label != null && label.part() == 1 && label.total() == 1 && Set.of("East", "West").contains(Parcel.destination(box))
            && Parcel.contents(box).equals(book.order(ADVANCED).unit()), "Exact contents of paid shipment");
        test(loaded.equals(find(a, Pack.IRON)) && taped.equals(find(b, Cabinet.DRAWER)) && sheet.equals(other.getItemStack((short) 1))
            && CraftOrder.read(bar.getItemStack((short) 1)) != null, "Neither recipe nor order spends its examples");
        log.accept("Kinetic / competing link orders, one parcel to " + Parcel.destination(box) + " / " + label.id());
    }

    private void checkout(int step) {
        switch (step) {
            case 0 -> {
                log.accept("Kinetic / " + book.summary());
                a.type("RecipeSearch", "@STOWAGE #Tools reinforced tape");
                b.ref().setLanguage(language);
            }
            case 6 -> {
                test(a.slots("Made").equals(List.of("1 " + Packed.STRONG)) && a.text("MadeQty").equals("4×"),
                    "Select one craft of four tape");
                a.click("RecipeList");
            }
            case 12 -> {
                var paper = bar.getItemStack((short) 1);
                var order = CraftOrder.read(paper);
                test(order != null && order.count() == 1 && order.unit().equals(book.order(Packed.STRONG).unit())
                    && order.product().equals(Packed.STRONG) && loaded.equals(find(a, Pack.IRON)),
                    "One tape bill in a pack owner's hotbar");
                give(a, paper, SAFE);
                bar.setItemStackForSlot((short) 1, new ItemStack(ShoppingListUse.ITEM), false);
                a.type("RecipeSearch", "@stowage advanced deposit");
                payBoard(b, taped, StoreKind.ECHO);
            }
            case 18 -> a.click("RecipeList");
            case 24 -> {
                test(book.order(ADVANCED).unit().equals(ShoppingListUse.read(bar.getItemStack((short) 1))),
                    "Independent second order");
                a.dismiss();
            }
            case 30 -> payBoard(a, configured, ADVANCED);
            case 38 -> load();
            case 43 -> a.click("Rig");
            case 48 -> a.click("Belt", 3, false);
            case 53 -> a.click("Belt", 4, false);
            case 58 -> a.click("RigDeny");
            case 63 -> {
                var order = CraftOrder.read(sheet);
                test(a.slots("RigSamples").getFirst().equals("1 " + CRYSTAL)
                    && order.available(stock(b)) == 0 && stock(b).stream().noneMatch(o -> o.sample().getItemId().equals(CRYSTAL)),
                    "Output filter removes the required crystal from stock");
                waitForStock(b, order, "Blocked by real output fitting");
                a.click("RigPause");
            }
            case 68 -> {
                test(book.order(ADVANCED).available(stock(b)) == 1 && !ItemStack.isEmpty(bar.getItemStack((short) 4)),
                    "Paused filter reopens exactly one bill, sample unpaid");
                a.dismiss();
            }
            case 74 -> { orderPage(a); orderPage(b); }
            case 80 -> { a.click("Load"); b.click("Load"); }
            case 86 -> {
                for (var reader : List.of(a, b)) test(reader.text("LineTotal").equals("1 craft")
                    && reader.slots("Product0").equals(List.of("1 " + Pack.DEPOSIT))
                    && reader.text("Amount0").equals("1"), "Two readers each see one bill / " + reader.text("Notice"));
                a.type("Destination", "East");
                b.type("Destination", "West");
            }
            case 92 -> { a.click("Send"); b.click("Send"); }
            case 102 -> {
                parcel();
                test(a.text("LineTotal").equals("0 / 9") != b.text("LineTotal").equals("0 / 9"),
                    "Exactly one cart settled / " + a.text("LineTotal") + " and " + b.text("LineTotal"));
                a.dismiss();
                b.dismiss();
            }
            case 122 -> {
                give(a, loaded, SAFE);
                give(b, taped, SAFE);
                give(b, sheet, SAFE);
                give(a, new ItemStack(ADVANCED), SAFE);
                give(b, new ItemStack(StoreKind.ECHO), SAFE);
                for (var who : List.of(a, b)) {
                    bag(who).clear();
                    active(who, 0);
                }
                verify();
            }
            default -> {
                if (step >= 130) {
                    try {
                        preferences(step - 130);
                    } catch (RuntimeException | AssertionError failure) {
                        if (adapter != null) adapter.close();
                        throw failure;
                    }
                }
            }
        }
    }

    private static final long TRAY = offset(STOCK, -3, 0, 3);
    private static final String CARD = "Stowage_Store_Card", GUIDE = FieldGuide.ITEM;
    private static final String PREFIX = "É".repeat(21) + "📦";
    private static final ItemStack BRACKET = new ItemStack("Kinetic_Metal_Bracket", 3)
        .withMetadata("Origin", Codec.STRING, "Lyon");
    private FittingProviders.Registration adapter;
    private ItemStack card;
    private String translated;

    private void preferences(int step) {
        switch (step) {
            case 0 -> {
                place(TRAY, Cabinet.CHEST);
                test(port(TRAY).insert(BRACKET, false) == 3 && port(TRAY).insert(new ItemStack(SELECTOR), false) == 1
                    && port(TRAY).insert(new ItemStack(Pack.KIT), false) == 1, "Search among tools and marked metal");
                b.ref().setLanguage("fr-FR");
                bar.setItemStackForSlot((short) 0, new ItemStack(CARD), false);
                open(a, TRAY);
                open(b, TRAY);
            }
            case 5 -> { a.click("Settings"); b.click("Controls"); }
            case 10 -> {
                a.type("PresetName", "Établi");
                b.type("Find", "@kinetic me\u0301tallique");
            }
            case 15 -> {
                test(b.text("Shelf").contains("1 slot") && b.slots("Cargo").getFirst().equals("3 " + BRACKET.getItemId()),
                    "French label with a combining accent / " + b.text("Shelf") + " " + Format.name(BRACKET.getItem(), "fr-FR"));
                b.type("Find", "@kinetic #Tools selector");
                a.click("KeepSearch");
            }
            case 20 -> {
                test(b.text("Shelf").contains("0 slots"), "Selectors cannot borrow another item's source");
                a.click("KeepTab");
                b.type("Find", "@kinetic métallique");
            }
            case 25 -> a.click("Destination");
            case 30 -> a.click("UseHere");
            case 35 -> a.click("WriteCard");
            case 40 -> {
                card = bar.getItemStack((short) 0);
                test(!new ItemStack(CARD).equals(card) && a.text("CardInfo").contains("Établi"), "Named card");
                a.type("PresetName", "X".repeat(25));
            }
            case 45 -> a.click("UseHere");
            case 50 -> {
                test(a.text("Modules").contains("Établi") && a.text("Notice").contains("24"), "Cannot overwrite with an oversized name");
                a.click("WriteCard");
            }
            case 55 -> {
                test(card == bar.getItemStack((short) 0) && a.text("Notice").contains("24"), "Oversized name leaves card alone");
                a.click("SettingsBack");
            }
            case 60 -> a.click("Controls");
            case 65 -> a.type("Draft", PREFIX + "fin");
            case 70 -> a.click("Rename");
            case 75 -> {
                test(a.text("Title").equals(PREFIX + "…") && Cabinet.at(world, TRAY).name().equals(PREFIX + "fin"),
                    "Clip a label without breaking a surrogate pair / " + a.text("Title"));
                a.type("Find", "@Stowage #Tools selector");
            }
            case 80 -> {
                test(a.slots("Cargo").getFirst().equals("1 " + SELECTOR) && a.text("Shelf").contains("1 slot")
                    && b.slots("Cargo").getFirst().equals("3 " + BRACKET.getItemId()), "Two languages and separate selections");
                a.dismiss();
            }
            case 85 -> open(a, TRAY);
            case 90 -> {
                test(a.text("SideTitle").equals("Store controls") && a.text("Shelf").contains("1 slot")
                    && a.slots("Cargo").getFirst().equals("1 " + SELECTOR), "Private tab and tool search restored");
                var denied = MachinePermissions.register(c -> c.world() == world && pack(c.x(), c.y(), c.z()) == TRAY
                    && a.ref().getUuid().equals(c.builder()) ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                try {
                    var ref = BlockModule.getBlockEntity(world, x(TRAY), y(TRAY), z(TRAY));
                    test(StorePage.open(a.ref(), ref) == null && StorePage.open(b.ref(), ref) != null,
                        "Remembered settings do not grant access");
                } finally { denied.close(); }
                b.click("Cargo", 0, false);
            }
            case 97 -> {
                test(BRACKET.equals(find(b, BRACKET.getItemId())), "Translated selection returns the whole labelled stack");
                b.dismiss();
                a.click("Sort");
            }
            case 103 -> a.click("Cargo", 0, false);
            case 109 -> {
                test(new ItemStack(SELECTOR).equals(bar.getItemStack((short) 1)) && card.equals(bar.getItemStack((short) 0))
                    && Cabinet.at(world, TRAY).contents().equals(List.of(new ItemStack(Pack.KIT))),
                    "Hotbar-first tool withdrawal from the sorted search / " + a.text("Notice"));
                a.dismiss();
                give(b, BRACKET, TRAY);
                // Temporary provider on a real, translated, unstackable partner item. No test registration survives this page.
                adapter = FittingProviders.register(new FittingProviders.Definition("test:guide", GUIDE, FittingProviders.Role.INPUT,
                    false, Set.of(FittingProviders.Host.PACK)));
                var blank = new ItemStack(Pack.FIELD);
                var pack = Pack.read(blank);
                test(pack.fit(new ItemStack(GUIDE)), "Mount partner fitting by its public contract");
                translated = Format.name(new ItemStack(GUIDE).getItem(), "fr-FR");
                other.setItemStackForSlot((short) 0, pack.write(blank), false);
                other.setItemStackForSlot((short) 1, new ItemStack(GOLD), false);
                b.open(StorePage.carried(world, b.ref()));
            }
            case 115 -> {
                test(translated.startsWith("Guide pratique") && b.text("Modules").equals(translated),
                    "Pack summary preserves the partner name / " + b.text("Modules"));
                b.click("Rig");
            }
            case 121 -> {
                test(b.text("Modules").startsWith(translated), "Fitting header follows the viewer's language");
                other.setItemStackForSlot((short) 1, new ItemStack(CRYSTAL), false);
                b.click("Belt", 1, false);
            }
            case 127 -> {
                test(b.slots("RigSamples").stream().allMatch(String::isEmpty)
                    && b.text("Notice").contains("inventory changed"), "Late filter click cannot pin the vanished bar");
                b.click("Belt", 1, false);
            }
            case 133 -> {
                test(b.slots("RigSamples").getFirst().equals("1 " + CRYSTAL)
                    && new ItemStack(CRYSTAL).equals(other.getItemStack((short) 1)), "Fresh sample is copied once");
                b.click("RigExit");
            }
            case 139 -> b.click("Wilds");
            case 145 -> b.click("WildSockets", 0, false);
            case 151 -> {
                test(b.text("Notice").equals(translated + " paused.") && !Pack.read(other.getItemStack((short) 0)).fitted(GUIDE),
                    "Toggle uses the translated name / " + b.text("Notice"));
                b.dismiss();
            }
            case 158 -> {
                b.ref().setLanguage(language);
                give(a, card, SAFE);
                give(a, new ItemStack(SELECTOR), SAFE);
                other.clear();
                adapter.close();
                adapter = null;
                test(bar.isEmpty() && bag(b).isEmpty(), "Readers leave no loose stock");
                log.accept("Kinetic / separate English and French searches, Store Card and partner filter / " + translated);
            }
        }
    }

    void verify() {
        balances();
        var safe = port(SAFE);
        var written = safe.extract(1, s -> {
            var order = CraftOrder.read(s);
            return order != null && order.product().equals(ADVANCED);
        }, true);
        var tape = safe.extract(1, s -> {
            var order = CraftOrder.read(s);
            return order != null && order.product().equals(Packed.STRONG);
        }, true);
        var paid = safe.extract(1, s -> Pack.IRON.equals(s.getItemId()), true);
        var pack = Pack.read(paid);
        var drawer = Packed.read(safe.extract(1, s -> Cabinet.DRAWER.equals(s.getItemId()), true));
        test(pack != null && pack.total(ORE) == 7 && pack.fitted(Pack.RESTOCK) && !pack.fitted(Pack.DEPOSIT)
            && drawer != null && drawer.contents().equals(List.of(ORE)) && Cabinet.at(world, DRAWER) == null,
            "Both paid cargoes survive independently");
        test(safe.extract(1, new ItemStack(ADVANCED)::equals, true) != null
            && safe.extract(1, new ItemStack(StoreKind.ECHO)::equals, true) != null
            && written != null && tape != null && CraftOrder.read(tape).count() == 1,
            "Both clean board outputs and reusable lists survived");
        var contents = Cabinet.at(world, STOCK).contents();
        var boxes = freight(PRESS).contents();
        test(contents.size() == 1 && contents.getFirst().getItemId().equals(Pack.DEPOSIT)
            && !contents.getFirst().equals(new ItemStack(Pack.DEPOSIT))
            && boxes.size() == 1 && OrderLabel.read(boxes.getFirst()) != null
            && Parcel.contents(boxes.getFirst()).equals(ShoppingListUse.read(written)),
            "One configured fitting retained, exactly one parcel, no replay");
        log.accept("Kinetic / recovered pack " + pack.id() + ", drawer " + drawer.id()
            + ", order " + OrderLabel.read(boxes.getFirst()).id());
    }
}
