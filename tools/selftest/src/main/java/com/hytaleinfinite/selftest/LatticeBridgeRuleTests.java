package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.ChannelMode;
import com.hytaleinfinite.lattice.Device;

record LatticeBridgeRuleTests(SelfTest test,World world,World peer,int x,int y,int z) {
    private Device link(World w) { return Device.at(w,x,y,z); }
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice bridge rule • "+label); }
    void run(Runnable done) {
        var view=link(world).network();
        if (!check(view!=null && view.channels().overLimit(),"nine joined receivers exceed the default")) {
            done.run();
            return;
        }
        view.forceChannelMode(ChannelMode.X2);
        test.when(()->link(world).status().equals("Linked across worlds"),120,()->{
            var active=link(world).network();
            check(active!=null && active.online() && active.channels().mode()==ChannelMode.X2
                && active.channels().assigned()==9,"one override restores both sides with nine allocations");
            PeerWorld.await(test,peer,80,()->{
                var other=link(peer).network();
                if (other==null || !other.online() || other.channels().assigned()!=9) return null;
                return other.channels().localOverride()==null && other.channels().mode()==ChannelMode.X2;
            },ready->{
                check(ready,"peer receives the wider mode without saving a local rule");
                link(world).network().forceChannelMode(null);
                test.when(()->link(world).status().contains("More than 8"),120,()->{
                    check(link(world).network().channels().overLimit() && !link(world).network().online()
                        && link(world).online(),
                        "the shared limit stops channel allocation while the bridge itself stays powered");
                    done.run();
                });
            });
        });
    }
}
