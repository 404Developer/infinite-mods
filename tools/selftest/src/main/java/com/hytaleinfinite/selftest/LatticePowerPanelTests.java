package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.SpatialTransfer;
import static com.hytaleinfinite.api.world.Direction.UP;

/** The same personal units follow the visitor between four different devices. */
record LatticePowerPanelTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice power panel • "+text); }
    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    private void open(PretendPlayer p,int dx) {
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+dx,y,z)));
    }

    void run(PretendPlayer p,boolean custom,Runnable done) {
        String[] line={"Creative_Energy_Cell","Spatial_IO_Port","Spatial_Anchor","Wireless_Access_Point","Vibration_Chamber"};
        for (int i=0;i<line.length;i++) test.place(x-i,y,z,"Lattice_"+line[i],UP);
        for (int i=1;i<=2;i++) {
            test.place(x+i,y,z,"Lattice_Spatial_Pylon",UP);
            test.place(x,y+i,z,"Lattice_Spatial_Pylon",UP);
            test.place(x,y,z+i,"Lattice_Spatial_Pylon",UP);
        }
        p.stand(x-2.5,y+1,z+.5);
        test.when(()->at(-2)!=null && at(-2).online() && SpatialTransfer.energyCost(at(-1))>0,140,()->{
            if (!check(at(-2)!=null && at(-2).online() && SpatialTransfer.energyCost(at(-1))>0,"one anchored field")) {
                done.run(); return;
            }
            at(-4).bays().setItemStackForSlot((short)0,new ItemStack("Ingredient_Charcoal"),false);
            at(-4).changed();
            test.later(12,()->anchor(p,custom,done));
        });
    }

    private void anchor(PretendPlayer p,boolean custom,Runnable done) {
        open(p,-2);
        test.later(8,()->{
            check(p.text("ModeText").equals("Overlay off") && p.text("FaceText").equals("Show FE")
                && p.text("Cost").endsWith(custom ? "810.00 E/s" : "1620.00 E/s")
                && p.text("CostMore").equals(custom ? "Natural ticks near players" : "Natural ticks enabled"),
                "native anchor upkeep "+p.text("Cost")+" "+p.text("CostMore"));
            check(p.text("Selection").equals("1 chunk across 1 world"),"anchor network total "+p.text("Selection"));
            p.click("Face");
        });
        test.later(16,()->{
            check(p.text("Detail").endsWith(custom ? "324 FE per step" : "648 FE per step")
                && p.text("Summary").endsWith(" FE available") && p.text("ModeText").equals("Overlay off"),
                "converted anchor payment "+p.text("Detail"));
            p.click("Reset");
        });
        test.later(24,()->{
            check(p.text("Cost").endsWith(custom ? "81.00 FE/tick" : "162.00 FE/tick")
                && p.text("ResetText").equals("Per second"),"anchor rate "+p.text("Cost"));
            p.click("Mode");
        });
        test.later(32,()->{
            check(p.text("ModeText").equals("Overlay on") && p.text("FaceText").equals("Show E"),
                "overlay remains independently selectable");
            p.click("Mode");
        });
        test.later(40,p::dismiss);
        test.later(46,()->open(p,-3));
        test.later(54,()->{
            check(p.text("Detail").endsWith(custom ? "2.00 FE/tick" : "16.00 FE/tick")
                && p.text("Detail").contains(custom ? "10.00 blocks" : "16.00 blocks"),
                "radio range and idle cost "+p.text("Detail"));
            p.click("Mode");
        });
        test.later(62,()->{
            check(p.text("Detail").endsWith(custom ? "40.00 FE/s" : "320.00 FE/s"),
                "radio changes the shared period "+p.text("Detail"));
            p.dismiss();
        });
        test.later(68,()->generator(p,done));
    }

    private void generator(PretendPlayer p,Runnable done) {
        open(p,-4);
        test.later(8,()->{
            check(p.text("Summary").endsWith(" FE") && p.text("Detail").contains("/1600 FE/s")
                && p.text("Detail").endsWith("100% yield"),"fuel, output and yield "+p.text("Summary")+" "+p.text("Detail"));
            p.click("Mode");
        });
        test.later(16,()->{
            check(p.text("Detail").contains("/80 FE/tick"),"generator per tick "+p.text("Detail"));
            p.click("Mode");
        });
        test.later(24,p::dismiss);
        test.later(30,()->open(p,-1));
        test.later(38,()->{
            long cost=SpatialTransfer.energyCost(at(-1));
            check(cost>0 && p.text("Cost").endsWith(" "+(cost*2)+" FE") && p.text("Summary").contains("1 × 1 × 1")
                && p.text("Selection").endsWith(" FE stored") && p.seen().contains("#Traffic") && p.seen().contains("#Action"),
                "stored and required energy "+p.text("Selection")+" "+p.text("Cost"));
            p.click("Mode");
        });
        test.later(46,()->{
            check(p.text("ModeText").equals("Live room") && p.text("FaceText").equals("Show E"),
                "live room selection remains available");
            p.click("Face");
        });
        test.later(54,()->{
            long cost=SpatialTransfer.energyCost(at(-1));
            check(p.text("Cost").endsWith(" "+cost+" E") && p.text("Selection").endsWith(" E stored")
                && p.text("ModeText").equals("Live room"),"pack units with live room selected "+p.text("Cost"));
            p.dismiss();
            test.place(x-2,y,z,"air",UP);
            test.later(10,done);
        });
    }
}
