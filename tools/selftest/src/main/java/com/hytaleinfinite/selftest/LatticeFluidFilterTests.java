package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** A long partition selects eligible liquids. It cannot add physical types. */
record LatticeFluidFilterTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final String[] PACK={"Water","Lava","CrudeOil","HeavyOil","Naphtha","Diesel","Biofuel","Steam",
        "Poison","Slime","Slime_Red","Tar","Tar_Void","Honey","Chocolate","BuildersTea","Milk","MosshornMilk"};
    private static String id(int i) { return i<PACK.length ? PACK[i] : "SelfTest_Dye_"+i; }
    private static void register() {
        for (int i=PACK.length;i<64;i++) FluidContainers.register(id(i),"Dye "+i);
    }
    private Device at(int dx) {return Device.at(world,x+dx,y,z);}
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice fluid filters • "+text); }
    private void mount(int dx,ItemStack stack) {
        var d=at(dx);
        d.bays().setItemStackForSlot(SLOT,stack,false);
        d.changed();
    }
    private String add(int i) {
        var sample=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),id(i));
        if (ItemStack.isEmpty(sample) || !at(-1).addSample(sample)) return "Invalid sample "+id(i);
        return CellWorkbench.apply(at(-1));
    }

    void visit(PretendPlayer player,Runnable done) {
        register();
        String[] parts={"Cell_Workbench","Drive","Creative_Energy_Cell","IO_Port"};
        for (int i=0;i<parts.length;i++) test.place(x+i-1,y,z,"Lattice_"+parts[i],UP);
        test.when(()->at(0)!=null && at(0).online() && at(2)!=null && at(2).online(),200,()->{
            if (!check(at(0)!=null && at(0).online() && at(2)!=null && at(2).online(),"powered Drive and I/O Port")) {
                done.run();return;
            }
            var bench=at(-1);
            CellWorkbench.keep(bench,false);
            mount(-1,new ItemStack("Lattice_Fluid_Cell_1K"));
            for (int i=0;i<63;i++) {
                var result=add(i);
                if (!result.equals((i+1)+" filters saved")) {
                    check(false,"filter "+(i+1)+" of 63 • "+result);
                    done.run();return;
                }
            }
            var programmed=bench.bays().getItemStack(SLOT);
            check(add(62).equals("Already listed") && add(63).equals("Filter full")
                && programmed.equals(bench.bays().getItemStack(SLOT)),"63 filters, duplicate and overflow leave the original intact");
            check(CellWorkbench.remember(bench).equals("63 filters copied"),"copy the long list");
            mount(-1,new ItemStack("Lattice_Portable_Fluid_Cell_1K"));
            check(CellWorkbench.partition(bench,false).equals("63 filters saved"),"apply to portable media");
            var portable=bench.bays().getItemStack(SLOT);
            CellWorkbench.keep(bench,true);
            mount(-1,new ItemStack("Lattice_Fluid_Cell_4K"));
            check(CellWorkbench.remember(bench).equals("63 filters copied"),"Keep transfers all filters");
            mount(-1,programmed);
            bench.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Equal_Distribution_Card"),false);
            check(CellWorkbench.apply(bench).equals("Upgrade installed"),"fit Equal Distribution");
            mount(0,bench.bays().getItemStack(SLOT));
            bench.bays().clear();
            bench.changed();
            try (var tx=at(0).beginCellTransaction()) {
                check(tx.fill(id(63),10)==0,"unlisted fluid refused with free space");
                int share=tx.fill(id(62),400000);
                check(share==391112 && tx.fill(id(62),1)==0,"1K shares use eighteen physical types • "+share);
                check(tx.drain(id(62),share)==share,"recover the entire share");
                boolean filled=true;
                for (int i=0;i<18;i++) filled &= tx.fill(id(i),1)==1;
                check(filled && tx.fill(id(18),1)==0 && tx.fluids().size()==18,"nineteenth simultaneous liquid refused");
                check(tx.drain(id(0),1)==1 && tx.fill(id(62),250)==250 && tx.commit(),"free a type and accept the last filter");
            }
            var port=at(2);
            port.configure(UP,null,0,1);
            port.access(0,false);
            check(port.port(UP).insert(portable,false)==1,"automate a portable cartridge");
            test.when(()->!port.result().isEmpty(),180,()->inspect(done));
        });
    }

    void resume(Runnable done) {
        register();
        test.when(()->at(2)!=null && at(2).online(),200,()->inspect(done));
    }

    private void inspect(Runnable done) {
        var result=at(2).result().getItemStack(SLOT);
        var stock=CellContents.read(result);
        boolean exact=stock!=null && stock.typeLimit()==18 && stock.types()==18 && stock.volume(id(62))==250;
        for (int i=1;i<18;i++) exact &= stock!=null && stock.volume(id(i))==1;
        check(exact && at(2).bays().isEmpty(),"returned portable holds all 267 mB across eighteen types");
        var drive=CellContents.read(at(0).bays().getItemStack(SLOT));
        check(drive!=null && drive.types()==0,"no fluid left behind in the Drive");
        if (stock!=null) {
            CellWorkbench.keep(at(-1),false);
            mount(-1,result);
            check(CellWorkbench.remember(at(-1)).equals("63 filters copied"),"portable partition survives automation");
            at(-1).bays().clear();
            at(-1).changed();
        }
        done.run();
    }
}
