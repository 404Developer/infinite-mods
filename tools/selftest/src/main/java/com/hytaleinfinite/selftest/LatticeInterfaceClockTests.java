package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Exercise custom 3 to 8 tick requests, including competition on the same grid. */
record LatticeInterfaceClockTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private int count(int i) {
        var result=node(i).stockSlot(0).extract(64,IRON::isStackableWith,true);
        return ItemStack.isEmpty(result) ? 0 : result.getQuantity();
    }
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice refill • "+label); }
    private ItemPort source() { return node(4).port(UP); }

    void run(Runnable done) {
        String[] pieces={"Creative_Energy_Cell","Drive","Interface","Interface","Interface"};
        for (int i=0;i<pieces.length;i++) test.place(x+i,y,z,"Lattice_"+pieces[i],UP);
        test.later(10,()->{
            node(1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            node(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            node(1).changed();
            test.when(()->node(2).online() && node(3).online(),120,()->{
                node(3).priority(20);
                check(node(2).requestStock(0,IRON,false,4) && node(3).requestStock(0,IRON,false,5),
                    "two empty requests on the same drive");
                test.when(()->node(2).transferPeriod()==3,world.getTps(),()->{
                    check(node(2).transferPeriod()==3 && node(3).transferPeriod()==3,"start at three ticks");
                    test.when(()->node(2).transferPeriod()==8,3*world.getTps(),()->supply(done));
                });
            });
        });
    }

    private void supply(Runnable done) {
        check(node(2).transferPeriod()==8 && node(3).transferPeriod()==8 && count(2)+count(3)==0,
            "missing supply reaches the eight-tick limit");
        check(source().insert(IRON.withQuantity(6),false)==6,"deposit six bars");
        test.when(()->count(2)>0,world.getTps(),()->{
            check(count(3)==5 && count(2)==1,"high priority gets five before the low priority receives one");
            check(node(2).transferPeriod()==3 && node(3).transferPeriod()==0,
                "partial fill returns to three ticks and the full buffer sleeps");
            check(source().insert(IRON.withQuantity(5),false)==5,"deposit five more bars");
            test.when(()->count(2)==4,world.getTps(),()->drain(done));
        });
    }

    private void drain(Runnable done) {
        check(node(2).transferPeriod()==0 && count(2)==4 && count(3)==5,"both buffers now sleep");
        check(IRON.withQuantity(2).equals(node(3).stockSlot(0).extract(2,IRON::isStackableWith,false)),
            "take exactly two bars");
        test.when(()->count(3)==5,world.getTps(),()->{
            check(count(3)==5 && node(3).transferPeriod()==0 && ItemStack.isEmpty(source().extract(1,IRON::isStackableWith,true)),
                "withdrawal wakes only the missing two and consumes the last two bars");
            var water=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),"Water");
            check(node(2).requestStock(1,water,true,750) && node(4).fluidPort(UP).insert("Water",750,false)==750,
                "request 750 mB beside a full item slot");
            test.when(()->node(2).fluidPort(UP).amount()==750,world.getTps(),()->{
                check(node(2).fluidPort(UP).amount()==750 && node(2).transferPeriod()==0 && count(2)==4,
                    "a mixed request sleeps only after both targets match");
                done.run();
            });
        });
    }
}
