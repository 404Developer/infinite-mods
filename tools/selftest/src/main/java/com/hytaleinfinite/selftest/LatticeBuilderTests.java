package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import com.hytaleinfinite.lattice.Device;
import java.util.UUID;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Debit a temporary builder's real hotbar. The machine works after they leave. */
record LatticeBuilderTests(SelfTest test,World world,int x,int y,int z) {
    private static final UUID ID=new UUID(0x4c415454494345L,0x42L);
    private boolean check(boolean ok,String name) { return test.expect(ok,"Lattice builder • "+name); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    void run(boolean resume) {
        if (!resume) {
            test.place(x,y-1,z,"Rock_Stone",UP);
            var plane=new ItemStack("Lattice_Formation_Plane");
            if (!check(MachineActor.consult(world,ID,"Lattice installer",player->
                    PretendPlayer.place(player,plane,new Vector3i(x,y,z),RotationTuple.NONE)),"native placement")) return;
            if (!check(at(0)!=null && ID.equals(at(0).builder()) && ID.equals(at(0).clone().builder()),
                "owner survives cloning before first grid step")) return;
            var saved=LatticeNodeTests.roundTrip(at(0));
            var reloaded=LatticeNodeTests.roundTrip(saved);
            check(saved.network()==null && reloaded.network()==null && ID.equals(saved.builder()) && ID.equals(reloaded.builder()),
                "owner survives two save cycles without joining a grid");
            at(0).configure(UP,null,0,0);
            test.place(x+1,y,z,"Lattice_Interface",UP);
            test.place(x+2,y,z,"Lattice_Creative_Energy_Cell",UP);
        }
        test.later(17,()->test.when(()->at(1)!=null && at(1).online(),70,()->{
            if (!check(at(0)!=null && ID.equals(at(0).builder()) && at(1).builder()==null && at(1).online(),
                resume ? "restored owner beside unbound automation" : "unbound neighbor")) return;
            if (resume) {
                test.place(x,y+1,z,"air",UP);
                test.place(x,y,z,"air",UP);
                test.place(x,y,z,"Lattice_Formation_Plane",UP);
                check(at(0)!=null && at(0).builder()==null,"replacement receives no builder");
                return;
            }
            var pipe=at(1).port(UP);
            var block=new ItemStack("Rock_Stone");
            var seen=new java.util.ArrayList<UUID>();
            try (var rules=MachinePermissions.register(c->{
                if (c.world()!=world || c.x()!=x || c.y()!=y+1 || c.z()!=z) return MachinePermissions.Decision.PASS;
                seen.add(c.builder());
                return MachinePermissions.Decision.DENY;
            })) {
                check(pipe.insert(block,true)==0 && pipe.insert(block,false)==0 && seen.size()>=2
                    && seen.stream().allMatch(ID::equals) && Blocks.type(world,x,y+1,z)==BlockType.EMPTY,
                    "preview and commit both report the builder and honor denial "+seen);
            }
            check(pipe.insert(block,false)==1 && Blocks.type(world,x,y+1,z).getId().equals("Rock_Stone"),
                "permitted retry places exactly one block");
        }));
    }
}
