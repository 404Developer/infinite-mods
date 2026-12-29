package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeDraftTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String what) { test.expect(ok,"Lattice drafts • "+what); }
    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    private void open(PretendPlayer p,int dx) {
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+dx,y,z)));
    }
    void run(boolean restart,PretendPlayer p,PretendPlayer peer,Runnable done) {
        if (restart) { resume(p,done); return; }

        test.place(x,y,z,"Lattice_Creative_Energy_Cell",UP);
        for (int i=1;i<=4;i++) test.place(x+i,y,z,"Lattice_Pattern_Terminal",UP);
        p.stand(x+1.5,y+1,z+2.5);
        test.when(this::online,120,()->{
            if (!test.expect(online(),"Lattice drafts • four powered Pattern Terminals")) {done.run();return;}
            prepare(p,()->shared(p,peer,done));
        });
    }
    private boolean online() {
        for (int i=1;i<=4;i++) if (at(i)==null || !at(i).online()) return false;
        return true;
    }
    private static final String IRON="Ingredient_Bar_Iron", COPPER="Ingredient_Bar_Copper", CRYSTAL="Ingredient_Crystal_Cyan";
    private static final short ZERO=0;
    void resume(PretendPlayer p,Runnable done) {
        p.stand(x+1.5,y+1,z+2.5);
        test.when(this::online,160,()->verify(p,done));
    }
    private void prepare(PretendPlayer p,Runnable done) {
        var ref=p.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.clear();
        bag.setItemStackForSlot(ZERO,new ItemStack(IRON,3),false);
        bag.setItemStackForSlot((short)1,new ItemStack(COPPER),false);
        bag.setItemStackForSlot((short)2,new ItemStack(CRYSTAL),false);
        at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",4),false);
        at(1).changed();
        open(p,1);
        test.later(10,()->p.click("Tab4"));
        test.later(25,()->p.click("Targets",7,false));
        test.later(30,()->p.click("Storage",0,false));
        test.later(35,()->p.type("ProcessCount","300"));
        test.later(40,()->p.click("Set"));
        test.later(45,()->p.click("ToolToggle"));
        test.later(50,()->p.click("Storage",1,false));
        test.later(55,()->p.click("ToolToggle"));
        test.later(60,()->p.click("OnHand",3,false));
        test.later(65,()->p.click("Storage",2,false));
        test.later(70,()->{
            check(p.slots("Targets").contains("300 "+IRON) && p.slots("OnHand").contains("1 "+CRYSTAL),
                "draft prepared "+p.slots("Targets")+" "+p.slots("OnHand"));
            p.dismiss();
        });
        test.later(78,()->open(p,2));
        test.later(85,()->{
            check(p.text("SourceText").equals("Samples") && p.slots("Samples").stream().allMatch(String::isEmpty),
                "a second terminal has no draft "+p.text("SourceText"));
        });
        test.later(90,()->p.click("Samples",5,false));
        test.later(95,()->p.click("Storage",0,true));
        test.later(100,()->{
            check(p.slots("Samples").contains("1 "+IRON) && bag.getItemStack(ZERO).getQuantity()==3
                && bag.getItemStack((short)1).getQuantity()==1 && bag.getItemStack((short)2).getQuantity()==1,"non-consuming designs");
            p.dismiss();
            test.later(8,()->selectRules(p,done));
        });
    }
    private void selectRules(PretendPlayer p,Runnable done) {
        var ref=p.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.setItemStackForSlot((short)3,new ItemStack("Soil_Sand_Red"),false);
        open(p,3);
        test.later(3,()->p.click("Tab0"));
        test.later(6,()->p.type("Search","Circuitry_Route_Resin_Soil_Sand"));
        test.later(12,()->{
            check(p.slots("Index").contains("1 Circuitry_Plant_Resin"),"draft resin recipe "+p.text("SourceText")+" "+p.text("Page")+" "+p.slots("Index")+" "+at(3).networkStatus());
            p.click("Index",0,false);
        });
        test.later(18,()->p.click("Mode"));
        test.later(24,()->p.click("Storage",3,false));
        test.later(30,()->p.click("Traffic"));
        test.later(36,()->{
            check(locked(p),"select resin with locked sand and stored Naphtha "+p.text("ModeText")+" "+p.text("CostMore")+" "+p.text("TrafficText")+" "+p.text("Reply")+" "+p.text("SourceText"));
            p.dismiss();
            test.later(8,()->verify(p,done));
        });
    }
    private boolean locked(PretendPlayer p) {
        return p.text("ModeText").equals("Locked materials") && p.text("TrafficText").equals("Stored liquid")
            && p.text("CostMore").contains("1000 mB Naphtha");
    }
    private void shared(PretendPlayer p,PretendPlayer q,Runnable done) {
        p.stand(x+3.5,y+1,z+2.5);
        q.stand(x+3.5,y+1,z+2.5);
        test.later(10,()->race(p,q,done));
    }
    private void race(PretendPlayer p,PretendPlayer q,Runnable done) {
        at(4).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",4),false);
        at(4).changed();
        open(p,4);
        open(q,4);
        test.later(10,()->p.click("Tab4"));
        test.later(25,()->p.click("Storage",0,false));
        test.later(31,()->p.click("OnHand",0,false));
        test.later(37,()->p.click("Storage",1,false));
        test.later(47,()->{
            check(q.text("SourceText").equals("Custom") && q.slots("OnHand").contains("1 "+COPPER)
                && q.slots("Targets").contains("3 "+IRON),"peer sees both samples "+q.text("SourceText")+" "+q.slots("Targets"));
            q.click("Targets",0,true);
        });
        test.later(56,()->{
            check(p.slots("Targets").contains("2 "+IRON),"peer decrement reaches the original author");
            q.click("Action");
        });
        test.later(64,()->{
            var pattern=at(4).result().getItemStack(ZERO);
            check(!ItemStack.isEmpty(pattern) && at(4).bays().getItemStack(ZERO).getQuantity()==3,
                "one new card from four blanks "+q.text("Reply"));
            p.click("Action");
            test.later(10,()->{
                check(p.text("Reply").contains("Pattern changed") && at(4).result().getItemStack(ZERO)==pattern
                    && at(4).bays().getItemStack(ZERO).getQuantity()==3,"stale author cannot overwrite the card "+p.text("Reply"));
                p.dismiss();
                q.dismiss();
                test.later(5,done);
            });
        });
    }
    private void verify(PretendPlayer p,Runnable done) {
        open(p,1);
        test.later(9,()->{
            var lines=p.slots("Targets");
            var out=p.slots("OnHand");
            check(p.text("SourceText").equals("Custom") && lines.size()==9 && lines.get(7).equals("300 "+IRON)
                && out.size()==9 && out.get(3).equals("1 "+CRYSTAL),
                "processing draft survives closing "+p.text("SourceText")+" "+lines+" | "+out);
            p.click("Targets",7,false);
        });
        test.later(15,()->p.click("ToolToggle"));
        test.later(22,()->{
            check(p.slots("OnHand").contains("1 "+COPPER),"alternatives remain attached "+p.slots("OnHand"));
            check(at(1).bays().getItemStack(ZERO).getQuantity()==4 && at(1).result().isEmpty(),"four unused blanks");
            p.dismiss();
        });
        test.later(29,()->open(p,2));
        test.later(37,()->{
            var slots=p.slots("Samples");
            check(p.text("SourceText").equals("Samples") && slots.size()==9 && slots.get(5).equals("1 "+IRON)
                && slots.get(4).isEmpty(),"unfinished sample grid remains sparse "+p.text("SourceText")+" "+slots);
            p.dismiss();
            test.later(8,()->open(p,3));
            test.later(16,()->{
                check(locked(p) && at(3).bays().isEmpty() && at(3).result().isEmpty(),
                    "unfinished substitution policy survives "+p.text("ModeText")+" "+p.text("TrafficText")+" "+p.text("CostMore"));
                p.dismiss();
                test.later(6,done);
            });
        });
    }
}
