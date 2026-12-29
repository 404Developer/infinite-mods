package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** A pair of isolated cable-free networks feeding three placement lanes.
 * Only a chest behind a Storage Bus can accept the two-product harvest. */
record LatticeOreFarmTests(SelfTest test,World world,int x,int y,int z) {
    private static final String ROCK="Ore_Copper_Stone", ORE="Ore_Copper", STONE="Rock_Stone_Cobble";
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice ore farm • "+what); }
    private void put(int i,int k,String name) { test.place(x+i,y,z+k,"Lattice_"+name,UP); }
    private Device node(int i,int k) { return Device.at(world,x+i,y,z+k); }
    private ItemContainer box(int i) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,x+i,y,z).getItemContainer();
    }
    private int count(int i,String id) {
        return Containers.stacks(box(i)).stream().filter(s->id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }
    private int waiting() {
        int n=0;
        for (int k=0;k<3;k++) {
            var cell=Blocks.type(world,x+2,y,z+k);
            if (cell!=BlockType.EMPTY) n+=cell.getId().equals(ROCK) ? 1 : 100;
        }
        return n;
    }

    void run(boolean resume) {
        if (resume) {
            test.later(30,()->check(waiting()==0 && count(0,ROCK)==0 && count(4,ORE)==18
                && count(4,STONE)==9,"restored ore totals"));
            return;
        }
        for (int i:new int[]{0,4}) {
            put(i,0,"Sky_Stone_Chest");
            put(i,1,i==0 ? "Import_Bus" : "Storage_Bus");
            put(i,2,"Creative_Energy_Cell");
        }
        for (int k=0;k<3;k++) {
            put(1,k,"Formation_Plane");
            put(3,k,"Annihilation_Plane");
        }
        test.later(14,this::wire);
    }

    private void wire() {
        for (int k=0;k<3;k++) {
            node(1,k).configure(EAST,null,0,0);
            var plane=node(3,k);
            plane.configure(WEST,null,0,0);
            plane.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Engineering_Press"),false);
            plane.changed();
        }
        node(4,1).configure(NORTH,null,0,0);
        var pump=node(0,1);
        pump.configure(NORTH,null,0,0);
        for (short i=0;i<2;i++) pump.card().setItemStackForSlot(i,new ItemStack("Lattice_Speed_Card"),false);
        pump.changed();
        test.when(()->pump.online() && node(4,1).online(),60,this::start);
    }

    private void start() {
        var dest=box(4);
        for (short i=0;i<dest.getCapacity();i++) dest.setItemStackForSlot(i,new ItemStack("Rock_Stone"),false);
        box(0).setItemStackForSlot((short)0,new ItemStack(ROCK,9),false);
        test.when(()->waiting()==3,80,()->test.later(18,()->{
            check(waiting()==3 && count(0,ROCK)==6 && count(4,ORE)==0 && count(4,STONE)==0,
                "a full chest keeps all three lanes and six unplaced blocks");
            dest.setItemStackForSlot((short)(dest.getCapacity()-1),ItemStack.EMPTY,false);
            dest.setItemStackForSlot((short)(dest.getCapacity()-2),ItemStack.EMPTY,false);
            test.when(()->count(4,STONE)==9,110,()->check(waiting()==0 && count(0,ROCK)==0
                && count(4,ORE)==18 && count(4,STONE)==9,"nine ore and stone pairs, input "+count(0,ROCK)
                +" waiting "+waiting()+" copper "+count(4,ORE)+" stone "+count(4,STONE)));
        }));
    }
}
