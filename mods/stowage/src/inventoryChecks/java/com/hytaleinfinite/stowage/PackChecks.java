package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

/** Exercise real item metadata and slot transactions across every upgrade path. */
final class PackChecks {
    private static final List<String> TIERS = List.of("Field", "Copper", "Iron", "Gold", "Cobalt", "Adamantite");
    private static final int[] SLOTS = {27, 45, 54, 81, 108, 120}, SOCKETS = {1, 1, 2, 3, 5, 7};

    static void run(String ore, String torch) {
        var variant = new ItemStack(ore, 13, new BsonDocument("Origin", new BsonString("Foothills")));
        var light = new ItemStack(torch, 3);
        for (int i = 0; i < TIERS.size(); i++) {
            var shell = new ItemStack("Stowage_" + TIERS.get(i) + "_Pack");
            var in = Pack.read(shell);
            int end = SLOTS[i] - 1;
            check(in != null && in.items().getCapacity() == SLOTS[i] && in.sockets().getCapacity() == SOCKETS[i]
                && in.pages() == Math.ceilDiv(SLOTS[i], 27), "Capacity of " + shell.getItemId());
            in.items().setItemStackForSlot((short) end, variant, false);
            check(in.protect(end) && in.target(light, 16) && in.fit(new ItemStack(Pack.PICKUP)), "Load " + in.name());
            var loaded = in.write(shell);
            for (int j = 1; j < TIERS.size(); j++) {
                var kit = new ItemStack("Stowage_" + TIERS.get(j) + "_Kit");
                var carry = new Carry(null, null, new SimpleItemContainer((short) 1), new SimpleItemContainer((short) 1),
                    (short) 0, null);
                var source = new Slot(carry.pockets(), (short) 0);
                carry.bar().setItemStackForSlot((short) 0, loaded, false);
                carry.pockets().setItemStackForSlot((short) 0, kit, false);
                var from = carry.hand().get();
                int paid = carry.load(carry.hand(), source, 1, false);
                String path = TIERS.get(i) + " to " + TIERS.get(j);
                check(!Cargo.automatic(kit) && paid == (j > i ? 1 : 0) && ItemStack.isEmpty(source.get()) == (j > i),
                    "Kit payment " + path);
                if (j <= i) {
                    check(from == carry.hand().get() && kit.equals(source.get()), "No downgrade or replacement " + path);
                    continue;
                }
                var out = Pack.read(carry.hand().get());
                check(out.name().equals(TIERS.get(j) + " Pack") && out.items().getCapacity() == SLOTS[j]
                    && out.sockets().getCapacity() == SOCKETS[j], "Correct shell " + path);
                check(in.id().equals(out.id()) && out.protectedSlot(end) && out.fitted(Pack.PICKUP)
                    && variant.equals(out.items().getItemStack((short) end)) && Cargo.count(out.targets(), light) == 16,
                    "Contents, fittings, marks and list " + path);
            }
        }
        legacyCartridges(ore);
        migrate(variant);
        refill(light);
    }

    // Metadata alone must be sufficient when the network provider isn't present on this server.
    @SuppressWarnings("deprecation")
    private static void legacyCartridges(String ore) {
        var shell = new ItemStack(Pack.FIELD);
        var empty = new ItemStack(ore, 1, BsonDocument.parse(
            "{LatticeCell:{Items:[],Fluids:[],Counts:[],Name:'Keep the label',Charge:50}}"));
        check(Cargo.allowed(empty) && Cargo.allowed(new ItemStack(ore, 1,
            BsonDocument.parse("{LatticeTray:{Items:{}}}"))), "An empty cartridge or tray can travel");
        for (var record : List.of(
                "{LatticeCell:{Items:[{Id:'Pear'}],Counts:[5],Fluids:[]}}",
                "{LatticeCell:{Items:[],Counts:[50],Fluids:['Water']}}",
                "{LatticeCell:{Items:[],Counts:[2],Fluids:[]}}",
                "{LatticeCell:{Items:[{Id:'Pear'}],Counts:[],Fluids:[]}}",
                "{LatticeCell:{Items:[],Counts:[],Fluids:['Water']}}",
                "{LatticeTray:{Items:{'3':{Id:'Pear'}}}}",
                "{LatticePocket:{}}", "{LatticeSpace:{}}",
                "{LatticeCell:{}}", "{LatticeCell:'unknown'}", "{LatticeTray:[]}", "{LatticeTray:{Items:1}}")) {
            var paid = new ItemStack(ore, 1, BsonDocument.parse(record));
            var bag = Pack.read(shell);
            check(!Cargo.allowed(paid) && !Cargo.automatic(paid) && bag.manual(paid) == 0,
                "Never admit a paid or malformed network payload " + record);
            bag.items().setItemStackForSlot((short) 0, paid, false);
            check(bag.write(shell) == null, "A slot edit cannot introduce a cartridge");
            var old = shell.withMetadata(Pack.DATA, bag);
            var recovered = Pack.read(old);
            check(recovered != null && recovered.manual(paid) == 0 && recovered.write(old) != null
                    && paid.equals(Pack.read(recovered.write(old)).items().getItemStack((short) 0)),
                "Preserve previously saved cargo byte for byte");
            recovered.items().setItemStackForSlot((short) 1, paid, false);
            check(recovered.write(old) == null, "A retained cartridge may not multiply");
            recovered.items().clear();
            check(Pack.read(recovered.write(old)).items().isEmpty(), "Finish withdrawing an old cartridge");
        }
    }

    @SuppressWarnings("deprecation")
    private static void migrate(ItemStack variant) {
        for (var id : List.of(Pack.FIELD, Pack.IRON)) {
            var shell = new ItemStack(id);
            var before = Pack.read(shell);
            int last = before.items().getCapacity() - 1;
            before.items().setItemStackForSlot((short) last, variant, false);
            before.protect(last);
            var data = before.write(shell).getMetadata().clone();
            var old = data.getDocument("StowagePack");
            old.remove("ProtectedHigh");
            old.put("Version", new BsonInt32(1));
            var legacy = new ItemStack(id, 1, data);
            var migrated = Pack.read(legacy);
            check(migrated != null && migrated.upgrade("Stowage_Adamantite_Kit") && migrated.protectedSlot(last)
                && before.id().equals(migrated.id()), "Migrate a real version 1 shape from " + id);
            check(migrated.protect(64) && !migrated.protectedSlot(0) && migrated.protect(63)
                && migrated.protect(119) && !migrated.protectedSlot(55), "Slot 65 and 120 never alias lower slots");
            check(!migrated.protect(120) && !migrated.protectedSlot(-1), "Ignore padding on the last page");
            var saved = migrated.write(legacy);
            var back = Pack.read(saved);
            check(back.protectedSlot(63) && back.protectedSlot(64) && back.protectedSlot(119)
                && back.protectedSlot(last) && variant.equals(back.items().getItemStack((short) last)),
                "Round trip across both protection words");
            check(!old.containsKey("ProtectedHigh") && old.getInt32("Version").getValue() == 1,
                "Do not mutate the previous shell");
            for (int i = 0; i < 120; i++) {
                if (i != 64 && i != 119 && i != 118 && !back.protectedSlot(i))
                    back.items().setItemStackForSlot((short) i, variant.withQuantity(64), false);
            }
            check(back.insert(variant) == 13 && variant.equals(back.items().getItemStack((short) 118))
                && ItemStack.isEmpty(back.items().getItemStack((short) 64)) && back.insert(variant.withQuantity(64)) == 51,
                "Automatic transfers skip empty protected slots in both words");
            var damaged = saved.getMetadata().clone();
            damaged.getDocument("StowagePack").remove("ProtectedHigh");
            check(Pack.read(new ItemStack(saved.getItemId(), 1, damaged)) == null, "Refuse a truncated second word");
            damaged.getDocument("StowagePack").put("ProtectedHigh", new BsonInt64(1L << 56));
            check(Pack.read(new ItemStack(saved.getItemId(), 1, damaged)) == null, "Refuse protection beyond capacity");
            check(Pack.read(new ItemStack(Pack.IRON, 1, saved.getMetadata())) == null, "Reject a mismatched shell");
            var extra = saved.getMetadata().clone();
            extra.getDocument("StowagePack").put("FuturePocket", new BsonInt32(1));
            check(Pack.read(new ItemStack(saved.getItemId(), 1, extra)) == null, "Never discard unknown pack fields");
            var overflow = saved.getMetadata().clone();
            var slots = overflow.getDocument("StowagePack").getDocument("Items").getDocument("Items");
            slots.put("120", slots.values().iterator().next());
            check(Pack.read(new ItemStack(saved.getItemId(), 1, overflow)) == null, "Refuse out-of-bounds cargo");
        }
    }

    private static void refill(ItemStack torch) {
        var carry = new Carry(null, null, new SimpleItemContainer((short) 3), new SimpleItemContainer((short) 1),
            (short) 0, null);
        var shell = new ItemStack("Stowage_Adamantite_Pack");
        var bag = Pack.read(shell);
        var belt = new Slot(carry.bar(), (short) 1);
        var other = new ItemStack(torch.getItemId(), 12, new BsonDocument("Grade", new BsonString("Foreign")));
        bag.items().setItemStackForSlot((short) 119, torch.withQuantity(20), false);
        bag.items().setItemStackForSlot((short) 118, other, false);
        bag.items().setItemStackForSlot((short) 70, torch.withQuantity(10), false);
        bag.items().setItemStackForSlot((short) 0, torch.withQuantity(6), false);
        bag.protect(119);
        check(bag.refill(torch) == 0 && bag.fit(new ItemStack(Pack.REFILL)) && bag.target(torch, 16), "Require Refill");
        carry.bar().setItemStackForSlot((short) 0, bag.write(shell), false);
        carry.bar().setItemStackForSlot((short) 1, torch, false);
        check(carry.refill(carry.hand(), (short) 1, torch.withQuantity(2)) == 0, "Reject a changed belt stack");
        check(carry.refill(carry.hand(), (short) 1, belt.get()) == 13 && belt.get().getQuantity() == 16,
            "Refill exactly to the target across two pages");
        check(carry.refill(carry.hand(), (short) 1, belt.get()) == 0, "Repeated refill is a no-op");
        var after = Pack.read(carry.hand().get());
        check(Cargo.count(after.items(), torch) == 23 && other.equals(after.items().getItemStack((short) 118))
            && after.items().getItemStack((short) 119).getQuantity() == 20, "Preserve protected stock and variants");
        after.target(torch, 0);
        check(after.refill(torch.withQuantity(19)) == 1 && after.refill(torch) == 2 && after.refill(torch) == 0,
            "Unlisted refill respects stack limit and available stock");
    }
}
