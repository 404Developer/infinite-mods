package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Separate the transfer of stock from the return of the physical cartridges. */
record LatticeIOQueueTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final String WATER="Water";
    private void check(boolean ok,String what) { test.expect(ok,"Lattice full tray • "+what); }
    private Device drive() { return Device.at(world,x,y,z); }
    private Device port() { return Device.at(world,x+2,y,z); }
    private static ItemStack media(int id) {
        return new ItemStack(id==7 || id==9 ? "Lattice_Fluid_Cell_1K" : "Lattice_Item_Cell_1K")
            .withMetadata("QueueTag",Codec.INTEGER,id);
    }
    private static boolean tag(ItemStack stack,int id) {
        return !ItemStack.isEmpty(stack) && Integer.valueOf(id).equals(stack.getFromMetadataOrNull("QueueTag",Codec.INTEGER));
    }
    private void balances(long metal,long water,String why) {
        try (var tx=drive().beginCellTransaction()) {
            check(tx.count(IRON)==metal && tx.volume(WATER)==water,why+" / Drive "+tx.count(IRON)+" and "+tx.volume(WATER)+" mB");
        }
    }
    private void queue(int metal,int water) {
        var items=port().bays().getItemStack((short)0);
        var tank=port().bays().getItemStack((short)1);
        check(tag(items,6) && tag(tank,7) && CellContents.read(items).count(IRON)==metal && CellContents.read(tank).volume(WATER)==water,
            "two tagged inputs hold "+metal+" and "+water+" mB");
        boolean intact=true;
        for (short i=0;i<6;i++) intact &= media(i).equals(port().result().getItemStack(i));
        check(intact,"all six finished cells untouched");
    }
    private void open(PretendPlayer p) {
        p.stand(x+2.5,y+1,z+1.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+2,y,z)));
    }
    void visit(PretendPlayer p,Runnable done) {
        test.place(x,y,z,"Lattice_Drive",UP);
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x+2,y,z,"Lattice_IO_Port",UP);
        test.when(()->port()!=null && port().online() && drive()!=null && drive().online(),200,()->{
            for(short i=0;i<2;i++) drive().bays().setItemStackForSlot(i,media(i+6),false);
            drive().changed();
            try(var tx=drive().beginCellTransaction()) {
                check(tx.insert(IRON,407)==407 && tx.fill(WATER,32375)==32375 && tx.commit(),"fund more than two operations");
            }
            for(short i=0;i<6;i++) port().result().setItemStackForSlot(i,media(i),false);
            for(short i=0;i<2;i++) {
                check(Containers.move(drive().bays(),i,port().bays(),i,1)==1,"load input "+i);
                drive().bays().setItemStackForSlot(i,media(i+8),false);
            }
            drive().changed();
            port().changed();
            open(p);
            test.later(50,()->afterUnload(p,done));
        });
    }
    private void afterUnload(PretendPlayer p,Runnable done) {
        var d=port();
        check(p.text("FaceText").equals("When empty") && p.text("ModeText").equals("Unload")
            && p.text("ResetText").equals("Run if full"),"default release and tray policy "+p.text("FaceText")+" "+p.text("ResetText"));
        balances(407,32375,"default continues unload through a full tray");
        queue(0,0);
        check(p.text("Summary").contains("2/6") && p.text("Summary").contains("6/6")
            && p.text("Detail").equals("Collect finished cells"),"queue counts and full output warning "+p.text("Summary")+" / "+p.text("Detail"));
        p.click("Reset");
        test.later(6,()->{
            check(p.text("ResetText").equals("Wait if full"),"toggle to wait");
            d.access(0,false);
            d.configure(UP,null,0,1);
            test.later(40,()->{
                balances(407,32375,"waiting prevents fill");
                queue(0,0);
                d.eject(false);
                p.click("Reset");
                test.later(48,()->inOrder(p,done));
            });
        });
    }
    private void inOrder(PretendPlayer p,Runnable done) {
        balances(0,32375,"ordered fill retains the second input");
        queue(407,0);
        port().eject(true);
        test.later(45,()->{
            balances(0,0,"skip blocked fills the second input");
            queue(407,32375);
            var out=port().port(NORTH);
            check(media(0).equals(out.extract(1,s->true,false)),"take first old output");
            test.later(35,()->{
                var d=port();
                check(Containers.stacks(d.bays()).size()==1 && tag(d.bays().getItemStack((short)0),7)
                    && tag(d.result().getItemStack((short)5),6),"one free slot releases only the first cell");
                check(media(1).equals(out.extract(1,s->true,false)),"take second old output");
                test.later(35,()->finish(p,done));
            });
        });
    }
    private void finish(PretendPlayer p,Runnable done) {
        var d=port();
        var a=d.result().getItemStack((short)4);
        var b=d.result().getItemStack((short)5);
        check(d.bays().isEmpty() && tag(a,6) && tag(b,7) && CellContents.read(a).count(IRON)==407
            && CellContents.read(b).volume(WATER)==32375,"both returned cartridges keep exact contents");
        balances(0,0,"no duplicate after ejection");
        p.click("Reset");
        test.later(8,()->{
            check(p.text("ResetText").equals("Wait if full") && p.text("FaceText").equals("When done"),
                "keep the independent policies for restart");
            p.dismiss();
            test.later(5,done);
        });
    }
    void resume(PretendPlayer p,Runnable done) {
        test.when(()->port()!=null && port().online(),200,()->{
            open(p);
            test.later(10,()->{
                check(p.text("ResetText").equals("Wait if full") && p.text("ModeText").equals("Fill")
                    && p.text("FaceText").equals("When done"),"saved fill and wait policies");
                check(tag(port().result().getItemStack((short)4),6) && tag(port().result().getItemStack((short)5),7),
                    "both labelled cells still in output");
                p.dismiss();
                test.later(5,done);
            });
        });
    }
}
