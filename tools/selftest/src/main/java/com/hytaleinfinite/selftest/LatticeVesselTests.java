package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;

/** The tank is the only backing store. Its two neighbors use the pack's
 * published fluid ports. No world blocks are replaced during a transfer. */
record LatticeVesselTests(SelfTest test,World world,int x,int y,int z) {
    private static final String LAVA="Lava",WATER="Water";
    private Device cable() { return Device.at(world,x,y,z); }
    private FluidPort from() { return FluidLookup.find(world,x+1,y,z,Direction.WEST); }
    private FluidPort tank() { return FluidLookup.find(world,x-1,y,z,Direction.EAST); }
    private FluidPort to() { return FluidLookup.find(world,x,y,z+1,Direction.NORTH); }
    private void mount(Direction side,String id) {
        cable().bays().setItemStackForSlot((short)side.ordinal(),new ItemStack("Lattice_"+id),false);
        cable().changed();
    }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice vessel • "+msg); }
    void run(boolean resume) {
        if (!resume) {
            test.place(x,y,z,"Lattice_Smart_Cable",Direction.UP);
            test.place(x,y-1,z,"Lattice_Creative_Energy_Cell",Direction.UP);
            test.place(x+1,y,z,"Kinetic_Cauldron",Direction.UP);
            test.place(x-1,y,z,"Lattice_Sky_Stone_Tank",Direction.UP);
            test.place(x,y,z+1,"Kinetic_Cauldron",Direction.UP);
            test.later(8,()->{
                mount(Direction.WEST,"Storage_Bus");
                mount(Direction.EAST,"Import_Bus");
                mount(Direction.SOUTH,"Fluid_Export_Bus");
                cable().part(Direction.EAST).card().setItemStackForSlot((short)0,new ItemStack("Lattice_Speed_Card"),false);
                cable().part(Direction.EAST).changed();
                cable().part(Direction.SOUTH).configure(Direction.SOUTH,new ItemStack(FluidContainers.WATER),0,0);
            });
        }
        test.later(12,()->test.when(()->cable()!=null && cable().part(Direction.EAST)!=null && cable().part(Direction.EAST).online()
            && from()!=null && tank()!=null && to()!=null,120,()->{
            if (!check(from()!=null && tank()!=null && to()!=null && cable().channels()==3,
                "two Kinetic cauldrons, one Sky Stone Tank and three fittings")) return;
            if (resume) restore();
            else fill();
        }));
    }
    private void fill() {
        check(from().insert(LAVA,1000,true)==1000 && from().amount()==0 && from().insert(LAVA,1000,false)==1000,
            "one whole bucket in the first cauldron");
        test.when(()->tank().amount()>0,60,()->{
            check(from().amount()==0 && tank().amount()==1000 && LAVA.equals(tank().fluid()) && to().amount()==0,
                "one speed upgrade imports exactly 1000 mB into the external tank in one step");
            check(from().insert(WATER,750,false)==750 && to().insert(WATER,250,false)==250,"fill both open vessels with water");
            cable().part(Direction.SOUTH).configure(Direction.SOUTH,new ItemStack(FluidContainers.LAVA),0,0);
            test.later(25,()->check(from().amount()==750 && tank().amount()==1000 && to().amount()==250,
                "neither an importer nor an exporter displaces a different liquid"));
        });
    }
    private void restore() {
        if (!check(from().amount()==750 && tank().amount()==1000 && to().amount()==250 && LAVA.equals(tank().fluid())
            && WATER.equals(to().fluid()) && WATER.equals(from().fluid()),"all three vessels retain their exact contents")) return;
        check(to().extract(WATER,250,false)==250,"empty only the destination");
        test.when(()->to().amount()>0,70,()->{
            check(to().amount()==500 && tank().amount()==500 && from().amount()==750,"unaccelerated outlet delivers the first 500 mB");
            test.when(()->to().amount()==1000 && tank().amount()==750,90,()->
                check(from().amount()==0 && to().amount()==1000 && LAVA.equals(to().fluid()) && tank().amount()==750 && WATER.equals(tank().fluid()),
                    "finish the lava first, then admit exactly 750 mB water without mixing"));
        });
    }
}
