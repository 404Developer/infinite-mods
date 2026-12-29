package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;

/** Exercise the same terminal, two provider bays, drive and CPUs as the route trials. */
record LatticeMaterialTests(SelfTest test,World world,int x,int y,int z) {
    private static final String RED="Soil_Sand_Red",SAND="Soil_Sand",RESIN="Circuitry_Plant_Resin";
    private static final String CAN="Infinite_Canister",NAPHTHA="Naphtha",WATER="Water";
    private static final short SLOT=0;
    private Device node(int dx) { return Device.at(world,x+dx,y,z); }
    private ItemPort stock() { return node(2).port(Direction.UP); }
    private FluidPort tank() { return node(2).fluidPort(Direction.UP); }
    private int count(String key) {
        var s=stock().extract(100,v->v.getItemId().equals(key),true);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice materials • "+msg); }
    private void clear() {
        var d=node(3);
        d.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Blank_Pattern"),false);
        d.changed();
    }

    void visit(PretendPlayer player,Runnable done) {
        clear();
        node(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_4K"),false);
        node(1).changed();
        var actor=player.ref().getReference();
        var inv=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        inv.clear();
        inv.setItemStackForSlot(SLOT,new ItemStack(RED),false);
        inv.setItemStackForSlot((short)1,new ItemStack("Ingredient_Bar_Iron"),false);
        player.stand(x+3.5,y+1,z+1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(2,()->player.click("Tab0"));
        test.later(5,()->player.type("Search","Circuitry_Route_Resin_Soil_Sand"));
        test.later(10,()->{
            check(player.slots("Index").contains("1 "+RESIN),"find the resin recipe by its server ID");
            player.click("Index",0,false);
        });
        test.later(15,()->{
            check(player.text("ModeText").equals("Allow substitutes") && player.text("TrafficText").equals("Filled containers"),
                "recipe permits both material and fluid choices ("+player.text("Cost")+" "+player.text("CostMore")+")");
            player.click("Mode");
        });
        test.later(20,()->player.click("Storage",1,false));
        test.later(25,()->{
            check(player.text("Reply").equals("Choose a matching material"),"reject an iron bar for a sand ingredient");
            player.click("Action");
        });
        test.later(30,()->{
            check(player.text("Reply").equals("Pick a sample for each material") && !node(3).bays().isEmpty(),
                "an unfinished selection spends no blank");
            player.click("Storage",0,false);
        });
        test.later(35,()->player.click("Traffic"));
        test.later(40,()->{
            check(player.text("ModeText").equals("Locked materials") && player.text("TrafficText").equals("Stored liquid")
                && player.text("CostMore").contains("1000 mB Naphtha") && inv.getItemStack(SLOT).getQuantity()==1,
                "empty-container-free bill and non-consuming red sand sample ("+player.text("CostMore")+")");
            player.click("Action");
        });
        test.later(44,player::dismiss);
        test.later(48,()->player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+3,y,z))));
        test.later(52,()->{
            check(player.hasPage() && player.text("Reply").equals("Loaded pattern") && player.text("ModeText").equals("Locked materials") && player.text("TrafficText").equals("Stored liquid")
                && player.text("CostMore").contains("1000 mB Naphtha"),"reopen the exact material and liquid substitutions");
            player.click("Traffic");
        });
        test.later(55,()->{
            check(player.text("TrafficText").equals("Mixed supply") && player.text("ModeText").equals("Locked materials"),
                "a mixed liquid source retains the locked ingredient");
            player.click("Traffic");
        });
        test.later(58,()->{
            check(player.text("TrafficText").equals("Filled containers") && player.text("ModeText").equals("Locked materials"),
                "change the fluid choice without changing the locked sand ("+player.text("TrafficText")+" "+player.hasPage()+")");
            player.click("Reset");
        });
        test.later(60,()->{
            check(player.text("TrafficText").equals("Stored liquid"),"read the original choices again");
            player.click("Action");
        });
        test.later(65,()->{
            check(player.text("Reply").equals("Pattern ready") && node(3).bays().isEmpty(),"re-encode in place without another blank ("+player.text("Reply")+")");
            inv.setItemStackForSlot(SLOT,new ItemStack(RED,3),false);
            inv.setItemStackForSlot((short)1,new ItemStack(CAN+"_Naphtha"),false);
            player.click("Draft");
        });
        var expected=new ItemStack[1];
        test.later(70,()->{
            expected[0]=node(3).result().getItemStack(SLOT);
            removedIngredient(expected[0]);
            check(player.text("SourceText").equals("Samples") && player.slots("Samples").contains("3 "+RED)
                && player.slots("Samples").contains("1 "+CAN+"_Naphtha") && player.slots("Example").contains("1 "+RESIN)
                && player.text("TrafficText").equals("Stored liquid"),"preview the physical recipe behind a stored liquid choice");
            player.click("Sort");
        });
        test.later(75,()->{
            check(player.text("Page").equals("No matching recipe"),"clear all samples without erasing the pattern");
            player.click("Samples",8,false);
        });
        test.later(80,()->player.click("Storage",0,false));
        test.later(85,()->player.click("Storage",1,true));
        test.later(90,()->{
            check(player.slots("Samples").get(8).equals("3 "+RED) && player.slots("Example").contains("1 "+RESIN)
                && player.text("ModeText").equals("Locked materials"),"recognize red sand and a canister in two corners ("+player.text("Selection")+")");
            player.click("Samples",8,true);
        });
        test.later(95,()->{
            check(player.text("Page").equals("No matching recipe"),"remove a required ingredient and invalidate the preview");
            player.click("Storage",0,false);
        });
        test.later(100,()->player.click("Traffic"));
        test.later(105,()->player.click("Example",0,false));
        test.later(110,()->{
            check(player.text("Reply").equals("Pattern ready") && expected[0].equals(node(3).result().getItemStack(SLOT))
                && Containers.stacks(inv).equals(java.util.List.of(new ItemStack(RED,3),new ItemStack(CAN+"_Naphtha"))),
                "the result slot produces the same locked pattern and leaves both samples alone ("+player.text("Reply")+")");
            player.dismiss();
            var entry=install(4);
            if (entry==null) { done.run(); return; }
            locked(entry,player,done);
        });
    }

    @SuppressWarnings("deprecation")
    private void removedIngredient(ItemStack original) {
        var saved=original.getMetadata().toJson();
        var broken=original.withMetadata(org.bson.BsonDocument.parse(saved.replace(RED,"OldPack_RedSand")));
        var icon=Crafting.patternIcon(broken);
        var display=icon.getFromMetadataOrNull(
            com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata.KEYED_CODEC);
        var msg=display==null ? "" : display.getDescription().getRawText();
        check("Lattice_Unavailable_Entry".equals(icon.getItemId()) && msg.contains("OldPack_RedSand (missing)")
            && msg.contains(RESIN) && msg.contains("Locked materials") && msg.contains("Stored liquid")
            && msg.contains("1000 mB Naphtha") && msg.contains("Circuitry_Route_Resin_Soil_Sand"),
            "lost red sand still identifies resin, stored liquid and actual recipe "+msg.replace('\n',' '));
    }

    private String install(int n) {
        var encoder=node(3);
        var pattern=encoder.result().getItemStack(SLOT);
        if (!check(!ItemStack.isEmpty(pattern) && Containers.move(encoder.result(),SLOT,node(4).bays(),(short)n,1)==1,
            "install encoded pattern in bay "+(n+1))) return null;
        node(4).changed();
        encoder.changed();
        return pattern.getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
    }

    private void locked(String entry,PretendPlayer player,Runnable done) {
        stock().insert(new ItemStack(SAND,6),false);
        check(tank().insert(NAPHTHA,2700,false)==2700,"fill the fluid cell");
        check(Crafting.request(node(7),entry,2).startsWith("Queued") && count(SAND)==6 && tank().amount()==2700
            && node(6).reserved(new ItemStack(SAND))==0,"regular sand cannot replace a locked red input");
        stock().insert(new ItemStack(RED,6),false);
        test.when(()->node(6).pending()==0,65,()->{
            check(count(RESIN)==2 && count(SAND)==6 && count(RED)==0 && count(CAN)==0 && tank().amount()==700,
                "two batches consumed exactly 2000 mB, only red sand and no canisters ("+node(6).status()+")");
            check(tank().extract(NAPHTHA,9999,false)==700,"exact naphtha remainder");
            physical(player,done);
        });
    }

    private void physical(PretendPlayer player,Runnable done) {
        clear();
        if (!check(Crafting.encode(node(3),"Circuitry_Route_Resin_Soil_Sand"),"encode the default flexible variant")) { done.run(); return; }
        String entry=install(5);
        if (entry==null) { done.run(); return; }
        stock().insert(new ItemStack(CAN+"_Naphtha"),false);
        check(Crafting.request(node(7),entry,1).startsWith("Queued"),"same recipe coexists with different choices");
        test.when(()->node(6).pending()==0,60,()->{
            check(count(RESIN)==3 && count(SAND)==3 && count(CAN)==1 && count(CAN+"_Naphtha")==0,
                "physical canister variant uses any sand and returns one empty");
            dough(player,done);
        });
    }

    private void mixed(PretendPlayer player,Runnable done) {
        clear();
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(2,()->player.click("Tab0"));
        test.later(5,()->player.type("Search","Circuitry_Route_Resin_Soil_Sand"));
        test.later(10,()->player.click("Index",0,false));
        test.later(15,()->player.click("Traffic"));
        test.later(20,()->player.click("Traffic"));
        test.later(25,()->{
            check(player.text("TrafficText").equals("Mixed supply"),"combine full containers and fluid storage");
            player.click("Action");
        });
        test.later(30,()->{
            player.dismiss();
            String id=install(7);
            if (id==null) { done.run(); return; }
            var full=new ItemStack(CAN+"_Naphtha");
            var liquid=Crafting.fluidSample(NAPHTHA,1);
            check(stock().extract(1,s->s.getItemId().equals(CAN),false)!=null && count(CAN)==0
                && stock().insert(new ItemStack(SAND,9),false)==9 && count(SAND)==12 && stock().insert(full,false)==1
                && tank().insert(NAPHTHA,3500,false)==3500,"one canister and 3500 mB available for four batches");
            check(Crafting.request(node(7),id,4).startsWith("Queued") && node(6).reserved(full)==1
                && node(6).reserved(liquid)==3000 && tank().extract(NAPHTHA,5000,true)==500 && count(CAN)==0
                && Crafting.cancelJob(node(6)) && count(CAN+"_Naphtha")==1 && count(CAN)==0 && count(SAND)==12
                && tank().extract(NAPHTHA,5000,true)==3500,"reserve only complete doses, then refund both media");
            check(Crafting.request(node(7),id,4).startsWith("Queued"),"resubmit the mixed order");
            test.when(()->node(6).pending()==0,160,()->{
                check(count(RESIN)==7 && count(SAND)==0 && count(CAN)==1 && count(CAN+"_Naphtha")==0
                    && tank().extract(NAPHTHA,5000,true)==500 && tank().extract(WATER,1000,true)==150,
                    "four resin from one canister and 3000 mB leave one empty shell and all stray water ("+node(6).status()+")");
                done.run();
            });
        });
    }

    private void dough(PretendPlayer player,Runnable done) {
        clear();
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(2,()->{
            check(player.text("SourceText").equals("Samples") && player.slots("Example").contains("1 "+RESIN),
                "the last edited sample grid reopens after the card is taken");
            player.click("Draft");
        });
        test.later(6,()->{
            check(player.text("SourceText").equals("Recipes"),"return from the saved grid to the recipe list");
            player.type("Search","^Ingredient_Dough$");
        });
        test.later(10,()->player.click("Index",0,false));
        test.later(15,()->player.click("Traffic"));
        test.later(20,()->{
            check(player.text("CostMore").contains("250 mB Water"),"the native tankard is a quarter bucket ("+player.text("CostMore")+")");
            player.click("Action");
        });
        test.later(25,()->{
            player.dismiss();
            String entry=install(6);
            if (entry==null) { done.run(); return; }
            stock().insert(new ItemStack("Ingredient_Flour",2),false);
            stock().insert(new ItemStack("Food_Egg",4),false);
            check(tank().insert(WATER,650,false)==650 && Crafting.request(node(7),entry,2).startsWith("Queued")
                && tank().amount()==150 && Crafting.cancelJob(node(6)) && tank().amount()==650,
                "cancelling returns exactly half a bucket");
            check(Crafting.request(node(7),entry,2).startsWith("Queued"),"resubmit the same dough order");
            test.when(()->node(6).pending()==0,60,()->{
                check(count("Ingredient_Dough")==2 && count("Deco_Tankard")==0 && tank().amount()==150
                    && count("Food_Egg")==0 && count("Ingredient_Flour")==0,
                    "two native crafts leave 150 mB and generate no phantom tankards");
                mixed(player,done);
            });
        });
    }
}
