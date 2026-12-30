package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.stowage.Pack;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.selftest.TrailTests.*;

/** Independent selected service slots, direct inventory exchange and a pulsed pump fed from above. */
final class TrailService {
    private static final int DX=15;
    private static final String SHELL="Stowage_Gold_Pack", DRILL="Circuitry_Electric_Drill";
    private final TrailTests t;
    private final PretendPlayer a;
    private MachinePermissions.Registration closed;
    private FluidPort reservoir;
    private int pulses=-1, observed;
    TrailService(TrailTests trail) { t=trail; a=t.player; }
    private void test(boolean ok,String msg) { t.test(ok,"Service / "+msg); }
    private FluidPort tank(int height) { return FluidLookup.find(t.world,X+DX,Y+height,Z,height==0?UP:DOWN); }
    private void prepare() {
        t.clear();
        t.base(DX,0,1,5);
        t.stand(DX,3);
        var shell=new ItemStack(SHELL);
        var bag=Pack.read(shell);
        for (var part:new String[]{"Reservoir","Energy_Cell","Pump"})
            test(bag.fit(new ItemStack("Stowage_"+part)),"Install "+part);
        bag.items().setItemStackForSlot((short)0,new ItemStack(LiquidMeasure.WATER),false);
        bag.items().setItemStackForSlot((short)2,new ItemStack(LiquidMeasure.WATER),false);
        bag.protect(3);
        t.put(1,new ItemStack(LiquidMeasure.WATER));
        t.pockets.setItemStackForSlot((short)0,new ItemStack(LiquidMeasure.BUCKET),false);
        if (t.family) {
            t.put(2,new ItemStack(DRILL));
            bag.items().setItemStackForSlot((short)4,new ItemStack(DRILL),false);
        }
        var charged=Rechargeable.find(bag.write(shell)).add(1024);
        t.put(0,Rechargeable.find(charged).add(1024));
        t.open();
    }
    private void portCheck() {
        var home=tank(0);
        var cell=EnergyLookup.find(t.world,X+DX,Y,Z,UP);
        test(home!=null && home.amount()==2750 && "Water".equals(home.fluid()) && !home.canExtract()
            && tank(1).amount()==0,"Two buckets plus three 250 mB pulses");
        test(cell!=null && cell.getAmount()==(t.family?0:2048),"Cell remainder "+(cell==null?-1:cell.getAmount()));
    }
    void play(int step) {
        if (step>=178 && step<=295) {
            int n=reservoir.amount();
            if (pulses<0) { pulses=n; test(n==2000,"Both services paid before pumping"); }
            if (n!=pulses) {
                test(n-pulses==250 && tank(1).amount()+n==2750,"One measured pump step");
                pulses=n;
                observed++;
            }
        }
        switch (step) {
            case 0 -> prepare();
            case 4 -> a.click("Rig");
            case 8 -> a.click("Belt",1,false);
            case 12 -> {
                test(LiquidMeasure.BUCKET.equals(t.get(1).getItemId()),"Deposit straight from the hotbar / "+a.text("Notice"));
                a.click("Pockets",0,false);
            }
            case 16 -> {
                test(LiquidMeasure.WATER.equals(t.pockets.getItemStack((short)0).getItemId()),"Return a full bucket in place");
                a.click("Pockets",0,false);
            }
            case 20 -> a.click("RigSockets",2,false);
            case 24 -> a.click("RigConfig");
            case 28 -> a.click("RigOption1");
            case 32 -> {
                test(a.text("RigOption1Text").equals("Pull in"),"Pump into the top face");
                a.click("RigConfig");
            }
            case 36 -> a.click("RigSockets",1,false);
            case 38 -> {
                if (!t.family) return;
                // The first charge display can arrive after the socket was selected.
                // Mark the drill too, so the stale click is tested even if a natural pulse ran first.
                t.put(2,t.get(2).withMetadata("TrailSerial",Codec.STRING,"Service"));
                Equipment.updateMeters(t.bar);
                a.click("Belt",2,false);
            }
            case 40 -> {
                if (!t.family) return;
                var current=t.get(2);
                test(a.text("Notice").contains("inventory changed") && Rechargeable.find(current).stored()==0
                    && Rechargeable.find(t.get(0)).stored()==2048,"Stale drill selection spends no energy");
                Equipment.updateMeters(t.bar);
                test(t.get(2)==current,"Repeated charge readout leaves the selection intact");
                a.click("Belt",2,false);
            }
            case 44 -> {
                if (t.family) {
                    var drill=Rechargeable.find(t.get(2));
                    var pack=Rechargeable.find(t.get(0));
                    test(drill!=null && pack!=null && drill.stored()==512 && pack.stored()==1536
                            && "Service".equals(t.get(2).getFromMetadataOrNull("TrailSerial",Codec.STRING)),
                        "Service a real drill directly at its intake rate / drill " + (drill==null ? "missing" : drill.stored())
                            + " / pack " + (pack==null ? "missing" : pack.stored()) + " / " + a.text("Notice"));
                } else test(Rechargeable.find(t.get(0)).stored()==2048,"Idle cell holds its full charge");
                a.click("Cargo",4,true);
            }
            case 48 -> {
                test(a.text("RigUnitAutoText").contains("slot 5"),"Independent service slot for power");
                a.click("RigUnitAuto");
            }
            case 52 -> a.dismiss();
            case 92 -> {
                test(!t.family || Rechargeable.find(t.get(0)).stored()==0
                    && Rechargeable.find(Pack.read(t.get(0)).items().getItemStack((short)4)).stored()==1536,
                    "Three automatic drill services");
                t.open();
            }
            case 96 -> a.click("Rig");
            case 100 -> a.click("Cargo",3,true);
            case 104 -> {
                test(a.text("RigUnitAutoText").contains("slot 1") && a.text("Notice").contains("Unprotect"),
                    "Protected cargo is unavailable");
                a.click("Cargo",2,true);
            }
            case 108 -> {
                test(a.text("RigUnitAutoText").contains("slot 3"),"Independent service slot for liquid");
                a.click("RigUnitFlow");
            }
            case 112 -> a.click("RigUnitAuto");
            case 116 -> a.dismiss();
            case 130 -> {
                var bag=Pack.read(t.get(0));
                test(LiquidMeasure.WATER.equals(bag.items().getItemStack((short)0).getItemId())
                    && LiquidMeasure.BUCKET.equals(bag.items().getItemStack((short)2).getItemId()),"Only selected bucket serviced");
                t.place(DX,0);
            }
            case 136 -> {
                reservoir=tank(0);
                test(Blocks.place(t.world,X+DX,Y+1,Z,"Stowage_Field_Cistern",UP),"Place supply cistern");
            }
            case 140 -> {
                test(tank(1).insert("Water",750,false)==750,"Supply three pump steps");
                closed=MachinePermissions.register(c->c.world()==t.world && c.x()==X+DX && c.z()==Z && c.y()==Y+1
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            }
            case 179 -> {
                closed.close();
                test(tank(1).amount()==750 && reservoir.amount()==2000,"Blocked neighbour spends nothing");
            }
            case 298 -> {
                test(observed==3,"Count exact pump pulses "+observed);
                portCheck();
                t.open(DX,0);
            }
            case 302 -> a.click("Lift");
            case 308 -> {
                var saved=t.pockets.getItemStack((short)1);
                test(vested(saved) && reservoir.amount()==0 && tank(0)==null,"Lift retires the old port and keeps selected cargo");
                test(t.pockets.removeItemStackFromSlot((short)1).succeeded(),"Take paid shell");
                t.put(0,saved);
                t.place(DX,0);
            }
            case 317 -> {
                test(reservoir.amount()==0,"No stale reservoir after replacement");
                portCheck();
                t.clear();
            }
        }
    }
    private boolean vested(ItemStack shell) {
        var bag=Pack.read(shell);
        return bag!=null && LiquidMeasure.BUCKET.equals(bag.items().getItemStack((short)2).getItemId())
            && (!t.family || Rechargeable.find(bag.items().getItemStack((short)4)).stored()==1536);
    }
    void verify() { portCheck(); }
}
