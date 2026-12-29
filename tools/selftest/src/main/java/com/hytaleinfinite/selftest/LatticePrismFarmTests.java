package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.PrismGrowth;
import java.util.Random;
import static com.hytaleinfinite.api.world.Direction.*;

/** Three independent networks meet at a single plant. The filters are on the
 * two destination buses and the importer, never on the harvesting planes. */
record LatticePrismFarmTests(SelfTest test,World world,int x,int y,int z) {
    private static final String SEED="Lattice_Flawed_Budding_Prism", SPENT="Lattice_Prism_Block",
        WORN="Lattice_Damaged_Budding_Prism", PRISM="Lattice_Prism", CLUSTER="Lattice_Prism_Cluster";
    private boolean check(boolean result,String what) { return test.expect(result,"Lattice Prism farm • "+what); }
    private Device node(int dx,int dz) { return Device.at(world,x+dx,y,z+dz); }
    private BlockType block(int i) { return Blocks.type(world,x+i,y,z); }
    private ItemContainer chest(int dx,int dz) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,x+dx,y,z+dz).getItemContainer();
    }
    private int count(int dx,int dz,String item) {
        var box=chest(dx,dz);
        int n=0;
        for (short i=0;i<box.getCapacity();i++) {
            var s=box.getItemStack(i);
            if (!ItemStack.isEmpty(s) && s.getItemId().equals(item)) n+=s.getQuantity();
        }
        return n;
    }
    private void put(int dx,int dz,String kind) { test.place(x+dx,y,z+dz,"Lattice_"+kind,UP); }
    private boolean online() {
        return node(3,0).online() && node(6,0).online() && node(8,0).online()
            && node(5,1).online() && node(1,0).online() && node(5,3).online();
    }

    void run(boolean resume) {
        if (resume) {
            test.when(this::online,90,()->check(online() && block(5).getId().equals(SEED)
                && count(0,0,PRISM)==5 && count(5,4,SPENT)==1 && count(9,0,SEED)==1,
                "restored running growth rig with one paid seed left"));
            return;
        }
        String[] parts={"Sky_Stone_Chest","Storage_Bus","Creative_Energy_Cell","Annihilation_Plane",
            null,null,"Formation_Plane","Creative_Energy_Cell","Import_Bus","Sky_Stone_Chest"};
        for (int i=0;i<parts.length;i++) if (parts[i]!=null) put(i,0,parts[i]);
        put(5,1,"Annihilation_Plane");
        put(5,2,"Creative_Energy_Cell");
        put(5,3,"Storage_Bus");
        put(5,4,"Sky_Stone_Chest");
        test.place(x+5,y-1,z,"Lattice_Growth_Accelerator",UP);
        test.place(x+5,y-2,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x+5,y+1,z,"Rock_Stone",UP);
        test.place(x+5,y,z-1,"Rock_Stone",UP);
        put(11,0,"Sky_Stone_Chest");
        put(11,1,"Storage_Bus");
        put(11,2,"Creative_Energy_Cell");
        put(11,3,"Annihilation_Plane");
        test.later(12,this::prepare);
    }

    private static void fit(Device d,String press) {
        d.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_"+press+"_Press"),false);
        d.changed();
    }
    private void prepare() {
        node(1,0).configure(WEST,new ItemStack(PRISM),0,0);
        node(3,0).configure(EAST,null,0,0);
        fit(node(3,0),"Engineering");
        node(5,1).configure(NORTH,null,0,0);
        fit(node(5,1),"Silicon");
        node(5,3).configure(SOUTH,new ItemStack(SPENT),0,0);
        node(6,0).configure(WEST,null,0,0);
        node(8,0).configure(EAST,new ItemStack(SEED),0,0);
        node(11,1).configure(NORTH,null,0,0);
        node(11,3).configure(SOUTH,null,0,0);
        test.when(this::online,70,this::grow);
        test.when(()->node(11,3).online() && node(11,1).online(),70,this::harvestGrades);
    }

    private void harvestGrades() {
        // Avoid an unrelated natural growth tick wearing the specimen under test.
        var dry=MachinePermissions.register(c->c.world()==world && c.x()>=x+10 && c.x()<=x+12
            && c.z()>=z+3 && c.z()<=z+5 && Math.abs(c.y()-y)<=1 && c.action().equals("LatticeGrowth")
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        harvest(0,dry);
    }

    private void harvest(int i,MachinePermissions.Registration guard) {
        String[] grades={"Lattice_Flawless_Budding_Prism", SEED, "Lattice_Chipped_Budding_Prism", WORN, SPENT};
        if (i==8) {
            guard.close();
            return;
        }
        if (i==4) fit(node(11,3),"Silicon");
        int slot=i%4;
        String id=grades[slot];
        String result=grades[i<4 || slot==0 ? slot+1 : slot];
        int before=count(11,0,result);
        test.place(x+11,y,z+4,id,UP);
        test.when(()->Blocks.type(world,x+11,y,z+4)==BlockType.EMPTY,45,()->{
            if (check(count(11,0,result)==before+1,(i<4 ? "ordinary " : "keep intact ")+id+" yields "+result))
                harvest(i+1,guard);
            else guard.close();
        });
    }

    private void grow() {
        check(online(),"all three subnets running");
        // Only advance the west bud with deterministic rolls until harvest.
        boolean[] rolling={false},permit={false},denied={false};
        var guard=MachinePermissions.register(c->{
            if (c.world()==world && c.x()==x+5 && c.y()==y && c.z()==z && c.action().equals("Lattice_Formation_Plane") && !permit[0])
                denied[0]=true;
            if (c.world()==world && c.y()==y && c.z()==z && c.kind()==MachinePermissions.Kind.PLACE
                && (c.x()==x+4 && !rolling[0] || c.x()==x+5 && !permit[0])) return MachinePermissions.Decision.DENY;
            return MachinePermissions.Decision.PASS;
        });
        test.place(x+5,y,z,WORN,UP);
        chest(9,0).setItemStackForSlot((short)0,new ItemStack(SEED,2),false);
        var box=chest(0,0);
        var full=new ItemStack("Rock_Stone");
        for (short i=0;i<box.getCapacity();i++) box.setItemStackForSlot(i,full.withQuantity(full.getItem().getMaxStack()),false);
        advance(rolling,false);
        test.later(27,()->{
            check(block(4).getId().equals("Lattice_Small_Prism_Bud") && block(5).getId().equals(WORN)
                && count(5,4,SPENT)==0 && count(9,0,SEED)==2,"keep intact preserves the last growing grade");
            var coil=Device.at(world,x+5,y-1,z);
            check(coil.online() && coil.status().contains("Growth pulse"),"powered accelerator sees its neighbor "+coil.status());
            box.setItemStackForSlot((short)35,ItemStack.EMPTY,false);
            advance(rolling,false);
            advance(rolling,false);
            test.later(22,()->{
                check(block(4).getId().equals("Lattice_Large_Prism_Bud") && count(0,0,"Lattice_Prism_Dust")==0,
                    "crystal-only bus rejects dust while storage has space");
                box.setItemStackForSlot((short)35,full,false);
                advance(rolling,true);
                check(block(5).getId().equals(SPENT),"the fourth growth exhausts the last grade");
                test.when(()->count(5,4,SPENT)==1,55,()->test.later(20,()->{
                    check(count(5,4,SPENT)==1 && block(5)==BlockType.EMPTY,"only the depleted block goes to the second chest");
                    check(block(4).getId().equals(CLUSTER) && count(0,0,PRISM)==0,"full crystal chest leaves the cluster in place");
                    check(denied[0] && count(9,0,SEED)==2,"denied planting kept both seeds");
                    permit[0]=true;
                    box.setItemStackForSlot((short)35,ItemStack.EMPTY,false);
                    test.when(()->block(5).getId().equals(SEED) && count(0,0,PRISM)==5,90,()->{
                        check(count(0,0,PRISM)==5 && block(4)==BlockType.EMPTY,"one boosted cluster after space opens");
                        check(block(5).getId().equals(SEED) && count(9,0,SEED)==1,
                            "formation replaces one seed via import "+block(5).getId()+" "+node(8,0).status()+" "+node(6,0).status());
                        test.place(x+4,y,z,"Rock_Stone",UP);
                        guard.close();
                        check(count(5,4,SPENT)==1 && count(9,0,SEED)==1,"growth rig finished");
                    });
                }));
            });
        });
    }

    private void advance(boolean[] rolling,boolean wear) {
        rolling[0]=true;
        try {
            check(PrismGrowth.sample(world,x+5,y,z,new Random(1) {
                @Override public int nextInt(int bound) { return bound==6 ? WEST.ordinal() : bound==12 && !wear ? 11 : 0; }
            }),"advance the west bud");
        } finally { rolling[0]=false; }
    }
}
