package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.lattice.ResourceCounter;
import com.hytaleinfinite.lattice.ResourceStack;
import com.hytaleinfinite.lattice.ResourceStack.Type;
import java.util.Arrays;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

/** Also check the independent native ItemStack encoding. Comparing a codec
 * only with itself can miss an error shared by its sender and receiver. */
record LatticeKeyTests(SelfTest test) {
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack TOOL=new ItemStack("Lattice_Prism_Pickaxe");

    private void check(boolean ok,String text) { test.expect(ok,"Lattice keys • "+text); }

    void run(boolean resume) {
        if (resume) return;
        for (var type:Type.values()) {
            var name=type==Type.ITEM ? "Item" : "Fluid";
            check(type.json().equals("\""+name+"\"") && Type.fromJson(type.json())==type
                && type.tag().equals(new BsonString(name)) && Type.fromTag(type.tag())==type
                && type.wire()==(type==Type.ITEM ? 1 : 2) && Type.fromWire(type.wire())==type,
                name+" type in JSON, BSON and one wire byte");
        }
        boolean bad=false;
        try { Type.fromWire((byte)0); } catch (IllegalArgumentException expected) { bad=true; }
        check(bad,"a reserved wire value cannot select another resource type");
        for (boolean modified:new boolean[]{false,true}) {
            item(modified);
            liquid(modified);
        }
        list();
        missing();
        wear();
        variants();
    }

    private void item(boolean modified) {
        var key=modified ? BAR.withMetadata("Grade",Codec.INTEGER,99) : BAR;
        var entry=ResourceStack.item(key.withQuantity(7),194);
        var expected=new BsonDocument("Type",new BsonString("Item"))
            .append("Key",ItemStack.CODEC.encode(key,new ExtraInfo()));
        check(entry.type()==Type.ITEM && entry.saveKey().equals(expected) && entry.hasAttributes()==modified
            && BsonDocument.parse(entry.keyJson()).equals(expected)
            && ResourceStack.readKey(expected).equals(entry.withAmount(0))
            && ResourceStack.keyFromJson(entry.keyJson()).equals(entry.withAmount(0)),
            "item identity independent of quantity, modified "+modified);
    }

    private void liquid(boolean modified) {
        var tag=modified ? new BsonDocument("Grade",new BsonInt32(99)) : null;
        var entry=ResourceStack.fluid("Lava",tag,937);
        var expected=new BsonDocument("Type",new BsonString("Fluid")).append("Key",new BsonString("Lava"));
        if (modified) expected.put("Attributes",tag);
        check(entry.type()==Type.FLUID && entry.saveKey().equals(expected) && entry.hasAttributes()==modified
            && BsonDocument.parse(entry.keyJson()).equals(expected)
            && ResourceStack.readKey(expected).equals(entry.withAmount(0))
            && ResourceStack.keyFromJson(entry.keyJson()).equals(entry.withAmount(0)),
            "liquid identity independent of volume, modified "+modified);
    }

    private void list() {
        var ore=ResourceStack.item(BAR.withMetadata("Batch",Codec.INTEGER,99),Long.MAX_VALUE);
        var items=Arrays.asList(null,ore,null,ResourceStack.item(BAR,1000),null);
        var read=ResourceStack.listFromJson(ResourceStack.listJson(items));
        check(items.equals(read) && read.get(1).amount()==Long.MAX_VALUE && ore.equals(ResourceStack.fromJson(ore.json())),
            "full signed maximum and a thousand items survive JSON with leading, interior and trailing gaps");
        for (var entry:List.of(ResourceStack.item(new ItemStack("Rock_Stone_Cobble"),0),ResourceStack.fluid("Water",Long.MAX_VALUE))) {
            var token=entry.wrap();
            check(!ItemStack.isEmpty(token) && token.isValid() && token.getQuantity()==1 && entry.equals(ResourceStack.unwrap(token)),
                "one wrapped display for "+entry.type()+" amount "+entry.amount());
        }
    }

    private void missing() {
        var saved=ResourceStack.item(BAR,1000).save();
        for (String kind:List.of("missing","unknown","malformed","asset")) {
            var row=saved.clone();
            switch (kind) {
                case "missing" -> row.remove("Type");
                case "unknown" -> row.put("Type",new BsonString("AbsentAddon"));
                case "malformed" -> row.put("Type",new BsonInt32(-1));
                case "asset" -> row.getDocument("Key").put("Id",new BsonString("Missing_Alloy"));
            }
            var expected=switch (kind) {
                case "missing" -> "Missing resource type";
                case "unknown" -> "Unknown resource type AbsentAddon";
                case "malformed" -> "Invalid resource type";
                default -> "Unavailable Item key Missing_Alloy";
            };
            var keyData=row.clone();
            keyData.remove("Amount");
            var key=ResourceStack.readKey(keyData);
            var entry=ResourceStack.read(row);
            var token=entry.wrap();
            check(!entry.available() && entry.amount()==1000 && entry.type()==null && expected.equals(entry.issue())
                && !key.available() && key.saveKey().equals(keyData) && expected.equals(key.issue())
                && "Lattice_Unavailable_Entry".equals(token.getItemId())
                && entry.save().equals(row) && token.isValid() && token.getQuantity()==1
                && entry.equals(ResourceStack.unwrap(token)) && entry.equals(ResourceStack.fromJson(entry.json()))
                && entry.equals(ResourceStack.fromBytes(entry.bytes())),
                kind+" key retains a diagnostic, original fields and the full amount");
        }
    }

    private static ResourceStack condition(int remaining) {
        return ResourceStack.item(TOOL.withMaxDurability(100).withDurability(remaining),1);
    }

    private void wear() {
        var clean=ResourceStack.item(TOOL,1);
        var full=ResourceStack.item(TOOL.withDurability(TOOL.getMaxDurability()),1);
        var worn=ResourceStack.item(TOOL.withDurability(TOOL.getMaxDurability()-1),1);
        var broken=ResourceStack.item(TOOL.withDurability(0),1);
        var plain=ResourceStack.item(BAR,1);
        var title=new ItemDisplayMetadata(Message.raw("Blue"),null);
        var named=ResourceStack.item(TOOL.withMetadata(ItemDisplayMetadata.KEYED_CODEC,title),1);
        var cleared=ResourceStack.item(named.item().withMetadata(ItemDisplayMetadata.KEYED_CODEC,null),1);
        check(!clean.damaged() && !plain.damaged() && !full.damaged() && worn.damaged() && worn.wear()==1
            && clean.wear()==0 && broken.maximumWear()>0 && broken.wear()==TOOL.getMaxDurability(),
            "zero, one and maximum wear use native durability");
        check(!clean.hasAttributes() && !full.hasAttributes() && named.hasAttributes() && !cleared.hasAttributes()
            && !named.sameKey(clean) && named.matches(clean,0) && !plain.matches(clean,0),
            "labels change identity until removed and fuzzy matches still distinguish item types");

        var counter=new ResourceCounter();
        var tools=new ResourceStack[101];
        for (int n=0;n<=100;n++) {
            tools[n]=condition(n);
            counter.add(tools[n].item(),1);
        }
        for (int threshold:new int[]{0,25,50,75,99}) {
            int edge=threshold==99 ? 100 : threshold;
            boolean valid=counter.size()==101;
            for (int i=0;i<=100;i++) {
                var same=counter.variants(tools[i].item(),threshold);
                valid &= same.size()==(i>=edge ? 101-edge : edge);
                for (var result:same) valid &= (result.item().getDurability()>=edge)==(i>=edge);
                for (int j=0;j<=100;j++) valid &= tools[i].matches(tools[j],threshold)==((i>=edge)==(j>=edge));
            }
            check(valid,"all 10201 ordered wear pairs agree with variant search at "+threshold);
        }
    }

    private void variants() {
        boolean valid=true;
        for (int pass=0;pass<100;pass++) {
            var counter=new ResourceCounter();
            for (int rank=1;rank<=5;rank++) counter.add(TOOL.withMetadata("Grade",Codec.INTEGER,rank),1);
            valid &= counter.size()==5;
            for (int rank=1;rank<=5;rank++) {
                var original=ResourceStack.item(TOOL.withMetadata("Grade",Codec.INTEGER,rank),1);
                var restored=ResourceStack.fromBytes(original.bytes());
                valid &= restored.item()!=original.item() && original.equals(restored)
                    && original.hashCode()==restored.hashCode() && counter.count(restored.item())==1;
            }
        }
        check(valid,"one hundred sets of five independent metadata keys resolve across packet copies");
    }
}
