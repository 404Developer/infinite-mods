package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeDisplayPowerTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String label) { test.expect(ok,"Lattice screens • "+label); }
    private static final String[] SCREENS={"Terminal","Pattern_Terminal","Pattern_Access_Terminal","Crafting_Terminal",
        "Conversion_Monitor","Storage_Monitor","Dark_Panel","Illuminated_Panel","Bright_Panel"};
    private int left(int n) { return x+4*(n%5); }
    private int row(int n) { return z+3*(n/5); }
    private String screen(int n) { return SCREENS[n%9]; }
    private boolean panel(int n) { return n%9>=5; }
    private int price(int n) { return panel(n) ? 1 : 2; }
    private Device device(int n) {
        var host=Device.at(world,left(n)+1,y,row(n));
        return n<9 ? host : host.part(UP);
    }
    private EnergyStorage power(int n) { return EnergyLookup.find(world,left(n),y,row(n),null); }

    private void runStep(int n) {
        var screen=device(n);
        var source=power(n);
        int bill=price(n);
        String label=(n<9 ? "full " : "fitted ")+screen(n);
        check(screen!=null && screen.kind().equals(screen(n)) && !screen.online() && source.getAmount()==bill-1,
            label+" declines a short bill "+source.getAmount());
        source.insert(1,false);
        test.when(screen::online,18,()->{
            check(screen.online() && source.getAmount()==0 && screen.channels()==(panel(n) ? 0 : 1),
                label+" first payment "+bill+" E, channels "+screen.channels());
            if (panel(n)) {
                long started=world.getTick();
                test.when(()->!screen.online(),world.getTps()+4,()->{
                    long ticks=world.getTick()-started;
                    check(!screen.online() && source.getAmount()==0 && Math.abs(ticks*5-4*world.getTps())<=5,
                        label+" exactly four powered steps on one E ("+ticks+" ticks)");
                });
            }
        });
    }
    void run(boolean resume) {
        if (!resume) {
            for (int i=0;i<18;i++) {
                test.place(left(i),y,row(i),"Lattice_Energy_Acceptor",UP);
                test.place(left(i)+1,y,row(i),"Lattice_"+(i<9 ? screen(i) : "Smart_Cable"),UP);
            }
            test.later(12,()->{
                for (int i=9;i<18;i++) {
                    var host=Device.at(world,left(i)+1,y,row(i));
                    host.bays().setItemStackForSlot((short)UP.ordinal(),new ItemStack("Lattice_"+screen(i)),false);
                    host.changed();
                }
            });
        }
        test.later(30,()->{
            for (int i=0;i<18;i++) power(i).insert(price(i)-1,false);
        });
        test.later(48,()->{
            for (int i=0;i<18;i++) runStep(i);
        });
        test.later(96,()->{
            boolean cleared=true;
            for (int i=0;i<18;i++) if (device(i).online() || power(i).getAmount()!=0) cleared=false;
            check(cleared,resume ? "full and fitted displays recovered" : "every display returned to idle");
        });
    }
}
