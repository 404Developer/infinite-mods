package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;

record LatticeFuelTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String what) { test.expect(ok,"Lattice fuel • "+what); }
    private Device at(int i) { return Device.at(world,x+2*i,y,z); }
    private long stored(int i) { return EnergyLookup.find(world,x+2*i,y,z,null).getAmount(); }
    private long energy(int i) { return stored(i)+at(i).fuelRemaining(); }
    private boolean lit(int dx,int dz) { return "Producing".equals(Blocks.state(world,x+dx,y,z+dz)); }

    private boolean animated(int dx,int dz,boolean expected) {
        var state=Blocks.type(world,x+dx,y,z+dz);
        var packet=state.toPacket();
        if (!expected) return !lit(dx,dz) && state.getCustomModelAnimation()==null && packet.modelAnimation==null
            && packet.light==null;
        String clip=(dz==0 ? "Vibration_Chamber" : "Resonance_Generator")+"_Producing.blockyanim";
        return lit(dx,dz) && state.isLooping() && packet.looping && packet.modelAnimationSpeed==1
            && packet.modelAnimation!=null && packet.modelAnimation.endsWith("/"+clip) && packet.light!=null;
    }

    void build() {
        for (int i=0;i<6;i++) test.place(x+2*i,y,z,"Lattice_Vibration_Chamber",Direction.UP);
        test.place(x+6,y,z+3,"Lattice_Energy_Cell",Direction.UP);
        test.place(x+6,y+1,z+3,"Lattice_Resonance_Generator",Direction.UP);
        for (int i=0;i<5;i++) test.place(x+i,y,z+3,i==2 ? "Lattice_Power_Fibre" :
            i%2==0 ? "Lattice_Resonance_Generator" : "Lattice_Energy_Cell",Direction.UP);
    }
    private long cells() {
        return EnergyLookup.find(world,x+1,y,z+3,null).getAmount()+EnergyLookup.find(world,x+3,y,z+3,null).getAmount();
    }
    private long solo() {
        return EnergyLookup.find(world,x+6,y,z+3,null).getAmount();
    }
    private void compareStep(int step,long alone,long shared) {
        test.when(()->solo()!=alone,world.getTps(),()->{
            long next=solo(), pair=cells();
            check(next-alone==80,"standalone cell receives 80 E at step "+step);
            check(pair-shared==80 && lit(0,3)!=lit(4,3),
                "one live generator across fibre supplies 80 E at step "+step);
            if (step==1) compareStep(2,next,pair);
        });
    }
    void start() {
        check(animated(0,0,false),"cold grate sends neither a loop nor block light");
        at(3).card().setItemStackForSlot((short)0,new ItemStack("Lattice_Energy_Card"),false);
        for (short slot=0;slot<3;slot++) {
            at(0).card().setItemStackForSlot(slot,new ItemStack("Lattice_Speed_Card"),false);
            for (int i:new int[]{1,4}) at(i).card().setItemStackForSlot(slot,new ItemStack("Lattice_Energy_Card"),false);
        }
        check(EnergyLookup.find(world,x+8,y,z,null).insert(16000,false)==16000,"fill a separate chamber before igniting");
        check(at(4).networkEnergy().insert(100,false)==25,"fill the 25 E node before testing full-network throttling");
        String[] fuels={"Ingredient_Charcoal","Rootstock_Coal","Wood_Oak_Trunk","Rootstock_Coal","Ingredient_Charcoal","Ingredient_Charcoal"};
        for (int i=0;i<fuels.length;i++) {
            var port=at(i).port(Direction.UP);
            int count=i==0 ? 2 : 1;
            check(port.insert(new ItemStack("Ingredient_Bar_Iron"),true)==0
                && port.insert(new ItemStack(fuels[i]),true)==1 && at(i).bays().isEmpty()
                && port.insert(new ItemStack(fuels[i],count),false)==count,"insert a registered fuel once ("+fuels[i]+")");
        }
        long initial=cells(), independent=solo();
        compareStep(1,solo(),initial);
        test.later(world.getTps()+1,()->{
            // Count production on a separate bank. All usable heat on the
            // isolated chambers should be in the socket or the remaining fuel.
            long produced=solo()-independent;
            long elapsed=produced/80;
            check(elapsed>=4 && elapsed<=6 && produced==80*elapsed
                && energy(0)==8000 && energy(1)==20000 && energy(2)==12000
                && energy(3)==12000 && energy(5)==8000,
                "fuel values and 50% efficiency increments balance to the E ("+energy(0)+", "+energy(1)+", "+energy(2)+", "+energy(3)+")");
            check(at(0).burnOutput()>at(2).burnOutput() && at(1).burnOutput()==at(2).burnOutput() && lit(0,0),
                "speed increases ramp and efficiency changes only yield");
            long before=at(5).fuelRemaining();
            at(5).card().setItemStackForSlot((short)0,new ItemStack("Lattice_Energy_Card"),false);
            check(at(5).fuelRemaining()==before*3/2,"an upgrade only affects unspent fuel");
            at(5).card().clear();
            check(at(5).fuelRemaining()==before,"removing it restores the original amount");
            check(stored(4)==16000 && at(4).burnOutput()==16 && at(4).fuelRemaining()<20000,
                "a full chamber throttles to four E per game tick and consumes fuel");
            check(animated(0,0,true) && animated(0,3,true) && animated(4,3,false),
                "burning chamber and elected generator send animation and light, standby stays dark");
            check(lit(0,3) && !lit(4,3) && cells()-initial==80*elapsed,
                "one generator supplies 80 E per step across fibre ("+(cells()-initial)+" for "+elapsed+")");
            test.place(x+2,y,z+3,"air",Direction.UP);
            test.later(16,()->{
                check(animated(0,3,true) && animated(4,3,true),"split supplies release both generator locks");
                test.place(x+2,y,z+3,"Lattice_Power_Fibre",Direction.UP);
                test.later(16,()->{
                    check(animated(0,3,true) && animated(4,3,false),"fibre reconnection suppresses one generator");
                    test.place(x,y,z+3,"air",Direction.UP);
                    test.later(16,()->check(animated(4,3,true),"standby unit takes over when the primary is removed"));
                });
            });
        });
        test.later(world.getTps()*5+12,()->check(at(0).burnOutput()==400 && at(1).burnOutput()==160,
            "after five seconds three Speed Cards cap at 2.5 times normal ("+at(0).burnOutput()+" / "+at(1).burnOutput()+")"));
    }
    void restart() {
        check(at(4).bays().isEmpty() && at(4).fuelRemaining()>0 && at(4).fuelRemaining()<19900
            && stored(4)==16000 && at(4).burnOutput()==16 && lit(8,0),
            "throttled output and partially spent fuel survive reload ("+at(4).fuelRemaining()+")");
        check(animated(4,3,true) && animated(8,0,true),"the sole remaining generator and loaded chamber animate after restart");
    }
}
