package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import java.util.List;
import com.hytaleinfinite.lattice.Device;

import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeOfflineTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack DIRT=new ItemStack("Soil_Dirt");
    private void check(boolean ok,String msg) { test.expect(ok,"Lattice interface • "+msg); }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private Device part() { return node(0).part(UP); }
    private boolean held() { return DIRT.equals(part().stockSlot(0).extract(64,s->true,true)); }
    private void put(int i,int j,String id) { test.place(x+i,y+j,z,id,UP); }

    void run(boolean resume) {
        if (!resume) {
            put(0,0,"Lattice_Glass_Cable");
            put(0,1,"Signals_Hopper");
            test.place(x,y,z+3,"Lattice_IO_Port",UP);
            test.place(x,y+1,z+3,"Signals_Hopper",UP);
            test.later(12,this::sort);
            test.later(10,()->{
                node(0).bays().setItemStackForSlot((short)UP.ordinal(),new ItemStack("Lattice_Interface"),false);
                node(0).changed();
            });
        }
        test.when(()->node(0)!=null && part()!=null && part().network()!=null,80,()->{
            if (resume) connect();
            else {
                var hopper=ItemLookup.find(world,x,y+1,z,null);
                var exposed=ItemLookup.find(world,x,y,z,UP);
                check(!part().online() && exposed.insert(DIRT,true)==1 && !held() && hopper.insert(DIRT,false)==1,
                    "offer dirt to the empty top fitting on a cable without power");
                test.when(this::held,100,()->{
                    check(held() && ItemStack.isEmpty(hopper.extract(64,s->true,true)),
                        "Signals hopper fills slot zero of the unpowered Interface");
                    var tanks=part().fluidPorts(UP);
                    check(tanks.size()==9 && tanks.get(0).insert("Water",20,true)==0 && tanks.get(1).insert("Water",250,false)==250,
                        "the next free offline slot holds 250 mB");
                });
            }
        });
    }

    private void sort() {
        var hopper=ItemLookup.find(world,x,y+1,z+3,null);
        var rubble=new ItemStack("Rock_Stone_Cobble");
        var cell=new ItemStack("Lattice_Item_Cell_1K");
        check(hopper.insert(rubble,false)==1 && hopper.insert(cell,false)==1,"offer cobble before a 1K Item Cell through a Signals hopper");
        var port=Device.at(world,x,y,z+3);
        // A successful push puts the hopper on cooldown. Check both item
        // types by preview once that cooldown ends, leaving the cobble in place.
        test.when(()->!port.bays().isEmpty() && rubble.equals(hopper.extract(1,s->true,true)),95,()->check(
            Containers.stacks(port.bays()).equals(List.of(cell)) && rubble.equals(hopper.extract(1,s->true,true))
                && ItemStack.isEmpty(hopper.extract(1,cell::isStackableWith,true)),
            "only the 1K cell reaches the IO Port and the cobble remains in the hopper"));
    }

    private void connect() {
        var tanks=part().fluidPorts(UP);
        check(!part().online() && held() && tanks.size()==9 && tanks.get(1).amount()==250,
            "unpowered item and liquid survive restart");
        var localItems=part().port(UP);
        var localFluid=part().fluidPort(UP);
        put(1,0,"Lattice_Drive");
        put(2,0,"Lattice_Creative_Energy_Cell");
        test.later(6,()->{
            node(1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            node(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            node(1).changed();
            test.when(()->part().online() && !held() && part().fluidPort(UP).amount()==0,90,()->{
                check(part().fluidPorts(UP).size()==9 && ItemStack.isEmpty(ItemLookup.find(world,x,y,z,UP).extract(64,s->true,true))
                    && part().fluidPort(UP).extract("Water",250,true)==0,"blank mounted Interface exposes only its nine slots after restart");
                part().configure(UP,null,0,0);
                try (var tx=part().beginCellTransaction()) {
                    check(ItemStack.isEmpty(localItems.extract(1,s->true,false)) && localFluid.extract("Water",250,false)==0,
                        "an offline handle cannot withdraw from the reconnected grid");
                    check(tx.count(DIRT)==1 && tx.volume("Water")==250
                        && DIRT.equals(ItemLookup.find(world,x,y,z,UP).extract(64,s->true,true)),
                        "restored power returns both lots exactly once and Network mode reopens direct access");
                }
            });
        });
    }
}
