package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import org.joml.Vector3i;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** The displayed state must follow the actual routing decision through repairs. */
record LatticeControllerTests(SelfTest test,World world,int x,int y,int z) {
    private Device head() { return Device.at(world,x,y,z); }
    private String state(int i) { return Blocks.state(world,x,y,z+i); }
    private void check(boolean ok,String label) {
        test.expect(ok,"Lattice controller • "+label+" "+state(0)+" "+head().networkStatus());
    }
    private void set(int i,String type) { test.place(x,y,z+i,type,UP); }
    private void controller(int i) { set(i,"Lattice_Controller"); }
    private boolean row(int n,String state) {
        for(int i=0;i<n;i++) if (!state.equals(state(i))) return false;
        return true;
    }
    private boolean conflict(int n) {
        return !head().online() && head().networkStatus().contains("Conflicting") && row(n,"Conflict");
    }
    void run(boolean resume) {
        if (resume) {
            test.later(45,()->{
                check(conflict(8),"restored conflict");
                check(EnergyLookup.find(world,x,y,z+7,null).getAmount()==15111,"old reserve survives restart");
                set(7,"air");
                test.later(22,this::restore);
            });
            return;
        }
        controller(0);
        test.later(20,()->{
            check(!head().online() && row(1,Blocks.DEFAULT_STATE),"unpowered diagram");
            var socket=EnergyLookup.find(world,x,y,z,null);
            check(socket.getCapacity()==8000 && socket.insert(99999,true)==8025 && socket.getAmount()==0,
                "preview the controller and its 25 E node");
            check(socket.insert(12,false)==12,"one paid step");
            test.when(()->head().online(),30,()->{
                check(head().online() && socket.getAmount()==0 && row(1,"Running"),"three per tick for four ticks");
                test.when(()->!head().online(),30,this::cascade);
            });
        });
    }
    private void cascade() {
        check(!head().online() && row(1,Blocks.DEFAULT_STATE),"power failure blanks the rails");
        set(-1,"Lattice_Energy_Acceptor");
        test.later(18,()->{
            var socket=EnergyLookup.find(world,x,y,z,null);
            var peer=EnergyLookup.find(world,x,y,z-1,null);
            var power=head().networkEnergy();
            check(socket.insert(20000,true)==16050 && power.getAmount()==0 && socket.insert(16011,false)==16011
                && socket.getAmount()==8000 && peer.getAmount()==8000 && power.getAmount()==16011,
                "overflow reaches a second buffer and then the shared bank");
            check(power.extract(16011,false)==16011,"recover the exact trial deposit");
            set(-1,"air");
            set(-1,"Lattice_Creative_Energy_Cell");
            test.later(20,this::online);
        });
    }
    private void online() {
        var original=head();
        check(original.online() && row(1,"Running"),"powered trace");
        set(1,"Lattice_Glass_Cable");
        controller(2);
        test.later(22,()->{
            check(head()==original && conflict(1) && "Conflict".equals(state(2)),"two separated groups");
            set(1,"air");
            controller(1);
            for (int i=3;i<7;i++) controller(i);
            test.later(22,()->{
                check(head()==original && original.online() && row(7,"Running"),"all seven connected");
                var charged=ItemEnergy.with(new ItemStack("Lattice_Controller"),15111,16000);
                var event=new PlaceBlockEvent(world.getChunkStore(),charged,new Vector3i(x,y,z+7),RotationTuple.NONE);
                BlockDrops.placing(world,event,null,true);
                controller(7);
                test.later(22,()->{
                    check(head()==original && conflict(8),"show conflict");
                    check(EnergyLookup.find(world,x,y,z+7,null).getAmount()==15111,"older carried charge survives placement");
                });
            });
        });
    }
    private void restore() {
        check(head().online() && row(7,"Running"),"recover by removing the eighth block");
        test.place(x,y+1,z+3,"Lattice_Controller",UP);
        test.place(x,y-1,z+3,"Lattice_Controller",UP);
        test.later(22,()->{
            check(conflict(7) && "Conflict".equals(Blocks.state(world,x,y+1,z+3))
                && "Conflict".equals(Blocks.state(world,x,y-1,z+3)),"two axes cross at one centre");
            test.place(x,y+1,z+3,"air",UP);
            test.later(22,()->check(head().online() && row(7,"Running")
                && "Running".equals(Blocks.state(world,x,y-1,z+3)),"a single branch is legal"));
        });
    }
}
