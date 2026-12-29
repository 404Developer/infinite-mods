package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.PrismGrowth;
import java.util.List;
import java.util.Random;
import static com.hytaleinfinite.api.world.Direction.*;

/** Native purple crystals grow to a harvest that can be selected in a
 * Formation Plane and mounted against a different supported face. */
record LatticeAmethystTests(SelfTest test,World world,int x,int y,int z) {
    private static final String ROCK="Rock_Crystal_Purple_Block", CLUSTER="Lattice_Amethyst_Cluster",
        PURPLE="Ingredient_Crystal_Purple";
    private static final List<String> STAGES=List.of("Rock_Crystal_Purple_Small","Rock_Crystal_Purple_Medium",
        "Rock_Crystal_Purple_Large",CLUSTER);
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice Amethyst • "+what); }
    private Device at(int i,int k) { return Device.at(world,x+i,y,z+k); }
    private void put(int i,int k,String name) { test.place(x+i,y,z+k,"Lattice_"+name,UP); }
    private BlockType block(int i) { return Blocks.type(world,x+i,y,z); }
    private int stored() {
        var output=ItemLookup.find(world,x+5,y,z+4,UP).extract(40,s->s.getItemId().equals(PURPLE),true);
        return ItemStack.isEmpty(output) ? 0 : output.getQuantity();
    }
    private boolean step(Direction dir) {
        return PrismGrowth.sample(world,x,y,z,new Random(1) {
            @Override public int nextInt(int bound) { return bound==6 ? dir.ordinal() : 0; }
        });
    }

    void run(boolean resume) {
        if (resume) {
            test.later(40,()->{
                check(block(0).getId().equals(ROCK) && stored()==5 && block(5)==BlockType.EMPTY,
                    "saved purple harvest");
                for (var dir:List.of(DOWN,UP,WEST,NORTH))
                    check(Blocks.type(world,x+dir.dx,y+dir.dy,z+dir.dz).getId().equals(CLUSTER)
                        && UP.toWorld(Blocks.rotation(world,x+dir.dx,y+dir.dy,z+dir.dz))==dir,
                        "restored mounted growth on "+dir);
            });
            return;
        }
        test.place(x,y,z,ROCK,UP);
        var guard=MachinePermissions.register(contact->contact.world()==world && contact.x()==x+1
            && contact.y()==y && contact.z()==z && contact.action().equals("LatticeGrowth")
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        try {
            check(!step(EAST) && block(1)==BlockType.EMPTY,"protected face remains clear");
        } finally { guard.close(); }
        for (var dir:ALL) {
            int a=x+dir.dx,b=y+dir.dy,c=z+dir.dz;
            for (var stage:STAGES) {
                boolean grew=step(dir);
                var result=Blocks.type(world,a,b,c);
                check(grew && result.getId().equals(stage) && UP.toWorld(Blocks.rotation(world,a,b,c))==dir,
                    "grow "+stage+" on "+dir+" got "+result.getId());
            }
            check(!step(dir) && BlockBreaking.drops(Blocks.type(world,a,b,c),CLUSTER)
                .equals(List.of(new ItemStack(PURPLE,4))),"four purple crystals on "+dir);
        }
        test.later(13,this::build);
    }

    private void build() {
        for (var dir:ALL) {
            int a=x+dir.dx,b=y+dir.dy,c=z+dir.dz;
            check(Blocks.type(world,a,b,c).getId().equals(CLUSTER) && UP.toWorld(Blocks.rotation(world,a,b,c))==dir,
                "supported on "+dir);
        }
        test.place(x+1,y,z,"air",UP);
        test.place(x,y,z+1,"air",UP);
        put(0,1,"Growth_Accelerator");
        put(2,0,"Annihilation_Plane");
        put(3,0,"Creative_Energy_Cell");
        put(4,0,"Formation_Plane");
        put(5,1,"Annihilation_Plane");
        put(5,2,"Creative_Energy_Cell");
        put(5,3,"Storage_Bus");
        put(5,4,"Sky_Stone_Chest");
        test.later(14,this::wire);
    }

    private void wire() {
        var cut=at(2,0);
        cut.configure(WEST,null,0,0);
        cut.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Silicon_Press"),false);
        cut.changed();
        at(4,0).configure(EAST,new ItemStack(CLUSTER),0,0);
        var harvest=at(5,1);
        harvest.configure(NORTH,null,0,1);
        harvest.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Engineering_Press"),false);
        harvest.changed();
        at(5,3).configure(SOUTH,new ItemStack(PURPLE),0,0);
        test.when(()->cut.online() && at(4,0).online() && harvest.online(),70,()->{
            for (int j=0;j<3;j++) check(step(EAST),"grow one native size");
            test.later(21,this::ripen);
        });
    }

    private void ripen() {
        check(block(1).getId().equals(STAGES.get(2)) && block(5)==BlockType.EMPTY && stored()==0,
            "keep the large native crystal until the final stage");
        check(step(EAST),"mature last stage");
        test.later(19,()->{
            check(block(1).getId().equals(CLUSTER) && block(5)==BlockType.EMPTY,"unsupported target holds the original cluster");
            test.place(x+6,y,z,"Rock_Stone",UP);
            test.when(()->block(5).getId().equals(CLUSTER),45,()->{
                check(block(5).getId().equals(CLUSTER) && block(1)==BlockType.EMPTY
                    && UP.toWorld(Blocks.rotation(world,x+5,y,z))==WEST,"mount the intact cluster against the opposite wall");
                at(5,1).configure(NORTH,null,0,0);
                test.when(()->stored()==5,40,()->{
                    check(stored()==5 && block(5)==BlockType.EMPTY,"automatic purple harvest "+stored());
                    var socket=EnergyLookup.find(world,x,y,z+1,UP);
                    check(socket!=null && socket.insert(80,false)==80,"one accelerator pulse");
                    test.when(()->at(0,1).status().startsWith("Growth pulse"),40,()->
                        check(at(0,1).status().startsWith("Growth pulse"),"powered recognition of native crystal rock"));
                });
            });
        });
    }
}
