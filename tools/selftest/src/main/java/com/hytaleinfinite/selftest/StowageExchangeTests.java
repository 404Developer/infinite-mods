package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.ResourceStack;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Exercise the actual Quantum Link on two owning world threads. The home
 * sockets face the two armed stores from A05. No sleeps or peer-world calls
 * from a foreign thread, including the receiving callback. */
final class StowageExchangeTests {
    private static final String NAME="Stowage_Exchange";
    private static final int X=2075,Y=208,Z=2066;
    private final World home;
    private final boolean resume;
    private final BiConsumer<Boolean,String> check;
    private final Consumer<String> log;
    private final ItemStack key=new ItemStack("Lattice_Entangled_Singularity")
        .withMetadata("LatticePair",Codec.STRING,UUID.randomUUID().toString());
    private CompletableFuture<Boolean> ready;
    private CompletableFuture<Result> payment;
    private World peer;
    private int first=-1;

    StowageExchangeTests(World home,boolean resume,BiConsumer<Boolean,String> check,Consumer<String> log) {
        this.home=home;
        this.resume=resume;
        this.check=check;
        this.log=log;
    }

    private void put(World w,int x,int y,int z,String id) {
        if (!Blocks.place(w,X+x,Y+y,Z+z,id,Direction.UP)) throw new AssertionError("A06 place "+id+" at "+x+","+y+","+z);
    }
    private Device ring(World w) { return Device.at(w,X,Y,Z); }

    private boolean build(World w) {
        if (resume) return ring(w)!=null;
        for (int x=-1;x<=1;x++) for (int y=-1;y<=1;y++)
            put(w,x,y,0,x==0 && y==0?"Lattice_Quantum_Link":"Lattice_Quantum_Ring");
        put(w,2,0,0,"Lattice_Creative_Energy_Cell");
        put(w,-2,0,0,"Lattice_Fluid_Tunnel");
        var socket=Device.at(w,X-2,Y,Z);
        socket.configure(Direction.NORTH,null,717,w==home?0:1);
        socket.eject(true);
        // A Kinetic tank has no reservation. Serve it from an outlet in each world.
        put(w,-2,1,0,"Lattice_Fluid_Tunnel");
        Device.at(w,X-2,Y+1,Z).configure(Direction.NORTH,null,718,1);
        if (w==home) {
            put(w,0,3,0,"Kinetic_Fluid_Tank");
            put(w,0,2,0,"Lattice_Fluid_Tunnel");
            Device.at(w,X,Y+2,Z).configure(Direction.UP,null,718,0);
            put(w,-2,-1,-1,"Rock_Stone");
            put(w,-2,0,-1,"Stowage_Field_Cistern");
            put(w,3,0,0,"Lattice_Glass_Cable");
            put(w,3,-1,0,"Lattice_Glass_Cable");
            for (int x:new int[]{0,3}) {
                put(w,x,-2,0,"Lattice_Glass_Cable");
                put(w,x,-3,0,"Lattice_Storage_Bus");
                Device.at(w,X+x,Y-3,Z).configure(Direction.DOWN,null,0,0);
            }
        }
        return ring(w).port(Direction.UP).insert(key,false)==1;
    }

    private record Result(long bars,long offer,long paid,long water,long quote,long filled,
                          int original,int refused,int accepted,int received,int calls,boolean local,
                          int plain,int plainRefused,int plainPaid) {}

    private int attempts;

    /** Refuse the first real delivery, then accept two of the seven offered. */
    private static final class Sink implements FluidPort {
        private final World owner;
        int held,calls;
        boolean local=true;
        Sink(World owner) { this.owner=owner; }
        @Override public String fluid() { return held==0?"":"Water"; }
        @Override public int amount() { return held; }
        @Override public int capacity() { return 100; }
        @Override public int insert(String id,int n,boolean preview) {
            local&=owner.isInThread();
            if (preview) return n;
            if (++calls==1) return 0;
            int receipt=Math.min(2,n);
            held+=receipt;
            return receipt;
        }
        @Override public int extract(String id,int n,boolean preview) { return 0; }
    }

    private Result exchange() {
        var link=ring(peer);
        var net=link.network();
        var copper=new ItemStack("Ore_Copper");
        var bars=ResourceStack.item(copper,7);
        var water=ResourceStack.fluid("Water",7);
        var outlet=FluidLookup.find(peer,X-2,Y,Z,Direction.NORTH);
        if (++attempts==24) throw new AssertionError("A06 bridge status "+link.status()+" tunnel "
            + Device.at(peer,X-2,Y,Z).status()+" outlet "+(outlet==null?"none":outlet.canExtract()+"/"+outlet.fluid()+"/"+outlet.amount())
            +" count "+net.stored(copper)+" liquid "+net.volume("Water"));
        var plain=FluidLookup.find(peer,X-2,Y+1,Z,Direction.NORTH);
        if (plain==null || !plain.canExtract() || plain.amount()==0) return null;
        if (outlet==null || !outlet.canExtract() || outlet.amount()==0 || net.stored(copper)==0 || net.volume("Water")==0)
            return null;
        var target=new Sink(peer);
        long count=net.stored(copper), level=net.volume("Water");
        long offer=net.transfer(link,bars,true,true), paid=net.transfer(link,bars,true,false);
        long quote=net.transfer(link,water,true,true), filled=net.transfer(link,water,true,false);
        int before=outlet.amount();
        int refused=FluidLookup.move(outlet,target,7);
        int accepted=FluidLookup.move(outlet,target,7);
        var second=new Sink(peer);
        int stock=plain.amount();
        int plainRefused=FluidLookup.move(plain,second,7);
        int plainPaid=FluidLookup.move(plain,second,7);
        return new Result(count,offer,paid,level,quote,filled,before,refused,accepted,target.held,target.calls,
            target.local && second.local && second.calls==2 && second.held==2,stock,plainRefused,plainPaid);
    }

    @SuppressWarnings("deprecation")
    boolean tick(int step) {
        if (step==0) {
            check.accept(build(home),"A06 home ring");
            var other=Universe.get().getWorld(NAME);
            var loaded=other!=null?CompletableFuture.completedFuture(other):Universe.get().addWorld(NAME,"Void",null);
            ready=loaded.thenCompose(w->PeerWorld.prepare(w,X,Y,Z,()->build(w)));
        }
        if (step>400) throw new AssertionError("A06 bridge timeout, "+ring(home).status()+", ready "+ready.isDone());
        if (!ready.isDone()) return false;
        if (peer==null) {
            peer=Universe.get().getWorld(NAME);
            check.accept(ready.join() && peer!=null && !peer.isInThread(),"A06 separate peer ready");
        }
        var source=FluidLookup.find(home,X-2,Y,Z-1,Direction.SOUTH);
        if (first<0) {
            if (!ring(home).status().equals("Linked across worlds")) return false;
            first=step;
            log.accept("A06 local counts "+ring(home).network().stored(new ItemStack("Ore_Copper"))+
                ", fluid "+ring(home).network().volume("Water")+", tunnel "+Device.at(home,X-2,Y,Z).status());
            check.accept(source!=null && (resume?source.amount()==39:source.insert("Water",41,false)==41),
                "A06 physical source before remote move");
        }
        var tank=FluidLookup.find(home,X,Y+3,Z,Direction.DOWN);
        if (step==first) {
            check.accept(tank!=null && tank.sendFluid("Water",1,n->n)==-1,"A06 the Kinetic tank has no reservation");
            check.accept(resume?tank.amount()==37:tank.insert("Water",41,false)==41,"A06 fill the Kinetic tank "+tank.amount());
        }
        if (step-first<10) return false;
        if (step-first==10) {
            var outlet=FluidLookup.find(home,X-2,Y+1,Z,Direction.NORTH);
            var sink=new Sink(home);
            int before=tank.amount();
            check.accept(outlet!=null && outlet.amount()==before,"A06 local outlet shows the Kinetic tank");
            check.accept(FluidLookup.move(outlet,sink,7)==0 && tank.amount()==before,"A06 local refusal returned "+tank.amount()+" of "+before);
            check.accept(FluidLookup.move(outlet,sink,7)==2 && sink.held==2 && tank.amount()==before-2,"A06 local tank paid two");
        }
        // Give the home world time to publish its new level to the peer.
        if (step-first<40) return false;
        if (payment==null) payment=CompletableFuture.supplyAsync(this::exchange,peer);
        if (!payment.isDone()) return false;
        var result=payment.join();
        if (result==null) { payment=null; return false; }
        log.accept("A06 Quantum Link "+result+" left "+source.amount());
        check.accept(result.bars==675 && result.offer==0 && result.paid==0,"A05 cross-world paid item space");
        check.accept(result.water==32000 && result.quote==0 && result.filled==0,"A05 cross-world paid liquid space");
        check.accept(result.local && result.calls==2 && result.refused==0 && result.accepted==2
            && result.received==2,"A06 two independent receipts on the correct thread");
        int plainStock=resume?35:39;
        check.accept(result.plain==plainStock && result.plainRefused==0 && result.plainPaid==2
            && tank.amount()==plainStock-2,"A06 remote Kinetic tank refunded, "+tank.amount()+" left");
        check.accept(result.original==(resume?39:41) && source.amount()==result.original-2,"A06 exact remote debit");
        return true;
    }
}
