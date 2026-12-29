package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeIngredientTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final String BAR="Ingredient_Bar_Copper", IRON="Ingredient_Bar_Iron", PRISM="Lattice_Prism",
        PHASE="Lattice_Phase_Crystal", FIBRE="Lattice_Glass_Fibre", FRAME="Lattice_Frame", OUT="Lattice_Energy_Acceptor";
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice ingredient orders • "+text); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private long count(String id) { try(var tx=at(1).beginCellTransaction()){ return tx.count(new ItemStack(id)); } }
    private boolean put(String id,int n) {
        try(var tx=at(1).beginCellTransaction()){ return tx.insert(new ItemStack(id),n)==n && tx.commit(); }
    }

    private void pattern(String id,int slot) {
        var key=MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
            && id.equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_")).findFirst().orElseThrow().getId();
        var encoder=at(2);
        encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"),false);
        encoder.changed();
        check(Crafting.encode(encoder,key) && Containers.move(encoder.result(),ZERO,at(3).bays(),(short)slot,1)==1,
            "install "+key);
        at(3).changed();
    }
    void visit(PretendPlayer p,Runnable done) {
        String[] line={"Creative_Energy_Cell","Drive","Pattern_Terminal","Pattern_Provider","Assembler","Crafting_Storage_1K","Crafting_Terminal","Interface"};
        for(int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],UP);
        p.stand(x+6.5,y+1,z+1.5);
        test.later(34,()->test.when(()->at(6).online(),80,()->verify(p,done)));
    }
    private void verify(PretendPlayer p,Runnable done) {
        var actor=p.ref().getReference();
        var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        bag.clear();
        at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        at(1).changed();
        check(put(IRON,6) && put(BAR,4) && put(PRISM,2) && put(PHASE,1),"supply raw stock");
        pattern(FRAME,0);
        pattern(FIBRE,1);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+6,y,z)));
        test.later(4,()->p.click("Source"));
        test.later(8,()->p.click("Source"));
        test.later(12,()->p.type("Search",OUT+"_Recipe_Generated"));
        test.later(18,()->{
            var rows=p.slots("Index");
            int index=-1;
            for(int i=0;i<rows.size();i++) if(rows.get(i).endsWith(" "+OUT)) index=i;
            check(index>=0,"select frame and fibre variant");
            if(index>=0) p.click("Index",index,false);
        });
        test.later(23,()->p.click("Traffic"));
        test.later(30,()->{
            check(p.text("Reply").contains("1 of 2") && p.text("TrafficText").equals("Skip ingredient")
                && count(PHASE)==0 && count(IRON)==6 && at(5).pending()==0,"first preview with crystal reserved "+p.text("Reply")+" "+p.text("TrafficText"));
            p.click("Traffic");
        });
        test.later(36,()->{
            check(p.text("Reply").contains("2 of 2") && p.text("TrafficText").equals("Back to grid") && count(BAR)==4 && at(5).pending()==0,
                "skip to second ingredient without ordering "+p.text("Reply")+" "+p.text("TrafficText"));
            p.click("Reset");
        });
        test.later(43,()->{
            check(p.slots("CraftGrid").contains("1 "+PHASE) && p.text("SourceText").equals("Grid") && count(IRON)==6,
                "back to grid keeps real crystal "+p.text("SourceText")+" "+p.slots("CraftGrid"));
            p.click("Traffic");
        });
        test.later(49,()->{
            check(p.text("Reply").contains("1 of 2") && put(FRAME,1),"another player supplies the missing frame");
            p.click("Action");
        });
        test.later(55,()->{
            check(p.text("Reply").startsWith("Needs changed") && count(FRAME)==1 && count(IRON)==6 && at(5).pending()==0,
                "prevent obsolete order "+p.text("Reply"));
            try(var tx=at(1).beginCellTransaction()){
                check(tx.extract(new ItemStack(FRAME),1)==1 && tx.commit(),"remove donated frame");
            }
            p.click("Traffic");
        });
        test.later(61,()->{
            check(p.text("Reply").contains("1 of 2"),"review again "+p.text("Reply"));
            p.click("Action");
        });
        test.later(67,()->{
            check(p.text("Reply").contains("2 of 2") && count(IRON)==3 && count(BAR)==3,
                "only first order reserved "+p.text("Reply")+" "+count(IRON)+" "+count(BAR));
            test.when(()->count(FRAME)==1,130,()->{
                check(count(FRAME)==1 && count(FIBRE)==0,"frame ready alone");
                p.click("Action");
                test.later(6,()->{
                    check(p.text("SourceText").equals("Grid"),"return after both confirmations "+p.text("Reply"));
                    p.click("Traffic");
                });
                test.later(11,()->{
                    check(p.text("Reply").equals("Already ordered") || p.text("Reply").equals("Grid filled"),
                        "no duplicate suggestion for pending fibre "+p.text("Reply"));
                    test.when(()->at(5).pending()==0,130,()->{
                        p.click("Traffic");
                        test.later(6,()->{
                            check(p.slots("CraftResult").contains("1 "+OUT) && count(FRAME)==0 && count(FIBRE)==3
                                && count(PRISM)==1 && count(BAR)==2,"refill with exact leftovers "+p.slots("CraftGrid")+" "+p.text("Reply"));
                            p.click("Action");
                        });
                        test.later(12,()->{
                            check(Containers.stacks(bag).stream().anyMatch(i->i.getItemId().equals(OUT))
                                && at(6).craftingGrid().isEmpty(),"finish from tray "+p.text("Reply"));
                            pending(p,done);
                        });
                    });
                });
            });
        });
    }
    private void pending(PretendPlayer p,Runnable done) {
        var id=Crafting.ordersFor(at(6),new ItemStack(FRAME)).getFirst();
        check(put(PHASE,1) && put(BAR,12) && put(IRON,36)
            && Crafting.request(at(6),id,12).startsWith("Queued"),"start a longer frame job");
        p.click("Traffic");
        test.later(5,()->{
            check(p.text("Reply").equals("Already ordered") && at(5).pending()>0,
                "no duplicate while a CPU works "+p.text("Reply")+" / "+at(5).pending());
            test.when(()->"Printing".equals(Blocks.state(world,x+4,y,z)),40,()->{
                check("Printing".equals(Blocks.state(world,x+4,y,z)),"the shared assembler lights while the CPU works");
                p.dismiss();
                test.later(4,done);
            });
        });
    }
}
