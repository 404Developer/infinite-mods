package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.BlockFrame;
import static com.hytaleinfinite.api.world.Direction.*;

/** The pack cable and the machine keep their block entities across a turn.
 * A newly exposed socket must be discovered even if the wire had no target. */
record LatticeCableTurnTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String detail) { test.expect(ok,"Lattice cable turn • "+detail); }
    private boolean joined(int dx,boolean open) {
        return Blocks.state(world,x+dx,y-1,z).endsWith(open ? "_DU" : "_D")
            && (EnergyLookup.find(world,x+dx,y,z,DOWN)!=null)==open;
    }
    private void face(int dx,boolean open) {
        var frame=open ? new BlockFrame(SOUTH,UP)
            : dx==4 ? new BlockFrame(SOUTH,EAST) : new BlockFrame(DOWN,EAST);
        Blocks.reorient(world,x+dx,y,z,frame.rotation());
    }
    void run(boolean resume) {
        String[] kinds={"Inscriber","Charger","Growth_Accelerator"};
        for (int i=0;i<kinds.length;i++) {
            int dx=i*2;
            String kind=kinds[i];
            if (resume) {
                test.later(30,()->check(joined(dx,false),kind+" saved closed face keeps the Circuitry arm withdrawn"));
                continue;
            }
            test.place(x+dx,y-2,z,"Circuitry_Battery",UP);
            test.place(x+dx,y-1,z,"Circuitry_Cable",UP);
            test.place(x+dx,y,z,"Lattice_"+kind,UP);
            face(dx,false);
            test.later(20,()->{
                var battery=EnergyLookup.find(world,x+dx,y-2,z,null);
                check(battery!=null && battery.insert(1000,false)==1000
                    && BlockSides.setEnergy(world,x+dx,y-2,z,UP,SideMode.EXPORT),kind+" battery feeds the cable");
            });
            test.later(45,()->{
                check(joined(dx,false),kind+" initially rejects the cable");
                face(dx,true);
                var cached=EnergyLookup.find(world,x+dx,y,z,DOWN);
                test.later(45,()->{
                    check(joined(dx,true) && cached!=null && cached.getAmount()>0,kind+" joins and receives power after rotation");
                    face(dx,false);
                    check(cached!=null && !cached.canInsert() && cached.insert(3,true)==0,kind+" immediately closes a cached input");
                    test.later(25,()->check(joined(dx,false),kind+" retracts the Circuitry arm again"));
                });
            });
        }
    }
}
