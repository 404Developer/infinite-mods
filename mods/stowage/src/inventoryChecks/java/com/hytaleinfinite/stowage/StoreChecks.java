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

    private static void joined(String ore, String torch) {
        var a=create(Cabinet.CHEST);
        var b=create(Cabinet.CHEST);
        var order=java.util.Comparator.comparing(ItemStack::getItemId);
        check(!Cabinet.sortPair(a,b,order),"Unpaired trays do not share a sorting operation");
        a.pair(b.id(),com.hytaleinfinite.api.world.Direction.EAST);
        b.pair(a.id(),com.hytaleinfinite.api.world.Direction.WEST);
        a.plan("Reserve",0,new ItemStack(torch));
        b.plan("Exclude",9,null);
        b.items().setItemStackForSlot((short)9,new ItemStack(torch,18),false);
        var oreStack=new ItemStack(ore,46);
        a.items().setItemStackForSlot((short)19,oreStack,false);
        b.items().setItemStackForSlot((short)17,new ItemStack(ore,23),false);
        var aa=a.clone();
        var bb=b.clone();
        check(Cabinet.sortPair(aa,bb,order) && aa.count(0)==69 && bb.count(0)==18
            && ItemStack.isEmpty(aa.items().getItemStack((short)0))
            && aa.items().getItemStack((short)1).getQuantity()==64 && aa.items().getItemStack((short)2).getQuantity()==5
            && bb.items().getItemStack((short)9).getQuantity()==18,"Combined sorting respects reserved and excluded slots");
        check(oreStack.equals(a.items().getItemStack((short)19)) && b.count(0)==41,"Pair sort trial does not touch real stock");
        var gear=b.gear();
        gear.setItemStackForSlot((short)0,new ItemStack(StackScale.EIGHT.id),false);
        check(b.gear(gear),"Scale a single physical half");
        for (int i=0;i<8;i++) check(b.put(new ItemStack(ore,64),false)==64,"Pay scaled half");
        aa=a.clone();
        bb=b.clone();
        check(Cabinet.sortPair(aa,bb,order) && aa.count(0)+bb.count(0)==599 && bb.count(0)>=18,
            "Mixed-capacity joined trays conserve counted units");
    }

    private static void cards(String ore, String torch) {
        var blank = new ItemStack(StorePreset.CARD);
        var preset = new StorePreset("Personal",2,7);
        var card = preset.write(blank);
        var source = create("Stowage_Adamantite_Barrel");
        var oreSample = new ItemStack(ore,7);
        source.plan("Reserve",3,oreSample);
        source.plan("Remember",5,oreSample);
        source.plan("Exclude",7,null);
        source.plan("Exhibit",5,null);
        source.plan("TurnIcon",5,null);
        var combined = SlotCard.write(card,source.plan());
        var slots = SlotCard.read(combined);
        check(slots!=null && slots.reserved(3) && slots.fixed(7) && slots.sample(5).getQuantity()==1
            && "Personal".equals(StorePreset.read(combined).name()), "Save samples separately from private preferences");
        var changed = preset.next().write(combined);
        check(SlotCard.read(changed).fixed(7) && StorePreset.read(changed).order()==3,
            "Writing preferences preserves existing tray settings");
        var small = create(Cabinet.CHEST);
        var current = new ItemStack(torch,14);
        small.items().setItemStackForSlot((short)3,current,false);
        check(!small.importPlan(slots,small.revision()) && small.plan()==null
            && current.equals(small.items().getItemStack((short)3)), "Cannot reserve a different item over paid stock");
        small.items().setItemStackForSlot((short)3,oreSample,false);
        long rev = small.revision();
        check(small.importPlan(slots,rev) && small.reserved(3) && small.excluded(7)
            && small.displaySlot()==5 && small.displayTurn()==1 && small.items().getCapacity()==27
            && small.remembered(5).getItemId().equals(ore) && oreSample.equals(small.items().getItemStack((short)3))
            && ItemStack.isEmpty(small.items().getItemStack((short)5)), "Import to a smaller tray without creating any sample stock");
        check(!small.importPlan(slots,rev),"Changed tray rejects stale confirmation");
        var saved = Packed.read(Packed.write(small,new ItemStack(Cabinet.CHEST)));
        check(saved!=null && saved.reserved(3) && saved.excluded(7) && saved.displayTurn()==1
            && oreSample.equals(saved.items().getItemStack((short)3)),"A transferred layout survives breaking and replacement");
        source.plan("Exclude",131,null);
        check(!small.importPlan(source.plan(),small.revision()) && small.excluded(7),"Never truncate a configured far slot");
        var old = SlotCard.read(combined);
        check(!old.fixed(131),"Source edits cannot mutate saved templates");
        source.plan("Remember",0,combined);
        check(SlotCard.write(combined,source.plan())==null,"Never nest a saved card as a sample");
    }

    static void run(String ore, String torch) {
        cards(ore,torch);
        joined(ore,torch);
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
            var broken = Packed.read(drops.getFirst());
            check(drops.size() == 1 && broken != null && broken.contents().equals(store.contents())
                && broken.name().equals("Ore store") && broken.closed(Direction.NORTH) == 1,
                id + " break preserves the configured store and every item");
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
