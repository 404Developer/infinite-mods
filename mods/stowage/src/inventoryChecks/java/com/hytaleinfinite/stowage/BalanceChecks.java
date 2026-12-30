package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BiFunction;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;
import static com.hytaleinfinite.stowage.NetworkChecks.create;

/** Exercise the saved document and the real drop, with different definitions on each boot. */
@SuppressWarnings("deprecation")
final class BalanceChecks {
    private static final String ORE = "Fixture_Paid", PARTNER = "Fixture_Removed";
    private static final String DRAWER = "Stowage_Drawer_2", LIMITED = "Stowage_Field_Limited_Barrel_2";
    private static final String BAR = "Ingredient_Bar_Copper", BUNDLE = "Stowage_Copper_Bundle", CRATE = "Stowage_Copper_Crate";
    private static final String STORE = "StowageStore";
    private final Map<String, Item> items;
    private final BiFunction<String, Integer, Item> definition;

    private BalanceChecks(Map<String, Item> items, BiFunction<String, Integer, Item> definition) {
        this.items = items;
        this.definition = definition;
    }

    static void run(Map<String, Item> items, BiFunction<String, Integer, Item> definition) throws IOException {
        var checks = new BalanceChecks(items, definition);
        var initial = Map.copyOf(items);
        try {
            checks.limit(PARTNER, 100);
            for (String kind : List.of(DRAWER, Cabinet.CHEST, LIMITED)) checks.fitted(kind);
            checks.locked();
            checks.armedExcess();
            for (boolean scaled : new boolean[]{false, true}) checks.pack(scaled);
            checks.nativeTray();
            checks.sharedTray();
            checks.conversion(false);
            checks.conversion(true);
            checks.damaged();
            checks.large();
        } finally {
            RecoveryShell.directory(null);
            for (String id : List.of(ORE, PARTNER, BAR, BUNDLE, CRATE)) {
                if (initial.containsKey(id)) items.put(id, initial.get(id));
                else items.remove(id);
            }
        }
    }

    private void limit(String id, int max) { items.put(id, definition.apply(id, max)); }

    private static ItemStack paid(String id) {
        return new ItemStack(id).withMetadata("Batch", Codec.STRING, "A/79");
    }

    private static ItemStack saved(ItemStack item) {
        return ItemStack.CODEC.decode(BsonDocument.parse(ItemStack.CODEC.encode(item).asDocument().toJson()));
    }

    private static BsonDocument snapshot(Cabinet store) { return Cabinet.CODEC.encode(store).asDocument(); }

    private static ItemStack one(Cabinet store) {
        var drops = Packed.drops(store);
        check(drops.size() == 1 && Packed.sealed(drops.getFirst()) && RecoveryShell.fits(drops.getFirst())
            && !Cargo.allowed(drops.getFirst()), "One protected shell, never a loose display or a fitting");
        return saved(drops.getFirst());
    }

    private static void fit(Cabinet tray, String id) {
        var gear = tray.gear();
        check(StoreGear.install(gear, new ItemStack(id)) && tray.gear(gear), "Install " + id);
    }

    private static Cabinet prepared(String kind) {
        var store = create(kind);
        if (kind.equals(DRAWER)) {
            check(store.fit(store.fittings().install(DrawerFittings.PREFIX + "32", 4)), "Fit counted drawer");
        } else fit(store, StackScale.THIRTY_TWO.id);
        store.rename("Paid supplies");
        store.finish(new Finish(Finish.Shade.Blue, Finish.Shade.Red));
        return store;
    }

    private void fitted(String kind) {
        limit(ORE, 100);
        var store = prepared(kind);
        check(store.acceptAmount(paid(ORE), 10_000, false) == 10_000
            && store.put(paid(PARTNER).withQuantity(50), false) == 50, kind + " seed balances");
        var doc = snapshot(store);
        var packed = one(store);
        var other = items.remove(PARTNER);
        var offline = Cabinet.CODEC.decode(doc);
        var receipt = one(offline);
        check(!offline.available() && Packed.read(receipt) == null && !Cargo.allowed(receipt)
            && doc.equals(snapshot(offline)), kind + " no partial recovery or destructive resave");
        items.put(PARTNER, other);
        for (int max : new int[]{200, 50, 1}) {
            limit(ORE, max);
            var loaded = Cabinet.CODEC.decode(doc);
            check(loaded.intact(), kind + " resize on world load " + max);
            if (!kind.equals(DRAWER)) PortableStoreChecks.changedLimit(packed,receipt,paid(ORE),paid(PARTNER),max);
            for (var shell : List.of(packed, receipt, one(loaded))) {
                var current = Packed.read(shell);
                check(current != null && current.quantity(paid(ORE)) == 10_000 && current.quantity(paid(PARTNER)) == 50
                    && current.quantity(new ItemStack(ORE)) == 0 && current.name().equals(store.name())
                    && current.finish().equals(store.finish()) && current.id().equals(store.id()), kind + " exact recovery " + max);
                if (max == 1) {
                    check(current.put(paid(ORE), true) == 0 && current.put(paid(ORE), false) == 0
                        && current.acceptAmount(paid(ORE), 99, false) == 0, kind + " over capacity refuses offers");
                }
                var first = current.take(max + 100, s -> Cargo.same(s, paid(ORE)), false);
                check(first.equals(paid(ORE).withQuantity(max)), kind + " native limit per extraction");
                var again = Packed.read(one(current));
                check(again.withdrawAmount(paid(ORE), Integer.MAX_VALUE, false) == 10_000 - max
                    && again.withdrawAmount(paid(PARTNER), 99, false) == 50 && again.take(1, s -> true, false) == null
                    && again.put(paid(ORE), false) == 1, kind + " exact drain once, accepts again when empty");
            }
        }
    }

    private void locked() {
        limit(ORE, 100);
        var tray = prepared(DRAWER);
        check(tray.acceptAmount(paid(ORE), 50_000, false) == 50_000 && tray.toggleLock(1, paid(PARTNER)), "Locked empty second bin");
        var data = snapshot(tray);
        var original = items.remove(PARTNER);
        var receipt = one(Cabinet.CODEC.decode(data));
        check(Packed.read(receipt) == null, "No access with an unresolved empty sample");
        items.put(PARTNER, original);
        limit(ORE, 50);
        var restored = Packed.read(receipt);
        check(restored != null && restored.locked(1) && restored.sample(1).equals(paid(PARTNER))
            && restored.quantity(paid(PARTNER)) == 0 && restored.count(0) == 50_000
            && restored.put(0, paid(ORE), false) == 0 && !restored.fit(DrawerFittings.empty()),
            "Overfull drawer allows only withdrawals and retains its fitting");
        check(restored.withdrawAmount(paid(ORE), 50_001, false) == 50_000 && restored.contents().isEmpty(),
            "A locked sample cannot turn into an extra item");
    }

    private static void arm(com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer gear) {
        var page = new GearPanel();
        page.enter("");
        page.edit(gear,"Sample",new ItemStack(ORE),0,true);
        for (var button : List.of("RigConfig","RigOption0","RigOption1","RigOption3","RigOption5","RigOption4"))
            page.edit(gear,button,null,0,true);
        check(Disposal.portOverflow(Fitting.DISPOSAL.active(gear),new ItemStack(ORE)),
            "Explicitly arm all three insertion paths before the stack size changes");
    }

    private void armedExcess() {
        limit(ORE,100);
        var blank=new ItemStack("Stowage_Gold_Pack");
        var pack=Pack.read(blank);
        var store=create("Stowage_Iron_Chest");
        var gear=store.gear();
        var bin=new ItemStack(Fitting.DISPOSAL.id);
        var factor=new ItemStack(StackScale.SIXTEEN.id);
        check(pack.fit(bin) && pack.fit(factor) && pack.fit(new ItemStack(Pack.PICKUP))
            && StoreGear.install(gear,bin) && StoreGear.install(gear,factor),"Equip disposal and stack scale");
        arm(pack.sockets());
        arm(gear);
        var stock=new ItemStack(ORE,100);
        check(store.gear(gear) && store.put(stock,false)==100 && pack.manual(stock)==100,"100 units before resize");
        var shell=saved(pack.write(blank));
        var doc=snapshot(store);
        limit(ORE,5);
        var offer=new ItemStack(ORE,3);
        var loaded=Pack.read(shell);
        var chest=Cabinet.CODEC.decode(doc);
        check(loaded!=null && loaded.manual(offer)==0 && loaded.pickup(offer)==0 && loaded.fromPort(offer,3)==0,
            "Overfull pack refuses manual, collector and pipe disposal");
        check(chest.intake(0,offer,true,true,null)==0 && chest.intake(0,offer,true,false,null)==0
            && Collectors.intake(chest,offer)==0 && Wall.portInsert(List.of(chest),offer,false)==0,
            "Overfull store refuses manual, collector and pipe disposal");
        check(loaded.extractAmount(offer,100)==100 && chest.withdrawAmount(offer,100,false)==100,
            "All original overfull stock is still payable");
        check(chest.intake(0,offer,true,false,null)==3 && chest.quantity(offer)==3
            && loaded.manual(offer)==3 && loaded.extractAmount(offer,3)==3,
            "Normal stock resumes after the overage is withdrawn");
    }

    private void pack(boolean scaled) {
        limit(ORE, 100);
        var blank = new ItemStack(Pack.IRON);
        var bag = Pack.read(blank);
        if (scaled) check(bag.fit(new ItemStack(StackScale.SIXTEEN.id)), "Install pack scale");
        check(bag.target(paid(ORE), 100) && bag.fit(new ItemStack(Pack.REFILL)), "Remember pre-change restock target");
        int capacity = scaled ? 1600 : 100;
        for (int i = 0; i < capacity; i += 100)
            check(bag.manual(paid(ORE).withQuantity(100)) == 100, "Fill pack");
        var saved = saved(bag.write(blank));
        var original = items.remove(ORE);
        check(Pack.read(saved) == null, "Missing definition preserves the pack");
        items.put(ORE, original);
        for (int max : new int[]{200, 50, 1}) {
            limit(ORE, max);
            var read = Pack.read(saved);
            check(read != null && read.id().equals(bag.id()) && read.units(0) == capacity
                && read.total(paid(ORE)) == capacity && read.items().getItemStack((short)0).getQuantity() == Math.min(capacity,max),
                "Pack retains visible and reserve stock " + max);
            check(Cargo.count(read.targets(), paid(ORE)) == 100
                && Pack.read(saved).refill(paid(ORE)) == Math.min(100, max) - 1,
                "A remembered target cannot cause a native hotbar overstack");
            if (max < 100) check(read.manual(paid(ORE)) == 0 && read.restock(paid(ORE)) == 0, "No more stock while overfull");
            read.debit((short)0, 1);
            var reopened = Pack.read(saved(read.write(saved)));
            check(reopened.total(paid(ORE)) == capacity - 1, "Pack withdrawal survives another save");
            reopened.debit((short)0, capacity - 1);
            check(reopened.total(paid(ORE)) == 0 && reopened.manual(paid(ORE)) == 1, "Exhaustion clears the reserve");
        }
    }

    private void nativeTray() {
        limit(ORE, 100);
        var chest = create(Cabinet.CHEST);
        var full = paid(ORE).withQuantity(100);
        check(chest.put(full, false) == 100 && Packed.drops(chest).equals(List.of(new ItemStack(Cabinet.CHEST), full)),
            "Simple unchanged native contents still break loose");
        chest.plan("Remember", 0, null);
        chest.plan("Exclude", 0, null);
        chest.plan("Exhibit", 0, null);
        chest.plan("Reserve", 1, paid(PARTNER));
        chest.pair(java.util.UUID.randomUUID(), com.hytaleinfinite.api.world.Direction.WEST);
        chest.links(chest.links().visibility(4).bind(new StoreLinks.Point(3456L, java.util.UUID.randomUUID())));
        var doc = snapshot(chest);
        var original = items.remove(PARTNER);
        var broken = one(Cabinet.CODEC.decode(doc));
        check(Packed.read(broken) == null && doc.equals(RecoveryShell.read(broken, STORE)),
            "Reserve sample protects the exact tray before detaching stale links");
        items.put(PARTNER, original);
        limit(ORE, 20);
        var tray = Packed.read(broken);
        check(tray != null && tray.partner() == null && tray.links().parent() == null && tray.links().hidden(4)
            && tray.units(0) == 100 && tray.displaySlot() == 0 && tray.excluded(0)
            && tray.reserved(1) && paid(PARTNER).equals(tray.remembered(1)) && !tray.sort(),
            "Resize preserves slot policy without moving a paid slot");
        check(tray.take(100, s -> true, false).equals(paid(ORE).withQuantity(20)), "No native overstack withdrawal");
        var remnant = one(tray);
        limit(ORE, 100);
        var restored = Packed.read(remnant);
        check(restored.quantity(paid(ORE)) == 80 && restored.items().getItemStack((short)0).equals(paid(ORE).withQuantity(80)),
            "A later capacity increase recombines the native stack");
    }

    private void sharedTray() {
        limit(ORE, 100);
        var chest = create(Cabinet.CHEST);
        check(chest.put(paid(ORE).withQuantity(100), false) == 100, "Pay into shared tray");
        var owner = java.util.UUID.randomUUID();
        var seats = List.of(java.util.UUID.randomUUID(), java.util.UUID.randomUUID());
        var ledger = new Channels.Balance(owner, Cabinet.CHEST, seats, chest).encode();
        var prior = ledger.clone();
        limit(ORE, 33);
        var balance = Channels.Balance.read(chest.id(), ledger);
        check(prior.equals(ledger) && balance.id() == chest.id() && balance.seats().equals(seats)
            && balance.owner().equals(owner) && balance.tray().quantity(paid(ORE)) == 100,
            "Read the exact old ledger before refreshing visible quantities");
        var payment = balance.tray().take(80, s -> true, false);
        check(payment.equals(paid(ORE).withQuantity(33)), "Shared stock issues at the new native limit");
        limit(ORE, 150);
        var enlarged = Channels.Balance.read(chest.id(), balance.encode());
        check(enlarged.tray().quantity(paid(ORE)) == 67 && enlarged.tray().units(0) == 67
            && enlarged.tray().take(100, s -> true, false).equals(paid(ORE).withQuantity(67)),
            "Reopen shared stock and redeem exactly the unpaid balance");
    }

    private void conversion(boolean compact) {
        for (var id : List.of(BAR, BUNDLE, CRATE)) limit(id, 100);
        var tray = create(compact ? StoreKind.COMPACT + 3 : "Stowage_Gold_Chest");
        if (!compact) fit(tray, Fitting.COMPRESSION.id);
        var bar = new ItemStack(BAR);
        check(tray.put(bar.withQuantity(37), false) == 37 && tray.put(new ItemStack(BUNDLE, 2), false) == 2
            && tray.put(new ItemStack(CRATE, 30), false) == 30, "Pay in three forms");
        if (!compact) tray.compress(0);
        int units = 37 + 2 * 9 + 30 * 81;
        check(tray.count(0) == units, "Canonical form before definition change");
        var doc = snapshot(tray);
        var paid = one(tray);
        for (int max : new int[]{200, 5, 1}) {
            for (var id : List.of(BAR, BUNDLE, CRATE)) limit(id, max);
            var loaded = Cabinet.CODEC.decode(doc);
            check(loaded.intact(), "Reopen canonical storage above the new limit");
            for (var receipt : List.of(one(loaded), paid)) {
                var again = Packed.read(receipt);
                check(again != null && again.quantity(bar) == units
                    && (compact ? again.count(2) : again.units(2)) == (compact && max == 1 ? 0 : 30),
                    "One canonical balance through break");
                if (compact && max == 5) check(again.capacity(0)==41_472 && again.acceptAmount(bar, 8, true)==8
                        && again.quantity(bar)==units, "A compacting drawer has a fixed base-unit allowance");
                else if (max <= 5) check(again.put(bar, false) == 0 && again.acceptAmount(bar, 8, true) == 0,
                    "A reduced canonical limit does not admit more units");
                var withdrawn = again.take(20, s -> true, false);
                check(withdrawn.equals(bar.withQuantity(Math.min(max, 20))) && Packed.read(one(again))
                    .withdrawAmount(bar, Integer.MAX_VALUE, false) == units - withdrawn.getQuantity(),
                    "Canonical balance redeems only its paid units");
            }
        }
    }

    private void damaged() {
        limit(ORE, 100);
        var store = prepared(Cabinet.CHEST);
        check(store.acceptAmount(paid(ORE), 9_997, false) == 9_997, "Prepare malformed fixtures");
        for (int test = 0; test < 5; test++) {
            var doc = snapshot(store);
            switch (test) {
                case 0 -> doc.put("Version", new BsonInt32(99));
                case 1 -> doc.put("Future", new BsonString("preserve this field"));
                case 2 -> doc.getDocument("Scaled").remove("Reserve");
                case 3 -> doc.getDocument("Scaled").put("Scale", new BsonString("Future"));
                case 4 -> doc.getDocument("Scaled").getArray("Reserve").set(0, new BsonInt32(Integer.MAX_VALUE));
            }
            var damaged = Cabinet.CODEC.decode(doc);
            var shell = one(damaged);
            check(!damaged.available() && doc.equals(snapshot(damaged.clone())) && Packed.read(shell) == null
                && doc.equals(RecoveryShell.read(shell, STORE)), "Quarantine the exact unsupported cabinet " + test);
            var damagedTag = shell.getMetadata();
            damagedTag.getDocument(STORE).put("Checksum", new BsonString("tampered"));
            var corrupt = new ItemStack(shell.getItemId(), 1, damagedTag);
            check(Packed.read(corrupt) == null && RecoveryShell.read(corrupt, STORE) == null, "Corrupt receipt remains shut");
        }
        var liquid = Cistern.CODEC.decode(new BsonDocument("Kind", new BsonString("Stowage_Field_Cistern")));
        liquid.identify(true);
        check(liquid.body(0).insert("Water", 7_913, false) == 7_913, "Fill original tank");
        var sound = Cistern.read(saved(liquid.drops().getFirst()));
        check(sound != null && sound.volume() == 7_913 && sound.identity().equals(liquid.identity()), "Healthy tank round trip");
        for (int test = 0; test < 4; test++) {
            var raw = Cistern.CODEC.encode(liquid).asDocument();
            switch (test) {
                case 0 -> raw.getArray("Cells").get(0).asDocument().put("Volume", new BsonInt32(8_001));
                case 1 -> raw.put("Version", new BsonInt32(2));
                case 2 -> raw.put("Future", new BsonInt32(23));
                case 3 -> raw.put("Cells", new BsonString("unsupported"));
            }
            var tank = Cistern.CODEC.decode(raw);
            var drops = tank.drops();
            var shell = saved(drops.getFirst());
            check(!tank.intact() && drops.size() == 1 && Cistern.sealed(shell) && Cistern.read(shell) == null
                && RecoveryShell.fits(shell) && raw.equals(RecoveryShell.read(shell, "StowageLiquid"))
                && raw.equals(Cistern.CODEC.encode(tank.clone())), "Damaged tank remains intact in quarantine " + test);
        }
    }

    private void large() throws IOException {
        var tray = create(Cabinet.CHEST);
        tray.rename("Archive");
        var nested = new BsonDocument("Field", new BsonInt32(37));
        for (int i = 0; i < 61; i++) nested = new BsonDocument("Inner", nested);
        var sample = new ItemStack(ORE, 1, nested);
        tray.items().setItemStackForSlot((short)0, sample, false);
        var inline = one(tray);
        check(!RecoveryShell.external(inline) && inline.getMetadata().getDocument(STORE).containsKey(RecoveryShell.RECOVERY)
            && sample.equals(Packed.read(inline).items().getItemStack((short)0)), "Deep native metadata travels in shallow BSON");
        var dir = Files.createTempDirectory("stowage-receipts-");
        RecoveryShell.directory(dir);
        try {
            var random = new Random(41273);
            byte[] bytes = new byte[760_000];
            for (short i = 0; i < 4; i++) {
                random.nextBytes(bytes);
                var payload = Base64.getEncoder().encodeToString(bytes);
                tray.items().setItemStackForSlot(i, paid(ORE).withMetadata("Blob", Codec.STRING, payload), false);
            }
            check(Packed.write(tray, new ItemStack(Cabinet.CHEST)) == null, "Decline an oversized elective write");
            var receipt = one(tray);
            check(RecoveryShell.external(receipt) && Packed.read(receipt).contents().equals(tray.contents()),
                "A large forced break resolves every byte, including the last slot");
            RecoveryShell.directory(null);
            check(Packed.read(receipt) == null && !RecoveryShell.claim(receipt), "No archive access means no redemption");
            RecoveryShell.directory(dir);
            try (var records = Files.list(dir)) {
                var file = records.findFirst().orElseThrow();
                var backup = Files.readAllBytes(file);
                Files.write(file, new byte[]{5, 4, 3});
                check(Packed.read(receipt) == null && !RecoveryShell.claim(receipt), "Refuse a replaced archive without spending it");
                Files.write(file, backup);
            }
            check(RecoveryShell.claim(receipt) && Packed.read(receipt) == null && !RecoveryShell.claim(receipt),
                "A file receipt cannot be spent twice");
        } finally {
            RecoveryShell.directory(null);
            try (var files = Files.list(dir)) {
                for (var file : files.toList()) Files.delete(file);
            }
            Files.delete(dir);
        }
    }
}
