package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;
import static com.hytaleinfinite.api.world.Direction.*;

/** Six cable-mounted networks. Each input and output has its own physical store. */
record LatticeMountedTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack ONE=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack LOG=new ItemStack("Wood_Jungle_Trunk"),PEARL=new ItemStack("Lattice_Phase_Pearl");
    private static final String BOX="Sky_Stone_Chest",CABLE="Smart_Cable",POWER="Creative_Energy_Cell";
    private boolean check(boolean ok,String message) { return test.expect(ok,"Lattice mounted buses • "+message); }
    private Device at(int i,int j,int k) { return Device.at(world,x+i,y+j,z+k); }
    private void put(int i,int j,int k,String kind) { test.place(x+i,y+j,z+k,"Lattice_"+kind,UP); }
    private ItemPort box(int i,int j,int k) { return ItemLookup.find(world,x+i,y+j,z+k,null); }
    private static int count(ItemPort p,ItemStack key) {
        var s=p.extract(100,key::isStackableWith,true);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }
    private int bars(int i,int k) { return count(box(i,0,k),ONE); }
    private CellContents disk(int i,int k,int slot) { return CellContents.read(at(i,0,k).bays().getItemStack((short)slot)); }
    private void drive(int i,int k) {
        var rack=at(i,0,k);
        rack.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_64K"),false);
        rack.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        rack.changed();
    }
    private Device fit(int i,int j,int k,Direction side,String name) {
        var cable=at(i,j,k);
        cable.bays().setItemStackForSlot((short)side.ordinal(),new ItemStack("Lattice_"+name),false);
        cable.changed();
        return cable.part(side);
    }
    private Device importer(int i,int k,Direction face) {
        var bus=fit(i,0,k,face,"Import_Bus");
        bus.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Signal_Card"),false);
        bus.configure(face,null,0,3);
        return bus;
    }
    void run(boolean resume) {
        if (resume) {
            test.later(40,()->check(bars(0,4)==1 && bars(0,6)==0 && disk(7,0,0).count(ONE)==1
                && bars(8,1)==1 && disk(5,5,1).volume("Water")==1000 && disk(5,5,1).volume("Lava")==0,
                "no phantom pulse or excluded liquid after restart"));
            return;
        }
        for (int k:new int[]{0,5}) for (int i:new int[]{0,4,8}) {
            put(i,0,k,CABLE);
            put(i,-1,k,POWER);
        }
        for (int i:new int[]{0,4}) { put(i,0,-1,BOX); put(i,0,1,BOX); }
        put(7,0,0,"Drive");
        put(8,0,1,BOX);
        test.place(x+9,y-1,z,"Rock_Stone",UP);
        check(Blocks.place(world,x+9,y,z,"Signals_Lever",SignalPlacement.along(0,1)),"install pulse lever");
        put(0,0,4,BOX); put(0,0,6,BOX);
        put(-1,0,5,CABLE); put(-1,0,4,CABLE);
        test.place(x,y+1,z+5,"Signals_Constant",UP);
        put(3,0,5,"Interface");
        put(5,0,5,"Drive");
        put(7,0,5,BOX); put(8,1,5,CABLE); put(9,0,5,"Drive");
        test.place(x+7,y+1,z+5,"Signals_Hopper",UP);
        test.later(12,this::wire);
    }
    private void wire() {
        fit(0,0,0,NORTH,"Storage_Bus");
        fit(0,0,0,SOUTH,"Export_Bus").configure(SOUTH,ONE,0,0);
        fit(4,0,0,NORTH,"Import_Bus");
        fit(4,0,0,SOUTH,"Storage_Bus");
        drive(7,0);
        importer(8,0,SOUTH);
        fit(8,0,0,NORTH,"Terminal");
        check(box(0,0,-1).insert(ONE,false)==1 && box(4,0,-1).insert(ONE,false)==1 && box(8,0,1).insert(ONE,false)==1,
            "one real input for each pair of faces");
        fit(-1,0,4,EAST,"Storage_Bus").access(2,false);
        fit(0,0,5,SOUTH,"Storage_Bus");
        check(box(0,0,4).insert(ONE,false)==1,"one bar in a second read-only path");
        drive(5,5);
        var bus=fit(4,0,5,WEST,"Import_Bus");
        bus.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Inverter_Card"),false);
        bus.configure(WEST,new ItemStack(FluidContainers.LAVA).withMetadata("LatticeFluidKey",Codec.STRING,"Lava"),0,0);
        drive(9,5);
        for (short i=1;i<=2;i++) bus.card().setItemStackForSlot(i,new ItemStack("Lattice_Speed_Card"),false);
        bus.changed();
        var collector=fit(8,0,5,WEST,"Import_Bus");
        for (short i=0;i<2;i++) collector.card().setItemStackForSlot(i,new ItemStack("Lattice_Speed_Card"),false);
        collector.changed();
        fit(8,1,5,WEST,"Export_Bus").configure(WEST,PEARL,0,0);
        fit(8,0,5,NORTH,"Terminal");
        check(box(7,0,5).insert(LOG.withQuantity(16),false)==16 && box(7,0,5).insert(PEARL.withQuantity(6),false)==6,
            "six pearls and sixteen logs under a hopper");
        test.when(()->bars(0,1)==1 && bars(4,1)==1,3*world.getTps(),this::exercise);
    }
    private void exercise() {
        check(bars(0,-1)==0 && bars(0,1)==1,"export from the storage bus on the opposite face with no drive");
        check(bars(4,-1)==0 && bars(4,1)==1,"import to the storage bus on the opposite face with no drive");
        check(bars(8,1)==1 && disk(7,0,0).count(ONE)==0,"the low lever leaves its bar alone");
        check(LeverInteraction.use(world,x+9,y,z) && bars(8,1)==1,"the lever callback does no inventory work");
        test.when(()->SignalInputs.level(world,x+8,y,z)>0,20,()->test.later(1,()->{
            check(bars(8,1)==0 && disk(7,0,0).count(ONE)==1,"the settled rising edge moves the bar by the next tick");
            test.later(9,()->{
                check(box(8,0,1).insert(ONE,false)==1 && LeverInteraction.use(world,x+9,y,z),"refill the input and switch off");
                test.later(33,()->check(bars(8,1)==1 && disk(7,0,0).count(ONE)==1,"falling edge stays idle for thirty ticks"));
            });
        }));
        check(SignalInputs.level(world,x,y,z+5)==15 && bars(0,6)==0,"the occupied input already has a steady high");
        importer(0,5,NORTH);
        watch(100);
        var face=at(3,0,5);
        check(face.requestStock(0,new ItemStack(FluidContainers.LAVA),true,1000)
            && face.requestStock(1,new ItemStack(FluidContainers.WATER),true,1000) && face.requestStock(2,ONE,false,1),
            "configure three independent Interface slots");
        var tanks=face.fluidPorts(EAST);
        check(tanks.get(0).insert("Lava",1000,false)==1000 && tanks.get(1).insert("Water",1000,false)==1000
            && face.stockSlot(2).insert(ONE,false)==1,"fill a bucket of each liquid and one bar");
        test.later(55,()->check(disk(5,5,0).count(ONE)==1 && disk(5,5,1).volume("Water")==1000
            && disk(5,5,1).volume("Lava")==0 && tanks.get(0).amount()==1000 && tanks.get(1).amount()==0
            && count(face.stockSlot(2),ONE)==0,"inverting lava takes the water and the bar but leaves all lava"));
        test.later(110,()->{
            var cell=disk(9,5,0);
            var buffer=com.hytaleinfinite.signals.Tube.at(world,x+7,y+1,z+5).contents();
            int held=buffer.stream().filter(PEARL::isStackableWith).mapToInt(ItemStack::getQuantity).sum();
            int total=count(box(7,0,5),PEARL)+held+cell.count(PEARL);
            check(cell.count(LOG)==16 && total==6 && count(box(7,0,5),LOG)==0
                && buffer.stream().noneMatch(LOG::isStackableWith),"all sixteen logs in the drive with all six pearls accounted for");
        });
    }
    private void watch(int remaining) {
        if (bars(0,6)!=0 || bars(0,4)!=1) {
            check(false,"an importer fitted under steady high moved stock on tick "+(100-remaining));
            return;
        }
        if (remaining==0) check(true,"mounting on a held signal leaves the output empty for one hundred ticks");
        else test.later(1,()->watch(remaining-1));
    }
}
