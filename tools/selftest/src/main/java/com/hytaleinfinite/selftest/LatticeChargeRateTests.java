package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Start each charge in the same machine step, then sample the first paid transfer. */
record LatticeChargeRateTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private record Trial(String id,int batteries,int speed,int perTick) {}
    private static final Trial[] CASES={
        new Trial("Energy_Cell",0,0,800),new Trial("Dense_Energy_Cell",0,0,1600),
        new Trial("Portable_Item_Cell_4K",0,0,80),new Trial("Portable_Fluid_Cell_1K",2,0,240),
        new Trial("Wireless_Terminal",0,0,800),new Trial("Wireless_Crafting_Terminal",1,0,1600),
        new Trial("Charged_Staff",0,0,32),new Trial("Entropy_Manipulator",0,0,800),
        new Trial("Matter_Cannon",0,0,800),new Trial("Matter_Cannon",2,0,2400),
        new Trial("Colour_Applicator",0,0,80),new Trial("Colour_Applicator",1,0,160),
        new Trial("Charged_Staff",0,1,96),new Trial("Wireless_Terminal",2,1,7200),
        new Trial("Colour_Applicator",2,0,240)
    };

    private int left(int i) { return x+2*(i%5); }
    private int row(int i) { return z+3*(i/5); }
    private Device charger(int i) { return Device.at(world,left(i),y,row(i)); }
    private Device bench() { return Device.at(world,x+10,y,z); }
    private ItemStack current(int i) { return charger(i).bays().getItemStack(SLOT); }
    private void check(boolean ok,String msg) { test.expect(ok,"Lattice charge rate • "+msg); }
    private boolean online() {
        for (int i=0;i<CASES.length;i++) if (charger(i)==null || !charger(i).online()) return false;
        return bench()!=null;
    }

    private void verifyCapacity(Trial t,ItemStack item) {
        long base=switch (t.id) {
            case "Colour_Applicator" -> Long.getLong("lattice.testApplicatorBase",20_000);
            case "Portable_Item_Cell_4K", "Portable_Fluid_Cell_1K" -> 20_000;
            case "Matter_Cannon" -> 200_000;
            case "Wireless_Terminal", "Wireless_Crafting_Terminal" -> 1_600_000;
            default -> 0;
        };
        if (base==0) return;
        long perCard=t.id.startsWith("Wireless_") ? base : 8*base;
        long expected=base+t.batteries*perCard;
        var power=Rechargeable.find(item);
        check(power!=null && power.stored()==0 && power.capacity()==expected && power.accepts(Long.MAX_VALUE)==expected,
            t.id+" with "+t.batteries+" cards capacity "+expected+" E, got "+(power==null ? -1 : power.capacity()));

        if (t.id.equals("Colour_Applicator") && t.batteries>0) {
            long reduced=expected-perCard;
            var card=new ItemStack("Lattice_Energy_Card");
            var tray=bench();
            var full=ItemEnergy.with(item,reduced+1,expected);
            tray.bays().setItemStackForSlot(SLOT,full,false);
            check(CellWorkbench.remove(tray,card,true).equals("Discharge the extra energy first") && tray.card().isEmpty()
                && full.equals(tray.bays().getItemStack(SLOT)),"protect the extra unit above "+reduced+" E");
            tray.card().clear();
            tray.bays().setItemStackForSlot(SLOT,ItemEnergy.with(item,reduced,expected),false);
            var result=CellWorkbench.remove(tray,card,true);
            var after=Rechargeable.find(tray.bays().getItemStack(SLOT));
            check("Card returned to tray".equals(result) && card.equals(tray.card().getItemStack(SLOT))
                && after!=null && after.capacity()==reduced && after.stored()==reduced,"return one card exactly at "+reduced+" E");
            tray.card().clear();
        }
    }

    void run(Runnable done) {
        test.place(x+10,y,z,"Lattice_Cell_Workbench",UP);
        for (int i=0;i<CASES.length;i++) {
            test.place(left(i),y,row(i),"Lattice_Charger",UP);
            test.place(left(i),y,row(i)-1,"Lattice_Creative_Energy_Cell",UP);
        }
        test.when(this::online,160,()->{
            if (!test.expect(online(),"Lattice charge rate • all "+CASES.length+" lanes live")) {done.run();return;}
            for (int i=0;i<CASES.length;i++) {
                var t=CASES[i];
                var tray=bench();
                tray.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_"+t.id).withMetadata("Trial",Codec.INTEGER,i),false);
                for (int j=0;j<t.batteries;j++) {
                    tray.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Energy_Card"),false);
                    check(CellWorkbench.apply(tray).equals("Upgrade installed"),"add battery "+(j+1)+" to "+t.id);
                }
                var item=tray.bays().getItemStack(SLOT);
                verifyCapacity(t,item);
                tray.bays().clear();
                var station=charger(i);
                for (short j=0;j<t.speed;j++) station.card().setItemStackForSlot(j,new ItemStack("Lattice_Speed_Card"),false);
                station.changed();
                check(station.port(UP).insert(item,false)==1 && ItemEnergy.get(current(i))==0,"empty "+t.id+" enters charger "+i);
            }
            test.when(()->ItemEnergy.get(current(6))>0,4*world.getTps(),()->{
                for (int i=0;i<CASES.length;i++) {
                    var t=CASES[i];
                    long expected=t.perTick*10L;
                    var item=current(i);
                    check(!ItemStack.isEmpty(item) && Integer.valueOf(i).equals(item.getFromMetadataOrNull("Trial",Codec.INTEGER))
                        && ItemEnergy.get(item)==expected && charger(i).result().isEmpty(),
                        t.id+" lane "+i+" expected "+expected+" got "+ItemEnergy.get(item));
                }
                done.run();
            });
        });
    }
}
