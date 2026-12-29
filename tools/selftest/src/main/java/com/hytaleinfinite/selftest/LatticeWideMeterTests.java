package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeWideMeterTests(SelfTest test,World world,int x,int y,int z) {
    private static final long TOTAL=2L*Integer.MAX_VALUE;
    private static final ItemStack LAVA=new ItemStack(com.hytaleinfinite.api.fluid.FluidContainers.LAVA);
    private static final ItemStack PRISM=new ItemStack("Lattice_Prism");
    private void check(boolean ok,String message) { test.expect(ok,"Lattice 64-bit meter • "+message); }
    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    private void open(PretendPlayer p,int dx) {
        p.stand(x+dx+.5,y+1,z+2.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+dx,y,z)));
    }

    void build(Runnable done) {
        var types=new String[]{"Cell_Workbench","Creative_Energy_Cell","Drive","Level_Emitter","Level_Emitter","Energy_Emitter","Level_Emitter",
            "Level_Emitter","Level_Emitter","Level_Emitter","Level_Emitter"};
        for (int i=0;i<types.length;i++) test.place(x+i,y,z,"Lattice_"+types[i],UP);
        test.later(15,()->{
            var bench=at(0);
            for (short slot=0;slot<4;slot++) {
                bench.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Creative_Cell"),false);
                bench.configure(UP,slot<2 ? PRISM : LAVA,0,0);
                check(CellWorkbench.apply(bench).endsWith("filters saved")
                    && Containers.move(bench.bays(),(short)0,at(2).bays(),slot,1)==1,"program bank "+slot);
            }
            at(2).changed();
            at(3).configure(UP,PRISM,TOTAL,0);
            at(4).configure(UP,PRISM,TOTAL+1,0);
            at(5).configure(UP,null,Long.MAX_VALUE,1);
            at(6).configure(UP,PRISM,123,0);
            at(7).configure(UP,LAVA,TOTAL,0);
            at(8).configure(UP,LAVA,TOTAL+1,0);
            at(9).configure(UP,null,TOTAL*2,0);
            at(10).configure(UP,null,TOTAL*2+1,0);
            test.later(world.getTps(),()->{ readings(); done.run(); });
        });
    }

    private boolean lamp(int dx,boolean high) {
        var model=Blocks.type(world,x+dx,y,z);
        String id=dx==5 ? "Energy_Emitter" : "Level_Emitter";
        return (at(dx).signal()>0)==high && (model.toPacket().light!=null)==high
            && model.getCustomModel().endsWith("/"+id+(high ? "_Active" : "")+".blockymodel")
            && (high ? "Active" : Blocks.DEFAULT_STATE).equals(Blocks.state(world,x+dx,y,z));
    }

    private void readings() {
        // The Cell Workbench at zero stands alone. No other bench should contribute stock.
        var members=at(3).network().members();
        check(members.size()==10 && java.util.stream.IntStream.rangeClosed(1,10).allMatch(i->members.contains(at(i))),
            "isolated meter network "+members.stream().map(Device::kind).toList());
        check(lamp(3,true) && lamp(4,false) && lamp(5,true),"stock and energy dials, models and block lights track output");
        check(at(3).threshold()==TOTAL && at(3).signal()==SignalInputs.MAX
            && at(4).threshold()==TOTAL+1 && at(4).signal()==0,"at equality and one short "+at(3).status()+" / "+at(4).status());
        check(at(7).signal()==SignalInputs.MAX && at(8).signal()==0,"exact liquid sample "+at(7).status());
        check(at(9).signal()==SignalInputs.MAX && at(10).signal()==0,"blank meter includes items and mB "+at(9).status());
        check(at(5).threshold()==Long.MAX_VALUE && at(5).signal()==SignalInputs.MAX,
            "below the maximum energy threshold "+at(5).status());
        check(at(6).threshold()==123 && at(6).signal()==SignalInputs.MAX,"legacy integer field remains readable");
    }

    void inspect(PretendPlayer p,Runnable done) {
        readings();
        var ref=p.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.setItemStackForSlot((short)0,new ItemStack("Lattice_Memory_Card"),false);
        open(p,3);
        test.later(7,()->{
            check(p.text("Summary").contains(Long.toString(TOTAL)) && p.text("Detail").contains(Long.toString(TOTAL)),
                "exact readout "+p.text("Summary")+" / "+p.text("Detail"));
            p.click("Minus");
        });
        test.later(15,()->{
            check(at(3).threshold()==TOTAL-1 && at(3).signal()==SignalInputs.MAX,"one item above the target");
            p.type("Amount","4Gi-1");
        });
        test.later(19,()->p.click("Set"));
        test.later(28,()->{
            check(at(3).threshold()==TOTAL+1 && at(3).signal()==0,"set a 32-bit unsigned quantity "+p.text("Summary"));
            check(lamp(3,false),"one short turns the dial off");
            p.click("Mode");
        });
        test.later(37,()->{
            check(at(3).signal()==SignalInputs.MAX,"below mode turns on one item short");
            check(lamp(3,true),"inverting polarity relights the dial");
            p.click("Storage",0,false);
        });
        test.later(43,()->{
            check(p.text("Reply").equals("Settings saved"),"copy threshold to memory");
            p.dismiss();
        });
        test.later(49,()->open(p,6));
        test.later(56,()->p.click("Storage",0,true));
        test.later(66,()->{
            check(at(6).threshold()==TOTAL+1 && at(6).signal()==SignalInputs.MAX && p.text("Reply").equals("Settings applied"),
                "paste full threshold and polarity "+p.text("Summary")+" "+p.text("Reply"));
            p.dismiss();
        });
        test.later(72,()->open(p,5));
        test.later(79,()->p.click("Plus"));
        test.later(86,()->{
            check(at(5).threshold()==Long.MAX_VALUE && p.text("Summary").contains(Long.toString(Long.MAX_VALUE)),
                "no wrap on plus "+p.text("Summary"));
            p.type("Amount","9223372036854775808");
        });
        test.later(91,()->p.click("Set"));
        test.later(98,()->{
            check(at(5).threshold()==Long.MAX_VALUE && p.text("Reply").contains("Check the number"),"overflow refused "+p.text("Reply"));
            p.type("Amount","0");
        });
        test.later(102,()->p.click("Set"));
        test.later(108,()->p.click("Minus"));
        test.later(117,()->{
            check(at(5).threshold()==0 && at(5).signal()==0,"replace the extended setting and stop at zero");
            p.dismiss();
            check(lamp(5,false),"energy output and lamp both off at zero in below mode");
            test.later(5,done);
        });
    }
}
