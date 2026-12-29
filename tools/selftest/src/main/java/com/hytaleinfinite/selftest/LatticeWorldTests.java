package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.lattice.NetworkTool;
import com.hytaleinfinite.lattice.Console;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Handheld;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Identical coordinates on independent world threads. Tests direct, relayed and parallel routes. */
record LatticeWorldTests(SelfTest test,World world,int x,int y,int z,PretendPlayer visitor) {
    private static final ItemStack BARS=new ItemStack("Ingredient_Bar_Iron").withMetadata("Lot",Codec.INTEGER,95);
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice worlds • "+msg); }
    private Device link(World w) { return Device.at(w,x,y,z); }
    private Device outlet(World w) { return Device.at(w,x+2,y,z); }
    private boolean put(World w,int i,int j,String id) { return Blocks.place(w,x+i,y+j,z,"Lattice_"+id,Direction.UP); }
    boolean build(World w) {
        for (int i=-1;i<=1;i++) for (int j=-1;j<=1;j++)
            if (!put(w,i,j,i==0 && j==0 ? "Quantum_Link" : "Quantum_Ring")) return false;
        if (!put(w,-2,0,"Creative_Energy_Cell") || !put(w,2,0,"Interface") || outlet(w)==null) return false;
        if (outlet(w).fluidPorts(Direction.UP).size()!=9) return false;
        outlet(w).configure(Direction.UP,null,0,0);
        return w==world || put(w,3,0,"Drive");
    }
    boolean install(World other,ItemStack key) {
        var rack=Device.at(other,x+3,y,z);
        if (rack==null || link(other)==null) return false;
        rack.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_4K"),false);
        rack.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_4K"),false);
        rack.changed();
        return link(other).port(Direction.UP).insert(key,false)==1;
    }
    void start(boolean resume,Runnable done) {
        var peer=Universe.get().getWorld("farshore");
        if (!check(peer!=null && peer!=world && !peer.isInThread(),"separate world thread")
            || !check(resume || build(world),"build local ring")) { done.run(); return; }
        var ready=PeerWorld.prepare(peer,x,y,z,()->resume || build(peer));
        test.when(ready::isDone,300,()->{
            if (!check(ready.getNow(false),"load the matching ring at the same coordinates")) { done.run(); return; }
            var key=new ItemStack("Lattice_Entangled_Singularity").withMetadata("LatticePair",Codec.STRING,UUID.randomUUID().toString());
            if (!resume) check(link(world).port(Direction.UP).insert(key,false)==1,"set local key");
            var placed=CompletableFuture.supplyAsync(()->resume || install(peer,key),peer);
            test.when(placed::isDone,100,()->{
                if (!check(placed.getNow(false),"second world supplies the only two cartridges")) { done.run(); return; }
                test.when(()->link(world)!=null && link(world).status().equals("Linked across worlds"),150,()->{
                    if (!check(link(world)!=null && link(world).status().equals("Linked across worlds"),
                        "paired after load ("+(link(world)==null ? "missing" : link(world).status())+")")) { done.run(); return; }
                    check("Linked".equals(Blocks.state(world,x,y,z)) && "Linked".equals(Blocks.state(world,x+1,y+1,z)),
                        "a negotiated route lights the chamber and the corner across worlds");
                    if (resume) new LatticeLinkedProcessTests(test,world,peer,x,y,z,()->resume(peer,done)).restore(visitor);
                    else resonance(peer,()->transfer(peer,()->new LatticeLinkedProcessTests(test,world,peer,x,y,z,done).freeze()));
                });
            });
        });
    }
    private boolean active(World w) { return "Producing".equals(Blocks.state(w,w==world ? x-4 : x-3,y,z)); }

    private boolean capacityAcrossFibre(boolean paired) {
        var generator=Device.at(world,x-4,y,z);
        if (generator==null) return false;
        long capacity=generator.networkEnergy().getCapacity();
        // Each ring has one 10M Creative Cell, plus small local buffers.
        return capacity==link(world).networkEnergy().getCapacity() && capacity>10_000_000
            && (capacity>20_000_000)==paired;
    }

    private void resonance(World peer,Runnable done) {
        check(put(world,-3,0,"Power_Fibre") && put(world,-4,0,"Resonance_Generator"),"fit local generator across fibre");
        var added=CompletableFuture.supplyAsync(()->put(peer,-3,0,"Resonance_Generator"),peer);
        test.when(()->added.isDone() && active(world) && takeReady(),100,()->{
            PeerWorld.await(test,peer,100,()->{
                var other=Device.at(peer,x-3,y,z);
                return other!=null && other.status().equals("Standby") && !active(peer) ? true : null;
            },ok->{
                check(added.getNow(false) && ok && active(world),"only one resonance generator runs across two linked worlds");
                check(capacityAcrossFibre(true),"the generator sees both reserves through fibre and a ring");
                var key=link(world).port(Direction.UP).extract(1,s->true,false);
                PeerWorld.await(test,peer,100,()->active(peer) ? true : null,apart->{
                    check(apart && active(world),"removing a key releases the remote generator");
                    check(capacityAcrossFibre(false),"the fibre loses the distant reserve after unpairing");
                    check(!ItemStack.isEmpty(key) && link(world).port(Direction.UP).insert(key,false)==1,"reconnect both generators");
                    test.when(this::takeReady,100,()->PeerWorld.await(test,peer,100,()->!active(peer) ? true : null,back->{
                        check(back && active(world),"reconnection selects exactly one generator again");
                        check(capacityAcrossFibre(true),"pairing restores exactly one shared supply across fibre");
                        Blocks.place(world,x-4,y,z,"air",Direction.UP);
                        Blocks.place(world,x-3,y,z,"air",Direction.UP);
                        var remove=CompletableFuture.supplyAsync(()->Blocks.place(peer,x-3,y,z,"air",Direction.UP),peer);
                        test.when(()->remove.isDone() && takeReady(),120,()->test.later(12,done));
                    }));
                });
            });
        });
    }

    private boolean takeReady() { return link(world).status().equals("Linked across worlds") && outlet(world).online(); }
    private int take(World w,boolean simulate) {
        var s=outlet(w).port(Direction.NORTH).extract(32,BARS::isStackableWith,simulate);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }
    private void transfer(World peer,Runnable done) {
        var items=outlet(world).port(Direction.NORTH);
        var fluid=outlet(world).fluidPort(Direction.NORTH);
        check(items.insert(BARS.withQuantity(11),true)==11 && take(world,true)==0
            && fluid.insert("Water",3701,true)==3701 && fluid.amount()==0,"inventory and tank previews have no side effects");
        check(items.insert(BARS.withQuantity(11),false)==11 && fluid.insert("Water",3701,false)==3701,
            "send tagged iron and an uneven water quantity through the link");
        PeerWorld.await(test,peer,90,()->take(peer,true)==11 && outlet(peer).fluidPort(Direction.NORTH).amount()==3701,
            ok->{ check(ok,"destination owns exactly the deposited stock"); test.later(15,done); });
    }
    private void resume(World peer,Runnable done) {
        var tank=outlet(world).fluidPort(Direction.NORTH);
        int stock=take(world,true), water=tank.amount(), removed=tank.extract("Water",701,false);
        check(stock==11 && water==3701 && removed==701,
            "metadata and water survive restart in the second world ("+stock+" bars, "+water+" mB, withdrew "+removed+" mB)");
        var socket=link(world).port(Direction.UP);
        var key=socket.extract(1,s->true,false);
        check(!ItemStack.isEmpty(key) && take(world,true)==0 && tank.amount()==0,"key removal closes retained ports immediately");
        test.later(15,()->{
            check(outlet(world).online() && take(world,true)==0 && tank.amount()==0,
                "an unpaired powered grid cannot read the drive");
            socket.insert(key,false);
            test.when(()->take(world,true)==11,90,()->{
                check(take(world,true)==11 && tank.amount()==3000,"pair again without moving the cartridges");
                collision(peer,key,done);
            });
        });
    }
    private void collision(World peer,ItemStack key,Runnable done) {
        var third=new LatticeWorldTests(test,world,x,y,z+5,visitor);
        if (!check(third.build(world),"build a third isolated ring")) { done.run(); return; }
        test.later(10,()->{
            var thirdKey=third.link(world).port(Direction.UP);
            check(thirdKey.insert(key,false)==1,"insert an identical test key");
            test.when(()->link(world).status().equals("Conflicting pair"),100,()->{
                check(link(world).status().equals("Conflicting pair") && third.link(world).status().equals("Conflicting pair")
                    && take(world,true)==0 && third.take(world,true)==0,"a third ring closes the route across both worlds");
                thirdKey.extract(1,s->true,false);
                test.when(()->take(world,true)==11,100,()->{
                    check(take(world,true)==11,"removing the duplicate restores the unique pair");
                    var cut=CompletableFuture.supplyAsync(()->Blocks.place(peer,x-2,y,z,"air",Direction.UP),peer);
                    test.when(()->cut.isDone() && link(world).status().equals("Power both worlds"),100,()->{
                        check(cut.getNow(false) && take(world,true)==0 && outlet(world).online(),"loss of remote power isolates the local grid");
                        var repower=CompletableFuture.supplyAsync(()->put(peer,-2,0,"Creative_Energy_Cell"),peer);
                        test.when(()->repower.isDone() && take(world,true)==11,100,()->{
                            check(repower.getNow(false) && take(world,true)==11,"repowering reconnects the same drive");
                            race(peer,done);
                        });
                    });
                });
            });
        });
    }
    private void race(World peer,Runnable done) {
        var tank=outlet(world).fluidPort(Direction.NORTH);
        var withdrawal=CompletableFuture.supplyAsync(()->take(peer,false),peer);
        int local=take(world,false);
        test.when(withdrawal::isDone,100,()->{
            int remote=withdrawal.getNow(-1);
            check(local+remote==11 && take(world,true)==0,"competing worlds can take the same stack only once ("+local+" + "+remote+")");
            PeerWorld.await(test,peer,90,()->take(peer,true)==0 && outlet(peer).fluidPort(Direction.NORTH).extract("Water",3000,false)==3000,
                ok->{ check(ok && tank.amount()==0,"remote drain and local view agree"); power(peer,done); });
        });
    }
    private boolean battery(World w,int amount) {
        if (!put(w,-2,0,"Energy_Cell")) return false;
        var socket=EnergyLookup.find(w,x-2,y,z,null);
        return socket!=null && socket.insert(amount,false)==amount;
    }
    private void power(World peer,Runnable done) {
        check(battery(world,80000) && Blocks.place(world,x+1,y,z-1,"Lattice_Wireless_Access_Point",Direction.UP)
            && Blocks.place(world,x+1,y+1,z-1,"Lattice_Wireless_Access_Point",Direction.UP),
            "finite supply and two local radios opposite the remote radio");
        var remote=CompletableFuture.supplyAsync(()->battery(peer,6400) && Blocks.place(peer,x+1,y,z-1,"Lattice_Wireless_Access_Point",Direction.UP),peer);
        test.when(()->remote.isDone() && link(world).status().equals("Linked across worlds"),120,()->{
            check(remote.getNow(false) && link(world).status().equals("Linked across worlds"),"start both rings on finite energy");
            PeerWorld.await(test,peer,160,()->{
                var source=EnergyLookup.find(peer,x-2,y,z,null);
                return source!=null && source.getAmount()==0 && link(peer).online() ? true : null;
            },ok->{
                check(ok,"the second ring remains live after its starter cell empties");
                var source=EnergyLookup.find(world,x-2,y,z,null);
                long before=source==null ? 0 : source.getAmount();
                var charge=CompletableFuture.supplyAsync(()->Handheld.pair(Device.at(peer,x+1,y,z-1),
                    new ItemStack("Lattice_Wireless_Terminal")),peer);
                test.when(charge::isDone,80,()->{
                    long spent=source==null ? -1 : before-source.getAmount();
                    var terminal=charge.getNow(null);
                    // Both bridges bill 792 E per step plus the two radio networks.
                    // The peer thread can complete billing while this call is in flight.
                    check(!ItemStack.isEmpty(terminal) && ItemEnergy.get(terminal)==400 && spent>=400 && spent<400+4*900,
                        "only the remote battery funds pairing ("+spent+" E with idle load)");
                    test.when(()->Handheld.link(world,terminal,x,y,z)!=null,100,()->{
                        check(Handheld.link(world,terminal,x,y,z)!=null && Handheld.link(world,terminal,x+21,y,z)==null,
                            "a paired handheld roams across worlds within the local radio range");
                        new LatticeHandoffTests(test,world,x,y,z).walk(terminal,visitor,()->unplug(peer,terminal,done));
                    });
                });
            });
        });
    }

    private void unplug(World peer,ItemStack terminal,Runnable done) {
        var key=link(world).port(Direction.UP).extract(1,s->true,false);
        check(Handheld.link(world,terminal,x,y,z)==null,"disconnecting the original radio immediately stops roaming");
        PeerWorld.await(test,peer,80,()->link(peer).online() ? null : true,off->{
            check(off && !ItemStack.isEmpty(key),"unplugging the pair cuts the remote supply");
            var restore=CompletableFuture.supplyAsync(()->Blocks.place(peer,x+1,y,z-1,"air",Direction.UP)
                && put(peer,-2,0,"Creative_Energy_Cell"),peer);
            for (int i=0;i<2;i++) Blocks.place(world,x+1,y+i,z-1,"air",Direction.UP);
            put(world,-2,0,"Creative_Energy_Cell");
            link(world).port(Direction.UP).insert(key,false);
            test.when(()->restore.isDone() && link(world).status().equals("Linked across worlds"),120,()->{
                check(restore.getNow(false) && link(world).status().equals("Linked across worlds"),"restore independent supplies");
                new LatticeRemoteTests(test,world,peer,x,y,z,visitor).run(()->relay(peer,done));
            });
        });
    }
    private boolean wire(World w,boolean join) {
        for (int dz=1;dz<5;dz++) {
            if (!Blocks.place(w,x-2,y,z+dz,join ? "Lattice_Glass_Cable" : "air",Direction.UP)) return false;
        }
        return true;
    }
    private void relay(World peer,Runnable done) {
        var end=new LatticeWorldTests(test,world,x,y,z+5,visitor);
        var key=new ItemStack("Lattice_Entangled_Singularity").withMetadata("LatticePair",Codec.STRING,UUID.randomUUID().toString());
        var built=CompletableFuture.supplyAsync(()->end.build(peer) && wire(peer,true),peer);
        if (!check(end.put(world,3,0,"Drive"),"drive on isolated local grid")) { done.run(); return; }
        test.when(()->built.isDone() && end.outlet(world).online(),100,()->{
            if (!check(built.getNow(false) && end.install(world,key),"two powered rings on one relay grid")) { done.run(); return; }
            test.when(()->end.outlet(world).online() && end.link(world).status().startsWith("Waiting"),100,()->{
                var outlet=end.outlet(world);
                check(outlet.port(Direction.UP).insert(BARS.withQuantity(9),false)==9
                    && outlet.fluidPort(Direction.UP).insert("Water",617,false)==617
                    && take(world,true)==0 && end.take(world,true)==9,"only the far bank owns this lot before pairing");
                var placed=CompletableFuture.supplyAsync(()->end.link(peer).port(Direction.UP).insert(key,false)==1,peer);
                test.when(()->placed.isDone() && take(world,true)==9,100,()->{
                    check(placed.getNow(false) && take(world,true)==9 && outlet(world).fluidPort(Direction.UP).amount()==617,
                        "two hops back into the first world share both cartridges");
                    var cut=CompletableFuture.supplyAsync(()->wire(peer,false),peer);
                    test.when(()->cut.isDone() && take(world,true)==0 && end.take(world,true)==9,100,()->{
                        check(cut.getNow(false) && take(world,true)==0 && end.take(world,true)==9
                            && outlet(world).fluidPort(Direction.UP).amount()==0,"breaking the middle route leaves the remote lot intact");
                        reconnect(peer,end,done);
                    });
                });
            });
        });
    }
    private void reconnect(World peer,LatticeWorldTests end,Runnable done) {
        var repaired=CompletableFuture.supplyAsync(()->wire(peer,true),peer);
        test.when(()->repaired.isDone() && take(world,true)==9,100,()->{
            check(repaired.getNow(false) && take(world,true)==9,"repairing the relay restores both hops");
            check(wire(world,true),"connect the two local segments in parallel");
            test.when(()->take(world,true)==9 && link(world).status().equals("Linked across worlds")
                    && end.link(world).status().equals("Linked across worlds"),100,()->{
                var tank=outlet(world).fluidPort(Direction.UP);
                check(tank.amount()==617 && take(world,true)==9 && take(world,false)==9 && end.take(world,true)==0
                    && tank.extract("Water",1000,false)==617 && tank.amount()==0,"parallel links count each bank once");
                channels(peer,end,done);
            });
        });
    }
    private void channels(World peer,LatticeWorldTests end,Runnable done) {
        check(put(world,2,1,"Terminal") && put(world,2,2,"Terminal"),"add a ninth channel across the two worlds");
        test.when(()->link(world).status().contains("More than 8"),100,()->{
            check(!outlet(world).online() && link(world).channels()==9,
                "the joined ad hoc limit counts every endpoint once ("+link(world).channels()+")");
            new LatticeBridgeRuleTests(test,world,peer,x,y,z).run(()->installController(peer,end,done));
        });
    }

    private void installController(World peer,LatticeWorldTests end,Runnable done) {
        check(put(world,0,2,"Controller"),"install one controller on the home ring");
        test.when(()->link(world).status().equals("Linked across worlds"),100,()->{
            var root=Device.at(world,x,y+2,z);
            check(root!=null && root.online() && root.channels()==9 && link(world).channels()+end.link(world).channels()==4,
                "the controller routes local and foreign requests across two links ("+(root==null ? -1 : root.channels())+" / "+link(world).channels()+" + "+end.link(world).channels()+")");
            inspectLinked(()->conflict(peer,end,done));
        });
    }

    private void inspectLinked(Runnable done) {
        visitor.stand(x+.5,y+1,z+.5);
        var ref=visitor.ref().getReference();
        var hot=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var previous=bar.getItemStack(slot);
        bar.setItemStackForSlot(slot,new ItemStack("Lattice_Network_Tool"),false);
        visitor.open(NetworkTool.open(visitor.ref(),bar,slot,new Vector3i(x,y,z)));
        test.later(10,()->{
            String cost=visitor.text("Detail"),network=visitor.text("Network");
            check(visitor.text("Components").startsWith("LINKED") && visitor.text("Channels").startsWith("9 / 9")
                && visitor.slots("Parts").contains("32 Lattice_Quantum_Ring") && cost.startsWith("Channels"),
                "two links count four rings and nine channels once ("+visitor.text("Channels")+", "+visitor.slots("Parts")+")");
            visitor.dismiss();
            test.later(4,()->{
                bar.setItemStackForSlot(slot,previous,false);
                visitor.open(Console.open(visitor.ref(),BlockModule.getBlockEntity(world,x,y+2,z)));
                test.later(10,()->{
                    String id=network.substring(network.lastIndexOf(' ')+1);
                    check(visitor.text("Summary").startsWith("Network "+id+" ") && visitor.text("Detail").startsWith("9 / 9")
                        && visitor.text("Hint").equals(cost),"controller and tool agree on network ID, demand and linked routing cost ("+cost+")");
                    int ring=visitor.slots("Index").indexOf("32 Lattice_Quantum_Ring");
                    check(ring>=0,"linked Controller counts all 32 ring blocks exactly once "+visitor.slots("Index"));
                    if (ring>=0) visitor.click("Index",ring,false);
                    test.later(8,()->{
                        check(visitor.text("BayTitle").startsWith("32 × ") && visitor.text("PartRate").startsWith("Idle"),
                            "linked part rate "+visitor.text("BayTitle")+" "+visitor.text("PartRate"));
                        new LatticeMeterTests(test,world,x,y,z).linked(visitor,done);
                    });
                });
            });
        });
    }

    private void conflict(World peer,LatticeWorldTests end,Runnable done) {
        var conflict=CompletableFuture.supplyAsync(()->Blocks.place(peer,x+1,y,z-1,"Lattice_Controller",Direction.UP),peer);
        test.when(()->conflict.isDone() && link(world).status().contains("Conflicting controller"),100,()->{
            check(conflict.getNow(false) && !outlet(world).online() && link(world).status().contains("Conflicting controller"),
                "competing controller groups across a world boundary stop both networks ("+conflict.getNow(false)+", "+link(world).status()+")");
            end.link(world).port(Direction.UP).extract(1,s->true,false);
            dense(peer,done);
        });
    }
    private void dense(World peer,Runnable done) {
        check(wire(world,false) && Blocks.place(world,x+2,y,z,"air",Direction.UP)
            && Blocks.place(world,x+2,y+1,z,"air",Direction.UP) && put(world,1,2,"Glass_Cable"),
            "give the remaining home terminal its own controller face");
        var line=CompletableFuture.supplyAsync(()->{
            if (!Blocks.place(peer,x+1,y,z-1,"air",Direction.UP)) return false;
            for (int i=1;i<=17;i++) {
                if (!Blocks.place(peer,x-1,y,z-i,"Lattice_Covered_Dense_Cable",Direction.UP)
                        || !Blocks.place(peer,x-1,y+1,z-i,"Lattice_Terminal",Direction.UP)
                        || !Blocks.place(peer,x-1,y-1,z-i,"Lattice_Terminal",Direction.UP)) return false;
            }
            return true;
        },peer);
        test.when(()->line.isDone() && link(world).channels()==32,130,()->{
            var root=Device.at(world,x,y+2,z);
            check(line.getNow(false) && root.channels()==33 && link(world).channels()==32,
                "a single ring carries 32 channels in addition to one home device ("+line.getNow(false)+", "+link(world).status()+", "+root.channels()+" / "+link(world).channels()+")");
            PeerWorld.await(test,peer,100,()->{
                if (link(peer).channels()!=32 || !link(peer).online()) return null;
                int served=0;
                for (int i=1;i<=17;i++) for (int dy:new int[]{-1,1}) {
                    var terminal=Device.at(peer,x-1,y+dy,z-i);
                    if (terminal!=null && terminal.online()) served++;
                }
                return served>=28 && served<=32;
            },ok->{
                check(ok,"the foreign controller grants channels to remote terminals and leaves excess demand offline");
                done.run();
            });
        });
    }
}
