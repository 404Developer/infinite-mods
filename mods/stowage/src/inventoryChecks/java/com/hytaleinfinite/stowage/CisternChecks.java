package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

@SuppressWarnings("deprecation")
final class CisternChecks {
    private static Cistern create(String kind) {
        return Cistern.CODEC.decode(new BsonDocument("Kind", new BsonString("Stowage_" + kind)));
    }

    /** Real cisterns are accountable targets. Ordinary fluid insertion alone is insufficient. */
    private static void transfers() {
        var actor = java.util.UUID.randomUUID();
        var id = new com.hytaleinfinite.api.entity.ExperienceProvider.Liquid("Example",7).id();
        var a = create("Field_Cistern");
        var b = create("Field_Cistern");
        var body = new Cistern.Body(List.of(a,b),0);
        check(body.balance(actor)==null && new FluidStore(1000).balance(actor)==null, "Unidentified tank has no debit authority");
        a.identify(true);
        b.identify(true);
        var start = body.balance(actor);
        var input = FluidStore.gated(body, () -> true,true,false);
        var output = FluidStore.gated(body, () -> true,false,true);
        check(start!=null && !output.exchange(actor,start,id,7) && !input.exchange(actor,start,id,16_001)
            && input.exchange(actor,start,id,8_001) && body.amount()==8_001 && a.body(0).amount()==8_000
            && b.body(0).amount()==1, "Exact volume spanning a bank, respecting direction and capacity");
        var full = body.balance(actor);
        check(!input.exchange(actor,start,id,7) && !input.exchange(actor,full,id,7)
            && !output.exchange(actor,full,"Water",14) && body.amount()==8_001,
            "Volume, liquid and direction all participate in exact exchange");
        var stale = FluidStore.gated(body, () -> false);
        var reordered = new Cistern.Body(List.of(b,a),0);
        check(stale.balance(actor)==null && !stale.exchange(actor,full,id,0)
            && !reordered.exchange(actor,full,id,0) && !a.body(0).exchange(actor,full,id,0) && body.amount()==8_001,
            "Closed, reordered and split banks refuse outstanding payments");
        b.identify(true);
        check(!output.exchange(actor,full,id,0) && output.exchange(actor,body.balance(actor),id,0)
            && body.amount()==0, "Replacing a single member requires fresh consent");
        var drawer = create("Fluid_Drawer_2");
        drawer.identify(true);
        var first = drawer.body(0);
        var other = drawer.body(1);
        check(first.insert("Water",1,false)==1 && drawer.toggle(0) && first.extract("Water",1,false)==1,
            "A matching lock can be empty");
        var empty = first.balance(actor);
        check(!first.exchange(actor,empty,id,7) && !other.exchange(actor,empty,id,7)
            && other.exchange(actor,other.balance(actor),id,7) && first.amount()==0 && other.amount()==7,
            "Respect the empty liquid lock and distinguish two cells of one drawer");
    }

    static void run() {
        transfers();
        var tank = new FluidStore(1000);
        var live = new java.util.concurrent.atomic.AtomicBoolean(true);
        var inlet = FluidStore.gated(tank, live::get, true, false);
        var outlet = FluidStore.gated(tank, live::get, false, true);
        check(FluidLookup.identity(inlet) == FluidLookup.identity(outlet) && inlet.insert("Water", 500, false) == 500
            && inlet.extract("Water", 300, true) == 0 && outlet.insert("Water", 500, false) == 0
            && outlet.extract("Water", 100, false) == 100, "Directional exposure keeps one physical fluid identity");
        var restricted = FluidStore.gated(outlet, live::get, true, false);
        check(!restricted.canInsert() && !restricted.canExtract(), "Outer filter cannot widen access");
        live.set(false);
        check(inlet.capacity() == 0 && !outlet.canExtract() && outlet.extract("Water", 200, false) == 0
            && tank.amount() == 400, "Expired directional views cannot spend stock");
        check(Cistern.TYPES.size() == 9, "Six cistern tiers and three fluid drawer layouts");
        int[] volumes = {8_000, 12_000, 16_000, 32_000, 64_000, 128_000};
        for (int i = 0; i < volumes.length; i++) {
            var section = create(StoreKind.TIERS.get(i) + "_Cistern");
            var port = section.fluidPort(null);
            check(port.capacity() == volumes[i] && port.amount() == 0 && !section.toggle(0), "Cistern capacity and type");
            check(port.insert("Example_Liquid", Integer.MAX_VALUE, true) == volumes[i] && port.fluid().isEmpty(),
                "Simulation keeps the section empty");
            check(port.insert("Example_Liquid", volumes[i] - 250, false) == volumes[i] - 250
                && port.insert("Lava", 100, false) == 0, "Never mix");
            var supply = new FluidStore(1_000);
            supply.set("Example_Liquid", 1_000);
            check(FluidLookup.move(supply, port, 1_000) == 250 && supply.amount() == 750, "Only the last 250 mB fit");
            var drop = section.drops().getFirst();
            var shell = new ItemStack(Pack.IRON);
            var bag = Pack.read(shell);
            check(!Cargo.allowed(drop) && !Cargo.automatic(drop) && bag.manual(drop) == 0
                && Cargo.allowed(new ItemStack(section.id())), "Only a plain liquid shell can enter cargo");
            bag.items().setItemStackForSlot((short) 0, drop, false);
            check(bag.write(shell) == null, "Raw edits cannot introduce a filled cistern");
            var legacy = shell.withMetadata(Pack.DATA, bag);
            var previous = Pack.read(legacy);
            check(previous != null && previous.write(legacy) != null && previous.manual(drop) == 0,
                "Keep a previously saved vessel accessible for withdrawal");
            previous.items().setItemStackForSlot((short) 1, drop, false);
            check(previous.write(legacy) == null, "A single legacy exception cannot admit a second vessel");
            previous.items().clear();
            check(Pack.read(previous.write(legacy)).items().isEmpty(), "Recover the pre-existing vessel");
            var opened = Cistern.read(drop);
            check(opened != null && opened.sample(0).equals("Example_Liquid")
                && opened.fluidPort(null).amount() == volumes[i], "Lift and reopen a full section");
            var forged = drop.getMetadata().clone();
            forged.getDocument("StowageLiquid").getArray("Cells").get(0).asDocument()
                .put("Volume", new BsonInt32(volumes[i] + 1));
            var broken = new ItemStack(section.id(), 1, forged);
            check(Cistern.read(broken) == null && !Cargo.retained(broken), "Reject an overfilled shell");
            check(port.extract("Example_Liquid", Integer.MAX_VALUE, false) == volumes[i] && port.fluid().isEmpty()
                && port.insert("Lava", 1, false) == 1, "Drain and reuse for another liquid");
        }

        var bottom = create("Field_Cistern");
        var middle = bottom.clone();
        var top = bottom.clone();
        var column = new Cistern.Body(List.of(bottom, middle, top), 0);
        check(column.capacity() == 24_000 && column.insert("Water", 19_000, false) == 19_000, "Join three sections");
        check(bottom.body(0).amount() == 8_000 && middle.body(0).amount() == 8_000 && top.body(0).amount() == 3_000,
            "Store each section separately from the bottom");
        check(column.extract("Water", 2_000, false) == 2_000 && top.body(0).amount() == 1_000, "Draw from the top");
        var carried = Cistern.read(middle.drops().getFirst());
        check(carried.body(0).amount() + bottom.body(0).amount() + top.body(0).amount() == 17_000,
            "Keep every mB on removing the middle section");
        var bucket = CisternPage.quote(top.body(0), new ItemStack(LiquidMeasure.BUCKET), false);
        check(bucket != null && bucket.amount() == 1_000 && LiquidMeasure.WATER.equals(bucket.result().getItemId())
            && top.body(0).amount() == 1_000, "Filling a bucket quotes a full measure without debit");
        check(CisternPage.quote(bottom.body(0), bucket.result(), true) == null
            && CisternPage.quote(top.body(0), bucket.result(), true).result().getItemId().equals(LiquidMeasure.BUCKET),
            "Return an empty bucket only if the whole liquid fits");
        for (int n : new int[]{1, 2, 4}) {
            var drawer = create("Fluid_Drawer" + (n == 1 ? "" : "_" + n));
            var ports = drawer.fluidPorts(null);
            check(ports.size() == n && !drawer.toggle(0), "No empty type can be locked without a sample");
            for (int i = 0; i < n; i++) {
                var port = ports.get(i);
                String id = "Test_" + i;
                check(port.capacity() == 32_000 / n && port.insert(id, i + 1, false) == i + 1 && drawer.toggle(i),
                    "Independent drawer " + i);
                check(port.extract(id, 99, false) == i + 1 && port.fluid().isEmpty() && port.insert("Other", 3, false) == 0,
                    "No ghost fluid, preserve the filter");
            }
            var restored = Cistern.read(drawer.drops().getFirst());
            for (int i = 0; i < n; i++) {
                String id = "Test_" + i;
                var port = restored.fluidPorts(null).get(i);
                check(restored.locked(i) && restored.sample(i).equals(id) && port.insert(id, 10, false) == 10,
                    "An empty lock survives relocation");
                check(port.extract(id, 10, false) == 10 && restored.toggle(i) && port.insert("New", 1, false) == 1,
                    "Unlock a drained reservoir");
            }
            var east = restored.fluidPort(Direction.EAST);
            check(FluidLookup.identity(east) == FluidLookup.identity(restored.fluidPorts(null).get(1 % n)),
                "Resolve the same physical reservoir through different lookups");
        }
    }
}
