package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.stowage.Finish.Shade;
import static com.hytaleinfinite.stowage.InventoryChecks.check;
import org.bson.BsonDocument;
import org.bson.BsonString;

final class CanvasChecks {
    private CanvasChecks() {}

    @SuppressWarnings("deprecation")
    private static void migration(ItemStack ore) {
        for (var id : java.util.List.of(Pack.FIELD, Pack.IRON)) {
            var original = new ItemStack(id);
            var bag = Pack.read(original);
            int last = bag.items().getCapacity() - 1;
            bag.protect(last);
            bag.items().setItemStackForSlot((short)last, ore, false);
            var data = bag.write(original).getMetadata().clone();
            data.put("Maker", new BsonString("River"));
            var payload = data.getDocument("StowagePack");
            payload.remove("ProtectedHigh");
            payload.put("Version", new org.bson.BsonInt32(1));
            var legacy = new ItemStack(id, 1, data);
            var migrated = Pack.read(legacy);
            var coloured = migrated.recolour(legacy, Shade.Orange, Shade.Blue);
            var next = Pack.read(coloured);
            check(next != null && next.id().equals(bag.id()) && next.protectedSlot(last)
                && ore.equals(next.items().getItemStack((short)last)) && next.trim() == Shade.Blue
                && next.shade() == Shade.Orange && coloured.getMetadata().getString("Maker").getValue().equals("River"),
                "Migrate a loaded original " + id + " directly to two colours");
            var clean = next.recolour(coloured, Shade.Natural, Shade.Natural);
            check(id.equals(clean.getItemId()) && Pack.read(clean).id().equals(bag.id())
                && ore.equals(Pack.read(clean).items().getItemStack((short)last))
                && payload.getInt32("Version").getValue() == 1 && !payload.containsKey("ProtectedHigh"),
                "Wash back to original ID without altering migration input");
        }
    }

    static void run(String metal) {
        var ore = new ItemStack(metal, 13);
        migration(ore);
        check(PackCanvas.SHELLS.size() == 294 && PackCanvas.SHELLS.keySet().stream().filter(id -> !id.startsWith("*")).count() == 42,
            "42 original pack IDs and six independent trim states on each");
        check(Pack.read(new ItemStack("*Stowage_Iron_Pack_State_TrimUnknown")) == null, "Unknown native state has no inventory");
        for (var entry : PackCanvas.SHELLS.entrySet()) {
            var shell = new ItemStack(entry.getKey());
            var canvas = entry.getValue();
            var pack = Pack.read(shell);
            check(pack != null && pack.shade() == canvas.shade() && pack.trim() == canvas.trim(), "Read native canvas " + entry.getKey());
            pack.rename("Summit");
            pack.protect(8);
            pack.fit(new ItemStack(Pack.DEPOSIT));
            pack.items().setItemStackForSlot((short) 8, ore, false);
            var tooltip = pack.write(shell).getFromMetadataOrNull(
                com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata.KEYED_CODEC);
            check(tooltip != null && "Summit".equals(tooltip.getName().getRawText())
                && tooltip.getDescription().getRawText().contains("13 x "), "Wearable has name and cargo preview");
            for (var shade : PackCanvas.SWATCHES) for (var trim : PackCanvas.SWATCHES) {
                var dyed = pack.recolour(shell, shade, trim);
                var result = Pack.read(dyed);
                check(result != null && result.shade() == shade && result.trim() == trim && pack.id().equals(result.id()) && result.name().equals("Summit")
                    && result.fitted(Pack.DEPOSIT) && result.protectedSlot(8) && ore.equals(result.items().getItemStack((short) 8))
                    && result.items().getCapacity() == pack.items().getCapacity() && result.sockets().getCapacity() == pack.sockets().getCapacity(),
                    "Canvas round trip " + entry.getKey() + " -> " + shade + "/" + trim);
            }
            check(pack.shade() == canvas.shade() && pack.trim() == canvas.trim()
                && pack.recolour(shell, Shade.Blackwood, Shade.Red) == null
                && pack.recolour(shell, Shade.Red, Shade.Blackwood) == null, "Fabric only and detached preview");
            if (pack.upgrade("Stowage_Adamantite_Kit")) {
                var upgraded = Pack.read(pack.write(shell));
                check(upgraded.shade() == canvas.shade() && upgraded.trim() == canvas.trim() && upgraded.items().getCapacity() == 120, "Loaded upgrade keeps dye");
            }
        }
        var bar = new SimpleItemContainer((short) 9);
        var pockets = new SimpleItemContainer((short) 12);
        var carry = new Carry(null, null, bar, pockets, (short) 0, null);
        var stack = new ItemStack(Pack.FIELD);
        var red = new ItemStack(Finish.RED, 2);
        var odd = new ItemStack(Finish.BLUE, 1, new BsonDocument("Origin", new BsonString("rare")));
        bar.setItemStackForSlot((short) 0, stack, false);
        bar.setItemStackForSlot((short) 1, red, false);
        pockets.setItemStackForSlot((short) 0, odd, false);
        PackCanvas.paint(carry, carry.hand(), stack, Shade.Violet, Shade.Natural);
        check(carry.hand().get() == stack && bar.getItemStack((short) 1) == red && pockets.getItemStack((short) 0) == odd,
            "No partial charges or named ingredients");
        pockets.setItemStackForSlot((short) 1, new ItemStack(Finish.BLUE), false);
        PackCanvas.paint(carry, carry.hand(), stack, Shade.Violet, Shade.Blue);
        check(carry.hand().get() == stack && bar.getItemStack((short) 1) == red
            && Cargo.count(pockets, new ItemStack(Finish.BLUE)) == 1, "Two surfaces need two plain blue flowers");
        PackCanvas.paint(carry, carry.hand(), stack, Shade.Violet, Shade.Natural);
        var dyed = carry.hand().get();
        check(Pack.read(dyed).shade() == Shade.Violet && bar.getItemStack((short) 1).getQuantity() == 1
            && ItemStack.isEmpty(pockets.getItemStack((short) 1)), "One of each primary paid across both inventories");
        PackCanvas.paint(carry, carry.hand(), stack, Shade.Red, Shade.Natural);
        check(carry.hand().get() == dyed && bar.getItemStack((short) 1).getQuantity() == 1, "Repeated and stale attempts spend nothing");
        pockets.setItemStackForSlot((short) 2, new ItemStack(Finish.CLOTH), false);
        PackCanvas.paint(carry, carry.hand(), dyed, Shade.Natural, Shade.Natural);
        check(Pack.FIELD.equals(carry.hand().get().getItemId()) && ItemStack.isEmpty(pockets.getItemStack((short) 2))
            && Pack.read(dyed).id().equals(Pack.read(carry.hand().get()).id()), "Wash to original shell and preserve identity");
        var plain = carry.hand().get();
        var both = PackCanvas.bill(Pack.read(plain), Shade.Orange, Shade.Violet);
        check(both.equals(java.util.Map.of(Finish.RED,2,Finish.YELLOW,1,Finish.BLUE,1)), "Aggregate overlapping dye mixtures");
        var ink = new ItemStack(Finish.BLUE);
        bar.setItemStackForSlot((short) 2, ink, false);
        PackCanvas.paint(carry, carry.hand(), plain, Shade.Natural, Shade.Blue);
        var edged = carry.hand().get();
        check(edged.getItemId().equals("*Stowage_Field_Pack_State_TrimBlue") && Pack.read(edged).trim() == Shade.Blue
            && Pack.read(edged).shade() == Shade.Natural && ItemStack.isEmpty(bar.getItemStack((short) 2)), "Trim-only native state");
        check(PackCanvas.bill(Pack.read(edged), Shade.Natural, Shade.Blue).isEmpty()
            && PackCanvas.bill(Pack.read(edged), Shade.Natural, Shade.Natural).equals(java.util.Map.of(Finish.CLOTH,1)),
            "No charge for matching trim or an unchanged natural body");
        var paid = Materials.spend(carry, java.util.Map.of(Finish.RED, 1), () -> false);
        check(!paid && Cargo.count(pockets, red) + Cargo.count(bar, red) == 1, "Declined action returns every material");
    }
}
