package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Signals hoppers move every ingredient and product after the initial fill.
 * The two outside presses feed an empty central Inscriber from opposite sides. */
record LatticeHopperTests(SelfTest test,World world,int x,int y,int z,String kind,String material) {
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice hoppers • "+kind+" "+msg); }
    private Device press(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort port(int i,int j) { return ItemLookup.find(world,x+i,y+j,z,null); }
    private ItemStack die(String type) { return new ItemStack("Lattice_"+type+"_Press"); }
    private ItemStack product() { return new ItemStack("Lattice_"+kind+"_Processor",2); }
    private boolean finished() {
        return port(0,-2)!=null && product().equals(port(0,-2).extract(10,s->true,true));
    }
    void run(boolean resume) {
        if (!resume) {
            for (int i=-2;i<=2;i+=2) {
                test.place(x+i,y,z,"Lattice_Inscriber",UP);
                test.place(x+i,y,z-1,"Lattice_Creative_Energy_Cell",UP);
                test.place(x+i,y+1,z,"Signals_Hopper",UP);
                // The cannon range above drops cobblestone. Cover the open
                // intakes so only the counted ingredients enter this line.
                test.place(x+i,y+2,z,"Rock_Stone",UP);
            }
            test.place(x-1,y,z,"Signals_Hopper",WEST);
            test.place(x+1,y,z,"Signals_Hopper",EAST);
            test.place(x,y-1,z,"Signals_Hopper",UP);
            test.place(x,y-2,z,"Lattice_Sky_Stone_Chest",UP);
        }
        test.when(()->press(0)!=null && press(0).online() && press(-2).online() && press(2).online(),100,()->{
            if (resume) {
                if (check(finished(),"both processors retained in the receiving chest after restart")) {
                    check(product().equals(port(0,-2).extract(10,s->true,false)) && ItemStack.isEmpty(port(0,-2).extract(1,s->true,true))
                        && clean(),"collect the complete lot once and keep both presses");
                }
            } else fill();
        });
    }
    private void fill() {
        for (int i=-2;i<=2;i+=2) LatticePressTests.speed(press(i),4);
        if (!check(port(-2,0).insert(die(kind),false)==1 && port(2,0).insert(die("Silicon"),false)==1
            && port(-2,1).insert(new ItemStack(material,2),false)==2
            && port(2,1).insert(new ItemStack("Lattice_Silicon",2),false)==2
            && port(0,1).insert(new ItemStack("Ingredient_Bar_Copper",2),false)==2,"start two sets on three independently powered presses")) return;
        test.when(this::finished,world.getTps()*9,()->check(finished() && clean(),
            "all six hoppers deliver exactly two processors, tooling retained ("+press(-2).status()+", "+press(0).status()+", "+press(2).status()+")"));
    }
    private boolean clean() {
        for (int i=-2;i<=2;i+=2) {
            if (!press(i).result().isEmpty() || !ItemStack.isEmpty(port(i,1).extract(1,s->true,true))) return false;
            var slots=press(i).bays();
            if (i==0 && !slots.isEmpty()) return false;
            if (i!=0 && (!die(i<0 ? kind : "Silicon").equals(slots.getItemStack((short)0))
                || !ItemStack.isEmpty(slots.getItemStack((short)1)) || !ItemStack.isEmpty(slots.getItemStack((short)2)))) return false;
        }
        for (int i=-1;i<=1;i++) if (!ItemStack.isEmpty(port(i,i==0 ? -1 : 0).extract(1,s->true,true))) return false;
        return true;
    }
}
