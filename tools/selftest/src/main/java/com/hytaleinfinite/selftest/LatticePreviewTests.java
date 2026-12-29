package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;

/** Two independent preview requests compete for the same physical ingredients. */
record LatticePreviewTests(SelfTest test,World world,int x,int y,int z) {
    private static final String COPPER="Ingredient_Bar_Copper", CYAN="Ingredient_Crystal_Cyan", BLUE="Ingredient_Crystal_Blue";
    private boolean check(boolean ok,String message) { return test.expect(ok,"Lattice previews • "+message); }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort stock() { return ItemLookup.find(world,x+2,y,z,null); }
    private int count(String id) {
        var s=stock().extract(99,item->item.getItemId().equals(id),true);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }
    private boolean untouched(int copper) {
        return node(6).pending()==0 && count(COPPER)==copper && count(BLUE)==1 && count(CYAN)==1;
    }

    void run(PretendPlayer a,PretendPlayer b,Runnable done) {
        String[] line={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Pattern_Provider","Assembler",
            "Crafting_Storage_1K","Crafting_Terminal"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],Direction.UP);
        test.place(x+4,y+1,z,"Lattice_Controller",Direction.UP);
        test.when(()->node(7)!=null && node(7).online(),120,()->{
            if (!check(node(7)!=null && node(7).online(),"online terminal")) {done.run();return;}
            node(1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            node(1).changed();
            node(3).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Blank_Pattern",4),false);
            short slot=0;
            for (var id:new String[]{"Lattice_Unpack_Prism","Lattice_Glass_Fibre_Recipe_Generated_0",
                    "Lattice_Prism_Recipe_Generated_0","Lattice_Prism_Block_Recipe_Generated_0"}) {
                check(Crafting.encode(node(3),id) && Containers.move(node(3).result(),(short)0,node(4).bays(),slot++,1)==1,
                    "install chain "+id);
            }
            node(4).changed();
            stock().insert(new ItemStack(BLUE),false);
            stock().insert(new ItemStack(CYAN),false);
            stock().insert(new ItemStack(COPPER,4),false);
            test.later(12,()->choose(a,b,done));
        });
    }

    private void choose(PretendPlayer a,PretendPlayer b,Runnable done) {
        check(untouched(4),"four bars and one pair of crystals");
        for (var p:new PretendPlayer[]{a,b}) {
            p.stand(x+7.5,y+1,z+.5);
            p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+7,y,z)));
            for (int n=1;n<=3;n++) test.later(n*5,()->p.click("Source"));
            test.later(20,()->{
                int slot=p.slots("Index").indexOf("4 Lattice_Glass_Fibre");
                if (check(slot>=0,"select Glass Fibre "+p.text("SourceText"))) p.click("Index",slot,false);
            });
            test.later(25,()->p.click("Face"));
            test.later(30,()->p.click("Face"));
            test.later(40,()->p.click("Traffic"));
        }
        test.later(35,()->b.click("Face"));
        test.later(45,()->test.when(()->a.text("SourceText").equals("Use") && b.text("SourceText").equals("Missing"),120,()->{
            check(a.text("Summary").contains("5 operations") && a.slots("Index").contains("4 "+COPPER)
                && b.text("CostMore").contains("8 batches") && b.text("FaceText").equals("Fit stock") && untouched(4),
                "independent estimates "+a.text("Summary")+" / "+b.text("CostMore"));
            b.click("Face");
            test.when(()->b.text("Reply").contains("Previewing 4 of 8"),160,()->stale(a,b,done));
        }));
    }

    private void stale(PretendPlayer a,PretendPlayer b,Runnable done) {
        check(b.text("Reply").contains("Previewing 4 of 8") && untouched(4),"fit stock shares the simulation queue "+b.text("Reply")+" / "+b.text("Summary")+" / "+b.text("CostMore"));
        stock().extract(1,item->item.getItemId().equals(COPPER),false);
        a.click("Action");
        test.later(6,()->{
            check(node(6).pending()==4 && node(6).reserved(new ItemStack(COPPER))==0
                && count(COPPER)==3 && count(BLUE)==1 && count(CYAN)==1 && count("Lattice_Glass_Fibre")==0,
                "an explicit order waits without partial reservation after a bar is withdrawn "+a.text("Reply"));
            check(Crafting.cancelJob(node(6)) && untouched(3),"cancel the waiting order without any refund of unpaid inputs");
            a.click("Traffic");
            b.click("Sort");
        });
        test.later(8,b::dismiss);
        test.later(10,()->test.when(()->a.text("SourceText").equals("Missing"),120,()->{
            check(a.text("SourceText").equals("Missing") && !b.hasPage() && untouched(3),
                "one visitor leaves and the other receives the updated quote "+a.text("SourceText")+" / "+a.text("Detail"));
            a.click("Sort");
            test.later(2,()->a.click("Traffic"));
            test.later(22,()->{
                check(a.text("SourceText").equals("Patterns") && untouched(3),"late results cannot reopen a dismissed preview "+a.text("SourceText"));
                a.dismiss();
                test.later(8,done);
            });
        }));
    }
}
