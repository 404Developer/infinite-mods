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
    private static boolean rejects(String id, String ore, Finish design, String host) {
        try {
            var bad = FinishPresets.register(id, "Example", design, ore, java.util.Set.of(host));
            bad.close();
            return false;
        } catch (IllegalArgumentException rejected) {
            return true;
        }
    }

    private static void partner(String ore, ItemStack blank) {
        String id = "Example:Harbour";
        var blue = new Finish(Shade.Blue, Shade.Red);
        var hosts = java.util.Set.of(Cabinet.CHEST, "Stowage_Field_Cistern", "Stowage_Store_Access");
        check(rejects("Harbour", ore, blue, Cabinet.CHEST) && rejects("Stowage:Harbour", ore, blue, Cabinet.CHEST)
            && rejects(id, ore, blue, "Other_Block") && rejects(id, ore, Finish.barrel(4), Cabinet.CHEST),
            "Require partner namespace and explicit compatible Stowage hosts");
        var first = FinishPresets.register(id, "Harbour", blue, ore, hosts);
        ItemStack brush;
        try {
            check(rejects(id, ore, blue, Cabinet.CHEST), "Reject duplicate finish provider");
            var preset = FinishPresets.available().getFirst();
            var bill = new HashMap<String,Integer>();
            check(preset.charge(Finish.NATURAL, bill) == 2 && preset.charge(new Finish(Shade.Natural,Shade.Red), bill) == 1
                && preset.charge(blue,bill) == 0 && bill.equals(Map.of(ore,3)), "Charge per changed surface");
            brush = preset.write(blank);
            check(FinishPresets.read(brush) == preset && blue.equals(Finish.read(brush)), "Partner brush round trip");
        } finally { first.close(); }
        check(Finish.read(brush) == null && !Finish.blank(brush) && Finish.NATURAL.write(brush) == null,
            "No unrecognised brush fallback");
        var altered = FinishPresets.register(id, "Harbour", Finish.frame(Finish.Timber.Redwood), ore, hosts);
        try { check(Finish.read(brush) == null, "Changed design never reinterprets an old brush"); }
        finally { altered.close(); }
        var later = FinishPresets.register(id, "Harbour", blue, ore, hosts);
        try {
            first.close();
            check(blue.equals(Finish.read(brush)), "Re-enable a compatible brush and ignore an old handle");
        } finally { later.close(); }
        var absent = FinishPresets.register(id, "Harbour", blue, "Unknown_Material", hosts);
        try { check(FinishPresets.available().isEmpty(), "Missing partner ingredient makes no offer"); }
        finally { absent.close(); }
    }

    @SuppressWarnings("deprecation")
    private static void timber(ItemStack blank) {
        var bill = new HashMap<String, Integer>();
        for (var timber : Finish.Timber.values()) {
            var design = Finish.frame(timber);
            bill.clear();
            check(design.equals(Finish.read(design.write(blank))) && design.cost(Finish.NATURAL, bill) == 2
                && design.cost(design, bill) == 0 && bill.equals(Map.of(timber.plank(), 2)), "Paid frame " + timber);
            var tank = Cistern.CODEC.decode(new BsonDocument("Kind", new BsonString("Stowage_Fluid_Drawer_4")));
            tank.finish(design);
            var empty = Cistern.read(tank.drops().getFirst());
            check(empty != null && empty.finish().equals(design.code()), "Retain empty liquid frame " + timber);
            empty.body(3).insert("Water", 2345, false);
            empty.toggle(3);
            var saved = Cistern.read(empty.drops().getFirst());
            check(saved != null && saved.finish().equals(design.code()) && saved.locked(3) && saved.body(3).amount() == 2345,
                "Retain filled liquid frame " + timber);
            saved.finish(Finish.barrel(3));
            check(!saved.intact(), "Reject barrel parts on tank");
        }
        var panels = new HashSet<String>();
        for (var side : Finish.PANEL_WOODS) for (var face : Finish.PANEL_WOODS) for (var frame : Finish.PANEL_WOODS) {
            var design = Finish.panels(side, face, frame);
            bill.clear();
            check(panels.add(design.code()) && design.equals(Finish.read(design.write(blank)))
                && design.cost(Finish.NATURAL, bill) == 3 && design.cost(design, bill) == 0
                && bill.values().stream().mapToInt(Integer::intValue).sum() == 3, "Three-piece brush " + design.code());
            for (int part = 0; part < 3; part++) {
                bill.clear();
                var changed = design.panels().next(part);
                check(changed.cost(design, bill) == 1 && bill.equals(Map.of(changed.panels().at(part).plank(), 1)),
                    "Pay once for panel " + part);
            }
            var tank = Cistern.CODEC.decode(new BsonDocument("Kind", new BsonString("Stowage_Fluid_Drawer_2")));
            tank.body(1).insert("Water", 2345, false);
            tank.toggle(1);
            tank.finish(design);
            var saved = Cistern.read(tank.drops().getFirst());
            check(saved != null && saved.finish().equals(design.code()) && saved.locked(1) && saved.body(1).amount() == 2345,
                "Three-piece liquid drawer " + design.code());
            var tray = NetworkChecks.create(Cabinet.DRAWER);
            tray.finish(design);
            var taped = Packed.read(Packed.write(tray, new ItemStack(Cabinet.DRAWER)));
            check(taped != null && taped.finish().equals(design.code()), "Three-piece tape " + design.code());
        }
        check(panels.size() == 27, "Only the three supported woods for each panel");
        var pale = Finish.panels(Finish.Timber.Lightwood, Finish.Timber.Lightwood, Finish.Timber.Lightwood);
        var wood = Finish.frame(Finish.Timber.Lightwood);
        bill.clear();
        check(pale.cost(wood, bill, Cabinet.DRAWER) == 0 && pale.cost(wood, bill, "Stowage_Fluid_Drawer") == 1
            && pale.cost(wood, bill, StoreKind.ECHO) == 1 && bill.equals(Map.of(Finish.LIGHT, 2)), "Compare actual old faces");
        var chest = NetworkChecks.create(Cabinet.CHEST);
        chest.finish(pale);
        var cistern = Cistern.CODEC.decode(new BsonDocument("Kind", new BsonString("Stowage_Field_Cistern")));
        cistern.finish(pale);
        check(!chest.available() && !cistern.intact() && rejects("Example:Frame", Finish.LIGHT, pale, Cabinet.CHEST),
            "Frame pieces only on compatible stores");
        for (int bits = 0; bits < 128; bits++) {
            var design = Finish.barrel(bits);
            bill.clear();
            int dark = Integer.bitCount(bits);
            check(design.equals(Finish.read(design.write(blank))) && design.cost(Finish.NATURAL, bill) == 7
                && bill.getOrDefault(Finish.DARK, 0) == dark && bill.getOrDefault(Finish.LIGHT, 0) == 7 - dark
                && design.cost(design, bill) == 0, "Inlay materials " + bits);
            for (int piece = 0; piece < 7; piece++) {
                bill.clear();
                String next = (bits & (1 << piece)) == 0 ? Finish.DARK : Finish.LIGHT;
                check(Finish.barrel(bits ^ (1 << piece)).cost(design, bill) == 1 && bill.equals(Map.of(next, 1)),
                    "Pay once for region " + piece);
            }
            bill.clear();
            check(Finish.NATURAL.cost(design, bill) == 7 && bill.equals(Map.of(Finish.CLOTH, 7)), "Wash all regions");
        }
    }

    @SuppressWarnings("deprecation")
    static void run(String ore) {
        var blank = new ItemStack(Finish.BRUSH);
        partner(ore, blank);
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
        timber(blank);
        for (String data : new String[]{"2/Green_Red", "1/Green_Future", "1/Natural_Natural",
                "1/Panels_", "1/Panels_LLRR", "1/Panels_RXB", "1/Inlay_-1", "1/Inlay_128", "1/Frame_Missing", ""}) {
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
            boolean special = tray.spec().armoury() || tray.spec().compact();
            if (!tray.controller() && !special) tray.put(new ItemStack(ore, 6), false);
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
                && packed.count(0) == (special ? 0 : 6) && packed.partner() == null, "Taped colour " + id);
            var target = tray.spec().upgrade(StoreKind.kit("Adamantite"));
            if (target != null) {
                var next = tray.resized(target);
                check(next != null && next.finish().equals(mixed.code()) && next.style() == tray.style()
                    && next.count(0) == 6 && java.util.Objects.equals(next.partner(), tray.partner()), "Upgraded finish " + id);
            }
        }
    }
}
