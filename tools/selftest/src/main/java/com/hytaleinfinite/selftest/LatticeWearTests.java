package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;

/** Durability belongs to the filter. Network stock must keep its original wear. */
record LatticeWearTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final String CARD="Lattice_Fuzzy_Card";
    private void check(boolean ok,String label) { test.expect(ok,"Lattice durability • "+label); }
    private Device device(int i) { return Device.at(world,x+i,y,z); }
    private ItemStack tool(int hp) { return new ItemStack("Lattice_Prism_Pickaxe").withDurability(hp); }
    private void fit(Device d) { d.card().setItemStackForSlot(ZERO,new ItemStack(CARD),false); d.changed(); }

    void build() {
        String[] rig={"Cell_Workbench","Cell_Chest","Creative_Energy_Cell","Level_Emitter","Interface"};
        for (int i=0;i<rig.length;i++) test.place(x+i,y,z,"Lattice_"+rig[i],Direction.UP);
        test.later(38,this::partition);
    }

    private void keep(Device bench) {
        var iron=new ItemStack("Ingredient_Bar_Iron");
        var copper=new ItemStack("Ingredient_Bar_Copper");
        bench.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        check(bench.addSample(iron) && CellWorkbench.apply(bench).equals("1 filters saved"),"prepare a filtered cell");
        CellWorkbench.keep(bench,true);
        bench.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_4K"),false);
        bench.changed();
        check(CellWorkbench.remove(bench,iron,false).equals("Filter removed"),"direct cell swap receives the partition");
        bench.bays().clear();
        bench.changed();
        bench.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        bench.changed();
        check(CellWorkbench.remember(bench).equals("0 filters copied"),"last removed key stays cleared on the next cell");
        check(bench.addSample(copper) && CellWorkbench.apply(bench).equals("1 filters saved"),"keep a new copper key");
        bench.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        bench.changed();
        check(bench.bays().getItemStack(ZERO).equals(new ItemStack("Lattice_Fluid_Cell_1K")),"incompatible blank remains untouched");
        bench.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        bench.changed();
        check(CellWorkbench.remove(bench,copper,false).equals("Filter removed"),"compatible swap still receives copper");
        CellWorkbench.keep(bench,false);
        bench.bays().clear();
        bench.configure(Direction.UP,null,0,0);
    }

    private void partition() {
        var bench=device(0);
        keep(bench);
        var chest=device(1);
        chest.configure(Direction.UP,null,0,1);
        var store=chest.port(Direction.UP);
        bench.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"));
        check(CellWorkbench.durability(bench)<0 && CellWorkbench.durability(bench,99).startsWith("Fit"),
            "a plain cartridge does not accept a wear setting");
        fit(bench);
        check(CellWorkbench.apply(bench).equals("Upgrade installed") && bench.addSample(tool(500))
            && CellWorkbench.apply(bench).equals("1 filters saved"),"fit a fuzzy partition with a fresh tool");
        int[] modes={0,25,50,75,99};
        for (int mode:modes) {
            CellWorkbench.durability(bench,mode);
            var cell=bench.bays().getItemStack(ZERO);
            bench.bays().clear();
            chest.bays().setItemStackForSlot(ZERO,cell);
            chest.changed();
            int edge=mode==99 ? 500 : mode*5;
            check(store.insert(tool(edge),true)==1 && (mode==0 || store.insert(tool(edge-1),true)==0)
                && store.insert(new ItemStack("Lattice_Prism_Axe"),true)==0,
                "mode "+mode+" preserves the inclusive edge at "+edge+"/500");
            bench.bays().setItemStackForSlot(ZERO,chest.bays().getItemStack(ZERO));
            chest.bays().clear();
            chest.changed();
        }
        check(CellWorkbench.remember(bench).equals("1 filters copied"),"save partition with wear rule");
        bench.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_4K"));
        fit(bench);
        check(CellWorkbench.apply(bench).equals("Upgrade installed") && CellWorkbench.partition(bench,false).equals("1 filters saved")
            && CellWorkbench.durability(bench)==99,"paste keeps pristine-only matching");
        chest.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"));
        chest.changed();
        var emitter=device(3);
        fit(emitter);
        emitter.configure(Direction.UP,tool(500),1,0);
        fit(device(4));
        check(store.insert(tool(499),false)==1,"load a pick with only one point of wear");
    }

    private void open(PretendPlayer player,int i) {
        player.stand(x+i+.5,y+1,z+1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+i,y,z)));
    }

    void visit(PretendPlayer player,Runnable done) {
        check(CellWorkbench.durability(device(0))==99 && device(3).signal()>0,"saved cell keeps its rule, default emitter ignores wear");
        open(player,0);
        test.later(4,()->{
            check(player.text("Value").contains("Pristine"),"bench shows saved rule");
            player.type("Amount","25*3");
        });
        test.later(8,()->player.click("Set"));
        test.later(12,()->{
            check(CellWorkbench.durability(device(0))==75,"bench writes the mounted cartridge");
            player.dismiss();
        });
        test.later(16,()->open(player,3));
        test.later(20,()->player.click("Face"));
        test.later(24,()->player.type("Amount","99"));
        test.later(28,()->player.click("Set"));
        test.later(40,()->{
            check(device(3).signal()==0 && device(3).status().contains("at least 1") && player.text("Value").contains("Pristine"),
                "emitter excludes a once-used tool without changing its count");
            player.dismiss();
        });
        test.later(44,()->open(player,4));
        test.later(48,()->player.click("Face"));
        test.later(52,()->player.click("Face"));
        test.later(56,()->player.type("Amount","99"));
        test.later(60,()->player.click("Set"));
        test.later(64,()->{
            check(player.text("Value").contains("Pristine") && device(4).requestStock(0,tool(500),false,1),
                "interface can edit durability independently of slot target and priority");
        });
        test.later(76,()->{
            check(ItemStack.isEmpty(device(4).port(Direction.DOWN).extract(1,s->true,true))
                && tool(499).equals(device(1).port(Direction.UP).extract(1,s->true,true)),"interface refuses the worn pick");
            player.type("Amount","75");
        });
        test.later(80,()->player.click("Set"));
        test.later(94,()->{
            check(tool(499).equals(device(4).port(Direction.DOWN).extract(1,s->true,true)),
                "relaxing the boundary restocks the actual worn item");
            player.dismiss();
            test.later(4,done);
        });
    }
}
