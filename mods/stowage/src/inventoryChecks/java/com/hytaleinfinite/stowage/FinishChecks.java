package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Finish.Shade;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class FinishChecks {
    @SuppressWarnings("deprecation")
    static void run(String ore) {
        var blank = new ItemStack(Finish.BRUSH);
        check(Finish.blank(blank) && Finish.read(blank) == null, "An unsaved brush cannot wash a store");
        check(Finish.NATURAL.write(new ItemStack(ore)) == null, "Only a brush takes a design");
        check(!Cargo.automatic(blank), "Reserve the brush during automated transfers");
        check(Shade.Yellow.mix(Shade.Red) == Shade.Orange && Shade.Red.mix(Shade.Yellow) == Shade.Orange
            && Shade.Blue.mix(Shade.Yellow) == Shade.Green && Shade.Red.mix(Shade.Blue) == Shade.Violet,
            "Mix primary flowers in either order");
        check(Shade.Red.mix(Shade.Red) == Shade.Red && Shade.Blackwood.mix(Shade.Yellow) == null
            && Shade.Red.mix(Shade.Natural) == null, "Mix only primary dyes");
        var codes = new HashSet<String>();
        for (var body : Shade.values()) for (var trim : Shade.values()) {
            var design = new Finish(body, trim);
            var saved = design.write(blank);
            check(codes.add(design.code()) && design.equals(Finish.read(saved)) && !Finish.blank(saved),
                "Distinct brush design " + design);
            var bill = new HashMap<String, Integer>();
            check(design.cost(design, bill) == 0 && bill.isEmpty(), "Unchanged finish is free " + design);
            int changes = design.cost(Finish.NATURAL, bill);
            bill.clear();
            check(Finish.NATURAL.cost(design, bill) == changes && bill.getOrDefault(Finish.CLOTH, 0) == changes,
                "Pay for washing changed surfaces only " + design);
        }
        check(codes.size() == 81 && codes.contains(""), "All body and trim combinations including original");
        for (String data : new String[]{"2/Green_Red", "1/Green_Future", "1/Natural_Natural", ""}) {
            var shell = blank.withMetadata(Finish.DATA, data);
            check(Finish.read(shell) == null && !Finish.blank(shell) && Finish.NATURAL.write(shell) == null,
                "Refuse to overwrite unrecognised data " + data);
        }
        var bill = new HashMap<String, Integer>();
        var mixed = new Finish(Shade.Green, Shade.Violet);
        check(mixed.cost(Finish.NATURAL, bill) == 2
            && bill.equals(Map.of(Finish.BLUE, 2, Finish.RED, 1, Finish.YELLOW, 1)), "Mixtures share a primary");
        check(mixed.cost(new Finish(Shade.Green, Shade.Lightwood), bill) == 1
            && bill.equals(Map.of(Finish.BLUE, 3, Finish.RED, 2, Finish.YELLOW, 1)), "Only the changed trim is added");
        var bar = new SimpleItemContainer((short) 4);
        var pockets = new SimpleItemContainer((short) 4);
        bar.setItemStackForSlot((short) 0, new ItemStack(Finish.RED, 5));
        pockets.setItemStackForSlot((short) 1, new ItemStack(Finish.RED, 7));
        pockets.setItemStackForSlot((short) 2, new ItemStack(Finish.RED, 3,
            new BsonDocument("Origin", new BsonString("Saved sample"))));
        check(FinishOrder.stock(new Carry(null, null, bar, pockets, (short) 0, null), Finish.RED) == 12,
            "Do not spend labelled ingredients");
        for (var id : StoreKind.blocks()) {
            var tray = Cabinet.CODEC.decode(new BsonDocument("Kind", new BsonString(id)));
            tray.id = UUID.randomUUID();
            check(tray.available() && tray.finish().isEmpty(), "Legacy original " + id);
            if (!tray.controller()) tray.put(new ItemStack(ore, 6), false);
            if (id.equals(Cabinet.CHEST)) tray.pair(UUID.randomUUID(), Direction.WEST);
            if (id.endsWith("_Barrel")) tray.style(3);
            long rev = tray.revision();
            tray.finish(mixed);
            var clone = tray.clone();
            check(tray.revision() > rev && clone.finish().equals(mixed.code()) && clone.id().equals(tray.id())
                && clone.style() == tray.style() && clone.contents().equals(tray.contents()), "Identity and stock " + id);
            var data = Cabinet.CODEC.encode(tray).asDocument();
            check(Cabinet.CODEC.decode(data).finish().equals(mixed.code()), "Persistent colour " + id);
            data.put("Finish", new BsonString("Future"));
            check(!Cabinet.CODEC.decode(data).available(), "Future finish fails closed " + id);
            if (tray.controller()) continue;
            var packed = Packed.read(Packed.write(tray, new ItemStack(id)));
            check(packed != null && packed.finish().equals(mixed.code()) && packed.style() == tray.style()
                && packed.count(0) == 6 && packed.partner() == null, "Taped colour " + id);
            var target = tray.spec().upgrade(StoreKind.kit("Adamantite"));
            if (target != null) {
                var next = tray.resized(target);
                check(next != null && next.finish().equals(mixed.code()) && next.style() == tray.style()
                    && next.count(0) == 6 && java.util.Objects.equals(next.partner(), tray.partner()), "Upgraded finish " + id);
            }
        }
    }
}
