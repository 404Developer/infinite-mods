package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class BulkChecks {
    @SuppressWarnings("deprecation")
    private static Cabinet create(String id) {
        var tray = Cabinet.CODEC.decode(new BsonDocument("Kind", new BsonString(id)));
        tray.id = UUID.randomUUID();
        return tray;
    }

    private static void reservedHardware() {
        for (String size : DrawerFittings.SIZES) hardware(new ItemStack(DrawerFittings.PREFIX + size));
        for (var tool : DrawerUtility.Type.values()) hardware(new ItemStack(tool.id()));
    }

    private static void hardware(ItemStack fitting) {
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        String id = fitting.getItemId();
        check(Cargo.allowed(fitting) && !Cargo.automatic(fitting) && !Disposal.eligible(fitting),
            "Drawer fitting is manual cargo only " + id);
        check(bag.fit(new ItemStack(StackScale.FOUR.id)) && bag.fit(new ItemStack(Pack.PICKUP))
                && !bag.target(fitting, 1), "Cannot create a fitting request " + id);
        int limit = fitting.getItem().getMaxStack();
        var stack = fitting.withQuantity(limit);
        check(bag.manual(stack) == limit && bag.manual(stack) == limit && bag.pickup(fitting) == 0
                && bag.insertAmount(fitting, 1) == 0 && bag.extractAmount(fitting, 1) == 0,
            "No automatic collection or withdrawal of stored fittings " + id);
        // Simulate a list created before drawer hardware was excluded.
        bag.targets().setItemStackForSlot((short) 5, fitting, false);
        var read = Pack.read(shell.withMetadata(Pack.DATA, bag));
        check(read != null && read.total(fitting) == limit * 2L && read.units(0) == limit * 2
                && read.pickup(fitting) == 0 && read.write(shell) != null, "Read legacy fitting stack " + id);
        var plans = new WildsPlans();
        check(plans.save(0, "Legacy", read) && read.target(fitting, 0) && read.targets().isEmpty()
                && plans.apply(0, read) && read.pickup(fitting) == 0 && read.target(fitting, 0),
            "Legacy fitting list entries remain inert and removable " + id);
        var clean = Pack.read(read.write(shell));
        check(clean != null && clean.targets().isEmpty() && clean.total(fitting) == limit * 2L,
            "List removal preserves every paid fitting " + id);
    }

    static void run(String ore, String torch) {
        reservedHardware();
        var hidden = create(Cabinet.CHEST);
        var unit = new ItemStack(ore);
        check(hidden.put(unit.withQuantity(2), false) == 2 && hidden.put(unit, false) == 1
            && hidden.quantity(unit) == 3 && StockView.snapshot(hidden).stock().equals(java.util.List.of(
                new StockView.Balance(unit, 3))), "StockView reports each variant once");
        var trayFilter = hidden.gear();
        var only = new FittingRule();
        check(only.sample(new ItemStack(torch), 4), "Set separate supply sample");
        trayFilter.setItemStackForSlot((short)0, only.write(new ItemStack(Fitting.OUTPUT.id)), false);
        check(hidden.gear(trayFilter) && hidden.quantity(unit) == 0 && StockView.snapshot(hidden).stock().isEmpty()
            && hidden.contents().getFirst().getQuantity() == 3, "Stock hidden by output filters cannot trigger a pack-full hint");
        compact();
        capacity(ore);
        RackMatrixChecks.run(ore);
        utility(ore);
        armoury();
        var supply = new ItemStack(ore, 64);
        var other = new ItemStack(torch, 18);
        var named = new ItemStack(ore, 17, new BsonDocument("Lot", new BsonString("Copper")));
        for (String type : new String[]{"Chest", "Barrel", "Travel_Trunk"}) {
            var tray = create("Stowage_Field_" + type);
            tray.plan("Reserve", 26, named);
            tray.plan("Exclude", 26, null);
            tray.plan("Exhibit", 26, null);
            tray.plan("TurnIcon", 26, null);
            tray.plan("Remember", 12, supply);
            tray.plan("Reserve", 0, null);
            check(tray.contents().isEmpty() && tray.take(1, item -> true, false) == null, type + " samples are not stock");
            check(tray.priority(named) == 0 && tray.put(named, true) == 17 && tray.contents().isEmpty(), "Designated preview");
            check(tray.put(named, false) == 17 && named.equals(tray.items().getItemStack((short) 26)), "Exact reservation");
            check(tray.put(supply, false) == 64 && supply.equals(tray.items().getItemStack((short) 12)), "Prefer memory");
            check(tray.put(other, false) == 18 && other.equals(tray.items().getItemStack((short) 1)), "Keep empty space");
            tray.plan("Exclude", 12, null);
            check(tray.sort() && supply.equals(tray.items().getItemStack((short) 12))
                && named.equals(tray.items().getItemStack((short) 26)), "Pinned slots survive sort");
            var clone = tray.clone();
            clone.plan("Reserve", 26, null);
            clone.plan("Remember", 26, null);
            check(tray.reserved(26) && clone.remembered(26) == null && !clone.reserved(26), "Plan copies isolated");
            check(tray.take(17, item -> Cargo.same(item, named), false).equals(named)
                && tray.remembered(26).equals(named.withQuantity(1)), "Remember empty reserved variant");
            for (int i = 0; i < 23; i++) check(tray.put(supply, false) == 64, "Fill open positions");
            check(tray.put(supply, true) == 0 && tray.put(supply, false) == 0 && tray.put(named, false) == 17,
                "No simulated room in another item's space");
            var upgraded = tray.resized(tray.spec().upgrade(StoreKind.kit("Adamantite")));
            var restored = Packed.read(Packed.write(upgraded, new ItemStack(upgraded.spec().id())));
            check(restored != null && restored.reserved(0) && restored.reserved(26) && restored.excluded(12)
                && restored.displaySlot() == 26 && restored.displayTurn() == 1 && restored.contents().equals(tray.contents()),
                "Pack, grow, preserve slot rules and stock");
        }
    }

    private static void compact() {
        var bar = new ItemStack("Ingredient_Bar_Copper");
        var bundle = new ItemStack("Stowage_Copper_Bundle");
        var crate = new ItemStack("Stowage_Copper_Crate");
        var two = create(StoreKind.COMPACT + 2);
        check(two.put(crate, true) == 0 && two.put(bundle, false) == 1 && two.count(0) == 9
            && two.count(1) == 1, "Two-form boundary");
        var three = create(StoreKind.COMPACT + 3);
        check(three.put(crate, true) == 1 && three.contents().isEmpty() && three.put(crate, false) == 1
            && three.put(bar, false) == 1 && three.count(0) == 82 && three.count(1) == 9 && three.count(2) == 1,
            "One balance, three views");
        var stock = StockView.snapshot(three).stock();
        check(stock.equals(java.util.List.of(new StockView.Balance(bar, 82))), "Only base stock is offered");
        check(three.take(10, item -> Cargo.same(item, bundle), true) == null, "No overlapping offer");
        var loaded = Packed.read(Packed.write(three, new ItemStack(three.spec().id())));
        var tray = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 1);
        var receiver = com.hytaleinfinite.api.item.ContainerPort.of(tray);
        check(loaded != null && loaded.count(2) == 1 && loaded.withdraw(2, 1, receiver) == 1
            && crate.equals(tray.getItemStack((short) 0)) && loaded.count(0) == 1 && loaded.count(1) == 0,
            "An 81-unit withdrawal leaves one");
        check(loaded.withdraw(0, 1, receiver) == 0 && loaded.count(0) == 1, "Full receiver retains whole balance");
        check(loaded.toggleLock(1, null) && loaded.take(10, s -> true, false).equals(bar)
            && loaded.locked(2) && loaded.sample(1).equals(bundle), "Shared lock survives zero");
        var altered = new ItemStack(bar.getItemId(), 1, new BsonDocument("Lot", new BsonString("Blue")));
        check(loaded.put(altered, false) == 0, "Never compress away item data");
        var recipe = new Compaction.Recipe("Fixture:shaft", java.util.List.of("Fixture_Rod", "Fixture_Shaft", "Fixture_Frame"),
            java.util.List.of(4, 5));
        var registration = Compaction.register(recipe);
        var custom = create(StoreKind.COMPACT + 3);
        try {
            check(custom.put(new ItemStack("Fixture_Frame"), false) == 1 && custom.count(0) == 20, "Custom ratios");
            try {
                Compaction.register(new Compaction.Recipe("Fixture:other", java.util.List.of("Fixture_Frame", "Fixture_Rod"),
                    java.util.List.of(2)));
                throw new AssertionError("Ambiguous recipe admitted");
            } catch (IllegalArgumentException expected) {
                check(custom.count(0) == 20, "Refuse a second interpretation");
            }
            var callback = new com.hytaleinfinite.api.item.ItemPort() {
                @Override public int insert(ItemStack stack, boolean simulate) {
                    if (!simulate) registration.close();
                    return stack.getQuantity();
                }
                @Override public ItemStack extract(int max, java.util.function.Predicate<ItemStack> filter, boolean simulate) {
                    return null;
                }
            };
            check(custom.put(new ItemStack("Fixture_Frame"), false) == 1 && custom.withdraw(2, 1, callback) == 1
                && custom.count(0) == 20, "Receiver removed recipe during a high-form withdrawal");
        } finally {
            registration.close();
        }
        check(custom.count(2) == 0 && custom.take(20, s -> true, false).equals(new ItemStack("Fixture_Rod", 20)),
            "Recover base material when a provider disappears");
    }

    @SuppressWarnings("deprecation")
    private static void capacity(String ore) {
        var item = new ItemStack(ore, 64);
        var first = DrawerFittings.empty();
        for (String size : DrawerFittings.SIZES) {
            var rack = first.install(DrawerFittings.PREFIX + size, 4);
            int multiplier = size.equals("Single") || size.equals("Max") ? 0 : Integer.parseInt(size);
            var drawer = create(Cabinet.DRAWER);
            check(drawer.fit(rack) && drawer.put(item, false) == 64 && drawer.capacity(0) ==
                (size.equals("Single") ? 64 : size.equals("Max") ? Integer.MAX_VALUE : 32*64*multiplier), "Capacity " + size);
            var fluid = Cistern.CODEC.decode(new BsonDocument("Kind", new BsonString("Stowage_Fluid_Drawer_4")));
            check(fluid.fit(rack) && fluid.body(3).capacity() ==
                (size.equals("Single") ? 1000 : size.equals("Max") ? Integer.MAX_VALUE : 8000*multiplier), "Tank " + size);
            check(Cistern.read(fluid.drops().getFirst()).body(1).capacity() == fluid.body(1).capacity(), "Empty rack persists");
            check((rack.install(DrawerFittings.PREFIX + "8", 4) == null) == (multiplier == 0), "Exclusive reductions");
            if (multiplier != 0) {
                int quantity = fluid.body(3).insert("Test_Fluid", Integer.MAX_VALUE, false);
                check(quantity == 8000*multiplier && !fluid.fit(first) && fluid.body(3).amount() == quantity,
                    "Never reduce below a full cell");
            }
        }
        var four = first;
        for (int i = 0; i < 4; i++) four = four.install(DrawerFittings.PREFIX + "32", 4);
        check(four != null && four.install(DrawerFittings.PREFIX + "8", 4) == null
            && four.capacity(32000, 1000) == Integer.MAX_VALUE, "Four sockets saturate safely");
        var small = create(StoreKind.COMPACT + 2);
        check(!small.fit(four) && small.fit(four.remove(1)), "Three sockets on a press");
        var drawer = create(Cabinet.DRAWER);
        drawer.put(item, false);
        drawer.toggleLock(null);
        check(drawer.fit(first.install(DrawerFittings.PREFIX + "8", 4)), "Migrate native tray to a fitted balance");
        for (int i = 1; i < 256; i++) if (drawer.put(item, false) != 64) throw new AssertionError("Lost capacity at " + i);
        check(drawer.count(0) == 16384 && drawer.put(item, false) == 0 && !drawer.fit(first)
            && drawer.reading().fraction() == 1 && StockView.snapshot(drawer).stock().getFirst().quantity() == 16384,
            "Correct fitted quantity at boundary");
        var loaded = Packed.read(Packed.drops(drawer).getFirst());
        check(loaded != null && loaded.locked() && loaded.count(0) == 16384, "Packed balance");
        while (loaded.count(0) > 2048) if (loaded.take(64, s -> true, false) == null) throw new AssertionError("Stuck stock");
        check(loaded.fit(first) && loaded.count(0) == 2048, "Safe removal at exact capacity");
        var largest = create("Stowage_Drawer_4");
        var one = item.withQuantity(1);
        int max = Integer.MAX_VALUE;
        check(largest.fit(first.install(DrawerFittings.PREFIX + "Max", 4)), "Maximum capacity on four fronts");
        var data = new BsonDocument("Lot", new BsonString("Copper"));
        var marked = new ItemStack(ore, 1, data);
        check(largest.put(marked, true) == 1 && largest.contents().isEmpty(), "Supported item metadata in a bulk front");
        for (int depth = 0; depth < 60; depth++) data = new BsonDocument("Next", data);
        var nested = new ItemStack(ore, 1, data);
        check(largest.put(nested, true) == 0 && largest.put(nested, false) == 0 && !largest.toggleLock(nested),
            "Decline an item too deep to seal safely in the drawer");
        for (int p = 0; p < 4; p++) {
            check(largest.acceptAmount(one, max, true) == max && largest.count(p) == 0
                && largest.acceptAmount(one, max, false) == max && largest.count(p) == max, "Fill front " + p);
        }
        check(largest.acceptAmount(one, 1, true) == 0 && largest.reading().level() == 15
            && StockView.snapshot(largest).stock().getFirst().quantity() == 4L * max, "Wide quantitative total");
        var drops = Packed.drops(largest);
        var restored = drops.size() == 1 ? Packed.read(drops.getFirst()) : null;
        check(restored != null && restored.withdrawAmount(one, max, true) == max && restored.count(0) == max
            && restored.withdrawAmount(one, max, false) == max && restored.count(0) == 0 && restored.count(1) == max
            && StockView.snapshot(restored).stock().getFirst().quantity() == 3L * max, "Maximum drawer trips and debits");
    }

    @SuppressWarnings("deprecation")
    private static void utility(String ore) {
        for (var type : DrawerUtility.Type.values()) {
            var tool = new DrawerUtility(type);
            var fitting = DrawerFittings.empty().with(tool);
            check(!tool.enabled() && !tool.due(0) && DrawerFittings.isFitting(type.id())
                && !DrawerFittings.isCapacity(type.id()) && DrawerFittings.empty().install(type.id(), 4) == null,
                "Distinct paused utility / " + type);
            check(!create(Cabinet.CHEST).fit(fitting)
                && create(StoreKind.COMPACT + 2).fit(fitting) == type.fits(false, true)
                && create(Cabinet.DRAWER).fit(fitting) == type.fits(false, false), "Compatible item fittings / " + type);
            var liquid = Cistern.CODEC.decode(new BsonDocument("Kind", new BsonString("Stowage_Fluid_Drawer_4")));
            check(liquid.fit(fitting) == type.fits(true, false), "Compatible liquid fittings / " + type);
            if (type.fits(true, false)) {
                check(Cistern.read(liquid.drops().getFirst()).fittings().tool().type() == type, "Empty utility retained");
            }
            var active = tool.change("UtilityRun", 2);
            if (type.manual()) check(!active.valid(2, false, false), "Never schedule a manual fitting");
            if (type.timed()) {
                for (int rate : new int[]{30, 100, 10}) {
                    check(active.rate() == rate && active.due(rate) && !active.due(1), "Scheduled / " + rate);
                    active = active.change("UtilityRate", 2);
                }
            }
        }
        var drawer = create("Stowage_Drawer_2");
        var tool = new DrawerUtility(DrawerUtility.Type.Signal).change("UtilityRun", 2);
        var rack = DrawerFittings.empty().install(DrawerFittings.PREFIX + "Single", 4);
        check(drawer.fit(rack.with(tool)) && drawer.put(1, new ItemStack(ore, 64), false) == 64
            && drawer.reading().level() == 0 && drawer.reading().fraction() == .5, "Signal leaves total intact");
        var chosen = tool.change("UtilityCell", 2);
        check(drawer.fit(rack.with(chosen)) && drawer.reading().level() == 15
            && Packed.read(Packed.drops(drawer).getFirst()).reading().level() == 15, "Packed selected signal");
        check(!create(Cabinet.DRAWER).fit(rack.with(chosen)), "Invalid utility target");
    }

    private static void armoury() {
        var rack = create(StoreKind.ARMOURY);
        var blade = new ItemStack("Fixture_Saw", 1, new BsonDocument("Owner", new BsonString("Traveller")))
            .withMaxDurability(120).withDurability(71);
        check(rack.put(new ItemStack(Finish.BRUSH), true) == 0 && rack.put(new ItemStack(Pack.FIELD), true) == 0,
            "No non-equipment or portable stores in armoury");
        check(rack.put(blade, false) == 1 && rack.take(1, i -> true, true).equals(blade), "Unique tool with wear and data");
        for (short i = 1; i < 4095; i++) rack.items().setItemStackForSlot(i, blade, false);
        check(rack.put(blade, false) == 1 && rack.put(blade, true) == 0 && rack.contents().size() == 4096,
            "Armoury boundary");
        check(rack.take(1, i -> true, false).equals(blade) && rack.contents().size() == 4095, "Exact tool out");
    }
}
