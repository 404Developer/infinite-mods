package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

/** Every legal ordered set of capacity sockets, with all compartments full at the same time. */
final class RackMatrixChecks {
    private static final int MAX = Integer.MAX_VALUE;
    private static final List<String> GRADES = List.of("8","16","24","32","Single","Max");

    static void run(String ore) {
        oldLimits();
        check(GRADES.size() == DrawerFittings.SIZES.size() && GRADES.containsAll(DrawerFittings.SIZES),
            "Supported capacity fittings");
        check(exercise(ore,DrawerFittings.empty(),1,4)==343, "All four-socket layouts");
        check(exercise(ore,DrawerFittings.empty(),1,3)==87, "All three-socket layouts");
        for (String grade : GRADES) {
            var rack = DrawerFittings.empty().install(DrawerFittings.PREFIX+grade,4);
            check(!draw(StoreKind.ECHO).fit(rack) && !draw(StoreKind.ARMOURY).fit(rack)
                && !draw(Cabinet.CHEST).fit(rack) && !tank("Stowage_Field_Cistern").fit(rack),
                "Other store families refuse " + grade);
        }
    }

    private static void oldLimits() {
        for (int cells : new int[]{1,2,4}) for (String grade : List.of("8","16","24","32")) {
            var tank = tank("Stowage_Fluid_Drawer" + (cells == 1 ? "" : "_" + cells));
            var rack = DrawerFittings.empty().install(DrawerFittings.PREFIX + grade, 4);
            check(tank.fit(rack), "Prepare the old " + grade + " drawer");
            int old = 32_000 / cells * Integer.parseInt(grade), limit = old / 2;
            var raw = Cistern.CODEC.encode(tank).asDocument();
            for (var value : raw.getArray("Cells")) {
                var cell = value.asDocument();
                cell.put("Liquid", new BsonString("Water"));
                cell.put("Volume", new org.bson.BsonInt32(old));
                cell.put("Locked", org.bson.BsonBoolean.TRUE);
            }
            var loaded = Cistern.CODEC.decode(raw);
            check(loaded.intact() && loaded.volume()==(long)old*cells && !loaded.fit(DrawerFittings.empty()),
                "Old maximum survives the new fluid allowance");
            for (int i = 0; i < cells; i++) {
                var body = loaded.body(i);
                check(body.capacity()==limit && body.amount()==old && body.insert("Water", 1, true)==0
                    && body.insert("Water", 1, false)==0 && body.extract("Water", old - limit, true)==old - limit
                    && body.amount()==old && body.extract("Water", 1, false)==1, "Only withdrawal above the new limit");
                loaded = Cistern.read(loaded.drops().getFirst());
                body = loaded.body(i);
                check(loaded.locked(i) && body.amount()==old-1 && body.extract("Water", old - limit, false)==old - limit
                    && body.insert("Water", 500, false)==1 && body.amount()==limit
                    && body.extract("Water", MAX, false)==limit, "Restore and drain paid volume exactly once");
            }
        }
        var original = StowageSettings.current();
        var drawer = draw(StoreKind.COMPACT + 2);
        var base = new ItemStack("Ingredient_Bar_Copper");
        check(drawer.acceptAmount(base, MAX, false)==4608, "Seed the reference compacting limit");
        try {
            StowageSettings.use(StowageSettings.CODEC.decode(BsonDocument.parse("{CompactingMultiplier:1}")));
            var old = Packed.read(Packed.write(drawer, new ItemStack(drawer.spec().id())));
            check(old != null && old.quantity(base)==4608 && old.capacity(0)==576 && old.acceptAmount(base, 1, false)==0
                && old.withdrawAmount(base, 4033, false)==4033 && old.acceptAmount(base, 3, false)==1
                && old.quantity(base)==576, "Lower configured limits preserve the paid press balance");
        } finally { StowageSettings.use(original); }
    }

    private static int exercise(String ore, DrawerFittings rack, int multiplier, int slots) {
        int layouts = 1;
        try {
            if (slots==4) {
                for (int n=1; n<=4; n++) drawers(ore,rack,multiplier,n);
                for (int n : new int[]{1,2,4}) fluids(rack,multiplier,n);
            } else {
                compact(rack,multiplier,2);
                compact(rack,multiplier,3);
            }
            for (String grade : GRADES) {
                var next = rack.install(DrawerFittings.PREFIX+grade,slots);
                boolean exclusive = grade.equals("Single") || grade.equals("Max");
                boolean legal = multiplier>0 && rack.count()<slots && (rack.count()==0 || !exclusive);
                expect((next!=null)==legal, "Insert " + grade);
                if (legal) {
                    int scale = grade.equals("Single") ? -1 : grade.equals("Max") ? 0 : multiplier*Integer.parseInt(grade);
                    layouts += exercise(ore,next,scale,slots);
                }
            }
        } catch (AssertionError e) {
            StringBuilder label = new StringBuilder();
            for (int i=0; i<rack.count(); i++) label.append(' ').append(rack.id(i));
            throw new AssertionError("Rack " + slots + label + " / " + e.getMessage(),e);
        }
        return layouts;
    }

    private static int limit(int base, int single, int multiplier) {
        if (multiplier<0) return single;
        if (multiplier==0) return MAX;
        return (int)Math.min(MAX,(long)base*multiplier);
    }
    private static void expect(boolean result, String text) {
        if (!result) throw new AssertionError(text);
    }
    private static Cabinet draw(String id) {
        var shelf = Cabinet.CODEC.decode(new BsonDocument("Kind",new BsonString(id)));
        shelf.id = UUID.randomUUID();
        return shelf;
    }
    private static Cistern tank(String id) {
        return Cistern.CODEC.decode(new BsonDocument("Kind",new BsonString(id)));
    }
    private static boolean same(DrawerFittings one, DrawerFittings other) {
        if (one.count()!=other.count()) return false;
        for (int i=0; i<one.count(); i++) if (!one.id(i).equals(other.id(i))) return false;
        return true;
    }
    private static void reductions(Cabinet shelf, DrawerFittings rack, int multiplier, int count, int base) {
        for (int i=0; i<rack.count(); i++) {
            var smaller = rack.remove(i);
            int scale = multiplier<=0 ? 1 : multiplier/Integer.parseInt(rack.id(i).substring(DrawerFittings.PREFIX.length()));
            boolean fits = count<=limit(base,64,scale);
            var trial = shelf.clone();
            expect(trial.fit(smaller)==fits && trial.count(0)==count
                && same(trial.fittings(),fits ? smaller : rack),"Refuse an unsafe reduction at " + i);
        }
    }

    private static void drawers(String ore, DrawerFittings rack, int multiplier, int cells) {
        var shelf = draw(Cabinet.DRAWER + (cells==1 ? "" : "_" + cells));
        int base = 32/cells*64;
        int count = limit(base,64,multiplier);
        expect(shelf.fit(rack),"Fit " + cells + " fronts");
        for (int i=0; i<cells; i++) {
            var sample = new ItemStack(ore,1,new BsonDocument("Lot",new BsonString("Port"+i)));
            expect(shelf.toggleLock(i,sample) && shelf.capacity(i)==count,"Reserve front " + i);
        }
        for (int i=0; i<cells; i++) {
            var sample = shelf.sample(i);
            expect(shelf.acceptAmount(sample,MAX,true)==count && shelf.count(i)==0
                && shelf.acceptAmount(sample,MAX,false)==count && shelf.acceptAmount(sample,1,false)==0,
                "Exact item capacity " + i);
        }
        var loaded = Packed.read(Packed.write(shelf,new ItemStack(shelf.spec().id())));
        expect(loaded!=null && same(loaded.fittings(),rack) && StockView.snapshot(loaded).stock().stream()
            .mapToLong(StockView.Balance::quantity).sum()==(long)cells*count,"Item catalogue after packing");
        reductions(loaded,rack,multiplier,count,base);
        for (int i=0; i<cells; i++) {
            var sample = shelf.sample(i);
            expect(loaded.locked(i) && sample.equals(loaded.sample(i)) && loaded.count(i)==count
                && loaded.withdrawAmount(sample,MAX,true)==count && loaded.withdrawAmount(sample,MAX,false)==count
                && loaded.count(i)==0 && sample.equals(loaded.sample(i)), "Withdraw from saved front " + i);
        }
        expect(loaded.fit(DrawerFittings.empty()),"Remove fittings after withdrawal");
    }

    private static void fluids(DrawerFittings rack, int multiplier, int cells) {
        var tank = tank("Stowage_Fluid_Drawer" + (cells==1 ? "" : "_" + cells));
        int base = 32000/cells;
        int fluidFactor = multiplier <= 0 ? multiplier : multiplier >> rack.count();
        int count = limit(base,1000,fluidFactor);
        expect(tank.fit(rack),"Fit " + cells + " reservoirs");
        for (int i=0; i<cells; i++) {
            var bank = tank.body(i);
            String id = "Partner:Fluid_" + i;
            expect(bank.capacity()==count && bank.insert(id,MAX,true)==count && bank.amount()==0
                && bank.insert(id,MAX,false)==count && bank.insert(id,1,false)==0 && tank.toggle(i),
                "Exact fluid capacity " + i);
        }
        var loaded = Cistern.read(tank.drops().getFirst());
        expect(loaded!=null && same(loaded.fittings(),rack),"Liquid fittings after reload");
        for (int i=0; i<rack.count(); i++) {
            int scale = multiplier<=0 ? 1 : multiplier/Integer.parseInt(rack.id(i).substring(DrawerFittings.PREFIX.length()));
            boolean fits = count<=limit(base,1000,scale >> (rack.count()-1));
            var trial = loaded.clone();
            expect(trial.fit(rack.remove(i))==fits && trial.body(cells-1).amount()==count,"Fluid reduction " + i);
        }
        for (int i=0; i<cells; i++) {
            String id = "Partner:Fluid_" + i;
            var body = loaded.body(i);
            expect(loaded.locked(i) && id.equals(body.fluid()) && body.amount()==count
                && body.extract(id,MAX,true)==count && body.extract(id,MAX,false)==count
                && body.amount()==0 && body.insert("Water",1,false)==0 && body.insert(id,1,true)==1,
                "Isolated liquid and empty lock " + i);
        }
        expect(loaded.fit(DrawerFittings.empty()),"Remove fittings after draining");
    }

    private static void compact(DrawerFittings rack, int multiplier, int forms) {
        var shelf = draw(StoreKind.COMPACT+forms);
        int capacity = forms == 3 ? 41472 : 4608;
        int count = limit(capacity,64,multiplier);
        var base = new ItemStack("Ingredient_Bar_Copper");
        var top = new ItemStack(forms==3 ? "Stowage_Copper_Crate" : "Stowage_Copper_Bundle");
        int ratio = forms==3 ? 81 : 9;
        expect(shelf.fit(rack) && shelf.acceptAmount(top,MAX,true)==count/ratio
            && shelf.acceptAmount(top,MAX,false)==count/ratio && shelf.acceptAmount(base,MAX,false)==count%ratio,
            "Pay for every compacted form");
        var loaded = Packed.read(Packed.write(shelf,new ItemStack(shelf.spec().id())));
        expect(loaded!=null && same(loaded.fittings(),rack) && loaded.count(forms-1)==count/ratio
            && loaded.count(0)==count && StockView.snapshot(loaded).stock().equals(List.of(new StockView.Balance(base,count))),
            "Canonical compacted base units after packing");
        reductions(loaded,rack,multiplier,count,capacity);
        expect(loaded.withdrawAmount(base,MAX,false)==count && loaded.count(forms-1)==0
            && loaded.fit(DrawerFittings.empty()), "Full compacted withdrawal");
    }
}
