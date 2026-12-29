package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;

import static com.hytaleinfinite.api.world.Direction.*;

/** Use native mineral sources with no natural growth tick. The first
 * visible bud and the first travelling pulse must happen together. */
record LatticeGrowthLightsTests(SelfTest test,World world,int x,int y,int z) {
    private Device machine() { return Device.at(world,x,y,z); }
    private boolean state(String name) { return name.equals(Blocks.state(world,x,y,z)); }
    private void check(boolean ok,String text) { test.expect(ok,"Lattice growth lights • "+text); }

    private void sources(boolean place) {
        for (var face:Direction.ALL) if (face!=DOWN)
            test.place(x+face.dx,y+face.dy,z+face.dz,place ? "Rock_Crystal_Purple_Block" : "air",UP);
    }

    private boolean bud() {
        for (var face:Direction.ALL) if (face!=DOWN) for (var target:Direction.ALL) {
            var part=Blocks.type(world,x+face.dx+target.dx,y+face.dy+target.dy,z+face.dz+target.dz);
            if (part!=null && "Rock_Crystal_Purple_Small".equals(part.getId())) return true;
        }
        return false;
    }

    void run(boolean resume) {
        if (resume) {
            test.later(16,()->check(!machine().online() && state(Blocks.DEFAULT_STATE),"dark after restart"));
            return;
        }
        test.place(x,y,z,"Lattice_Growth_Accelerator",UP);
        test.later(12,()->{
            var original=machine();
            check(original!=null && !original.online() && state(Blocks.DEFAULT_STATE),"unpowered");
            test.place(x,y-1,z,"Lattice_Creative_Energy_Cell",UP);
            test.when(()->original.status().equals("No adjacent growth"),60,()->{
                check(state("Powered") && original.online() && !bud(),"idle power lights without a pulse");
                sources(true);
                test.when(()->state("Growth") || bud(),18*world.getTps(),()->{
                    check(state("Growth") && bud() && original==machine()
                        && original.status().startsWith("Growth pulse") && !original.status().endsWith(" 0 advanced"),
                        "first native bud starts the travelling wave");
                    sources(false);
                    test.later(Math.max(1,world.getTps()/4),()->check(state("Growth"),"no early cutoff"));
                    test.when(()->state("Powered"),2*world.getTps(),()->{
                        check(state("Powered") && original==machine() && original.online(),"settles back to steady power");
                        test.place(x,y-1,z,"air",UP);
                        test.when(()->!machine().online() && state(Blocks.DEFAULT_STATE),45,()->check(
                            !original.online() && original==machine() && state(Blocks.DEFAULT_STATE),"power loss turns off the lights"));
                    });
                });
            });
        });
    }
}
