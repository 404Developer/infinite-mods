package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Fluids;
import java.util.Map;
import java.util.TreeMap;
import static com.hytaleinfinite.api.world.Direction.*;

/** Loose drops only. The simulation must discover the ingredients, choose
 * a reaction, pay once and leave a collectable product in the water. */
record LatticeWaterTests(SelfTest test,World world,int x,int y,int z) {
    private static final String C="Charged_Prism";
    private static ItemStack stack(String key,int count) { return new ItemStack("Lattice_"+key,count); }
    void run() {
        bath(0,"Prism_Dust",2,3,Map.of("Prism",4,C,1));
        bath(1,"Phase_Dust",4,3,Map.of("Phase_Crystal",3,"Phase_Dust",1));
        bath(2,"Prism_Block",1,1,Map.of("Damaged_Budding_Prism",1));
        bath(3,"Damaged_Budding_Prism",1,1,Map.of("Chipped_Budding_Prism",1));
        bath(4,"Chipped_Budding_Prism",1,1,Map.of("Flawed_Budding_Prism",1));
        bath(5,"Flawed_Budding_Prism",1,1,Map.of("Flawed_Budding_Prism",1,C,1));
        bath(6,"Prism_Dust",73,73,Map.of("Prism",146));
        bath(7,"Phase_Dust",1,1,Map.of("Phase_Dust",1,C,1));
    }

    private void bath(int lane,String raw,int n,int catalyst,Map<String,Integer> expected) {
        int h=y+4*(lane/6);
        int b=z+3*(lane%6);
        for (var f:ALL) if (f!=UP) test.place(x+f.dx,h+f.dy,b+f.dz,"Rock_Stone",UP);
        test.expect(Fluids.set(world,x,h,b,"Water_Source",9),"Lattice water • basin "+lane);
        var dust=stack(raw,n);
        if (lane==7) dust=dust.withMetadata("Preserve",Codec.STRING,"specimen");
        var sample=dust;
        DroppedItems.drop(world,x+.5,h+.35,b+.5,sample);
        DroppedItems.drop(world,x+.5,h+.35,b+.5,stack(C,catalyst));
        test.later(3*world.getTps(),()->{
            var box=new SimpleItemContainer((short)8);
            DroppedItems.collect(world,new org.joml.Vector3d(x,h-.05,b),new org.joml.Vector3d(x+1,h+2,b+1),ContainerPort.of(box));
            var actual=new TreeMap<String,Integer>();
            var products=Containers.stacks(box);
            for (var result:products) actual.merge(result.getItemId().replaceFirst("^Lattice_",""),result.getQuantity(),Integer::sum);
            test.expect(actual.equals(expected) && (lane!=7 || products.contains(sample))
                && Fluids.isWater(Fluids.fluid(world,x,h,b)),
                "Lattice water • "+n+" "+raw+" with "+catalyst+" charges in basin "+lane+" "+actual);
            Fluids.set(world,x,h,b,null,0);
        });
    }
}
