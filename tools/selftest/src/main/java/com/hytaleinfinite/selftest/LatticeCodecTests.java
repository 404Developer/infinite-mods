package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hytaleinfinite.lattice.ResourceItems;
import com.hytaleinfinite.lattice.ResourceSlots;
import com.hytaleinfinite.lattice.ResourceStack;
import java.util.List;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonString;

record LatticeCodecTests(SelfTest test) {
    private static final ItemStack FIRST=new ItemStack("Lattice_Formation_Core");
    private static final ItemStack LAST=new ItemStack("Lattice_Annihilation_Core");
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Copper").withMetadata("Lot",Codec.INTEGER,417);
    private static final String MISSING="Lattice_Unavailable_Entry", LOST="RecoveryTest_MissingCopper";

    private void check(boolean ok,String label) { test.expect(ok,"Lattice codecs • "+label); }

    void run(boolean resume) {
        if (resume) return;
        var batch=List.of(FIRST,BAR.withQuantity(23),LAST);
        var nativeCodec=new ArrayCodec<>(ItemStack.CODEC,ItemStack[]::new);
        var data=nativeCodec.encode(batch.toArray(ItemStack[]::new),new ExtraInfo()).asArray();
        var original=data.get(1).asDocument();
        var lost=original.clone();
        lost.put("Id",new BsonString(LOST));
        var marker=ResourceItems.read(lost);
        check(ResourceItems.read(original).equals(batch.get(1)) && marker.getItemId().equals(MISSING)
            && marker.getQuantity()==1 && ResourceItems.issue(marker).equals("Unavailable Item key "+LOST)
            && ResourceItems.save(marker).equals(lost),"one unavailable item retains its raw native data and diagnostic");

        check(ResourceItems.saveList(batch).equals(data),"matches native item array encoding including quantity and metadata");
        check(ResourceItems.readList(data).equals(batch),"accepts a native array without converting the entries");
        data.set(1,lost);
        var imported=ResourceItems.readList(data);
        check(imported.equals(List.of(FIRST,marker,LAST)),"unavailable middle item leaves both neighbors intact");
        var recovered=ResourceItems.saveList(imported);
        check(recovered.equals(data),"unavailable item list writes back the exact original document");
        recovered.get(1).asDocument().put("Id",new BsonString(BAR.getItemId()));
        check(ResourceItems.readList(recovered).equals(batch) && ResourceItems.saveList(imported).equals(data),
            "restoring the ID returns all 23 bars with lot 417 without mutating the marker");
        nested();
        missing();
    }

    private static ItemStack packed(int quantity) {
        var contents=new BsonDocument();
        ItemStackItemContainer.CAPACITY_CODEC.put(contents,(short)1,new ExtraInfo());
        ItemStackItemContainer.ITEMS_CODEC.put(contents,new ItemStack[]{BAR.withQuantity(quantity)},new ExtraInfo());
        return new ItemStack("Rock_Stone_Cobble").withMetadata(ItemStackItemContainer.CONTAINER_CODEC,contents);
    }

    private static List<ResourceStack> keys(ItemStack middle) {
        return List.of(ResourceStack.item(FIRST,1),ResourceStack.item(middle,1),ResourceStack.item(LAST,1));
    }

    private static boolean isolated(List<ResourceStack> entries,String error) {
        if (entries.size()!=3) return false;
        var bad=entries.get(1);
        return entries.getFirst().equals(ResourceStack.item(FIRST,1))
            && entries.getLast().equals(ResourceStack.item(LAST,1))
            && bad!=null && !bad.available() && bad.amount()==1 && bad.issue().equals(error)
            && bad.wrap().getItemId().equals(MISSING) && ResourceStack.unwrap(bad.wrap()).equals(bad);
    }

    private void nested() {
        int max=BAR.getItem().getMaxStack();
        var valid=keys(packed(max));
        check(valid.equals(ResourceStack.listFromJson(ResourceStack.listJson(valid))),
            "a nested native container accepts the maximum stack");
        var invalid=packed(999);
        String error="Nested "+BAR.getItemId()+" quantity 999 exceeds "+max;
        boolean caught=false;
        try { ResourceItems.check(invalid); }
        catch (IllegalArgumentException e) { caught=error.equals(e.getMessage()); }
        check(caught,"strict validation rejects a nested 999 stack");
        var input=keys(invalid);
        check(isolated(input,error),"an invalid nested stack is already unavailable before saving");
        var serialized=ResourceStack.listJson(input);
        var entries=ResourceStack.listFromJson(serialized);
        check(isolated(entries,error) && serialized.equals(ResourceStack.listJson(entries)),
            "nested quantity error keeps the two cores, amount, reason and original data");

        var slots=new ResourceSlots(3,ResourceSlots.Mode.STORAGE,10,null);
        for (int i=0;i<3;i++) slots.set(i,input.get(i));
        var data=slots.save();
        slots.read(data);
        check(data.equals(slots.save()) && slots.key(1)==null && slots.amount(1)==1
            && slots.extract(1,input.get(1),false)==0 && slots.extract(2,input.get(2),false)==1
            && slots.extract(0,input.get(0),false)==1 && !slots.isEmpty(),"only valid slots can be extracted after import");
    }

    private void missing() {
        var broken=ResourceStack.listJson(keys(BAR)).replace(BAR.getItemId(),LOST);
        var restored=ResourceStack.listFromJson(broken);
        check(isolated(restored,"Unavailable Item key "+LOST)
            && BsonArray.parse(ResourceStack.listJson(restored)).equals(BsonArray.parse(broken)),
            "unknown middle key keeps both cores and its original item ID");
    }
}
