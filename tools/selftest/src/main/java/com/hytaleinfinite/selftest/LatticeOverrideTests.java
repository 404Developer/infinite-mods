package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;
import com.hytaleinfinite.lattice.Power;

/** Measured against the non-default server file installed by latticeScale. */
record LatticeOverrideTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice tuning • "+label); }
    private Device node(int index) { return Device.at(world,x+index,y,z); }
    private void place(int index,String key) { test.place(x+index,y,z,"Lattice_"+key,Direction.UP); }
    private void battery(String key,long expected) {
        var power=Rechargeable.find(new ItemStack("Lattice_"+key));
        check(power!=null && power.capacity()==expected && power.stored()==0
            && power.accepts(expected+1000)==expected && ItemEnergy.get(power.add(expected))==expected,
            key+" holds "+expected+" E through the shared charging interface");
    }

    void run(Runnable done) {
        battery("Wireless_Terminal",58000);
        battery("Wireless_Crafting_Terminal",58000);
        battery("Portable_Item_Cell_1K",9000);
        battery("Portable_Fluid_Cell_256K",9000);
        battery("Charged_Staff",11000);
        battery("Entropy_Manipulator",43000);
        battery("Colour_Applicator",62000);
        battery("Matter_Cannon",72000);
        place(0,"Power_Fibre");
        place(1,"Power_Fibre");
        place(3,"Charger");
        place(4,"Creative_Energy_Cell");
        place(6,"Wireless_Access_Point");
        place(7,"Energy_Cell");
        place(24,"Energy_Cell");
        place(26,"Energy_Cell");
        for (int i=27;i<=30;i++) place(i,"Bright_Panel");
        test.later(18,()->{
            check(Power.operatingCost(0)==0 && Power.operatingCost(1)==1 && Power.operatingCost(31)==16
                && Power.operatingCost(Long.MAX_VALUE)==(1L<<62),"rounded up half cost without overflow");
            var idle=node(24).networkEnergy();
            check(idle.insert(140,false)==140 && idle.extract(40,false)==40 && idle.getAmount()==100,
                "socket transfers retain their exact amount");
            var panels=node(26).networkEnergy();
            check(panels.insert(100,false)==100,"power four panels on a separate branch");
            test.later(2*world.getTps(),()->{
                check(idle.getAmount()==100,"an isolated cell has zero standby draw");
                check(panels.getAmount()==95,"four quarter-E panels at half price draw five E in ten steps ("+panels.getAmount()+" left)");
            });
            var bank=node(0).networkEnergy();
            check(bank.getCapacity()==82 && bank.insert(1000,false)==82,"two 41 E node reserves");
            var charger=node(3);
            charger.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Charged_Staff"),false);
            charger.changed();
            test.when(()->charge()>0,50,()->check(charge()==480,"ten ticks at 1.5 times the staff intake of 32 E per tick, received "+charge()));
            var access=node(6);
            check(Handheld.range(access)==10,"unboosted override");
            access.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Wireless_Booster",3),false);
            access.changed();
            var supply=access.networkEnergy();
            if (!check(supply.insert(50000,false)==50000,"fill the isolated tower")) { done.run(); return; }
            long before=supply.getAmount();
            test.when(()->supply.getAmount()<before,60,()->{
                long paid=before-supply.getAmount();
                check(paid==94,"half of 47 E per tick for four ticks, paid "+paid);
                check(access.online() && Handheld.range(access)==37
                    && Handheld.reception(access,x+6.5,y+37.5,z+.5)==370
                    && Handheld.reception(access,x+6.5,y+37.51,z+.5)==-1,
                    "37-block coverage, half-priced distance and exact vertical limit");
                test.later(10,()->environment(done));
            });
        });
    }

    private void environment(Runnable done) {
        for (int i=0;i<4;i++) {
            test.place(x+10,y,z+i+1,"Lattice_Spatial_Pylon",Direction.UP);
            test.place(x+13,y+3,z+i+1,"Lattice_Spatial_Pylon",Direction.UP);
            test.place(x+13,y+i,z,"Lattice_Glass_Cable",Direction.UP);
        }
        place(10,"Glass_Cable");
        place(11,"Spatial_IO_Port");
        place(12,"Energy_Cell");
        place(16,"Energy_Cell");
        place(17,"Growth_Accelerator");
        place(18,"Flawless_Budding_Prism");
        place(20,"Interface");
        place(21,"Formation_Plane");
        place(22,"Creative_Energy_Cell");
        test.later(18,()->{
            var port=node(11);
            var power=port.networkEnergy();
            check(power.insert(500,false)==500,"hold less than the spatial charge in an ordinary bank");
            var growth=com.hytaleinfinite.api.energy.EnergyLookup.find(world,x+17,y,z,Direction.UP);
            check(growth.getCapacity()==4000 && growth.insert(5000,true)==4000 && growth.insert(5000,false)==4000
                && node(17).networkEnergy().getAmount()==0,"single accelerator clips a 5000 E offer to its 4000 E socket");
            long initial=growth.getAmount();
            test.when(()->growth.getAmount()<initial,60,()->{
                long paid=initial-growth.getAmount();
                check(paid==16 && node(17).status().startsWith("Growth pulse"),"four-tick pulse at half price, exactly 16 E "+paid);
                var cell=new ItemStack("Lattice_Spatial_Cell_2");
                port.bays().setItemStackForSlot((short)0,cell,false);
                long before=power.getAmount();
                String result=com.hytaleinfinite.lattice.SpatialTransfer.swap(port,null);
                check(com.hytaleinfinite.lattice.SpatialTransfer.energyCost(port)==540
                    && result.equals("Needs 540 E") && before==power.getAmount()
                    && cell.equals(port.bays().getItemStack((short)0)),"exact survival quote, no partial debit "+result);
                var plate=node(21);
                var stack=new ItemStack("Ingredient_Bar_Iron",7);
                plate.configure(Direction.DOWN,stack,0,0);
                plate.access(1,false);
                var intake=node(20).port(Direction.UP);
                check(plate.online() && intake.insert(stack,true)==0 && intake.insert(stack,false)==0,
                    "zero entity limit blocks preview and execution");
                power.insert(5000,false);
                long available=power.getAmount();
                String transfer=com.hytaleinfinite.lattice.SpatialTransfer.swap(port,null);
                check(transfer.equals("Exchanged 8 blocks") && available-power.getAmount()==540,
                    "fund and spend exactly 540 E "+transfer+" / "+(available-power.getAmount()));
                new LatticeCeilingTests(test,world,x,z).run(false,
                    ()->new LatticeMeteorTests(test,world).overrides(done));
            });
        });
    }

    private long charge() { return ItemEnergy.get(node(3).bays().getItemStack((short)0)); }
}
