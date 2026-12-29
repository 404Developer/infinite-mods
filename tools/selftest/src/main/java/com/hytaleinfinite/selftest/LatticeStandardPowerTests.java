package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Each isolated inlet is one E below its price. One more must run exactly
 * one step, even for a four-block processor on one channel. */
record LatticeStandardPowerTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String label) { test.expect(ok,"Lattice node cost • "+label); }
    private static final String[] TYPES={"Import_Bus","Export_Bus","Storage_Bus","Formation_Plane","Annihilation_Plane",
        "Fluid_Import_Bus","Fluid_Export_Bus","Interface","Pattern_Provider","Level_Emitter","Energy_Emitter",
        "IO_Port","Spatial_IO_Port","Crafting_Storage_1K","Crafting_Storage_4K"};
    private int left(int n) { return x+4*(n%6); }
    private int row(int n) { return z+3*(n/6); }
    private Device node(int n) { return Device.at(world,left(n)+1,y,row(n)); }
    private Device active(int n) { return n<15 ? node(n) : node(n).part(UP); }
    private String type(int n) { return TYPES[n%15]; }
    private void place(int n,int i,int k,String kind) { test.place(left(n)+i,y,row(n)+k,"Lattice_"+kind,UP); }
    private void power(int n,long amount) { node(n).networkEnergy().insert(amount,false); }
    private boolean good(int n,int price) {
        var d=active(n);
        return !d.online() && d.kind().equals(type(n)) && d.networkEnergy().getAmount()==price-1;
    }
    void run(boolean resume) {
        if (!resume) {
            for (int n=0;n<26;n++) {
                place(n,0,0,"Energy_Acceptor");
                place(n,1,0,n<15 ? type(n) : "Glass_Cable");
            }
            place(14,2,0,"Crafting_Unit");
            place(14,1,1,"Crafting_Monitor");
            place(14,2,1,"Crafting_Accelerator");
            test.later(15,()->{
                for (int n=15;n<26;n++) {
                    var host=node(n);
                    host.bays().setItemStackForSlot((short)UP.ordinal(),new ItemStack("Lattice_"+type(n)),false);
                    host.changed();
                }
            });
        }

        test.later(34,()->{
            for (int n=0;n<26;n++) power(n,n==14 ? 15 : 3);
        });
        test.later(57,()->{
            for (int n=0;n<26;n++) {
                int price=n==14 ? 16 : 4;
                check(good(n,price),"one E short "+type(n)+" "+node(n).networkStatus());
                power(n,1);
            }
            test.when(()->node(0).online(),15,()->{
                for (int n=0;n<26;n++) {
                    var d=active(n);
                    check(d.online() && node(n).networkEnergy().getAmount()==0 && d.channels()==(type(n).endsWith("Emitter") ? 0 : 1),
                        (n==14 ? "16" : "4")+" E for one step "+type(n)+" "+d.networkStatus());
                }
            });
        });
        test.later(90,()->{
            boolean empty=true;
            for (int n=0;n<26;n++) if (active(n).online()) empty=false;
            check(empty,resume ? "restored correct idle prices" : "powered exactly one step");
        });
    }
}
