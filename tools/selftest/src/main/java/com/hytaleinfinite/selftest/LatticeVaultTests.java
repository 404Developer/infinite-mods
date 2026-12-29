package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.SpatialTransfer;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;

/** Three perpendicular ten-pylon arms around an independent powered
 * structure. Exchange once with a lever, then return it after restart. */
record LatticeVaultTests(SelfTest test,World world,int x,int y,int z,boolean processor) {
    private static final String MEDIA="Lattice_Spatial_Cell_128";
    private static final short SLOT=0;
    private String name() { return processor ? "processor" : "controller"; }
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice vault • "+name()+" "+label); }
    private Device at(int i,int j,int k) { return Device.at(world,x+i,y+j,z+k); }
    private Device port() { return at(-1,0,0); }
    private void put(int i,int j,int k,String block) { test.place(x+i,y+j,z+k,"Lattice_"+block,Direction.UP); }
    private boolean flip() { return LeverInteraction.use(world,x-2,y,z); }

    void run(boolean resume) {
        if (!resume) {
            put(0,0,0,"Creative_Energy_Cell");
            put(-1,0,0,"Spatial_IO_Port");
            for (int i=1;i<=10;i++) {
                put(i,0,0,"Spatial_Pylon");
                put(0,i,0,"Spatial_Pylon");
                put(0,0,i,"Spatial_Pylon");
            }
            test.place(x-2,y-1,z,"Rock_Stone",Direction.UP);
            check(Blocks.place(world,x-2,y,z,"Signals_Lever",SignalPlacement.along(0,1)),"install the lever");
            if (processor) put(3,0,3,"Creative_Energy_Cell");
            for (int i=-1;i<=1;i++) for (int k=-1;k<=1;k++) {
                if (!processor) put(5+i,3,5+k,"Creative_Energy_Cell");
                for (int j=-1;j<=1;j++) {
                    if (processor) put(3+i,2+j,3+k,"Crafting_Storage_64K");
                    else if (Math.abs(i)+Math.abs(j)+Math.abs(k)>=2) put(5+i,5+j,5+k,"Controller");
                }
            }
        }
        test.later(16,()->test.when(()->ready() && (resume || working()),140,()->pulse(resume)));
    }

    private boolean ready() {
        return port()!=null && port().online() && SpatialTransfer.energyCost(port())>0;
    }

    private boolean working() {
        int blocks=0;
        for (int i=-1;i<=1;i++) for (int j=-1;j<=1;j++) for (int k=-1;k<=1;k++) {
            if (!processor && Math.abs(i)+Math.abs(j)+Math.abs(k)<2) continue;
            var device=processor ? at(3+i,2+j,3+k) : at(5+i,5+j,5+k);
            if (device==null || !device.online()) return false;
            if (processor && device.craftingMemory()!=27*65536) return false;
            blocks++;
        }
        return blocks==(processor ? 27 : 20);
    }

    private boolean empty() {
        for (int i=1;i<10;i++) for (int j=1;j<10;j++) for (int k=1;k<10;k++)
            if (at(i,j,k)!=null) return false;
        return true;
    }

    private void pulse(boolean resume) {
        if (!check(ready() && SpatialTransfer.field(port()).contains("9 × 9 × 9"),
                "three ten-pylon arms form a field "+(port()==null ? "" : SpatialTransfer.field(port())))) return;
        boolean aligned=true;
        for (int i=1;i<=10;i++) {
            int links=i==1 ? 2 : i==10 ? 1 : 3;
            aligned&=("ReadyX"+links).equals(Blocks.state(world,x+i,y,z))
                && ("ReadyY"+links).equals(Blocks.state(world,x,y+i,z))
                && ("ReadyZ"+links).equals(Blocks.state(world,x,y,z+i));
        }
        check(aligned,"all thirty pylons have aligned rails and only outside caps");
        if (resume) {
            var stored=port().result().getItemStack(SLOT);
            if (!check(empty() && !ItemStack.isEmpty(stored) && MEDIA.equals(stored.getItemId())
                    && !new ItemStack(MEDIA).equals(stored),"restart retains an occupied 128 cell and no live inner nodes")) return;
            port().result().setItemStackForSlot(SLOT,null,false);
            port().bays().setItemStackForSlot(SLOT,stored,false);
        } else {
            if (!check(working(),processor ? "27 powered 64K blocks share 1728K" : "all twenty edges and corners powered")) return;
            port().bays().setItemStackForSlot(SLOT,new ItemStack(MEDIA),false);
        }
        port().changed();
        test.later(5,()->{
            if (!check(flip(),"activate from the west after five idle ticks")) return;
            test.when(()->!ItemStack.isEmpty(port().result().getItemStack(SLOT)),150,()->{
                var out=port().result().getItemStack(SLOT);
                if (!check(!ItemStack.isEmpty(out) && MEDIA.equals(out.getItemId())
                    && ItemStack.isEmpty(port().bays().getItemStack(SLOT)),
                    "the lever exchanges the field and returns one cell "+port().status())) return;
                check(flip(),"release the lever");
                if (resume) test.when(this::working,120,()->check(working(),"the restored structure powers up again"));
                else test.later(5,()->check(empty() && out.equals(port().result().getItemStack(SLOT)),
                    "all inner devices leave together and the falling edge does not retrigger"));
            });
        });
    }
}
