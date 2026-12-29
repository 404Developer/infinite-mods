package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;

/** The quarry itself must be in the topmost buildable layer. */
record LatticeCeilingTests(SelfTest test,World world,int x,int z) {
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice ceiling • "+text); }
    void run(boolean enabled,Runnable done) {
        timing(enabled,200,done);
    }
    void timing(boolean enabled,int ticks,Runnable done) {
        int y=ChunkUtil.HEIGHT-1;
        var prepared=PeerWorld.prepare(world,x,y,z,()->{
            test.place(x,y,z,"Lattice_Annihilation_Plane",Direction.UP);
            test.place(x+1,y,z,"Lattice_Drive",Direction.UP);
            test.place(x+2,y,z,"Lattice_Creative_Energy_Cell",Direction.UP);
            return true;
        });
        test.when(prepared::isDone,480,()->{
            if (!check(prepared.getNow(false),"activate upper section at "+y)) { done.run(); return; }
            var plane=Device.at(world,x,y,z);
            var drive=Device.at(world,x+1,y,z);
            if (!check(plane!=null && drive!=null,"create picker and storage")) { done.run(); return; }
            var dust=new ItemStack("Lattice_Sky_Dust");
            plane.configure(Direction.UP,dust,0,0);
            drive.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            drive.changed();
            int window=ticks*world.getTps()/20;
            test.later(window*7/10,()->{
                var cell=CellContents.read(drive.bays().getItemStack((short)0));
                check(plane.online() && cell!=null && cell.count(dust)==0,
                    "no early production before "+ticks+" powered ticks");
            });
            test.later(window+world.getTps(),()->{
                var cell=CellContents.read(drive.bays().getItemStack((short)0));
                check(plane.online() && cell!=null && cell.count(dust)==(enabled ? 1 : 0)
                    && plane.status().equals(enabled ? "Collected sky dust" : "Sky Dust disabled"),
                    "one full production window, dust "+(enabled ? "on " : "off ")+plane.status());
                done.run();
            });
        });
    }
}
