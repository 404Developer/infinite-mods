package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.ResourceSlots;
import com.hytaleinfinite.lattice.ResourceSlots.Mode;
import com.hytaleinfinite.lattice.ResourceSlots.Medium;
import com.hytaleinfinite.lattice.ResourceStack;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Mixed resource serialization, detached request edits, and a real Interface. */
record LatticeResourceTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Iron");
    private static final ResourceStack BARS=ResourceStack.item(BAR,7);
    private static final ResourceStack WATER=ResourceStack.fluid("Water",1250);
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice resources • "+label); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }

    void run(boolean resume) {
        if (!resume) {
            test.place(x,y,z,"Lattice_Interface",UP);
            test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        }
        test.later(18,()->test.when(()->at(0)!=null && at(0).online(),90,()->{
            if (!check(at(0)!=null && at(0).online(),"online")) return;
            if (resume) {
                check(configured(at(0)) && contents(at(0))==4,"requests and stock survive independently");
                return;
            }
            serialization();
            inventory();
            filters();
            batches();
            interfaceSettings();
        }));
    }

    private void serialization() {
        var tool=new ItemStack("Lattice_Prism_Pickaxe").withDurability(37).withMaxDurability(120)
            .withMetadata("Serial",Codec.STRING,"A-12").withQuality(2);
        var worn=ResourceStack.item(tool,Long.MAX_VALUE);
        var tags=new BsonDocument("Purity",new BsonInt32(93));
        var cooled=ResourceStack.fluid("Water",tags,Long.MAX_VALUE-55);
        tags.clear();
        check(worn.damaged() && !BARS.damaged() && worn.item().getMaxDurability()==120
            && !cooled.sameKey(WATER) && cooled.attributes().getInt32("Purity").getValue()==93,
            "durability, quality and tagged liquid identities");
        for (var entry:List.of(BARS,worn,WATER,cooled,BARS.withAmount(0),WATER.withAmount(-59))) {
            var token=entry.wrap();
            check(entry.equals(ResourceStack.read(entry.save())) && entry.equals(ResourceStack.fromJson(entry.json()))
                && entry.equals(ResourceStack.fromBytes(entry.bytes())) && token.getQuantity()==1 && token.isValid()
                && entry.equals(ResourceStack.unwrap(token)),"document, JSON, packet and display "+entry.amount());
        }
        var missing=BARS.save();
        var original=missing.getDocument("Key");
        original.put("Id",new BsonString("Lattice_Unknown_Alloy"));
        var other=WATER.save().append("Type",new BsonString("UninstalledType")).append("Extra",new BsonString("retain"));
        var invalid=WATER.save().append("Type",new BsonInt32(52));
        var none=WATER.save();
        none.remove("Type");
        for (var data:List.of(missing,other,invalid,none)) {
            var entry=ResourceStack.read(data);
            check(!entry.available() && entry.item()==null && entry.fluid()==null
                && entry.save().equals(data) && ResourceStack.fromBytes(entry.bytes()).save().equals(data)
                && ResourceStack.fromJson(entry.json()).save().equals(data),"unavailable data preserved "+data.keySet());
        }
        var saved=new ResourceSlots(4,Mode.STORAGE,100,null);
        saved.set(0,BARS);
        saved.set(2,ResourceStack.read(other));
        var restored=new ResourceSlots(4,Mode.STORAGE,100,null);
        restored.read(saved.save());
        var copy=restored.get(2).save();
        copy.put("Type",new BsonString("Fluid"));
        check(BARS.equals(restored.get(0)) && restored.get(1)==null && !restored.get(2).available()
            && restored.get(2).save().equals(other) && ResourceStack.read(copy).equals(WATER),
            "mixed list retains holes and the later-restored key");
        boolean rejected=false;
        try { ResourceStack.fromBytes(new byte[5]); } catch (IllegalArgumentException expected) { rejected=true; }
        check(rejected && ResourceStack.unwrap(BAR)==null,"invalid packet and ordinary unwrapped stack");
    }

    private static final ResourceStack ONE=BARS.withAmount(1);
    private static final ResourceStack ZERO=BARS.withAmount(0);
    private static final ResourceStack BUCKET=WATER.withAmount(1000);

    private void filters() {
        var mixed=new ResourceSlots(2,Mode.STORAGE,1,null);
        mixed.set(0,ONE);
        mixed.set(1,WATER.withAmount(1));
        var items=new ResourceSlots(2,Mode.REQUEST,Medium.ITEMS,64,null);
        items.read(mixed.save());
        check(items.medium()==Medium.ITEMS && ONE.equals(items.get(0)) && ZERO.equals(items.key(0))
            && items.get(1)==null && items.key(1)==null && items.item(1)==null,"mixed saved contents narrowed to item keys");
        var types=new ResourceSlots(1,Mode.TYPE,Medium.ITEMS,1,null);
        types.set(0,ZERO);
        check(ZERO.equals(types.get(0)) && BAR.equals(types.display(0)),"unit item icon for a zero target");
        types.set(0,ONE);
        check(ZERO.equals(types.get(0)),"type strips positive counts");
        var liquidTypes=new ResourceSlots(1,Mode.TYPE,Medium.FLUIDS,1,null);
        liquidTypes.set(0,BUCKET);
        var marker=liquidTypes.display(0);
        check(marker.getQuantity()==1 && WATER.withAmount(0).equals(ResourceStack.unwrap(marker)),
            "unit liquid icon with zero embedded quantity");
        for (long value:new long[]{0,-1000}) {
            items.clear();
            items.set(0,BARS.withAmount(value));
            check(ONE.equals(items.get(0)),"first target becomes one for "+value);
            items.set(0,BARS.withAmount(value));
            check(items.get(0)==null,"next target clears for "+value);
        }
        items.set(0,ONE);
        items.set(0,ZERO);
        check(items.isEmpty(),"explicit zero clears a positive target");
        items.set(0,BARS.withAmount(50));
        check(items.amount(0)==50 && BARS.withAmount(50).equals(items.get(0)),"quantity target keeps fifty");
        items.clear();
        var other=new ItemStack("Ingredient_Bar_Copper");
        var water=new ItemStack("Infinite_Canister_Water");
        var empty=ItemStack.EMPTY;
        check(items.edit(0,empty) && items.isEmpty() && items.edit(0,BAR) && ONE.equals(items.get(0))
            && items.edit(0,other) && ResourceStack.item(other,1).equals(items.get(0))
            && items.edit(0,empty) && items.isEmpty() && items.edit(0,water)
            && ResourceStack.item(water,1).equals(items.get(0))
            && items.edit(0,ONE.wrap()) && ONE.equals(items.get(0)) && !items.edit(0,BUCKET.wrap())
            && ONE.equals(items.get(0)),"seven item menu edits retain the real bucket and reject wrapped water");
        var fluids=new ResourceSlots(1,Mode.REQUEST,Medium.FLUIDS,1000,null);
        check(fluids.edit(0,empty) && fluids.isEmpty() && !fluids.edit(0,water) && fluids.isEmpty()
            && fluids.edit(0,BUCKET.wrap()) && BUCKET.equals(fluids.get(0))
            && !fluids.edit(0,BAR) && BUCKET.equals(fluids.get(0))
            && !fluids.edit(0,ONE.wrap()) && BUCKET.equals(fluids.get(0))
            && fluids.edit(0,empty) && fluids.isEmpty(),"six liquid edits accept only explicit fluid samples");
        check(!items.edit(0,BARS.withAmount(65).wrap()) && ONE.equals(items.get(0))
            && !fluids.edit(0,WATER.wrap()) && fluids.isEmpty(),"over-limit ghost edits are atomic");
    }

    private void batches() {
        int[] count={0};
        var stock=new ResourceSlots(2,Mode.STORAGE,64,()->count[0]++);
        var parent=new BsonDocument();
        stock.write(parent,"Contents");
        check(stock.isEmpty() && stock.get(0)==null && stock.key(0)==null && stock.amount(0)==0
            && stock.save().isEmpty() && parent.isEmpty(),"empty root, missing child, no key or amount");
        stock.clear();
        stock.beginBatch();
        boolean paired=false;
        try { stock.beginBatch(); } catch (IllegalStateException expected) { paired=true; }
        stock.endBatch();
        check(paired && count[0]==0,"nested batches refused and empty changes silent");
        stock.beginBatch();
        stock.set(0,ONE);
        stock.set(0,null);
        stock.set(0,ONE);
        check(count[0]==0 && !stock.isEmpty() && ZERO.equals(stock.key(0)) && stock.amount(0)==1,
            "three pending edits retain one key");
        stock.endBatch();
        check(count[0]==1,"three notifications folded into one");
        stock.write(parent,"Contents");
        check(parent.size()==1 && parent.containsKey("Contents"),"write populated child only");
        stock.read(new BsonDocument());
        check(stock.isEmpty() && count[0]==2,"empty document removes existing resource");
        count[0]=0;
        stock.read(parent,"Contents");
        stock.read(parent,"Contents");
        check(ONE.equals(stock.get(0)) && count[0]==1,"child read and repeat notify once");
        stock.read(new BsonDocument(),"Contents");
        check(stock.isEmpty() && count[0]==2,"missing child produces second actual change");
        var source=new ResourceSlots(3,Mode.STORAGE,64,null);
        source.set(0,ONE);
        source.set(1,ONE);
        source.set(2,BARS);
        stock.read(source.save());
        check(stock.size()==2 && ONE.equals(stock.get(0)) && ONE.equals(stock.get(1)),
            "larger save restores exactly the two available slots");
        count[0]=0;
        stock.clear();
        stock.clear();
        check(stock.isEmpty() && count[0]==1,"clear both once and ignore second clear");
        check(stock.insert(0,ONE,true)==1 && stock.get(0)==null && stock.insert(0,ONE,false)==1
            && ONE.equals(stock.get(0)),"indexed simulate then commit one");
        stock.set(0,BARS.withAmount(32));
        var ten=BARS.withAmount(10);
        check(stock.extract(0,ten,true)==10 && stock.amount(0)==32 && stock.extract(0,ten,false)==10
            && BARS.withAmount(22).equals(stock.get(0)) && stock.extract(0,WATER,false)==0
            && stock.insert(0,WATER,false)==0,"remove ten of thirty-two and refuse wrong medium");
        stock.clear();
        var lot=BARS.withAmount(70);
        check(stock.insert(lot,true)==70 && stock.isEmpty() && stock.insert(lot,false)==70
            && stock.amount(0)==64 && stock.amount(1)==6,"seventy across two sixty-four slots");
        stock.set(1,BARS.withAmount(64));
        check(stock.extract(lot,true)==70 && stock.amount(0)==64 && stock.amount(1)==64
            && stock.extract(lot,false)==70 && stock.key(0)==null && stock.amount(1)==58,
            "seventy out of one hundred twenty-eight");
    }

    private void inventory() {
        int[] changes={0};
        var store=new ResourceSlots(3,Mode.STORAGE,10,()->changes[0]++);
        var parent=new BsonDocument();
        store.write(parent,"List");
        check(store.isEmpty() && store.get(0)==null && store.amount(0)==0 && store.save().isEmpty()
            && parent.isEmpty(),"empty inventory and omitted child");
        check(store.insert(BARS.withAmount(13),true)==13 && changes[0]==0 && store.isEmpty(),"bulk preview");
        check(store.insert(BARS.withAmount(13),false)==13 && store.insert(WATER,false)==10
            && changes[0]==2 && !store.isEmpty() && store.item(0).equals(BAR) && store.item(2)==null
            && store.amount(0)==10 && store.amount(1)==3 && store.amount(2)==10,"bulk changes notify once each");
        store.write(parent,"List");
        var small=new ResourceSlots(2,Mode.STORAGE,10,()->changes[0]++);
        small.read(parent,"List");
        small.read(parent,"List");
        check(changes[0]==3 && small.amount(0)==10 && small.amount(1)==3,"truncated read and equal read");
        small.read(parent,"Missing");
        small.clear();
        small.read(new BsonDocument());
        check(changes[0]==4 && small.isEmpty(),"missing child clears and empty clears stay silent");
        small.set(0,BARS);
        small.read(new BsonDocument());
        small.beginBatch();
        small.endBatch();
        check(changes[0]==6 && small.isEmpty(),"empty root clears a filled slot and empty batch stays silent");
        store.beginBatch();
        long first=store.extract(BARS,false);
        long last=store.extract(BARS.withAmount(100),false);
        check(first==7 && last==6 && store.get(0)==null && store.get(1)==null && changes[0]==6,"partial and bulk withdrawal");
        store.endBatch();
        boolean invalid=false;
        try { store.endBatch(); } catch (IllegalStateException expected) { invalid=true; }
        check(invalid && changes[0]==7,"paired batches");
        var types=new ResourceSlots(2,Mode.TYPE,100,null);
        types.set(0,BARS);
        types.set(1,WATER.withAmount(0));
        check(types.item(0).equals(BAR) && types.item(1)==null && types.amount(0)==0 && types.amount(1)==0
            && types.display(0).getQuantity()==1 && types.display(1).getQuantity()==1
            && ResourceStack.unwrap(types.display(1)).equals(WATER.withAmount(0)),"type-only item and liquid display");
        var requests=new ResourceSlots(2,Mode.REQUEST,100,null);
        for (long n:new long[]{0,-50}) {
            requests.set(1,BARS.withAmount(n));
            check(requests.amount(1)==1,"empty ghost normalized from "+n);
            requests.set(1,WATER.withAmount(n));
            check(requests.isEmpty(),"non-positive edit clears target");
        }
        requests.set(0,BARS.withAmount(50));
        check(requests.amount(0)==50 && requests.display(0).getQuantity()==1,"positive requests and unit icons");
    }

    private int contents(Device d) {
        var held=d.stockSlot(1).extract(64,BAR::isStackableWith,true);
        return ItemStack.isEmpty(held) ? 0 : held.getQuantity();
    }
    private boolean configured(Device d) {
        var slots=d.stockTargets();
        return BARS.equals(slots.get(1)) && WATER.equals(slots.get(8)) && slots.get(0)==null;
    }

    private void interfaceSettings() {
        var d=at(0);
        var targets=d.stockTargets();
        targets.set(1,BARS);
        targets.set(8,WATER);
        check(d.stockTargets().isEmpty() && d.applyStockTargets(targets) && configured(d)
            && d.stockSlot(1).insert(BAR.withQuantity(4),false)==4 && contents(d)==4,
            "apply detached requests before accepting stock");
        targets.set(1,BARS.withAmount(12));
        targets.set(8,ResourceStack.fluid("Water",new BsonDocument("Grade",new BsonInt32(3)),20));
        check(!d.applyStockTargets(targets) && configured(d) && contents(d)==4,
            "invalid final request preserves the first and all stock");
    }
}
