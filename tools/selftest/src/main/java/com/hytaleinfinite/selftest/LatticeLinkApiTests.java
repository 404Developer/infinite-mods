package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.lattice.CableLink;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.NetworkServices;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.UP;

/** One transport supplied by an external mod, with cycle closure and a live drive. */
record LatticeLinkApiTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Iron");
    private void put(int i,int j,String kind) { test.place(x+i,y,z+j,kind==null ? "air" : "Lattice_"+kind,UP); }
    private Device at(int i,int j) { return Device.at(world,x+i,y,z+j); }
    private long pos(int i,int j) { return BlockPos.pack(x+i,y,z+j); }
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice API links • "+what); }
    private int stock() {
        var media=at(6,1).bays().getItemStack((short)0);
        return CellContents.read(media).count(BAR);
    }

    void run(boolean resume) {
        if (resume) {
            test.later(24,()->check(at(6,0).network()!=at(0,0).network() && stock()==13,
                "transport runtime ends, real stock persists"));
            return;
        }
        endpoints();
        put(0,0,"Smart_Cable");
        put(0,1,"Creative_Energy_Cell");
        put(3,0,"Smart_Cable");
        put(3,1,"Interface");
        put(6,0,"Smart_Cable");
        put(6,1,"Drive");
        test.when(()->at(0,0)!=null && at(3,0)!=null && at(6,0)!=null,30,this::connect);
    }

    public static final class Observer implements NetworkServices.Listener {
        int observed;
        public Observer() {}
        @Override public void onPhase(NetworkServices.Phase p) {
            if (p==NetworkServices.Phase.REBUILD || p==NetworkServices.Phase.REMOVED) observed++;
        }
    }

    private boolean pair(CableLink edge) {
        var first=edge.first();
        var second=edge.second();
        var view=first.network();
        return edge.connected() && view!=null && view==second.network() && view.members().size()==2
            && view.links(first).equals(List.of(edge)) && view.links(second).equals(List.of(edge))
            && edge.other(first)==second && edge.other(second)==first
            && view.neighbors(first).equals(List.of(second)) && view.neighbors(second).equals(List.of(first));
    }

    private void endpoints() {
        // Two unobserved pairs, two opposite join orders, a triangle and
        // a never-activated link. No power sources are needed for inspection.
        for (int row:new int[]{8,11,14,17}) {
            put(0,row,"Smart_Cable");
            put(2,row,"Smart_Cable");
        }
        put(4,8,"Smart_Cable");
        put(6,8,"Smart_Cable");
        put(4,14,"Smart_Cable");
        test.when(()->at(6,8)!=null && at(2,17)!=null,40,()->{
            var ab=CableLink.connect(world,pos(0,8),pos(2,8));
            var cd=CableLink.connect(world,pos(4,8),pos(6,8));
            test.later(18,()->{
                if (!check(pair(ab) && pair(cd),"identical handle from both ends of each unobserved pair")) return;
                var left=ab.first().network();
                var right=cd.first().network();
                var joint=CableLink.connect(world,pos(0,8),pos(4,8));
                var l=at(0,11).network();
                var r=at(2,14).network();
                if (!check(l!=null && r!=null,"single-cable observers available")) return;
                var forward=CableLink.connect(world,pos(0,11),pos(2,11));
                var reverse=CableLink.connect(world,pos(0,14),pos(2,14));
                var monitor=at(0,17).network().service(new NetworkServices().register(Observer.class,Observer.class),Observer.class);
                var shortLived=CableLink.connect(world,pos(0,17),pos(2,17));
                shortLived.close();
                put(2,17,null);
                test.later(18,()->{
                    check(monitor.observed==0 && shortLived.closed() && !shortLived.connected(),
                        "discarding an unready endpoint produces no change callbacks");
                    check(joint.connected() && left==ab.first().network() && left==ab.second().network()
                        && left==cd.first().network() && left==cd.second().network() && right.removed(),
                        "four cables keep the first equal-size network");
                    check(pair(forward) && forward.first().network()==l && pair(reverse) && reverse.second().network()==r,
                        "either endpoint may own the existing network");
                    var side=CableLink.connect(world,pos(2,14),pos(4,14));
                    test.later(16,()->{
                        var loop=CableLink.connect(world,pos(4,14),pos(0,14));
                        test.later(16,()->{
                            boolean triangle=r!=null && side.connected() && loop.connected();
                            for (int i:new int[]{0,2,4}) triangle&=at(i,14).network()==r
                                && r.links(at(i,14)).size()==2 && r.neighbors(at(i,14)).size()==2;
                            check(triangle,"closing a triangle preserves identity and two links per node");
                            forward.first().configure(UP,null,2,0);
                            forward.second().configure(UP,null,5,0);
                            test.later(16,()->{
                                check(!forward.connected() && !forward.closed() && forward.first().network().links(forward.first()).isEmpty(),
                                    "different colours hide a live transport");
                                forward.second().configure(UP,null,2,0);
                                test.later(16,()->{
                                    check(pair(forward),"matching colours expose the original link again");
                                    for (var edge:List.of(loop,side,reverse,forward,joint,ab,cd)) edge.close();
                                    check(!forward.connected() && !joint.connected(),"closed handles go dark immediately");
                                });
                            });
                        });
                    });
                });
            });
        });
    }

    private void connect() {
        long a=pos(0,0),b=pos(3,0),c=pos(6,0);
        int rejected=0;
        try { CableLink.connect(world,a,a); } catch (IllegalArgumentException expected) { rejected++; }
        try { CableLink.connect(world,a,pos(6,1)); } catch (IllegalArgumentException expected) { rejected++; }
        var ab=CableLink.connect(world,a,b);
        var bc=CableLink.connect(world,b,c);
        try { CableLink.connect(world,a,b); } catch (IllegalStateException expected) { rejected++; }
        try { CableLink.connect(world,b,a); } catch (IllegalStateException expected) { rejected++; }
        check(rejected==4,"self, non-cable, duplicate and reversed links rejected");
        test.later(20,()->{
            var network=at(0,0).network();
            var drive=at(6,1);
            var endpoint=at(3,1);
            if (!check(network!=null && network==at(6,0).network() && network.members().size()==6
                && network.neighbors(at(0,0)).contains(at(3,0)) && network.neighbors(at(3,0)).contains(at(0,0))
                && drive.online() && endpoint.online(),"two links carry channels and power")) return;
            drive.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            drive.changed();
            check(endpoint.port(UP).insert(BAR.withQuantity(7),false)==7 && stock()==7,"remote media through an Interface");
            var ca=CableLink.connect(world,c,a);
            put(0,4,"Smart_Cable");
            put(6,4,"Smart_Cable");
            test.when(()->at(0,4)!=null && at(6,4)!=null,30,()->{
                var af=CableLink.connect(world,a,pos(0,4));
                var gc=CableLink.connect(world,pos(6,4),c);
                test.later(20,()->{
                    check(at(0,4).network()==network && at(6,4).network()==network && network.members().size()==8
                        && network.neighbors(at(6,0)).size()==4,"opposite endpoint orders and a closed loop");
                    af.close();
                    gc.close();
                    bc.close();
                    bc.close();
                    check(!endpoint.online() && bc.closed(),"link loss immediately expires old port");
                    test.later(20,()->{
                        if (!check(endpoint.online() && endpoint.port(UP).insert(BAR.withQuantity(6),false)==6 && stock()==13,
                            "redundant path delivers six once")) return;
                        put(6,0,null);
                        test.later(16,()->{
                            check(ca.closed() && !ab.closed() && at(6,1).network()!=at(0,0).network(),
                                "removed endpoint expires only its own link");
                            put(6,0,"Smart_Cable");
                            test.later(16,()->{
                                check(at(6,0).network()!=at(0,0).network() && endpoint.port(UP).insert(BAR,false)==0
                                    && stock()==13,"replacement cable cannot inherit the link");
                                ab.close();
                            });
                        });
                    });
                });
            });
        });
    }
}
