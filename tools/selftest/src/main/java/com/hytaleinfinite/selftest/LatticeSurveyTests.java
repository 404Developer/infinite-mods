package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Meteorites;
import java.util.concurrent.CompletableFuture;

/** Same offsets in two distant chunks straddling zero. Nothing is built
 * here by the natural generator. Exercise placement and removal hooks. */
record LatticeSurveyTests(SelfTest test,World world) {
    private static final int EAST=44,WEST=44-1024*32,Y=310,Z=11;
    private static final String CORE="Lattice_Meteor_Core";
    private boolean check(boolean ok,String message) { return test.expect(ok,"Lattice survey • "+message); }
    private boolean at(int x,int expected) {
        var hit=Meteorites.nearest(world,x,Z);
        return hit!=null && hit.confirmed() && hit.x()==expected && hit.y()==Y && hit.z()==Z;
    }
    private boolean place(int x,String id) { return Blocks.place(world,x,Y,Z,id,Direction.UP); }

    /** The spatial world has no natural candidates. Load two adjacent
     * sections on its own thread and measure actual searches, including
     * cached negative answers, before and after moving a live signal. */
    static void emptyWorld(SelfTest test,World remote,Runnable next) {
        final int x=16,z=16,east=x+32;
        var a=PeerWorld.prepare(remote,x,Y,z,()->true);
        var b=PeerWorld.prepare(remote,east,Y,z,()->true);
        var trial=a.thenCombineAsync(b,(first,second)->{
            if (!first || !second) return 0;
            int checks=0;
            long before=Meteorites.searchCount(remote);
            if (Meteorites.nearest(remote,x,z)==null && Meteorites.searchCount(remote)==before+1
                    && Meteorites.nearest(remote,x,z)==null && Meteorites.searchCount(remote)==before+1) checks|=1;
            try {
                if (!Blocks.place(remote,x,Y,z,CORE,Direction.UP)) return checks;
                var here=Meteorites.nearest(remote,x,z);
                if (here!=null && here.confirmed() && here.x()==x && here.y()==Y && here.z()==z
                    && here==Meteorites.nearest(remote,x,z)) checks|=2;
                if (!Blocks.place(remote,east,Y,z,CORE,Direction.UP)) return checks;
                long reads=Meteorites.searchCount(remote);
                var still=Meteorites.nearest(remote,x,z);
                if (here!=null && here.equals(still) && Meteorites.searchCount(remote)==reads+1) checks|=4;
                if (!Blocks.place(remote,x,Y,z,"air",Direction.UP)) return checks;
                var moved=Meteorites.nearest(remote,x,z);
                if (moved!=null && moved.confirmed() && moved.x()==east && moved.y()==Y && moved.z()==z) checks|=8;
            } finally {
                Blocks.place(remote,x,Y,z,"air",Direction.UP);
                Blocks.place(remote,east,Y,z,"air",Direction.UP);
            }
            if (Meteorites.nearest(remote,x,z)==null) checks|=16;
            return checks;
        },remote);
        test.when(trial::isDone,320,()->{
            int flags=trial.getNow(0);
            test.expect((flags&1)!=0,"Lattice survey • two empty queries at the same coordinates scan once");
            test.expect((flags&2)!=0,"Lattice survey • placing a core invalidates the cached empty result");
            test.expect((flags&4)!=0,"Lattice survey • changing the neighboring chunk refreshes even an unchanged answer");
            test.expect((flags&8)!=0,"Lattice survey • the nearest core moves to the next chunk in the same tick");
            test.expect((flags&16)!=0,"Lattice survey • an empty world reports no signal again after both removals");
            next.run();
        });
    }

    void run(boolean resume) {
        if (resume) check(at(WEST,WEST) && at(EAST,EAST),"restore both recorded sites before requesting their sections");
        var east=PeerWorld.prepare(world,EAST,Y,Z,()->true);
        var west=PeerWorld.prepare(world,WEST,Y,Z,()->true);
        var ready=CompletableFuture.allOf(east,west);
        // Allow generation of two unrelated regions under concurrent server load.
        // Keep this deadline inside the fresh-world checkpoint.
        test.when(ready::isDone,25*world.getTps(),()->{
            if (!check(east.getNow(false) && west.getNow(false),
                    "load distant sections (east ready "+east.isDone()+", west ready "+west.isDone()+")")) return;
            if (resume) {
                if (!check(at(WEST,WEST) && at(EAST,EAST) && place(WEST,"air"),"remove the western core only")) return;
                check(at(EAST,EAST) && !at(WEST,WEST) && place(EAST,"air") && !at(EAST,EAST),
                    "remove each signal individually at equal chunk offsets");
                return;
            }
            if (!check(place(EAST,CORE) && at(EAST,EAST) && !at(WEST,WEST),"a placed core east of zero does not appear in the west")) return;
            if (!check(place(WEST,CORE) && at(EAST,EAST) && at(WEST,WEST),"fresh placement invalidates even a cached miss")) return;
            var old=Meteorites.nearest(world,EAST+5,Z);
            check(old!=null && old==Meteorites.nearest(world,EAST+5,Z) && old.x()==EAST,"reuse the same reading at rest");
            check(place(EAST+5,CORE) && at(EAST+5,EAST+5),"a closer placed core replaces the cached destination in the same tick");
            check(place(EAST+5,"air") && at(EAST+5,EAST) && at(WEST,WEST),"removal restores the previous closest destination");
        });
    }
}
