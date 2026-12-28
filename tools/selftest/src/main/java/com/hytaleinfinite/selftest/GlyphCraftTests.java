package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import com.hytaleinfinite.glyph.Retrofit;
import java.util.HashMap;
import java.util.Map;

/** Native Hytale recipes with an offset pattern and a returned container. */
record GlyphCraftTests(SelfTest test,World world,int x,int y,int z) {
    void run() {
        for (int offset:new int[]{0,1,4,5}) tool(x+offset*2,offset);
        output(x+4);
        fittings(x+6);
        runic(x+12);
        returns(x+14);
    }

    private static String report(GlyphNode rover) {
        return rover.status()+" "+rover.screen().replaceAll("\\s+"," ").strip();
    }

    private GlyphNode robot(int cx) {
        test.place(cx,y,z,"Glyph_Rover",Direction.UP);
        return GlyphNode.at(world,cx,y,z);
    }

    private void fittings(int cx) {
        var rover=robot(cx);
        var bag=rover.inventory();
        short slot=13;
        var plate=new ItemStack("Glyph_Link_Plate");
        bag.setItemStackForSlot(slot,plate.withMetadata("PrivateFixture",org.bson.BsonDocument.parse("{tag:1}")));
        test.expect(Retrofit.preview(bag)==null,"Glyph / wiring conversion protects a marked fitting");
        bag.setItemStackForSlot(slot,plate);
        bag.setItemStackForSlot((short)1,new ItemStack("Glyph_Data_Cable"));
        test.expect(Retrofit.preview(bag)==null,"Glyph / wiring conversion rejects an extra cable");
        bag.removeItemStackFromSlot((short)1,1);
        var preview=Retrofit.preview(bag);
        test.expect(preview!=null && preview.slot()==slot && preview.machine().getItemId().equals("Glyph_Link_Port")
            && bag.getItemStack(slot).isStackableWith(plate),"Glyph / Link Plate preview stays in its slot without payment");
        rover.save(world,"startup.lua","""
            assert(turtle.craft(0,"refit") and turtle.getLastCraftCount()==0)
            assert(not turtle.craft(1,"Glyph_Link_Plate"))
            assert(turtle.getItemDetail(14).name=="Glyph_Link_Plate")
            assert(turtle.craft(1) and turtle.getLastCraftCount()==1)
            assert(turtle.getItemDetail(14).name=="Glyph_Link_Port")
            assert(turtle.craft(1,"Glyph_Link_Plate"))
            assert(turtle.getItemDetail(14).name=="Glyph_Link_Plate")
            print("plate restored")
            """);
        rover.boot(world,null);
        test.when(()->rover.screen().contains("plate restored") || rover.status().equals("Ready"),145,()->{
            test.expect(rover.screen().contains("plate restored") && Containers.stacks(bag).size()==1 &&
                bag.getItemStack(slot).isStackableWith(plate),"Glyph / one Link Plate to Port and back / "+report(rover));
            rover.powerOff(world);
        });
    }

    private void runic(int cx) {
        var rover=robot(cx);
        var bag=rover.inventory();
        var gold=new ItemStack("Ingredient_Bar_Gold",6);
        bag.setItemStackForSlot((short)4,gold);
        bag.setItemStackForSlot((short)10,new ItemStack("Ingredient_Crystal_Cyan",2));
        bag.setItemStackForSlot((short)15,gold.withQuantity(2));
        test.expect(Retrofit.preview(bag)==null,"Glyph / Runic refit requires a server-issued Relay");
        bag.removeItemStackFromSlot((short)15,2);
        bag.setItemStackForSlot((short)8,new ItemStack("Glyph_Rune_Relay"));
        test.expect(Retrofit.preview(bag)==null && bag.getItemStack((short)4).getQuantity()==6,
            "Glyph / incomplete Runic refit spends nothing");
        bag.setItemStackForSlot((short)15,gold.withQuantity(2));
        bag.removeItemStackFromSlot((short)10,2);
        test.expect(Retrofit.preview(bag)==null,"Glyph / Runic refit also requires a Cyan Crystal");
        bag.setItemStackForSlot((short)10,new ItemStack("Ingredient_Crystal_Cyan",2));
        rover.save(world,"startup.lua","""
            assert(turtle.craft(0,"Glyph_Runic_Terminal") and turtle.getLastCraftCount()==0)
            assert(turtle.getItemDetail(9).name=="Glyph_Rune_Relay")
            assert(turtle.getItemCount(5)==6 and turtle.getItemCount(16)==2 and turtle.getItemCount(11)==2)
            assert(turtle.craft(1,"refit") and turtle.getLastCraftCount()==1)
            assert(turtle.getItemDetail(9).name=="Glyph_Runic_Terminal" and turtle.getItemCount(9)==1)
            assert(turtle.getItemCount(5)==0 and turtle.getItemCount(16)==1 and turtle.getItemCount(11)==1)
            assert(not turtle.craft(1,"refit"))
            print("runic refit")
            """);
        rover.boot(world,null);
        test.when(()->rover.screen().contains("runic refit") || rover.status().equals("Ready"),145,()->{
            test.expect(rover.screen().contains("runic refit") && Containers.stacks(bag).size()==3 &&
                bag.getItemStack((short)8).isStackableWith(new ItemStack("Glyph_Runic_Terminal")),
                "Glyph / Rune Relay refit, split gold and exact change / "+report(rover));
            rover.powerOff(world);
        });
    }

    private void output(int cx) {
        var rover=robot(cx);
        var bag=rover.inventory();
        var core=new ItemStack("Glyph_Logic_Core");
        bag.setItemStackForSlot((short)0,new ItemStack("Ingredient_Bar_Copper",4));
        bag.setItemStackForSlot((short)1,new ItemStack("Ingredient_Crystal_Cyan",2));
        bag.setItemStackForSlot((short)3,new ItemStack("Bench_WorkBench"));
        bag.setItemStackForSlot((short)15,core.withQuantity(core.getItem().getMaxStack()-2));
        rover.save(world,"startup.lua","""
            assert(turtle.select(4) and turtle.equipLeft())
            local bench=assert(peripheral.wrap("left"))
            local core="Glyph_Logic_Core"
            assert(turtle.select(16) and turtle.getItemSpace()==2)
            assert(select("#",bench.craft(0,core))==1 and turtle.getLastCraftCount()==0)
            assert(turtle.getItemCount(1)==4 and turtle.getItemCount(2)==2)
            local ok,err=pcall(bench.craft,65,core)
            assert(not ok and err:find("Crafting count 65 out of range",1,true),err)
            ok,err=pcall(turtle.craft,-1,core)
            assert(not ok and err:find("Crafting count -1 out of range",1,true),err)
            assert(not pcall(turtle.craft,"1",core))
            print("batch checks")
            assert(bench.craft(1,core) and turtle.getLastCraftCount()==2)
            assert(turtle.getItemSpace()==0 and turtle.getItemCount(1)==2)
            print("first result")
            assert(turtle.craft(1,core) and turtle.getLastCraftCount()==2)
            assert(turtle.getSelectedSlot()==16 and turtle.getItemCount(1)==2)
            assert(turtle.getItemDetail(1).name==core and turtle.getItemCount(2)==0)
            ok,err=turtle.craft(1,core)
            assert(not ok and err=="No matching recipes" and turtle.getLastCraftCount()==0,err)
            print("batch wrapped")
            """);
        rover.boot(world,null);
        test.when(()->rover.screen().contains("batch wrapped") || rover.status().equals("Ready"),180,()->{
            test.expect(rover.screen().contains("batch checks"),"Glyph / both crafting APIs validate counts before paying / "+report(rover));
            test.expect(rover.screen().contains("first result"),"Glyph / fitted Workbench fills selected stack / "+report(rover));
            test.expect(rover.screen().contains("batch wrapped"),"Glyph / Rover crafting wraps results to slot one and resets failed count / "+report(rover));
            rover.powerOff(world);
        });
    }

    private void tool(int cx,int i) {
        var rover=robot(cx);
        var bag=rover.inventory();
        for (int slot=i;slot<i+3;slot++)
            bag.setItemStackForSlot((short)slot,new ItemStack("Ingredient_Bar_Iron",slot==i?3:1));
        bag.setItemStackForSlot((short)(i+5),new ItemStack("Ingredient_Leather_Light",2));
        bag.setItemStackForSlot((short)(i+9),new ItemStack("Ingredient_Fabric_Scrap_Linen",2));
        rover.save(world,"startup.lua","""
            assert(turtle.select(15) and turtle.craft(0,"Tool_Pickaxe_Iron"))
            assert(turtle.craft(1,"Tool_Pickaxe_Iron"))
            assert(turtle.getLastCraftCount()==1 and turtle.getItemDetail(15).name=="Tool_Pickaxe_Iron")
            print("forged")
            """);
        rover.boot(world,null);
        test.when(()->rover.screen().contains("forged") || rover.status().equals("Ready"),145,()->{
            var items=Containers.stacks(bag);
            test.expect(rover.screen().contains("forged") && items.size()==1 && items.getFirst().getQuantity()==1 &&
                items.getFirst().getItemId().equals("Tool_Pickaxe_Iron"),
                "Glyph / split iron tool ingredients at cargo offset "+i+" / "+report(rover));
            rover.powerOff(world);
        });
    }

    private void returns(int cx) {
        var rover=robot(cx);
        var bag=rover.inventory();
        bag.setItemStackForSlot((short)0,new ItemStack(LiquidMeasure.MILK));
        for (short i=1;i<16;i++) bag.setItemStackForSlot(i,new ItemStack("Ingredient_Charcoal"));
        rover.save(world,"startup.lua","""
            assert(turtle.craft(0,"Food_Cheese"))
            local ok,why=turtle.craft(1,"Food_Cheese")
            assert(not ok and why=="No room for result",tostring(why))
            assert(turtle.getItemDetail(1).name:find("Filled_Milk"))
            print("reserved")
            assert(turtle.select(2) and turtle.transferTo(3))
            assert(turtle.craft(1,"Food_Cheese"))
            print("returned")
            """);
        rover.boot(world,null);
        test.when(()->rover.screen().contains("returned") || rover.status().equals("Ready"),145,()->{
            var items=new HashMap<String,Integer>();
            for (var stack:Containers.stacks(bag)) items.merge(stack.getItemId(),stack.getQuantity(),Integer::sum);
            test.expect(rover.screen().contains("reserved"),"Glyph / full cargo keeps milk when the bucket cannot fit / "+report(rover));
            test.expect(rover.screen().contains("returned") &&
                items.equals(Map.of(LiquidMeasure.BUCKET,1,"Food_Cheese",1,"Ingredient_Charcoal",15)),
                "Glyph / cheese recipe returns its bucket without losing cargo / "+items+" / "+report(rover));
            rover.powerOff(world);
        });
    }
}
