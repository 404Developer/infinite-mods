package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

/** Check every real compartment boundary, including odd widths across skipped upgrades. */
final class StoreChecks {
    private static final int[] GENERAL = {27, 45, 54, 81, 108, 132};
    private static final int[][] LIMITS = {
        {32, 53, 64, 96, 128, 160}, {16, 27, 32, 48, 64, 80},
        {10, 17, 20, 30, 40, 50}, {8, 13, 16, 24, 32, 40}
    };

    @SuppressWarnings("deprecation")
    private static Cabinet create(String kind) {
        var result = Cabinet.CODEC.decode(new BsonDocument("Kind", new BsonString(kind)));
        result.id = UUID.randomUUID();
        return result;
    }

    static void run(String ore, String torch) {
        check(StoreKind.blocks().size() == 50, "All 49 stores and the controller");
        var supply = new ItemStack(ore, 64);
        var other = new ItemStack(torch, 20);
        for (String id : StoreKind.blocks()) {
            var store = create(id);
            var spec = store.spec();
            int tier = StoreKind.TIERS.indexOf(spec.tier());
            check(store.available(), id + " template");
            if (spec.armoury() || spec.compact()) {
                check(store.put(supply, true) == 0 && store.put(supply, false) == 0, id + " rejects unlisted ore");
                continue;
            }
            if (store.controller()) {
                check(store.slots() == 0 && store.put(supply, false) == 0 && Packed.drops(store).isEmpty(), "No hidden stock");
                continue;
            }
            int width = spec.divided() ? LIMITS[spec.compartments() - 1][tier] : GENERAL[tier];
            check(spec.stacks() == width && store.slots() == width * spec.compartments(), id + " native tray");
            store.rename("Ore store");
            store.cycle(Direction.NORTH);
            for (int p = 0; p < spec.compartments(); p++) {
                var item = p % 2 == 0 ? supply : other;
                var mismatch = p % 2 == 0 ? other : supply;
                if (spec.divided()) {
                    check(store.toggleLock(p, item) && store.put(p, mismatch, true) == 0, id + " lock " + p);
                    store.toggleDisplay(p);
                }
                for (int i = 0; i < width; i++) {
                    if (store.put(p, item, false) != item.getQuantity()) throw new AssertionError(id + " early limit " + i);
                }
                check(store.count(p) == width * item.getQuantity() && store.put(p, item, true) == 0
                    && store.put(p, item, false) == 0, id + " exact limit " + p);
            }
            check(store.sort() && store.intact(), id + " sort");
            for (int to = 1; to < GENERAL.length; to++) {
                var target = spec.upgrade(StoreKind.kit(StoreKind.TIERS.get(to)));
                if (to <= tier || spec.family() == StoreKind.Family.DRAWER) {
                    check(target == null, id + " no invalid tier " + to);
                    continue;
                }
                var bigger = store.resized(target);
                check(bigger != null && bigger.spec() == target && bigger.id().equals(store.id())
                    && bigger.name().equals(store.name()) && bigger.closed(Direction.NORTH) == 1
                    && bigger.contents().equals(store.contents()), id + " upgrade to " + to);
                for (int p = 0; p < spec.compartments(); p++) {
                    check(bigger.count(p) == store.count(p) && bigger.locked(p) == store.locked(p)
                        && bigger.hidden(p) == store.hidden(p), id + " retained compartment " + p);
                }
            }
            var encoded = Packed.write(store, new ItemStack(id));
            var loaded = Packed.read(encoded);
            check(encoded != null && loaded != null && loaded.contents().equals(store.contents())
                && loaded.id().equals(store.id()) && loaded.name().equals("Ore store")
                && loaded.closed(Direction.NORTH) == 1, id + " round trip");
            check(!Cargo.allowed(encoded) && Containers.holdsItems(encoded) && !Cargo.automatic(encoded),
                id + " transit shell cannot nest");
            var drops = Packed.drops(store);
            if (store.contents().size() > 27 || spec.family() == StoreKind.Family.TRUNK) {
                check(drops.size() == 1 && Packed.read(drops.getFirst()).contents().equals(store.contents()), id + " dense drop");
            } else check(drops.size() == 1 + store.contents().size(), id + " loose stock and one shell");
            if (spec.family() == StoreKind.Family.TRUNK) check(!Cargo.allowed(new ItemStack(id)), id + " no empty trunk nesting");
        }
        var drawer = create("Stowage_Drawer_4");
        drawer.toggleLock(3, supply);
        check(drawer.put(supply, true) == 64 && drawer.count(3) == 0 && drawer.put(supply, false) == 64
            && drawer.count(0) == 0 && drawer.count(3) == 64, "Locked last front wins over vacant first front");
        var example = supply.withQuantity(1);
        check(drawer.take(64, i -> true, false).equals(supply) && drawer.sample(3).equals(example)
            && drawer.contents().isEmpty() && drawer.locked(3), "Remember empty last front without a real item");
        var chest = create(Cabinet.CHEST);
        chest.pair(UUID.randomUUID(), Direction.WEST);
        var saved = Packed.write(chest, new ItemStack(Cabinet.CHEST));
        check(Packed.read(saved).partner() == null && chest.partner() != null, "Never carry a pair link");
        check(!Cargo.automatic(new ItemStack(Packed.TAPE)) && !Cargo.automatic(new ItemStack(Packed.STRONG)), "Reserve tools");
        rejectDamaged(saved);
        var paid = new ItemStack(ore, 1, BsonDocument.parse("{LatticeCell:{Items:[],Counts:[50],Fluids:['Water']}}"));
        var legacy = create(Cabinet.CHEST);
        legacy.items().setItemStackForSlot((short) 0, paid, false);
        var recovered = Packed.read(Packed.write(legacy, new ItemStack(Cabinet.CHEST)));
        check(recovered != null && recovered.intact() && recovered.put(paid, true) == 0
            && paid.equals(recovered.take(1, paid::equals, false)) && recovered.contents().isEmpty()
            && recovered.put(paid, false) == 0, "A pre-existing loaded cell can leave a tray exactly once");
    }

    @SuppressWarnings("deprecation")
    private static void rejectDamaged(ItemStack saved) {
        for (String key : List.of("Items", "Id", "Version", "Kind")) {
            var data = saved.getMetadata().clone();
            data.getDocument("StowageStore").remove(key);
            check(Packed.read(new ItemStack(Cabinet.CHEST, 1, data)) == null, "Missing " + key);
        }
        var data = saved.getMetadata().clone();
        data.getDocument("StowageStore").put("Version", new BsonInt32(99));
        check(Packed.read(new ItemStack(Cabinet.CHEST, 1, data)) == null, "Newer payload");
        check(Packed.read(new ItemStack(Cabinet.DRAWER, 1, saved.getMetadata())) == null
            && Packed.read(saved.withQuantity(2)) == null, "Reject substituted and stacked shells");
    }
}
