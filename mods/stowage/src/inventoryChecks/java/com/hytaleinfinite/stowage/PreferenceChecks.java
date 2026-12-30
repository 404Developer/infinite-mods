package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import java.util.UUID;
import org.bson.BsonInt32;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class PreferenceChecks {
    @SuppressWarnings("deprecation")
    static void run(String ore) {
        for (int limit : new int[]{28, 40}) {
            var prefix = "x".repeat(limit - 1);
            check(StoreControls.bounded(prefix + "📦", limit).equals(prefix)
                && StoreControls.bounded("📦" + prefix, limit).equals("📦" + prefix.substring(1)),
                "Leave a complete character at a name or search boundary");
        }
        var blank = new ItemStack(StorePreset.CARD);
        check(StorePreset.blank(blank) && StorePreset.read(blank) == null && !Cargo.automatic(blank),
            "A card stays out of automatic cargo");
        check(!Cargo.automatic(new ItemStack(StoreKind.kit("Field"))) && !Pack.read(new ItemStack(Pack.FIELD))
            .upgrade(StoreKind.kit("Field")), "Field Kit is only for a native chest");
        for (int sort = 0; sort < StorePreset.SORTS.size(); sort++) {
            for (int options = 0; options < 8; options++) {
                var choice = new StorePreset("Workshop", sort, options);
                var card = choice.write(blank);
                var read = StorePreset.read(card);
                check(read != null && read.order() == sort && read.name().equals("Workshop")
                    && read.has(1) == choice.has(1) && read.has(2) == choice.has(2) && read.has(4) == choice.has(4),
                    "Portable preset sort " + sort + " and flags " + options);
            }
        }
        var original = new StorePreset("Travel", 2, 7);
        var saved = original.write(blank);
        check(saved.getMetadata().getDocument("StowagePreset").size() == 4, "Only bounded settings travel");
        for (String name : new String[]{"", "  ", "X".repeat(25), "Two\nlines", "Test\u202e"}) {
            check(original.named(name).write(saved) == null && StorePreset.read(saved).name().equals("Travel"),
                "Invalid preset name cannot replace a good card");
        }
        for (String field : new String[]{"Version", "Order", "Options", "Extra", "Name"}) {
            var data = saved.getMetadata().clone();
            data.getDocument("StowagePreset").put(field, field.equals("Name") ? new BsonString("x".repeat(800))
                : new BsonInt32(99));
            var broken = new ItemStack(StorePreset.CARD, 1, data);
            check(StorePreset.read(broken) == null && original.write(broken) == null, "Preserve invalid " + field);
        }
        var user = new StorePreferences();
        var id = UUID.randomUUID();
        var second = UUID.randomUUID();
        user.remember(id, "red", true);
        check(user.query(id).isEmpty() && !user.controls(id, false), "No implicit memory");
        check(user.save(null, original) && user.save(second, StorePreset.STANDARD), "Defaults and override");
        user.remember(id, "iron", true);
        user.remember(second, "ore", true);
        var loaded = StorePreferences.CODEC.decode(StorePreferences.CODEC.encode(user));
        check(loaded.query(id).equals("iron") && loaded.controls(id, false) && loaded.preset(id).order() == 2
            && loaded.preset(id).has(StorePreset.HOTBAR), "Restore a user's search, open tab and priority");
        check(loaded.query(second).isEmpty() && !loaded.controls(second, false) && loaded.custom(second)
            && !loaded.preset(second).has(StorePreset.HOTBAR), "Local override takes precedence");
        var other = new StorePreferences();
        check(other.query(id).isBlank() && !other.custom(second), "Independent viewers");
        var copy = loaded.clone();
        copy.forget(second);
        check(loaded.custom(second) && !copy.custom(second) && copy.preset(second).name().equals("Travel"),
            "Cloned settings are independent");
        loaded.save(null, original.next());
        check(loaded.query(id).equals("iron") && loaded.controls(id, false), "Sort change retains view history");
        loaded.save(null, original.toggle(StorePreset.TAB));
        loaded.save(null, original);
        check(loaded.query(id).equals("iron") && !loaded.controls(id, false), "Erase tab memory independently");
        loaded.save(null, StorePreset.STANDARD);
        loaded.save(null, original);
        check(loaded.query(id).isEmpty(), "Turning off search memory erases passive history");
        check(!loaded.save(second, new StorePreset("x".repeat(25), 0, 0)) && loaded.custom(second),
            "Reject oversized preset without replacing the override");
        for (int i = 0; i < 63; i++) check(loaded.save(UUID.randomUUID(), original), "Bounded override " + i);
        check(!loaded.save(id, original) && loaded.custom(second), "A full override list preserves earlier entries");
        var full = loaded.clone();
        var oldest = full.oldestIfFull();
        check(second.equals(oldest) && !full.replaceOldest(oldest, id, original.named(""))
            && full.custom(second), "Review the oldest override without deleting it on invalid input");
        full.save(second, original);
        check(!full.replaceOldest(oldest, id, original) && full.custom(second) && !full.custom(id),
            "Do not replace an override updated after the prompt");
        var offered = full.oldestIfFull();
        check(full.replaceOldest(offered, id, original) && !full.custom(offered) && full.custom(id)
            && full.custom(second) && !full.replaceOldest(offered, id, original), "Replace the confirmed override once");
        loaded.forget(second);
        check(loaded.save(id, original), "Reusing a cleared override");
        for (boolean hotbar : new boolean[]{true, false}) {
            var bar = new SimpleItemContainer((short) 1);
            var pockets = new SimpleItemContainer((short) 1);
            var carry = new Carry(null, null, bar, pockets, (short) 0, null);
            var to = carry.receiver(hotbar);
            check(to.insert(new ItemStack(ore), false) == 1 && (hotbar ? pockets : bar).isEmpty()
                && !(hotbar ? bar : pockets).isEmpty(), "Withdrawal destination follows player priority");
        }
    }
}
