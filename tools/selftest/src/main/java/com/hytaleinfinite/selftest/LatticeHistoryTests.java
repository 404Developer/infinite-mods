package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import org.bson.BsonDocument;
import com.hypixel.hytale.codec.Codec;
import java.util.List;

/** Simulate removing a dependency between saving and using a pattern. */
record LatticeHistoryTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final List<String> KEYS=List.of("OldPack_Reagent","OldPack_Product","OldPack_Oil");
    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    private boolean check(boolean value,String msg) { return test.expect(value,"Lattice history • "+msg); }
    private ItemStack slot(int i) { return at(3).bays().getItemStack((short)i); }

    void run(boolean resume) {
        if (!resume) {
            test.place(x+2,y+1,z,"Lattice_Sky_Stone_Chest",Direction.UP);
            String[] blocks={"Creative_Energy_Cell","Pattern_Access_Terminal","Pattern_Terminal","Pattern_Provider"};
            for (int i=0;i<blocks.length;i++) test.place(x+i,y,z,"Lattice_"+blocks[i],Direction.UP);
        }
        test.later(12,()->test.when(()->at(2)!=null && at(2).online() && at(3).online(),70,()->{
            if (!resume) prepare();
            inspect();
            inspectExtra();
        }));
    }

    @SuppressWarnings("deprecation")
    private void prepare() {
        at(2).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"),false);
        var sample=new ItemStack("Ingredient_Bar_Copper",3);
        var result=new ItemStack("Lattice_Prism",2);
        if (!check(Crafting.encodeProcess(at(2),List.of(sample,Crafting.fluidSample("Water",375)),List.of(result)),
            "start with a valid mixed bill")) return;
        var pattern=at(2).result().getItemStack(ZERO);
        if (!check(Crafting.patternIcon(pattern).equals(result),"show a healthy product normally")) return;
        String data=pattern.getMetadata().toJson();
        var before=List.of(sample.getItemId(),result.getItemId(),"Water");
        for (short i=0;i<3;i++) {
            var changed=BsonDocument.parse(data.replace(before.get(i),KEYS.get(i)));
            var item=pattern.withMetadata(changed).withMetadata("Note",Codec.STRING,"retain "+i);
            at(3).bays().setItemStackForSlot(i,item,false);
        }
        at(3).bays().setItemStackForSlot((short)3,new ItemStack("Lattice_Processing_Pattern"),false);
        at(3).bays().setItemStackForSlot((short)4,new ItemStack("Lattice_Encoded_Pattern").withMetadata("Note",Codec.STRING,"unbound"),false);
        at(3).changed();
        extra();
    }

    private com.hytaleinfinite.api.item.ItemPort chest() {
        return com.hytaleinfinite.api.item.ItemLookup.find(world,x+2,y+1,z,Direction.UP);
    }

    @SuppressWarnings("deprecation")
    private void extra() {
        var writer=at(2);
        writer.result().clear();
        writer.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",2),false);
        check(Crafting.encodeProcess(writer,List.of(new ItemStack("Ingredient_Bar_Iron"),new ItemStack("Lattice_Prism")),
            List.of(new ItemStack("Ingredient_Stick"))),"encode two separate one-item inputs and one output");
        var process=writer.result().getItemStack(ZERO);
        String data=process.getMetadata().toJson();
        var provider=at(3).bays();
        provider.setItemStackForSlot((short)5,process.withMetadata("LatticeResourceTypes",Codec.STRING_ARRAY,
            new String[]{"OldPack:Ore","OldPack:Ore","OldPack:Ore"}),false);
        provider.setItemStackForSlot((short)6,process.withMetadata(BsonDocument.parse(
            data.replace("Ingredient_Bar_Iron","OldPack_Iron"))),false);
        provider.setItemStackForSlot((short)7,process.withMetadata(BsonDocument.parse(
            data.replace("Ingredient_Stick","OldPack_Stick"))),false);
        writer.result().clear();
        var key=com.hytaleinfinite.api.recipe.MachineRecipes.automatic(com.hypixel.hytale.protocol.BenchType.Crafting)
            .stream().filter(r->r.getPrimaryOutput()!=null && "Lattice_Glass_Fibre".equals(r.getPrimaryOutput().getItemId())
            && !r.getId().contains("Unpack_")).findFirst().orElseThrow().getId();
        check(Crafting.encode(writer,key),"encode native fibre recipe");
        var original=writer.result().getItemStack(ZERO);
        check("Lattice_Glass_Fibre".equals(Crafting.patternIcon(original).getItemId()),"native recipe notes are advisory only");
        provider.setItemStackForSlot((short)8,original.withMetadata(BsonDocument.parse(
            original.getMetadata().toJson().replace("Lattice_Prism","OldPack_Gem"))),false);
        check(chest().insert(original.withMetadata("LatticeRecipe",Codec.STRING,"OldPack_Recipe"),false)==1,
            "place unresolvable native pattern in physical chest");
        writer.result().clear();
        at(3).changed();
    }

    private String unavailable(ItemStack s) {
        var icon=Crafting.patternIcon(s);
        if (!"Lattice_Unavailable_Entry".equals(icon.getItemId())) return "";
        var display=icon.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        return display.getDescription().getRawText();
    }

    private void inspectExtra() {
        var lost=unavailable(slot(5));
        check(lost.contains("1 × Ingredient_Stick (OldPack:Ore)") && lost.contains("1 × Ingredient_Bar_Iron (OldPack:Ore)")
            && lost.contains("1 × Lattice_Prism (OldPack:Ore)") && lost.split("missing",-1).length==4,
            "unknown storage type qualifies all three resources "+lost.replace('\n',' '));
        check(unavailable(slot(6)).contains("Input 1   /   1 × OldPack_Iron (missing)"),
            "lost first process input prevents decoding");
        var out=unavailable(slot(7));
        check(out.contains("Output 1   /   1 × OldPack_Stick (missing)") && out.contains("Input 1   /   1 × Ingredient_Bar_Iron")
            && out.contains("Input 2   /   1 × Lattice_Prism"),"unavailable result keeps both inputs in order");
        var nativeBill=unavailable(slot(8));
        check(nativeBill.contains("4 × Lattice_Glass_Fibre") && nativeBill.contains("1 × OldPack_Gem (missing)")
            && nativeBill.contains("1 × Ingredient_Bar_Copper") && nativeBill.contains("Matching materials")
            && nativeBill.contains("Filled containers") && nativeBill.contains(slot(8).getFromMetadataOrNull("LatticeRecipe",Codec.STRING)),
            "native ingredient lost, show result, second input, supply, matching and recipe "+nativeBill.replace('\n',' '));
        var actual=chest().extract(1,s->true,true);
        check(!ItemStack.isEmpty(actual) && unavailable(actual).contains("OldPack_Recipe")
            && unavailable(actual).contains("4 × Lattice_Glass_Fibre"),"bad recipe id stays in chest, unreadable as executable work");
    }

    private void inspect() {
        for (int i=0;i<3;i++) {
            var icon=Crafting.patternIcon(slot(i));
            var display=icon.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            String message=display==null ? "" : display.getDescription().getRawText();
            check(icon.getItemId().equals("Lattice_Unavailable_Entry") && message.contains(KEYS.get(i))
                && message.contains("3 × ") && message.contains("2 × ") && message.contains("375 mB ")
                && message.contains("(missing)") && message.contains("Output 1") && message.contains("Input 2"),
                "preserve the readable bill including "+KEYS.get(i)+" ("+message.replace('\n',' ')+")");
        }
        check(Crafting.patternIcon(slot(3)).getItemId().equals("Lattice_Unavailable_Entry") && Crafting.craftable(at(1)).isEmpty(),
            "empty tag and all missing entries are ineligible for jobs");
        check(Crafting.patternIcon(slot(4)).getItemId().equals("Lattice_Unavailable_Entry")
            && "unbound".equals(slot(4).getFromMetadataOrNull("Note",Codec.STRING)),
            "missing recipe component leaves other metadata intact");
    }

    void visit(PretendPlayer player,Runnable done) {
        var ref=player.ref().getReference();
        var inv=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        var original=slot(2);
        player.stand(x+1.5,y+1,z+1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+1,y,z)));
        for (int i=0;i<3;i++) {
            int index=i;
            test.later(4+i*12,()->player.type("Search",KEYS.get(index)));
            test.later(8+i*12,()->player.click("Provider0",index,false));
            test.later(12+i*12,()->check(player.text("Cost").equals(KEYS.get(index))
                && player.text("CostMore").contains(List.of("Input 1","Output 1","Input 2").get(index))
                && player.slots("Provider0").get(index).equals("1 Lattice_Unavailable_Entry"),
                "find and identify "+KEYS.get(index)+" ("+player.text("Cost")+", "+player.text("CostMore")+")"));
        }
        test.later(40,()->player.click("Action"));
        test.later(44,()->{
            check(ItemStack.isEmpty(slot(2)) && Containers.stacks(inv).contains(original)
                && "retain 2".equals(original.getFromMetadataOrNull("Note",Codec.STRING)),
                "return original processing data including the removed liquid");
            player.dismiss();
            test.later(4,done);
        });
    }
}
