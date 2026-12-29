package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.Direction;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

@SuppressWarnings("deprecation")
final class ColumnChecks {
    private static Cistern make(String id) {
        var part = Cistern.CODEC.decode(new BsonDocument("Kind", new BsonString("Stowage_" + id)));
        part.identify(true);
        return part;
    }

    static void run() {
        var pattern = new Finish(Finish.Shade.Blue, Finish.Shade.Red);
        var lower = make("Field_Cistern");
        var upper = make("Field_Cistern");
        int[] turns = {0, 1};
        check(lower.rename("Well") && !lower.rename("1234567890123456789012345678901")
            && !lower.rename("bad\tname"), "Reject long labels and control codes");
        upper.finish(pattern);
        lower.links(StoreLinks.EMPTY.visibility(33).bind(null));
        var cached = lower.fluidPort(Direction.WEST);
        lower.cycle(Direction.WEST);
        check(cached.capacity() == 0 && cached.insert("Water", 1000, false) == 0
            && !lower.fluidPort(null).canInsert() && lower.fluidPort(Direction.WEST).canExtract(),
            "Expiring sided views and a conservative unsided port");
        lower.body(0).insert("Water", 253, false);
        upper.body(0).insert("Water", 415, false);
        var parcel = ColumnCase.seal(new Cistern[]{lower, upper}, turns);
        var load = ColumnCase.read(parcel);
        check(load != null && load.size() == 2 && !Cargo.allowed(parcel)
            && load.section(0).volume() == 253 && load.section(1).volume() == 415
            && load.turn(1).index() == 1 && load.section(1).finish().equals(pattern.code()), "Canonical ordered case");
        var restored = make("Field_Cistern");
        restored.restore(load.section(0));
        check(restored.name().equals("Well") && restored.links().hidden(32) && restored.links().hidden(1)
            && restored.links().isolated() && restored.closed(Direction.WEST) == 1
            && !restored.identity().equals(lower.identity()), "Fresh ID, face, visibility and label");
        check(ColumnCase.seal(new Cistern[]{lower,lower.clone()}, turns) == null
            && ColumnCase.seal(new Cistern[]{lower,make("Copper_Cistern")}, turns) == null
            && ColumnCase.seal(new Cistern[]{lower,upper}, new int[]{0}) == null
            && ColumnCase.seal(new Cistern[]{lower,upper}, new int[]{0,-1}) == null, "Reject duplicate, mixed and malformed sections");
        upper.body(0).extract("Water", 415, false);
        upper.body(0).insert("Lava", 415, false);
        check(ColumnCase.seal(new Cistern[]{lower,upper}, turns) == null
            && load.section(1).sample(0).equals("Water"), "No mixing or reference aliasing");
        var document = parcel.getMetadata().clone();
        var root = document.getDocument("StowageColumn");
        root.put("Version", new BsonInt32(2));
        check(ColumnCase.read(new ItemStack(ColumnCase.ID, 1, document)) == null, "Reject future manifests");
        root.put("Version", new BsonInt32(1));
        root.put("Unknown", new BsonInt32(0));
        check(ColumnCase.read(new ItemStack(ColumnCase.ID, 1, document)) == null
            && ColumnCase.read(parcel.withQuantity(2)) == null, "Reject extra fields and stacked cases");
        root.remove("Unknown");
        root.getArray("Sections").getFirst().asDocument().getArray("Cells").getFirst().asDocument()
            .put("Volume", new BsonInt32(8001));
        check(ColumnCase.read(new ItemStack(ColumnCase.ID, 1, document)) == null, "Reject unsafe liquid volume");
        var drawer = make("Fluid_Drawer_4");
        check(drawer.fit(DrawerFittings.empty().install(DrawerFittings.PREFIX + "8", 4)), "Fit liquid rack");
        for (int i = 0; i < 4; i++) {
            var port = drawer.body(i);
            port.insert("Sample_" + i, 12_000, false);
            drawer.toggle(i);
            if (i == 1) port.extract("Sample_1", 12_000, false);
        }
        var caseItem = ColumnCase.seal(new Cistern[]{drawer}, new int[]{0});
        var reopened = ColumnCase.read(caseItem).section(0);
        check(reopened.volume() == 36_000 && reopened.body(2).capacity() == 64_000 && reopened.locked(1)
            && reopened.body(1).insert("Lava", 10, false) == 0 && reopened.sample(3).equals("Sample_3"),
            "Four compartments and locked empty cell survive packing");
        check(ColumnCase.seal(new Cistern[]{drawer, make("Fluid_Drawer_4")}, turns) == null, "No stacking drawers");
        var full = make("Fluid_Drawer_4");
        check(full.fit(DrawerFittings.empty().install(DrawerFittings.PREFIX + "Max", 4)), "Fit the maximum reservoir");
        for (int i = 0; i < 4; i++) full.body(i).insert("Sample_" + i, Integer.MAX_VALUE, false);
        var maximum = ColumnCase.read(ColumnCase.seal(new Cistern[]{full}, new int[]{0}));
        check(maximum != null && maximum.volume(0) == 8_589_934_588L, "Sum four full reservoirs without wrapping");
    }
}
