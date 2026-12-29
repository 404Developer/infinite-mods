package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;

record LatticeReturnTests(SelfTest test,World world,int x,int y,int z) {
    private static final String COPPER="Ingredient_Bar_Copper",IRON="Ingredient_Bar_Iron";
    private void check(boolean ok,String text) { test.expect(ok,"Lattice returns • "+text); }
    private Device node(int dx) { return Device.at(world,x+dx,y,z); }
    private Device fitting() { return node(5).part(Direction.NORTH); }
    private static ItemStack lot(int i) { return new ItemStack(IRON,7).withMetadata("Lot",Codec.INTEGER,i); }
    void build() {
        String[] devices={"Drive","Pattern_Provider","Creative_Energy_Cell","Pattern_Provider","Interface","Smart_Cable"};
        for (int i=0;i<devices.length;i++) test.place(x+i,y,z,"Lattice_"+devices[i],Direction.UP);
        for (int i=1;i<=3;i++) test.place(x+i,y+1,z,"Lattice_Smart_Cable",Direction.UP);
        test.later(8,()->{
            for (int i:new int[]{1,3}) {
                var cable=Device.at(world,x+i,y+1,z);
                cable.bays().setItemStackForSlot((short)Direction.DOWN.ordinal(),new ItemStack("Lattice_Storage_Bus"),false);
                cable.changed();
            }
            node(5).bays().setItemStackForSlot((short)Direction.NORTH.ordinal(),new ItemStack("Lattice_Pattern_Provider"),false);
            node(5).changed();
        });
        test.later(53,()->test.when(()->node(1).online() && node(3).online() && fitting()!=null && fitting().online(),
            world.getTps()*2,this::queue));
    }
    private void queue() {
        var first=node(1);
        var inlet=first.port(Direction.WEST);
        var pipe=first.fluidPort(Direction.EAST);
        check(inlet.insert(lot(1),true)==7 && pipe.insert("Water",200000,true)==144000 && first.returnSlotsUsed()==0,
            "nine shared empty slots fit at most nine tanks during simulation");
        int accepted=0;
        for (int i=0;i<8;i++) accepted+=inlet.insert(lot(i),false);
        check(accepted==56 && pipe.insert("Water",17001,false)==16000 && first.returnSlotsUsed()==9
            && inlet.insert(lot(8),false)==0 && pipe.insert("Lava",1,true)==0 && inlet.insert(lot(0),false)==7,
            "mixed slot limit applies to a new key but matching stacks still combine");
        check(!inlet.canExtract() && ItemStack.isEmpty(inlet.extract(1,s->true,false)) && !pipe.canExtract()
            && pipe.extract("Water",1,false)==0 && first.bays().isEmpty(),"pipes cannot pull blocked returns or reach the pattern bays");
        check(node(3).port(Direction.DOWN).insert(new ItemStack(COPPER,4),false)==4
            && node(3).fluidPort(Direction.UP).insert("Water",375,false)==375 && fitting().port(Direction.NORTH).insert(lot(8),false)==7,
            "standalone and fitted providers keep independent returns");
    }

    void visit(PretendPlayer p,Runnable done) {
        check(node(1).returnSlotsUsed()==9 && node(3).returnSlotsUsed()==2 && fitting().returnSlotsUsed()==1,
            "two storage buses aimed at their own providers cannot cycle returns across a restart");
        var actor=p.ref().getReference();
        var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var saved=new ItemStack[bag.getCapacity()];
        for (short i=0;i<saved.length;i++) saved[i]=bag.getItemStack(i);
        bag.clear();
        p.stand(x+3.5,y+1,z+1.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(5,()->p.click("Source"));
        test.later(11,()->{
            var index=p.slots("Index");
            int copper=index.indexOf("4 "+COPPER);
            check(copper>=0 && p.text("Summary").contains("2 of 9"),"return page shows two held keys ("+index+")");
            if (copper>=0) p.click("Index",copper,true);
        });
        test.later(17,()->{
            int parcel=-1;
            var index=p.slots("Index");
            for (int i=0;i<index.size();i++) if (index.get(i).endsWith(" Lattice_Fluid_Parcel")) parcel=i;
            check(parcel>=0 && index.contains("3 "+COPPER) && Containers.stacks(bag).contains(new ItemStack(COPPER)),
                "recover a single bar without changing the parcel ("+index+")");
            if (parcel>=0) p.click("Index",parcel,false);
        });
        test.later(23,()->{
            check(node(3).returnSlotsUsed()==1 && Containers.stacks(bag).stream().anyMatch(s->
                "Lattice_Fluid_Parcel".equals(s.getItemId()) && Integer.valueOf(375).equals(s.getFromMetadataOrNull("LatticeMillibuckets",Codec.INTEGER))),
                "take the sealed remainder exactly once");
            p.dismiss();
            for (short i=0;i<saved.length;i++) bag.setItemStackForSlot(i,saved[i],false);
            node(0).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            node(0).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            node(0).changed();
            test.later(26,this::verify);
            test.later(4,done);
        });
    }

    private void verify() {
        check(node(1).returnSlotsUsed()==0 && node(3).returnSlotsUsed()==0 && fitting().returnSlotsUsed()==0,
            "making room empties all three buffers");
        var stock=node(4).port(Direction.UP);
        boolean exact=true;
        for (int i=0;i<9;i++) {
            var lot=lot(i);
            exact&=lot.withQuantity(i==0 ? 14 : 7).equals(stock.extract(100,lot::isStackableWith,false));
        }
        var tank=node(4).fluidPort(Direction.UP);
        check(exact && new ItemStack(COPPER,3).equals(stock.extract(100,s->true,false))
            && ItemStack.isEmpty(stock.extract(1,s->true,true)) && tank.extract("Water",20000,false)==16000 && tank.amount()==0,
            "every lot, three remaining bars and 16000 mB arrived once");
    }
}
