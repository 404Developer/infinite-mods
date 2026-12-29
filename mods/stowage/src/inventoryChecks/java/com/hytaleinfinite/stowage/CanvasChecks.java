package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.stowage.Finish.Shade;
import static com.hytaleinfinite.stowage.InventoryChecks.check;
import org.bson.BsonDocument;
import org.bson.BsonString;

final class CanvasChecks {
    private CanvasChecks() {}

    static void run(String metal) {
        var ore = new ItemStack(metal, 13);
        check(PackCanvas.SHELLS.size() == 42, "42 legitimate fabric and grade combinations");
        for (var entry : PackCanvas.SHELLS.entrySet()) {
            var shell = new ItemStack(entry.getKey());
            var canvas = entry.getValue();
            var pack = Pack.read(shell);
            check(pack != null && pack.shade() == canvas.shade(), "Read native canvas " + entry.getKey());
            pack.rename("Summit");
            pack.protect(8);
            pack.fit(new ItemStack(Pack.DEPOSIT));
            pack.items().setItemStackForSlot((short) 8, ore, false);
            var tooltip = pack.write(shell).getFromMetadataOrNull(
                com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata.KEYED_CODEC);
            check(tooltip != null && "Summit".equals(tooltip.getName().getRawText())
                && tooltip.getDescription().getRawText().contains("13 x "), "Wearable has name and cargo preview");
            for (var shade : PackCanvas.SWATCHES) {
                var dyed = pack.recolour(shell, shade);
                var result = Pack.read(dyed);
                check(result != null && result.shade() == shade && pack.id().equals(result.id()) && result.name().equals("Summit")
                    && result.fitted(Pack.DEPOSIT) && result.protectedSlot(8) && ore.equals(result.items().getItemStack((short) 8))
                    && result.items().getCapacity() == pack.items().getCapacity() && result.sockets().getCapacity() == pack.sockets().getCapacity(),
                    "Canvas round trip " + entry.getKey() + " -> " + shade);
            }
            check(pack.shade() == canvas.shade() && pack.recolour(shell, Shade.Blackwood) == null, "Fabric only and detached preview");
            if (pack.upgrade("Stowage_Adamantite_Kit")) {
                var upgraded = Pack.read(pack.write(shell));
                check(upgraded.shade() == canvas.shade() && upgraded.items().getCapacity() == 120, "Loaded upgrade keeps dye");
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
        PackCanvas.paint(carry, carry.hand(), stack, Shade.Violet);
        check(carry.hand().get() == stack && bar.getItemStack((short) 1) == red && pockets.getItemStack((short) 0) == odd,
            "No partial charges or named ingredients");
        pockets.setItemStackForSlot((short) 1, new ItemStack(Finish.BLUE), false);
        PackCanvas.paint(carry, carry.hand(), stack, Shade.Violet);
        var dyed = carry.hand().get();
        check(Pack.read(dyed).shade() == Shade.Violet && bar.getItemStack((short) 1).getQuantity() == 1
            && ItemStack.isEmpty(pockets.getItemStack((short) 1)), "One of each primary paid across both inventories");
        PackCanvas.paint(carry, carry.hand(), stack, Shade.Red);
        check(carry.hand().get() == dyed && bar.getItemStack((short) 1).getQuantity() == 1, "Repeated and stale attempts spend nothing");
        pockets.setItemStackForSlot((short) 2, new ItemStack(Finish.CLOTH), false);
        PackCanvas.paint(carry, carry.hand(), dyed, Shade.Natural);
        check(Pack.FIELD.equals(carry.hand().get().getItemId()) && ItemStack.isEmpty(pockets.getItemStack((short) 2))
            && Pack.read(dyed).id().equals(Pack.read(carry.hand().get()).id()), "Wash to original shell and preserve identity");
        var paid = Materials.spend(carry, java.util.Map.of(Finish.RED, 1), () -> false);
        check(!paid && Cargo.count(pockets, red) + Cargo.count(bar, red) == 1, "Declined action returns every material");
    }
}
