package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.SpatialTransfer;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;

import static com.hytaleinfinite.api.world.Direction.UP;

/** The maximum field offset from section boundaries touches five sections on each axis.
 * Exercise both storage paths away from the progress and server settings fixtures. */
record LatticeVolumeTests(SelfTest test, World world, int x, int y, int z) {
    private static final short SLOT=0;
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper",23);
    private static final String MEDIA="Lattice_Spatial_Cell_128", CHEST="Lattice_Sky_Stone_Chest";

    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice volume • "+what); }
    private Device port() { return Device.at(world,x-1,y,z); }
    private void put(int i,int j,int k,String id) { test.place(x+i,y+j,z+k,id,UP); }
    private BlockType type(int i,int j,int k) { return Blocks.type(world,x+i,y+j,z+k); }

    void run(Runnable done) {
        var waits=new ArrayList<CompletableFuture<Boolean>>();
        for (int i=0;i<=128;i+=32) for (int j=0;j<=128;j+=32) for (int k=0;k<=128;k+=32)
            waits.add(PeerWorld.prepare(world,x+i,y+j,z+k,()->true));
        var all=CompletableFuture.allOf(waits.toArray(CompletableFuture[]::new));
        test.when(all::isDone,1200,()->{
            if (!check(all.isDone() && waits.stream().allMatch(f->f.getNow(false)),"pinned 125 sections")) {
                done.run();
                return;
            }
            put(0,0,0,"Lattice_Creative_Energy_Cell");
            put(-1,0,0,"Lattice_Spatial_IO_Port");
            for (int i=1;i<=129;i++) {
                put(i,0,0,"Lattice_Spatial_Pylon");
                put(0,i,0,"Lattice_Spatial_Pylon");
                put(0,0,i,"Lattice_Spatial_Pylon");
            }
            put(1,1,1,"Rock_Stone");
            put(128,128,128,"Rock_Volcanic");
            put(128,65,1,"Rock_Stone");
            put(64,64,64,CHEST);
            // Cross three inner section boundaries with a solid 16-cube.
            for (int a=82;a<98;a++) for (int b=68;b<84;b++) for (int c=82;c<98;c++)
                put(a,b,c,"Rock_Stone");
            put(129,128,128,"Rock_Stone");
            put(130,128,128,"Rock_Stone");
            test.later(15,()->test.when(()->SpatialTransfer.energyCost(port())>0,240,()->{
                if (!prepare() || !carried()) done.run();
                else test.later(5,()->live(false,done));
            }));
        });
    }

    private boolean prepare() {
        if (!check(port()!=null && SpatialTransfer.field(port()).startsWith("128 × 128 × 128"),
                "three lines of 129 bound a full-size field")) return false;
        var inv=ItemLookup.find(world,x+64,y+64,z+64,UP);
        if (!check(inv!=null && inv.insert(COPPER,false)==23,"chest holds twenty-three bars")) return false;
        var small=new ItemStack("Lattice_Spatial_Cell_16");
        port().bays().setItemStackForSlot(SLOT,small,false);
        if (!check(SpatialTransfer.swap(port(),null).equals("Cell too small") && small.equals(input())
                && ItemStack.isEmpty(output()) && intact(),"smaller medium refused without changes")) return false;

        var area=new BlockMotion.LoadArea(x+1,y+1,z+1,x+129,y+129,z+129);
        long top=BlockPos.pack(x+128,y+128,z+128);
        long beyond=BlockPos.pack(x+129,y+128,z+128);
        long further=BlockPos.pack(x+130,y+128,z+128);
        var blank=new ItemStack(MEDIA);
        port().bays().setItemStackForSlot(SLOT,blank,false);
        if (!check(Bonds.join(world,top,beyond)==1 && BlockMotion.partOfLoad(world,top)
                && BlockMotion.intersectsLoad(world,area) && area.test(top) && !area.test(beyond)
                && "Attached block in field".equals(SpatialTransfer.swap(port(),null)) && intact()
                && blank.equals(input()) && ItemStack.isEmpty(output()),"glue crossing the last block stops capture")) return false;
        if (!check(Bonds.release(world,top)>0 && !BlockMotion.intersectsLoad(world,area),
                "release clears the field")) return false;
        if (!check(Bonds.join(world,beyond,further)==1 && !BlockMotion.intersectsLoad(world,area),
                "outside-only glue remains independent")) return false;
        long air=BlockPos.pack(x+127,y+128,z+128);
        var network=KineticNetworks.of(world);
        network.reserveOrbit(further,new long[]{air});
        try {
            if (!check(type(127,128,128)==BlockType.EMPTY && BlockMotion.partOfLoad(world,air)
                    && BlockMotion.intersectsLoad(world,area)
                    && "Attached block in field".equals(SpatialTransfer.swap(port(),null))
                    && blank.equals(input()) && ItemStack.isEmpty(output()) && intact(),
                    "even empty swept space stops the field")) return false;
        } finally {
            network.reserveOrbit(further,new long[0]);
        }
        BlockMotion.LoadCheck single=(w,p)->p==BlockPos.pack(-4,10,-2);
        return check(!BlockMotion.intersectsLoad(world,area)
                && single.intersects(world,new BlockMotion.LoadArea(-7,5,-2,-3,11,-1))
                && !single.intersects(world,new BlockMotion.LoadArea(-7,5,-2,-4,11,-1)),
            "release clears the sweep and a single-cell provider respects signed bounds");
    }

    private ItemStack input() { return port().bays().getItemStack(SLOT); }
    private ItemStack output() { return port().result().getItemStack(SLOT); }
    private void recycle(boolean fresh) {
        var cell=fresh ? new ItemStack(MEDIA) : output();
        port().result().setItemStackForSlot(SLOT,null,false);
        port().bays().setItemStackForSlot(SLOT,cell,false);
        port().changed();
    }

    private boolean cube(boolean clear) {
        for (int a=82;a<98;a++) for (int b=68;b<84;b++) for (int c=82;c<98;c++) {
            var block=type(a,b,c);
            if (clear ? block!=BlockType.EMPTY : !"Rock_Stone".equals(block.getId())) return false;
        }
        return true;
    }

    private boolean empty() {
        return type(1,1,1)==BlockType.EMPTY && type(128,128,128)==BlockType.EMPTY
            && type(128,65,1)==BlockType.EMPTY && type(64,64,64)==BlockType.EMPTY && cube(true);
    }

    private boolean intact() {
        return "Rock_Stone".equals(type(1,1,1).getId()) && "Rock_Volcanic".equals(type(128,128,128).getId())
            && "Rock_Stone".equals(type(128,65,1).getId()) && CHEST.equals(Blocks.withoutState(type(64,64,64)).getId()) && cube(false);
    }

    private boolean cargo(boolean take) {
        var inv=ItemLookup.find(world,x+64,y+64,z+64,UP);
        return inv!=null && COPPER.equals(inv.extract(64,s->true,!take))
            && (!take || ItemStack.isEmpty(inv.extract(64,s->true,false)));
    }

    private boolean exchanged(String status) {
        return status.equals("Exchanged 2097152 blocks") && ItemStack.isEmpty(input())
            && !ItemStack.isEmpty(output()) && MEDIA.equals(output().getItemId());
    }

    private boolean carried() {
        var status=SpatialTransfer.swap(port(),null);
        if (!check(exchanged(status) && empty(),"capture full field ("+status+")")) return false;
        recycle(false);
        status=SpatialTransfer.swap(port(),null);
        return check(exchanged(status) && intact() && cargo(false),"restore corners and chest ("+status+")");
    }

    private void live(boolean returning,Runnable done) {
        recycle(!returning);
        port().configure(UP,null,0,1);
        if (!check("Opening live room".equals(SpatialTransfer.swap(port(),null))
                && "Transfer in progress".equals(SpatialTransfer.swap(port(),null)),"no second activation")) {
            done.run();
            return;
        }
        test.when(()->!"Transfer in progress".equals(port().status()),900,()->{
            if (!check("Exchanged 2097152 live blocks".equals(port().status()) && ItemStack.isEmpty(input())
                    && !ItemStack.isEmpty(output()) && MEDIA.equals(output().getItemId()),port().status())) {
                done.run();
                return;
            }
            if (returning) {
                check(intact() && cargo(true) && Bonds.linked(world,BlockPos.pack(x+129,y+128,z+128),
                    BlockPos.pack(x+130,y+128,z+128)),"23 bars returned once and the outside bond survived all four exchanges");
                done.run();
            } else if (check(empty(),"live room contains the field")) test.later(10,()->live(true,done));
            else done.run();
        });
    }
}
