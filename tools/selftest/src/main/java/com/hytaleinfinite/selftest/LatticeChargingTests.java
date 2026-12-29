package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.lattice.Device;

import static com.hytaleinfinite.api.world.Direction.*;

/** Use both plugins' actual sockets. Stop two jobs on different sides of
 * the plugin boundary and restore the partly charged stacks from disk. */
record LatticeChargingTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final ItemStack STAFF=new ItemStack("Lattice_Charged_Staff");
    private static final ItemStack RADIO=new ItemStack("Lattice_Wireless_Crafting_Terminal");
    private static final ItemStack BANK=new ItemStack("Lattice_Dense_Energy_Cell");
    private static final ItemStack PORTABLE=new ItemStack("Lattice_Portable_Item_Cell_4K");
    private static final ItemStack DRILL=new ItemStack(Equipment.DRILL.id());
    private static final String KEY="LabOwner";
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice charging • "+msg); }
    private void put(int i,String id) { test.place(x+i,y,z,id,UP); }
    private EnergyStorage power(int i) { return EnergyLookup.find(world,x+i,y,z,UP); }
    private Device block(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort port(int i) { return ItemLookup.find(world,x+i,y,z,UP); }
    private ItemStack take(int i,boolean simulate) { return port(i).outputsOnly().extract(1,s->true,simulate); }
    private ItemStack marked(ItemStack stack) { return stack.withMetadata(KEY,Codec.STRING,"Rowan"); }
    private boolean markedCorrectly(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && "Rowan".equals(stack.getFromMetadataOrNull(KEY,Codec.STRING));
    }

    void run(boolean resume) {
        if (!resume) {
            put(0,"Lattice_Energy_Cell");
            put(2,"Lattice_Dense_Energy_Cell");
            for (int i=4;i<=10;i+=2) {
                put(i,"Lattice_Charger");
                if (i!=4) test.place(x+i,y,z-1,"Lattice_Creative_Energy_Cell",UP);
            }
            for (int i=12;i<=16;i+=2) put(i,ChargeStations.ID);
            put(18,Batteries.HIGH_CAPACITY);
        }
        test.later(29,()->test.when(()->block(6)!=null && block(6).online() && port(18)!=null,100,()->{
            if (resume) {
                check(state(0,2) && state(2,3),"two half-full and three three-quarter banks remain lit after restart");
                recover();
            } else {
                check(Rechargeable.find(STAFF.withQuantity(2))==null && Rechargeable.find(DRILL.withQuantity(2))==null
                    && Rechargeable.find(new ItemStack("Lattice_Creative_Energy_Cell"))==null,"reject multiple items and creative power");
                levels(0,200_000,2);
                levels(2,1_600_000,3);
                chargeGear();
                service();
            }
        }));
    }

    private boolean state(int i,int banks) {
        return (banks==0 ? Blocks.DEFAULT_STATE : "Charge"+banks).equals(Blocks.state(world,x+i,y,z));
    }

    private void levels(int i,int cap,int remaining) {
        var input=power(i);
        var empty=SignalReadings.read(world,x+i,y,z,SignalReadings.Kind.AUTO);
        if (!check(state(i,0) && empty!=null && empty.level()==0 && empty.capacity()==cap
            && input.insert(cap,true)==cap && input.getAmount()==0,"dark empty cell and simulated charge "+cap)) return;
        stage(i,cap,1,remaining);
    }
    private void stage(int i,int cap,int stage,int remaining) {
        var input=power(i);
        long expected=(long)cap*stage/4;
        long request=expected-input.getAmount();
        long received=input.insert(request,false);
        var reading=SignalReadings.read(world,x+i,y,z,SignalReadings.Kind.AUTO);
        check(received==request && reading!=null && reading.kind()==SignalReadings.Kind.ENERGY
            && reading.amount()==expected && reading.percent()==stage*25 && reading.level()==1+14*stage/4,
            cap+" E cell at "+stage*25+"% has exact Signals reading "+(reading==null ? "absent" : reading.level()));
        test.when(()->state(i,stage),world.getTps(),()->{
            if (!check(state(i,stage) && power(i).getAmount()>=expected-64,cap+" E lights "+stage+" cylinders")) return;
            if (stage<4) stage(i,cap,stage+1,remaining);
            else {
                long cost=(long)cap*(4-remaining)/4;
                long paid=block(i).networkEnergy().extract(cost,false);
                test.when(()->state(i,remaining),world.getTps(),()->check(paid==cost && state(i,remaining),
                    cap+" E darkens after a network withdrawal"));
            }
        });
    }

    private void chargeGear() {
        var drill=Equipment.toggle(marked(DRILL));
        if (!check(port(4).insert(drill,true)==1 && block(4).bays().isEmpty() && port(4).insert(drill,false)==1
            && power(4).insert(850,false)==850,"850 E starts an alternate-mode Circuitry drill")) return;
        test.when(()->Equipment.energy(block(4).bays().getItemStack(SLOT))>0,world.getTps()*2,()->{
            long energy=Equipment.energy(block(4).bays().getItemStack(SLOT));
            check(energy==400 && ItemStack.isEmpty(take(4,true)),"first 400 E retained and blocked from output ("+energy+")");
        });
        var pack=Equipment.fuelled(new ItemStack(Equipment.PULSE.id()),1837);
        var near=Equipment.charged(marked(pack),99_357);
        if (check(port(6).insert(near,false)==1,"accept fuelled jetpack")) complete(6,Equipment.PULSE.id(),100_000);
        var charged=Equipment.charged(marked(DRILL),10_000);
        if (check(port(8).insert(charged,false)==1,"accept a finished drill")) complete(8,Equipment.DRILL.id(),10_000);
        var dense=ItemEnergy.with(marked(BANK),1_599_600,1_600_000);
        if (check(port(10).insert(dense,false)==1,"accept an Energy Cell as an item")) complete(10,BANK.getItemId(),1_600_000);
    }
    private void service() {
        var station=ChargeStations.at(world,x+12,y,z);
        if (!check(station!=null && port(12).insert(marked(STAFF),true)==1 && station.input().isEmpty()
            && port(12).insert(marked(STAFF),false)==1 && station.insert(3250,false)==3250,"start staff in a Circuitry Charge Station")) return;
        test.when(()->station.itemEnergy()>0,world.getTps(),()->check(station.itemEnergy()==3250 && station.itemCapacity()==8000
            && station.getAmount()==0 && ItemStack.isEmpty(take(12,true)),"station spends exactly 3250 E and holds the staff"));
        var radio=ItemEnergy.with(marked(RADIO),1_599_250,1_600_000);
        var nativeDrill=Equipment.charged(marked(DRILL),9488);
        if (check(port(14).insert(radio,false)==1 && power(14).insert(750,false)==750,"service a wireless terminal")) complete(14,RADIO.getItemId(),1_600_000);
        if (check(port(16).insert(nativeDrill,false)==1 && power(16).insert(512,false)==512,"service a native drill")) complete(16,Equipment.DRILL.id(),10000);
        var battery=Batteries.at(world,x+18,y,z);
        battery.setEnergy(22000);
        if (check(port(18).insert(marked(PORTABLE),false)==1 && ItemStack.isEmpty(take(18,true)),
            "battery socket retains a portable cell while charging")) complete(18,PORTABLE.getItemId(),20000);
    }
    private void recover() {
        var partial=block(4).bays().getItemStack(SLOT);
        var station=ChargeStations.at(world,x+12,y,z);
        if (check(markedCorrectly(partial) && Equipment.alternate(partial) && Equipment.energy(partial)==850
            && power(4).insert(4000,false)==4000,"recover partially charged drill, work mode and owner")) {
            LatticePressTests.speed(block(4),1);
            long previous=Equipment.energy(partial);
            test.when(()->Equipment.energy(block(4).bays().getItemStack(SLOT))>previous,world.getTps(),()->{
                long gain=Equipment.energy(block(4).bays().getItemStack(SLOT))-previous;
                check(gain==512,"Speed Card respects the drill intake limit of 512 E ("+gain+")");
            });
            refill(7000);
            complete(4,Equipment.DRILL.id(),10000);
        }
        if (check(station.itemEnergy()==3250 && markedCorrectly(station.input().getItemStack(SLOT))
            && station.insert(4750,false)==4750,"recover staff and supply only the missing 4750 E")) complete(12,STAFF.getItemId(),8000);
    }
    private void refill(int budget) {
        test.when(()->power(4).getAmount()<512,world.getTps()*3,()->{
            int add=(int)power(4).insert(budget,false);
            if (check(add>0,"refill the 4000 E socket by "+add+" E") && add<budget) refill(budget-add);
        });
    }
    private void complete(int i,String id,long cap) {
        test.when(()->!ItemStack.isEmpty(take(i,true)),world.getTps()*7,()->{
            var result=take(i,false);
            var kind=Equipment.of(result);
            check(markedCorrectly(result) && id.equals(kind==null ? result.getItemId() : kind.id())
                && ItemEnergy.get(result)==cap && ItemStack.isEmpty(take(i,true))
                && (i!=4 || Equipment.alternate(result)) && (i!=6 || Equipment.fuel(result)==1837)
                && (i!=18 || power(i).getAmount()==2000),
                "retrieve "+id+" once at "+cap+" E, socket "+i+", observed "+ItemEnergy.get(result));
        });
    }
}
