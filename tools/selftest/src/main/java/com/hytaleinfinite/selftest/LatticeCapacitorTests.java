package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;

/** Two passive nodes with no cell, machine buffer, drain or generation. */
record LatticeCapacitorTests(SelfTest test,World world,int x,int y,int z) {
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private void put(int i) { test.place(x+i,y,z,"Lattice_Power_Fibre",Direction.UP); }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice capacitors • "+msg); }

    void run(boolean resume) {
        if (!resume) put(0);
        test.later(6,()->test.when(()->node(0)!=null && node(0).networkEnergy().getCapacity()>0,60,()->{
            var a=node(0).networkEnergy();
            if (!resume) {
                if (!check(a.getCapacity()==25 && a.getAmount()==0 && a.insert(-1,false)==0 && a.insert(0,true)==0
                    && a.insert(500,true)==25 && a.getAmount()==0 && a.extract(-10,false)==0,
                    "single node previews 25 E and ignores non-positive operations")) return;
                put(1);
                test.when(()->a.getCapacity()==50,70,()->{
                    var b=node(1).networkEnergy();
                    check(b.insert(10_000,false)==50 && a.getAmount()==50 && b.insert(1,false)==0
                        && a.extract(10,true)==10 && b.getAmount()==50 && a.extract(0,false)==0
                        && b.extract(10,false)==10 && a.getAmount()==40,"50 E limit, one real withdrawal and 40 E saved");
                });
            } else {
                var b=node(1).networkEnergy();
                if (!check(a.getCapacity()==50 && b.getAmount()==40 && a.getAmount()==40,"two saved nodes reload exactly 40 E")) return;
                test.place(x+1,y,z,"air",Direction.UP);
                test.when(()->a.getCapacity()==25,70,()->{
                    if (!check(a.getAmount()==20 && b.getAmount()==0 && b.insert(10,false)==0 && b.extract(10,false)==0,
                        "removed half takes 20 E and loses its network handle")) return;
                    put(1);
                    test.when(()->a.getCapacity()==50,70,()->{
                        var c=node(1).networkEnergy();
                        check(c.getAmount()==20 && c.insert(100,false)==30 && a.getAmount()==50
                            && b.getAmount()==0,"replacement adds capacity without minting energy");
                        test.place(x+1,y,z,"air",Direction.UP);
                        test.when(()->a.getCapacity()==25,70,()->check(a.getAmount()==25 && a.extract(Long.MAX_VALUE,false)==25
                            && a.getAmount()==0 && a.insert(1,false)==1 && a.extract(1,false)==1,"full split clamps at 25 E and a single unit remains usable"));
                    });
                });
            }
        }));
    }
}
