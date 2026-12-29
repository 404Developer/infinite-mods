package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Distinguish the item from its contents through actual workbench slot events. */
record LatticeVesselFilterTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final ItemStack BUCKET=new ItemStack(LiquidMeasure.WATER);
    private static final ItemStack CAN=new ItemStack(FluidContainers.WATER);
    private Device bench() { return Device.at(world,x-1,y,z); }
    private Device drive() { return Device.at(world,x,y,z); }
    private void check(boolean ok,String text) { test.expect(ok,"Lattice vessels • "+text); }
    private void mount(Device d,ItemStack stack) {
        d.bays().setItemStackForSlot(SLOT,stack,false);
        d.changed();
    }

    void visit(PretendPlayer p,Runnable done) {
        test.place(x-1,y,z,"Lattice_Cell_Workbench",UP);
        test.place(x,y,z,"Lattice_Drive",UP);
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.when(()->drive()!=null && drive().online(),200,()->exercise(p,done));
    }

    void exercise(PretendPlayer p,Runnable done) {
        var ref=p.ref().getReference();
        var bar=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()).getInventory();
        var bucket=bar.getItemStack((short)1);
        var can=bar.getItemStack((short)2);
        var cup=bar.getItemStack((short)3);
        var mug=new ItemStack(LiquidMeasure.MUG);
        bar.setItemStackForSlot((short)1,BUCKET,false);
        bar.setItemStackForSlot((short)2,CAN,false);
        bar.setItemStackForSlot((short)3,mug,false);
        var original=drive().bays().getItemStack(SLOT);
        test.place(x,y,z+1,"Lattice_Terminal",UP);
        var saved=new ItemStack[2];
        var b=bench();
        CellWorkbench.keep(b,false);
        mount(b,new ItemStack("Lattice_Fluid_Cell_1K"));
        p.stand(x-.5,y+1,z+1.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x-1,y,z)));
        test.later(8,()->p.drag(101,1,"Index",0,LiquidMeasure.WATER,false));
        test.later(15,()->{
            check(p.text("Detail").equals("Liquid   /   Water") && p.text("ActionText").equals("Apply partition"),
                "drop a bucket to stage Water • "+p.text("Detail"));
            p.click("Action");
        });
        test.later(22,()->{
            check(p.text("Summary").equals("Filters   /   1 of 63") && p.text("Count0").equals("mB"),"liquid badge and filter count");
            mount(drive(),b.bays().getItemStack(SLOT));
            try (var tx=drive().beginCellTransaction()) {
                check(tx.fill(drive(),0,"Water",5)==5 && tx.fill(drive(),0,"Lava",5)==0,"bucket restricts a fluid cell");
            }
            mount(b,new ItemStack("Lattice_Creative_Cell"));
        });
        test.later(29,()->p.click("Hotbar",1,true));
        test.later(35,()->p.click("Action"));
        test.later(42,()->{
            check(p.text("Detail").equals("Liquid   /   Water"),"right-click uses the liquid");
            supplies(false,true);
            saved[0]=b.bays().getItemStack(SLOT);
            p.click("Hotbar",3,true);
        });
        test.later(48,()->p.click("Action"));
        test.later(54,()->{
            check(p.text("Reply").equals("Already listed"),"mug and bucket share a liquid key • "+p.text("Reply"));
            p.click("Hotbar",2,false);
        });
        test.later(60,()->{
            check(p.text("Detail").startsWith("Item   /   "),"left-click uses the literal canister");
            p.click("Action");
        });
        test.later(67,()->{
            check(p.text("Summary").equals("Filters   /   2 of 63"),"one canister item and one liquid");
            supplies(true,true);
            saved[1]=b.bays().getItemStack(SLOT);
            check(CellWorkbench.remember(b).equals("2 filters copied"),"copy the two key types");
            mount(b,new ItemStack("Lattice_View_Cell"));
            check(CellWorkbench.partition(b,false).equals("2 filters saved"),"View Cell accepts both filters");
            check(CellWorkbench.remember(b).equals("2 filters copied"),"copy back from the View Cell");
            mount(b,new ItemStack("Lattice_Creative_Cell"));
            check(CellWorkbench.partition(b,false).equals("2 filters saved"),"mixed template round trip");
            supplies(true,true);
        });
        test.later(76,()->{
            int slot=java.util.stream.IntStream.range(0,2).filter(i->p.seen().contains("#Count"+i)
                && "mB".equals(p.text("Count"+i))).findFirst().orElse(-1);
            check(slot>=0,"liquid has a distinct badge in the saved list");
            if (slot>=0) p.click("Index",slot,false);
        });
        test.later(84,()->{
            supplies(true,false);
            check(BUCKET.equals(bar.getItemStack((short)1)) && CAN.equals(bar.getItemStack((short)2))
                && mug.equals(bar.getItemStack((short)3)),"no sample consumed or relabelled");
            p.dismiss();
            bar.setItemStackForSlot((short)1,bucket,false);
            bar.setItemStackForSlot((short)2,can,false);
            bar.setItemStackForSlot((short)3,cup,false);
            if (ItemStack.isEmpty(saved[0]) || ItemStack.isEmpty(saved[1])) {
                check(false,"supply keys missing");
                mount(drive(),original);
                done.run();
                return;
            }
            var onlyItem=view();
            mount(b,saved[0]);
            var onlyWater=view();
            mount(drive(),saved[1]);
            test.later(6,()->terminal(p,onlyItem,onlyWater,original,done));
        });
    }

    private ItemStack view() {
        var b=bench();
        check(CellWorkbench.remember(b).equals("1 filters copied"),"one saved filter");
        mount(b,new ItemStack("Lattice_View_Cell"));
        check(CellWorkbench.partition(b,false).equals("1 filters saved"),"one View Cell key");
        return b.bays().getItemStack(SLOT);
    }

    private void terminal(PretendPlayer p,ItemStack onlyItem,ItemStack onlyWater,ItemStack original,Runnable done) {
        var terminal=Device.at(world,x,y,z+1);
        mount(terminal,onlyItem);
        p.stand(x+.5,y+1,z+2.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x,y,z+1)));
        test.later(9,()->{
            check(p.text("Page").startsWith("1 result") && p.slots("Index").contains("1 "+CAN.getItemId()),
                "item-only view shows the canister • "+p.text("Page"));
            p.click("Tab1");
        });
        test.later(19,()->{
            check(p.text("Page").startsWith("0 results"),"item-only view hides the liquid • "+p.text("Page"));
            mount(terminal,onlyWater);
        });
        test.later(37,()->{
            check(p.text("Page").startsWith("1 result"),"liquid-only view shows Water • "+p.text("Page"));
            p.click("Tab0");
        });
        test.later(47,()->{
            check(p.text("SourceText").equals("Items") && p.text("Page").startsWith("0 results"),
                "liquid-only view hides the canister • "+p.text("SourceText")+" "+p.text("Page"));
            p.dismiss();
            var mixed=drive().bays().getItemStack(SLOT);
            mount(drive(),original);
            drive().bays().setItemStackForSlot((short)1,mixed,false);
            drive().changed();
            test.later(5,done);
        });
    }

    void resume(Runnable done) {
        test.when(()->drive()!=null && drive().online(),200,()->{
            if (drive()!=null && drive().online()) {
                try (var tx=drive().beginCellTransaction()) {
                    check(tx.count(CAN)==Integer.MAX_VALUE && tx.volume("Water")==Integer.MAX_VALUE && tx.count(BUCKET)==0
                        && tx.extract(drive(),1,CAN,5)==5 && tx.drain(drive(),1,"Water",625)==625,
                        "restart keeps both keys independently extractable");
                }
            } else check(false,"Drive missing after restart");
            done.run();
        });
    }

    private void supplies(boolean item,boolean liquid) {
        mount(drive(),bench().bays().getItemStack(SLOT));
        try (var tx=drive().beginCellTransaction()) {
            check(tx.volume("Water")==(liquid ? Integer.MAX_VALUE : 0) && tx.count(CAN)==(item ? Integer.MAX_VALUE : 0)
                && tx.count(BUCKET)==0 && tx.insert(CAN,3)==(item ? 3 : 0) && tx.fill("Water",7)==(liquid ? 7 : 0),
                "exact virtual supply and deposit • canister "+tx.count(CAN)+" Water "+tx.volume("Water")+" bucket "+tx.count(BUCKET));
        }
    }
}
