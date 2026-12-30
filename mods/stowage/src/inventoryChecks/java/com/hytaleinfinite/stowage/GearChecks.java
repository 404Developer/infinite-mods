package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class GearChecks {
    private GearChecks() {}

    @SuppressWarnings("deprecation")
    static void run(String metal, String light) {
        var ore = new ItemStack(metal, 4);
        var tagged = new ItemStack(metal, 2, new BsonDocument("Origin", new BsonString("Foothills")));
        var torch = new ItemStack(light, 11);
        NestedChecks.run(torch);
        var divided = Cabinet.CODEC.decode(new BsonDocument("Kind", new BsonString("Stowage_Field_Limited_Barrel_3")));
        divided.id = java.util.UUID.randomUUID();
        check(divided.put(0, ore, false) == 4 && divided.put(2, torch, false) == 11,
            "Seed a limited barrel with an empty middle compartment");
        check(Collectors.intake(divided, torch) == 11 && divided.count(2) == 22 && divided.count(1) == 0,
            "Collectors prioritise a matching third front");
        check(Collectors.intake(divided, tagged) == 2 && divided.count(1) == 2 && divided.count(0) == 4,
            "Collectors can use an empty middle front for a different variant");
        for (int size : new int[] {0, 1, 23, 24, 25, 47, 48, 49, 192, 2051}) {
            var seen = new java.util.BitSet();
            for (int pulse = 0; pulse * 24 < size; pulse++) {
                int first = Collectors.firstCandidate(10L * (pulse + 17), size);
                for (int i = 0; i < Math.min(size, 24); i++) seen.set((first + i) % size);
            }
            check(seen.cardinality() == size, "Rejected drops cannot permanently starve the tail of a pile of " + size);
        }
        var shell = new ItemStack("Stowage_Adamantite_Pack");
        var childShell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        check(bag.rename("Day trip") && !bag.rename("  ") && !bag.rename("bad\nname")
            && !bag.rename("q".repeat(33)) && Pack.read(bag.write(shell)).name().equals("Day trip"), "Bounded pack label");
        check(bag.rename("") && Pack.read(bag.write(shell)).name().equals("Adamantite Pack"), "Clear pack label");
        check(bag.manual(childShell) == 0, "Unfitted nesting refused");
        check(bag.fit(new ItemStack(Fitting.NEST.id)) && bag.fit(new ItemStack(Fitting.PICKUP.upgrade)), "Fit nesting and pickup");
        check(!bag.fit(new ItemStack(Pack.PICKUP)), "A basic and advanced fitting share their role");
        check(bag.fitted(Pack.PICKUP) && bag.fitted(Fitting.PICKUP.upgrade), "An upgraded fitting serves both queries");
        var rule = new FittingRule();
        check(rule.sample(tagged, 9) && !rule.sample(tagged, 9) && !rule.sample(shell, 9), "Sample is unique and non-portable");
        check(bag.configure((short) 1, rule) && bag.pickup(ore) == 0 && bag.pickup(tagged) == 2, "Exact sample retains item data");
        rule.mode = FittingRule.Mode.TYPE;
        check(bag.configure((short) 1, rule) && bag.pickup(ore) == 4 && bag.pickup(torch) == 0, "Type ignores data");
        rule.deny = true;
        check(bag.configure((short) 1, rule) && bag.pickup(ore) == 0 && bag.pickup(torch) == 11, "Deny inverts the sample set");
        rule.paused = true;
        check(bag.configure((short) 1, rule) && !bag.fitted(Pack.PICKUP) && bag.pickup(torch) == 0, "Paused pickup retains settings");
        check(!bag.fit(new ItemStack(Pack.PICKUP)), "Paused fitting keeps its socket role");
        rule.paused = rule.deny = false;
        rule.mode = FittingRule.Mode.DATA;
        check(rule.write(new ItemStack(Pack.PICKUP)) == null && bag.configure((short) 1, rule), "Advanced modes require an advanced fitting");
        check(bag.pickup(ore) == 0 && bag.pickup(tagged) == tagged.getQuantity(), "Compare item metadata separately");
        rule.mode = FittingRule.Mode.STOCK;
        check(bag.configure((short) 1, rule) && bag.pickup(torch) == torch.getQuantity(), "Existing stock rule");
        check(Fitting.swap(bag.sockets(), (short) 1, (short) 5)
            && Fitting.PICKUP.index(Pack.read(bag.write(shell)).sockets()) == 5, "Reorder retains settings");
        var original = bag.sockets().getItemStack((short) 5);
        var bad = original.getMetadata().clone();
        bad.getDocument("StowageFitting").put("Future", new BsonInt32(1));
        var unknown = new ItemStack(original.getItemId(), 1, bad);
        check(FittingRule.read(unknown) == null && !Pack.fitting(unknown), "No lossy read of a future fitting");
        bag.sockets().setItemStackForSlot((short) 5, unknown, false);
        check(bag.write(shell) == null, "Reject a corrupt socket on write");
        bag.sockets().setItemStackForSlot((short) 5, original, false);
        check(bag.fit(new ItemStack(Fitting.INPUT.id)) && bag.fit(new ItemStack(Fitting.OUTPUT.id)), "Separate input and output rules");
        var filter = new FittingRule();
        check(filter.sample(ore, 4) && bag.configure(Fitting.INPUT.index(bag.sockets()), filter)
            && bag.manual(torch) == 0 && bag.insert(tagged) == 0 && bag.insert(ore) == 4, "Deliberate and automatic intake respect filter");
        filter.deny = true;
        check(bag.configure(Fitting.OUTPUT.index(bag.sockets()), filter) && !bag.output(ore) && bag.output(tagged), "Independent output filter");
        for (var id : Fitting.ITEMS.keySet()) {
            var module = new ItemStack(id);
            check(FittingRule.read(module) != null && !Cargo.automatic(module), "Safe role " + id);
            if (Fitting.type(module).filter) {
                var limits = new FittingRule();
                int n = FittingRule.limit(module);
                for (int i = 0; i < n; i++) {
                    check(limits.sample(new ItemStack(metal, 1, new BsonDocument("Lot", new BsonInt32(i))), n), "Sample slot " + i);
                }
                check(!limits.sample(torch, n) && limits.write(module) != null, "Bounded sample count " + id);
                var active = new SimpleItemContainer((short) 1);
                active.setItemStackForSlot((short) 0, limits.write(module), false);
                var editor = new GearPanel();
                editor.enter("");
                for (int i = n - 1; i >= 0; i--) {
                    editor.edit(active, "RigSamples", null, i, true);
                    var saved = FittingRule.read(active.getItemStack((short) 0));
                    check(editor.changed() && saved != null && ItemStack.isEmpty(saved.samples.getItemStack((short) i)),
                        "Remove sample " + i + " from " + id);
                }
            }
        }
        for (var role : new Fitting[]{Fitting.INPUT, Fitting.REFILL, Fitting.CONSUMABLE, Fitting.TOOL}) {
            for (var id : new String[]{role.id, role.upgrade}) {
                var module = new ItemStack(id);
                var old = FittingRule.read(module);
                old.samples = new SimpleItemContainer((short) 9);
                int last = role.advanced(module) ? 8 : 3;
                old.mode = FittingRule.Mode.EXACT;
                old.samples.setItemStackForSlot((short) last, ore.withQuantity(1), false);
                var migrated = FittingRule.read(module.withMetadata(FittingRule.DATA, old));
                int advertised = switch (role) {
                    case INPUT -> last == 8 ? 16 : 9;
                    case REFILL -> last == 8 ? 12 : 6;
                    case CONSUMABLE -> last == 8 ? 8 : 4;
                    default -> 8;
                };
                check(FittingRule.limit(module) == advertised && migrated != null && migrated.matches(ore, null)
                    && !migrated.matches(tagged, null) && migrated.visibleSamples(module) == Math.max(last + 1, advertised)
                    && migrated.write(module) != null, "Preserve old sample at " + last + " for " + id);
                if (last == 8 && advertised == 8) {
                    var oldTray = new SimpleItemContainer((short) 1);
                    oldTray.setItemStackForSlot((short) 0, migrated.write(module), false);
                    var editor = new GearPanel();
                    editor.enter("");
                    editor.edit(oldTray, "RigSamples", null, 8, true);
                    var cleared = FittingRule.read(oldTray.getItemStack((short) 0));
                    check(editor.changed() && cleared != null && cleared.visibleSamples(module) == 8 && cleared.samples.isEmpty(),
                        "Ninth legacy sample is removable but cannot be refilled");
                }
            }
        }

        var outer = Pack.read(shell);
        var child = Pack.read(childShell);
        check(child.fit(new ItemStack(Pack.PICKUP)) && child.target(torch, 16), "Child pickup and packing list");
        var object = child.write(childShell);
        check(outer.fit(new ItemStack(Fitting.NEST.id)) && outer.fit(new ItemStack(Pack.PICKUP))
            && outer.target(torch, 16), "Outer pack options");
        check(outer.manual(object) == 1 && outer.manual(object) == 0 && outer.manual(outer.write(shell)) == 0,
            "Unique child, never self");
        check(!outer.removable((short) 0), "Cannot remove occupied nesting");
        var nesting = new FittingRule();
        nesting.paused = true;
        check(!outer.configure((short) 0, nesting), "Cannot disable occupied nesting");
        nesting.paused = false;
        nesting.childFirst = true;
        check(outer.configure((short) 0, nesting) && outer.pickup(torch) == 11 && Cargo.count(outer.items(), torch) == 0,
            "Children first");
        check(Cargo.count(Pack.read(outer.items().getItemStack((short) 0)).items(), torch) == 11, "Only one child credit");
        check(outer.protect(0) && outer.pickup(torch) == 11 && Cargo.count(outer.items(), torch) == 11,
            "Protected child bypassed");
        var second = Pack.read(childShell);
        check(second.fit(new ItemStack(Fitting.NEST.id)) && outer.manual(second.write(childShell)) == 0,
            "Child cannot provide another nesting socket");
        check(outer.manual(childShell) == 1 && outer.write(shell) != null, "Assign blank child a stable identity");
        var pocket = new SimpleItemContainer((short) 2);
        var root = new ReturnTrip.Slot(pocket, (short) 0);
        pocket.setItemStackForSlot((short) 0, outer.write(shell), false);
        var held = root.child(root.get(), (short) 0);
        var rival = root.child(root.get(), (short) 0);
        var before = held.get();
        var edit = Pack.read(before);
        check(edit.manual(ore) == 4 && held.replace(before, edit.write(before)), "Commit nested edit through actual parent slot");
        check(rival.get() == null && !rival.replace(before, edit.write(before)), "Earlier editor expires with the parent");
        check(Cargo.count(Pack.read(Pack.read(root.get()).items().getItemStack((short) 0)).items(), ore) == 4,
            "One visible child debit and credit");
        check(held.child(held.get(), (short) 0) == null, "No third-level editor");
        check(held.get() != null && Pack.read(held.get()).fit(new ItemStack(Fitting.NEST.id)), "Detached invalid configuration exists");
        var unsafe = Pack.read(held.get());
        unsafe.fit(new ItemStack(Fitting.NEST.id));
        check(!held.replace(held.get(), unsafe.write(held.get())) && held.get() != null, "Invalid child edit rolls back");
        pocket.setItemStackForSlot((short) 0, shell, false);
        check(held.get() == null, "Moving the outer pack ends the inner session");
    }
}
