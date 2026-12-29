package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;

/** A storage-free farm order and two isolated buffered interfaces joined by a storage bus. */
record LatticeRestockTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron"),GOLD=new ItemStack("Ingredient_Bar_Gold");
    private static final short ZERO=0;
    private Device node(int index) { return Device.at(world,x+index,y,z); }
    private void check(boolean ok,String label) { test.expect(ok,"Lattice restock • "+label); }
    private void fit(int i) {
        node(i).card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Crafting_Card"),false);
        node(i).changed();
    }
    private boolean calling() {
        return node(3).signal()>0 && node(1).pending()==1;
    }
    private ItemPort intake() { return node(4).port(Direction.UP); }
    private int count(int i,int slot) {
        var read=node(i).stockSlot(slot).extract(100,s->true,true);
        return ItemStack.isEmpty(read) ? 0 : read.getQuantity();
    }
    void build() {
        String[] line={"Creative_Energy_Cell","Crafting_Storage_1K","Interface","Level_Emitter","Interface"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],Direction.UP);
        String[] secondary={"Creative_Energy_Cell","Interface","Storage_Bus","Interface","Creative_Energy_Cell"};
        for (int i=0;i<secondary.length;i++) test.place(x+6+i,y,z,"Lattice_"+secondary[i],Direction.UP);
        test.later(11,()->{
            node(8).configure(Direction.WEST,null,0,0);
            node(7).requestStock(0,IRON,false,1);
            node(9).requestStock(0,IRON,false,1);
        });
        test.later(57,()->test.when(()->node(7).online() && node(9).online() && node(2).online(),world.getTps(),this::start));
    }

    private void start() {
        check(node(7).port(Direction.EAST).insert(IRON.withQuantity(64),false)==64 && count(7,0)==64,
            "supply a matching target through the exposed side of the first grid");
        test.later(22,()->{
            check(count(9,0)==1 && count(7,0)==63,"the second buffered interface takes only one bar");
            check(node(9).stockSlot(1).insert(GOLD,false)==1,"the second interface has an unrequested gold bar");
        });
        test.later(45,()->check(GOLD.equals(node(7).stockSlot(1).extract(1,s->true,true)) && count(9,1)==0,
            "push unrequested stock back to the other network"));

        fit(2);
        fit(3);
        node(3).configure(Direction.UP,IRON,0,1);
        node(2).requestStock(5,IRON,false,1);
        test.when(this::calling,2*world.getTps(),()->{
            check(calling() && intake().insert(IRON,true)==1 && node(1).reserved(IRON)==0,
                "the automatic order accepts one preview without stock or a drive");
            node(2).card().clear();
            node(2).changed();
            check(node(1).pending()==0 && intake().insert(IRON,false)==0 && count(2,5)==0 && node(1).reserved(IRON)==0,
                "removing the Crafting Card cancels before a same-tick delivery");
            fit(2);
            test.when(this::calling,2*world.getTps(),()->{
                check(calling() && intake().insert(IRON.withQuantity(3),false)==1,
                    "a fresh request accepts only one of the three offered bars");
                test.later(20,this::liquid);
            });
        });
    }

    private void liquid() {
        check(count(2,5)==1 && count(2,0)==0 && node(1).pending()==0 && node(1).reserved(IRON)==0,
            "pay the requested slot directly and release the CPU");
        var vessel=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),"Water");
        node(3).configure(Direction.UP,vessel,0,1);
        node(2).requestStock(8,vessel,true,1000);
        test.when(this::calling,2*world.getTps(),()->{
            int accepted=node(4).fluidPort(Direction.DOWN).insert("Water",375,false);
            check(calling() && accepted==375 && node(1).status().endsWith("625 mB"),"save a partial liquid order with its destination ("+accepted+" mB, "
                +node(1).status()+", intake online "+node(4).online()+")");
        });
    }

    void restart() {
        test.when(this::calling,2*world.getTps(),()->{
            var source=node(4).fluidPort(Direction.UP);
            check(calling() && source.insert("Water",1000,true)==625 && source.insert("Water",1000,false)==625,
                "only the remaining 625 mB fit after restart");
            test.later(24,()->{
                var stock=node(2).fluidPorts(Direction.UP);
                check(stock.size()==9 && stock.get(8).amount()==1000 && stock.get(8).fluid().equals("Water")
                    && count(2,5)==1 && node(1).pending()==0 && source.insert("Water",1,true)==0,
                    "the same ninth slot receives the complete bucket without a liquid cell");
            });
        });
    }
}
