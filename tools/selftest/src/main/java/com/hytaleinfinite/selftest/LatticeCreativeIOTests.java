package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Creative media are neither empty nor full. A Fill can consume real
 * stock, so exercise both the consent boundary and the physical balance. */
record LatticeCreativeIOTests(SelfTest test,World world,int x,int y,int z) {
    private static final short FIRST=0;
    private static final ItemStack BLANK=new ItemStack("Lattice_Creative_Cell");
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack MARKED=COPPER.withMetadata("Batch",Codec.INTEGER,41);
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private Device port() { return at(2); }
    private void check(boolean ok,String msg) { test.expect(ok,"Lattice creative IO • "+msg); }
    private void open(PretendPlayer p) {
        p.stand(x+2.5,y+1,z+1.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+2,y,z)));
    }
    private void stock(long copper,long water,String msg) {
        try (var tx=at(0).beginCellTransaction()) {
            check(tx.count(COPPER)==copper && tx.volume("Water")==water && tx.count(IRON)==81 && tx.count(MARKED)==37,
                msg+" / "+tx.count(COPPER)+" copper, "+tx.volume("Water")+" mB, "+tx.count(IRON)+" iron, "+tx.count(MARKED)+" marked");
        }
    }
    private void supply(int copper,int water) {
        try (var tx=at(0).beginCellTransaction()) {
            check(tx.insert(COPPER,copper)==copper && tx.fill("Water",water)==water && tx.commit(),"supply "+copper+" + "+water);
        }
    }
    private ItemStack program(ItemStack... keys) {
        var bench=at(-1);
        bench.bays().setItemStackForSlot(FIRST,BLANK,false);
        bench.changed();
        for (var key:keys) {
            bench.configure(UP,key,0,0);
            check(CellWorkbench.apply(bench).endsWith("filters saved"),"configure "+key.getItemId());
        }
        var result=bench.bays().getItemStack(FIRST);
        bench.bays().clear();
        bench.changed();
        return result;
    }
    private void nesting(ItemStack mixed,ItemStack water) {
        var drive=at(0);
        var items=program(COPPER);
        var fluids=program(water);
        var bench=at(-1);
        bench.bays().setItemStackForSlot(FIRST,mixed,false);
        bench.configure(UP,null,0,0);
        check(CellWorkbench.apply(bench).equals("Partition removed"),"clear an existing Creative Cell");
        var cleared=bench.bays().getItemStack(FIRST);
        bench.bays().clear();
        bench.changed();
        var before=drive.bays().getItemStack(FIRST);
        try (var tx=drive.beginCellTransaction()) {
            for (var key:java.util.List.of(items,fluids,mixed)) {
                check(tx.insert(key,1)==0 && tx.insert(drive,0,key,1L)==0 && tx.count(key)==0,
                    "programmed Creative Cell stays outside a physical cartridge");
            }
            check(tx.insert(BLANK,1)==1 && tx.insert(drive,0,cleared,1)==1 && tx.commit(),
                "blank and cleared Creative Cells fit");
        }
        try (var tx=drive.beginCellTransaction()) {
            check(tx.extract(drive,0,BLANK,1)==1 && tx.extract(cleared,1)==1 && tx.commit(),
                "both empty media can be taken out again");
        }
        check(before.equals(drive.bays().getItemStack(FIRST)),"other contents and filters stay identical");
    }

    void visit(PretendPlayer p,Runnable done) {
        if (Boolean.getBoolean("test.reloadCreativeIO")) { resume(p,done); return; }
        test.place(x-1,y,z,"Lattice_Cell_Workbench",UP);
        test.place(x,y,z,"Lattice_Drive",UP);
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x+2,y,z,"Lattice_IO_Port",UP);
        test.when(()->port()!=null && port().online() && at(0)!=null && at(0).online(),300,()->{
            at(0).bays().setItemStackForSlot(FIRST,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(0).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            at(0).changed();
            try (var tx=at(0).beginCellTransaction()) {
                check(tx.insert(MARKED,37)==37 && tx.insert(IRON,81)==81 && tx.commit(),"fund nonmatching variants");
            }
            supply(387,32001);
            var water=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),"Water");
            var configured=program(COPPER,water);
            nesting(configured,water);
            var d=port();
            check(d.port(UP).insert(BLANK,false)==1,"feed blank medium");
            open(p);
            test.later(36,()->{
                check(BLANK.equals(d.bays().getItemStack(FIRST)) && d.result().isEmpty(),"When empty holds blank supply");
                d.configure(UP,null,0,1);
                d.access(2,false);
            });
            test.later(72,()->{
                check(BLANK.equals(d.bays().getItemStack(FIRST)) && d.result().isEmpty(),"When full holds blank sink");
                d.access(0,false);
            });
            test.later(108,()->{
                check(BLANK.equals(d.port(NORTH).extract(1,v->true,false)) && d.bays().isEmpty(),"When done releases blank");
                d.access(1,false);
                check(d.port(UP).insert(configured,false)==1,"feed configured medium");
            });
            test.later(144,()->{
                stock(387,32001,"old Fill never auto-deletes");
                check(configured.equals(d.bays().getItemStack(FIRST)) && p.text("VoidCellText").equals("Void matches"),"offer exact-key disposal");
                p.click("VoidCell");
            });
            test.later(160,()->{
                stock(387,32001,"first click only warns");
                check(p.text("Detail").contains("Delete") && p.text("VoidCellText").equals("Cancel"),
                    "irreversible action needs confirmation");
                d.bays().setItemStackForSlot(FIRST,configured.withMetadata("Change",Codec.INTEGER,1),false);
                d.changed();
            });
            test.later(176,()->{
                check(!p.text("Detail").contains("Delete") && p.text("VoidCellText").equals("Void matches"),
                    "replacing a cell cancels the pending prompt");
                p.click("ConfirmVoid");
            });
            test.later(184,()->{
                stock(387,32001,"stale confirmation ignored");
                p.click("VoidCell");
            });
            test.later(192,()->{
                stock(387,32001,"cannot inherit confirmation");
                check(p.text("Detail").contains("Delete"),"new warning shown for replacement");
                p.click("ConfirmVoid");
            });
            test.later(213,()->test.place(x,y+2,z,"Lattice_Glass_Cable",UP));
            test.later(230,()->supply(3,125));
            test.later(260,()->{
                stock(0,0,"confirmed Fill consumes both exact matches only");
                check(p.text("VoidCellText").equals("Stop void") && d.result().isEmpty(),"When empty stays active through an unrelated cable placement");
                p.click("VoidCell");
            });
            test.later(272,()->supply(8,250));
            test.later(300,()->{
                stock(8,250,"stop protects arrivals");
                d.access(0,false);
            });
            test.later(307,()->p.click("ExtraTools"));
            test.later(316,()->p.click("VoidCell"));
            test.later(324,()->{
                check(p.text("ExtraToolsText").equals("Simple view") && p.text("VoidCellText").equals("Cancel"),
                    "confirmation in expanded controls");
                p.click("VoidCell");
            });
            test.later(332,()->{
                stock(8,250,"repeat click cancels the warning");
                p.click("VoidCell");
            });
            test.later(340,()->p.click("ConfirmVoid"));
            test.later(381,()->{
                stock(0,0,"second confirmed Fill");
                check(d.bays().isEmpty() && configured.withMetadata("Change",Codec.INTEGER,1).equals(d.port(EAST).extract(1,v->true,false)),
                    "When done returns the exact cartridge without writing virtual counts");
                d.access(2,false);
                check(d.port(UP).insert(configured,false)==1,"next cartridge");
                supply(31,1000);
            });
            test.later(414,()->{
                stock(31,1000,"no transfer of permission to the next input");
                p.click("VoidCell");
            });
            test.later(426,()->p.click("ConfirmVoid"));
            test.later(458,()->{
                stock(0,0,"When full holds and consumes");
                test.place(x+3,y,z,"Lattice_Glass_Cable",UP);
            });
            test.later(481,()->{
                check(p.text("VoidCellText").equals("Void matches"),"changing this grid revokes approval");
                supply(6,500);
            });
            test.later(517,()->{
                stock(6,500,"rewired port protects the new network");
                p.click("VoidCell");
            });
            test.later(528,()->p.click("ConfirmVoid"));
            test.later(573,()->{
                stock(0,0,"operator can approve the new network");
                check(p.text("VoidCellText").equals("Stop void") && configured.equals(d.bays().getItemStack(FIRST)) && d.result().isEmpty(),
                    "leave confirmed Creative Fill for restart");
                p.dismiss();
                test.later(6,done);
            });
        });
    }
    void resume(PretendPlayer p,Runnable done) {
        test.when(()->port()!=null && port().online() && at(0)!=null && at(0).online(),300,()->{
            open(p);
            supply(23,875);
            test.later(40,()->{
                stock(23,875,"restart clears permission");
                check(p.text("ModeText").equals("Fill") && p.text("FaceText").equals("When full")
                    && p.text("VoidCellText").equals("Void matches") && port().result().isEmpty(),
                    "restart keeps filters and mode only");
                p.dismiss();
                test.later(6,done);
            });
        });
    }
}
