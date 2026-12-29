package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeTunnelLightsTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String label) { test.expect(ok,"Lattice tunnel • "+label); }
    private void put(int i,int row,String name) {
        test.place(x+i,y,z+row*2,name.equals("air") ? name : "Lattice_"+name,UP);
    }
    private Device at(int i,int row) { return Device.at(world,x+i,y,z+row*2); }
    private String state(int i,int row) { return Blocks.state(world,x+i,y,z+row*2); }
    private long energy(int row) { return EnergyLookup.find(world,x,y,z+row*2,null).getAmount(); }
    private void charge(int row,int amount) { EnergyLookup.find(world,x,y,z+row*2,null).insert(amount,false); }
    private static final String[] TYPES={"Item","Fluid","Power","Network","Signal","Light"};
    private int bill(int row) { return row<4 ? 8 : 2; }
    private boolean pair() {
        return "Send_Item_Tunnel".equals(state(1,8)) && "Receive_Item_Tunnel".equals(state(2,8));
    }
    private void route(boolean resume) {
        if (resume) {
            test.later(24,()->{
                check(pair(),"linked indicators survive restart");
                put(0,8,"air");
            });
            test.later(50,()->check(Blocks.DEFAULT_STATE.equals(state(1,8)) && Blocks.DEFAULT_STATE.equals(state(2,8)),
                "outage stops both animations"));
            return;
        }
        put(0,8,"Creative_Energy_Cell");
        put(1,8,"Item_Tunnel");
        put(2,8,"Item_Tunnel");
        test.later(12,()->{
            at(1,8).configure(UP,null,387,0);
            at(2,8).configure(UP,null,388,1);
        });
        test.later(26,()->{
            check(Blocks.DEFAULT_STATE.equals(state(1,8)) && Blocks.DEFAULT_STATE.equals(state(2,8)) && at(1,8).online(),
                "mismatched frequencies stay dark");
            at(2,8).configure(UP,null,387,1);
        });
        test.later(39,()->{
            check(pair(),"paired directional indicators "+state(1,8)+" "+state(2,8));
            at(2,8).configure(UP,null,387,0);
        });
        test.later(55,()->{
            check("Clash_Item_Tunnel".equals(state(1,8)) && Blocks.DEFAULT_STATE.equals(state(2,8)),
                "only the displaced sender shows a clash");
            at(2,8).configure(UP,null,387,1);
        });
        test.later(76,()->check(pair(),"repair resumes both rings"));
    }
    void run(boolean resume) {
        route(resume);
        if (resume) {
            test.later(31,()->{
                check(at(1,0).medium().equals("Signal_Tunnel") && at(1,4).medium().equals("Item_Tunnel"),
                    "restored six rates after swapping two roles");
                for (int row=0;row<6;row++) charge(row,row==0 ? 2 : row==4 ? 8 : bill(row));
            });
            test.later(56,()->{
                for (int row=0;row<6;row++)
                    check(energy(row)==0 && !at(1,row).online(),"power paid just once on "+at(1,row).medium()+" ("+energy(row)+")");
            });
            return;
        }
        for (int row=0;row<6;row++) {
            put(0,row,"Energy_Acceptor");
            put(1,row,TYPES[row]+"_Tunnel");
        }
        put(0,6,"Energy_Acceptor");
        for (int i=1;i<=9;i++) put(i,6,"Item_Tunnel");
        test.later(22,()->{
            for (int row=0;row<6;row++) charge(row,bill(row)-1);
            charge(6,71);
        });
        test.later(42,()->{
            check(energy(6)==71 && !at(1,6).online() && at(1,6).channels()==9,"nine endpoints waiting, one short "+energy(6)+" "+at(1,6).channels());
            charge(6,1);
            for (int row=0;row<6;row++) {
                check(!at(1,row).online() && energy(row)==bill(row)-1,"preserved short "+TYPES[row]+" bill "+energy(row));
                charge(row,1);
            }
            test.when(()->at(1,0).online(),20,()->{
                for (int row=0;row<6;row++)
                    check(at(1,row).online() && energy(row)==0,"one step on "+TYPES[row]+" for "+bill(row)+" E");
                check(energy(6)==0 && !at(1,6).online(),"standby charged with no traffic");
            });
        });
        test.later(66,()->{
            check(at(1,0).tune(new ItemStack("Lattice_Level_Emitter")) && at(1,4).tune(new ItemStack("Lattice_Interface")),
                "retune both ways without replacing the endpoint");
            charge(0,2);
            charge(4,7);
        });
        test.later(86,()->{
            check(energy(0)==0 && energy(4)==7,"new rates on next step");
            charge(4,1);
        });
        test.later(103,()->check(energy(4)==0,"retuned socket settled"));
    }
}
