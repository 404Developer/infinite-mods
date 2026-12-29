package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Meteorites;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Real default generator, deliberately away from the machine fixtures.
 * Stop at the first generated site. No test places rock or invokes the generator. */
final class LatticeMeteorTests {
    private final SelfTest test;
    private boolean alternate;
    void overrides(Runnable done) {
        alternate=true;
        var map=com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap();
        var type=map.getAsset("Lattice_Meteor_Core").getBlockForState("Barren");
        check(type!=null && map.getIndexOrDefault(type.getId(),-1)>0,"registered empty core "+(type==null ? "absent" : type.getId()));
        seek(false,done);
    }
    private final World world;
    private final List<String> hits=new ArrayList<>();
    private final java.util.Map<Vector3i,String> cold=new java.util.HashMap<>();

    LatticeMeteorTests(SelfTest test,World world) { this.test=test; this.world=world; }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice terrain • "+msg); }
    private String block(Vector3i p,int offset) {
        var type=Blocks.type(world,p.x+offset,p.y,p.z);
        return type==null ? "unloaded" : Blocks.withoutState(type).getId();
    }

    void seek(boolean resume,Runnable done) {
        int start=hits.size();
        if (start>=24) {
            check(false,"find a naturally generated core in the fixed survey ("+hits+")");
            done.run();
            return;
        }
        var sites=new ArrayList<Vector3i>();
        var requests=new ArrayList<CompletableFuture<Boolean>>();
        for (int i=start;i<start+4;i++) {
            var p=Meteorites.candidate(world,i%6-3,i/6-2);
            if (resume) cold.put(p,Meteorites.compass(world,p.x,p.z));
            sites.add(p);
            requests.add(PeerWorld.prepare(world,p.x,p.y,p.z,()->true));
        }
        var ready=CompletableFuture.allOf(requests.toArray(CompletableFuture[]::new));
        test.when(ready::isDone,480,()->{
            if (!check(ready.isDone() && requests.stream().allMatch(f->f.getNow(false)),"load natural sites "+start+" through "+(start+3))) {
                done.run(); return;
            }
            for (var p:sites) {
                String type=block(p,0);
                hits.add(type);
                if (!type.equals("Lattice_Meteor_Core") && !(resume && block(p,-2).equals("Lattice_Flawless_Budding_Prism"))) continue;
                inspect(p,resume,done);
                return;
            }
            seek(resume,done);
        });
    }

    private void inspect(Vector3i p,boolean resume,Runnable done) {
        var here="X "+p.x+"   Y "+p.y+"   Z "+p.z;
        var compass=Meteorites.compass(world,p.x,p.z);
        check(block(p,-2).equals("Lattice_Flawless_Budding_Prism") && block(p,3).equals("Lattice_Sky_Stone"),
            "flawless crystal and sky stone in real terrain at "+here);
        if (resume) {
            check(!cold.get(p).contains(here),"the saved survey skips an excavated core before requesting its section");
            check(!block(p,0).equals("Lattice_Meteor_Core") && !compass.contains(here),"mined site stays clear and is skipped on restart");
            done.run();
            return;
        }
        check(compass.startsWith("Meteor Core") && compass.contains(here),"compass confirms the exact loaded site ("+compass+")");
        if (alternate) {
            String perfect="Lattice_Flawless_Budding_Prism";
            check(Blocks.state(world,p.x,p.y,p.z).equals("Barren") && block(p,2).equals(perfect)
                && Blocks.type(world,p.x,p.y,p.z+2).getId().equals(perfect)
                && Blocks.type(world,p.x,p.y,p.z-2).getId().equals(perfect)
                && Blocks.type(world,p.x,p.y+2,p.z).getId().equals(perfect)
                && Blocks.type(world,p.x-1,p.y-1,p.z-1).getId().equals(perfect)
                && Blocks.type(world,p.x+1,p.y-1,p.z+1).getId().equals(perfect),
                "new core has no presses and all seven budding blocks are flawless");
        }
        check(BlockBreaking.shatter(world,p.x,p.y,p.z),"mine a natural core via the server's harvesting path");
        test.later(15,()->{
            var bag=new SimpleItemContainer((short)9);
            DroppedItems.collect(world,new Vector3d(p.x-3,p.y-3,p.z-3),new Vector3d(p.x+4,p.y+4,p.z+4),ContainerPort.of(bag));
            var loot=Containers.stacks(bag);
            if (alternate) check(loot.size()==1 && loot.getFirst().getItemId().equals("Lattice_Spent_Core")
                && loot.getFirst().getQuantity()==1,"no press drops when disabled "+loot);
            else check(loot.size()==6 && loot.stream().allMatch(s->s.getQuantity()==1)
                && loot.stream().anyMatch(s->s.getItemId().equals("Lattice_Guide"))
                && loot.stream().map(s->s.getItemId()).distinct().filter(id->id.endsWith("_Press")).count()==4
                && loot.stream().anyMatch(s->s.getItemId().equals("Lattice_Spent_Core")),"recover the guide, four presses and one spent core ("+loot+")");
            check(!Meteorites.compass(world,p.x,p.z).contains(here),"compass immediately drops the cleared location");
            done.run();
        });
    }
}
