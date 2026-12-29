package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;

/** Read the actual rotated collision boxes, independent of the state name. */
record LatticeFacadeTests(SelfTest test,World world,int x,int y,int z) {
    static int panels(World w,int x,int y,int z) {
        int mask=0;
        for (var box:Blocks.boxes(w,x,y,z)) {
            if (box.max.x-box.min.x>.99 && box.max.z-box.min.z>.99)
                mask|=1<<(box.max.y<.1 ? 0 : 1);
            if (box.max.x-box.min.x>.99 && box.max.y-box.min.y>.99)
                mask|=1<<(box.max.z<.1 ? 2 : 3);
            if (box.max.y-box.min.y>.99 && box.max.z-box.min.z>.99)
                mask|=1<<(box.max.x<.1 ? 4 : 5);
        }
        return mask;
    }

    private int px(int i) { return x+2*(i%9); }
    private int pz(int i) { return z+2*(i/9); }
    private Device at(int i) { return Device.at(world,px(i),y,pz(i)); }

    void build() {
        var cables=new String[]{"Glass_Cable","Covered_Cable","Smart_Cable","Smart_Dense_Cable","Covered_Dense_Cable"};
        for (int i=0;i<63;i++) test.place(px(i),y,pz(i),"Lattice_"+cables[i%5],Direction.UP);
        test.later(8,()->{
            for (int i=0;i<63;i++) {
                var d=at(i);
                for (short bit=0;bit<6;bit++) if (((i+1)&1<<bit)!=0)
                    d.bays().setItemStackForSlot((short)(6+bit),new ItemStack("Lattice_Facade"),false);
                d.configure(Direction.DOWN,null,i%17,0);
            }
        });
        test.later(32,()->{
            int wrong=0;
            String first="";
            for (int i=0;i<63;i++) {
                int shape=panels(world,px(i),y,pz(i));
                var d=at(i);
                if (shape!=i+1 || d.visibleParts()!=Integer.bitCount(i+1)) {
                    if (wrong++==0) first=(i+1)+" got "+shape+" on "+Blocks.state(world,px(i),y,pz(i));
                }
                d.bays().clear();
                d.changed();
            }
            test.expect(wrong==0,"Lattice facades • 63 panel combinations, all tints and cable sizes ("+wrong+" incorrect "+first+")");
        });
        test.later(56,()->{
            boolean clear=true;
            for (int i=0;i<63;i++) {
                clear&=panels(world,px(i),y,pz(i))==0 && at(i).visibleParts()==0;
                test.place(px(i),y,pz(i),"air",Direction.UP);
            }
            test.expect(clear,"Lattice facades • taking panels off restores the bare socket and removes the displays");
        });
    }
}
