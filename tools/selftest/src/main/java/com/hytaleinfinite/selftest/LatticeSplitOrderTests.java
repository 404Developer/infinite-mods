package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.PatternDispatch;
import java.util.List;
import java.util.UUID;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Both CPUs and the initial storage are on farshore. Two providers owe
 * different tagged bars and the same fluid at different quantities. Save the
 * key separately while the providers are collecting the second returns. */
record LatticeSplitOrderTests(SelfTest test,World home,int x,int y,int z,boolean dismantle) {
    LatticeSplitOrderTests(SelfTest test,World home,int x,int y,int z) { this(test,home,x,y,z,false); }
    private static final int WEST=-1, EAST=1;
    private static final short BAY=0;
    private World peer() { return Universe.get().getWorld("farshore"); }
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice split orders • "+label); }
    private Device link() { return Device.at(home,x,y,z); }
    private Device terminal() { return Device.at(home,x-1,y,z-1); }
    private Device provider(int side) { return Device.at(home,x+side,y,z-2); }
    private Device cpu(int side) { return Device.at(peer(),x+side,y,z-1); }
    private Device outlet() { return Device.at(home,x+2,y,z); }
    private ItemPort machine(int side) { return ItemLookup.find(home,x+2*side,y,z-2,UP); }
    private ItemPort locker() { return ItemLookup.find(home,x-3,y,z-2,UP); }
    private boolean linked() { return "Linked across worlds".equals(link().status()); }
    private ItemStack in(int side) {
        return new ItemStack("Ingredient_Bar_Copper",side==WEST ? 2 : 3).withMetadata("Order",Codec.INTEGER,side+50);
    }
    private ItemStack out(int side) {
        return new ItemStack("Ingredient_Bar_Gold").withMetadata("Order",Codec.INTEGER,side+50);
    }
    private int volume(int side) { return side==WEST ? 375 : 625; }
    private int count(ItemPort port,ItemStack key,boolean take) {
        var item=port.extract(99,key::isStackableWith,!take);
        return ItemStack.isEmpty(item) ? 0 : item.getQuantity();
    }
    private int stock(ItemStack key) { return count(outlet().port(UP),key,false); }

    void run(boolean resume,Runnable done) {
        var ring=new LatticeWorldTests(test,home,x,y,z,null);
        var key=new ItemStack("Lattice_Entangled_Singularity").withMetadata("LatticePair",Codec.STRING,UUID.randomUUID().toString());
        if (!resume) {
            check(ring.build(home) && Blocks.place(home,x-1,y,z-1,"Lattice_Pattern_Terminal",UP)
                && Blocks.place(home,x+1,y,z-1,"Lattice_Glass_Cable",UP)
                && Blocks.place(home,x-3,y,z-2,"Lattice_Sky_Stone_Chest",UP),"home workshop and key locker");
            for (int side:new int[]{WEST,EAST}) check(Blocks.place(home,x+side,y,z-2,"Lattice_Pattern_Provider",UP)
                && Blocks.place(home,x+2*side,y,z-2,"Lattice_Sky_Stone_Chest",UP),"separate machine "+side);
        }
        var peerReady=PeerWorld.prepare(peer(),x,y,z,()->resume || ring.build(peer())
            && Blocks.place(peer(),x-1,y,z-1,"Lattice_Crafting_Storage_1K",UP)
            && Blocks.place(peer(),x+1,y,z-1,"Lattice_Crafting_Storage_4K",UP)
            && ring.install(peer(),key));
        test.when(()->peerReady.isDone() && link()!=null && provider(WEST)!=null && provider(WEST).online(),300,()->{
            if (!check(peerReady.getNow(false),"load separate CPU and storage world")) { done.run(); return; }
            if (resume) {
                if (dismantle) recoverAfterBreak(done);
                else restore(done);
                return;
            }
            check(link().port(UP).insert(key,false)==1,"pair workshop and CPU worlds");
            test.when(()->linked() && terminal().online() && provider(EAST).online(),140,()->{
                for (int side:new int[]{WEST,EAST}) {
                    terminal().bays().setItemStackForSlot(BAY,new ItemStack("Lattice_Blank_Pattern"),false);
                    check(Crafting.encodeProcess(terminal(),List.of(in(side)),List.of(out(side).withQuantity(2),
                        Crafting.fluidSample("Water",volume(side)))),"encode distinct bill "+side);
                    var paper=terminal().result().getItemStack(BAY);
                    terminal().result().clear();
                    terminal().changed();
                    provider(side).bays().setItemStackForSlot(BAY,paper,false);
                    provider(side).configure(side==WEST ? Direction.WEST : Direction.EAST,null,4,0);
                    check(outlet().port(UP).insert(in(side),false)==in(side).getQuantity(),"fund bill "+side);
                }
                test.later(10,()->{
                    unrelatedBuild(24);
                    test.later(10,()->dispatch(WEST,()->dispatch(EAST,()->disconnect(done))));
                });
            });
        });
    }

    // This fibre never touches either ring. A build on another circuit must
    // not prevent a player from seeing a remote CPU or lose its mailbox.
    private void unrelatedBuild(int ticks) {
        if (ticks<=0) return;
        Blocks.place(home,x+5,y,z-4,(ticks&1)==0 ? "Lattice_Power_Fibre" : "air",UP);
        test.later(1,()->unrelatedBuild(ticks-1));
    }

    private void dispatch(int side,Runnable done) { dispatch(side,null,done); }

    private void dispatch(int side,Ordinary ordinary,Runnable done) {
        if (!dismantle) check(machine(side).insert(out(side),false)==1,"hold the delivery behind an older product "+side);
        var recipe=provider(side).bays().getItemStack(BAY).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        var screen=ordinary==null ? terminal() : ordinary.screen();
        var reply=Crafting.request(screen,recipe,1);
        if (!check(reply.startsWith("Sent "),"start "+side+" ("+reply+" / "+link().status()+" / "+screen.networkStatus()+")")) { done.run(); return; }
        if (dismantle) { collect(side,done); return; }
        var queued=new java.util.concurrent.atomic.AtomicReference<Device>();
        PeerWorld.await(test,peer(),150,()->cpu(side).pending()==1 && cpu(side).awaiting(out(side))==2
            && cpu(side).reserved(in(side))==0 ? queued.compareAndSet(null,LatticeNodeTests.roundTrip(cpu(side))) : null,ready->{
            var before=LatticeNodeTests.roundTrip(provider(side));
            if (!check(ready && queued.get()!=null && count(machine(side),in(side),false)==0 && count(machine(side),out(side),true)==1,
                "saved paid order before dispatch "+side)) { done.run(); return; }
            test.when(()->count(machine(side),in(side),false)>0,140,()->{
                if (side==WEST) {
                    check(count(machine(side),in(side),true)==2,"restore the empty pre-dispatch workshop");
                    LatticeNodeTests.install(home,x+side,y,z-2,before);
                    if (ordinary==null) collect(side,done);
                    else test.later(48,()->ordinary.collect(side,done));
                } else {
                    if (ordinary!=null) {
                        check(count(machine(side),in(side),true)==3,"ordinary machine already consumed three bars");
                        ordinary.queuedEast=LatticeNodeTests.roundTrip(queued.get());
                    }
                    var reload=java.util.concurrent.CompletableFuture.runAsync(
                        ()->LatticeNodeTests.install(peer(),x+side,y,z-1,queued.get()),peer());
                    test.when(reload::isDone,100,()->{
                        if (ordinary==null) test.later(16,()->collect(side,done));
                        else test.later(48,()->ordinary.collect(side,done));
                    });
                }
            });
        });
    }

    private void collect(int side,Runnable done) {
        test.when(()->count(machine(side),in(side),false)>0 && linked() && provider(side).online(),140,()->{
            check(count(machine(side),in(side),true)==in(side).getQuantity() && stock(in(side))==0,
                "one exact tagged payment "+side);
            check(provider(side).port(UP).insert(out(side),false)==1,"first tagged return "+side);
            done.run();
        });
    }

    private boolean held() {
        var a=cpu(WEST);
        var b=cpu(EAST);
        return a!=null && b!=null && a.online() && b.online() && a.pending()==1 && b.pending()==1
            && a.reserved(out(WEST))==1 && b.reserved(out(EAST))==1
            && a.reserved(out(EAST))==0 && b.reserved(out(WEST))==0;
    }

    private void disconnect(Runnable done) {
        PeerWorld.await(test,peer(),140,()->held() ? true : null,ready->{
            check(ready,"two processors hold distinct partial returns");
            // The linked controller-free networks already have eight consumers.
            check(Blocks.place(home,x-1,y,z-1,"Lattice_Glass_Cable",UP)
                && Blocks.place(home,x+3,y,z,"Lattice_Drive",UP),"use the terminal channel for the machine-side Drive");
            test.when(()->Device.at(home,x+3,y,z)!=null && Device.at(home,x+3,y,z).online(),100,()->{
                var drive=Device.at(home,x+3,y,z);
                drive.bays().setItemStackForSlot(BAY,new ItemStack("Lattice_Item_Cell_1K"),false);
                drive.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
                drive.changed();
                test.when(()->linked() && outlet().online(),140,()->isolate(done));
            });
        });
    }

    private void isolate(Runnable done) {
        check(linked() && outlet().online() && provider(WEST).online() && provider(EAST).online(),
            "all eight channels online before isolation ("+link().status()+" / "+provider(WEST).networkStatus()+")");
        var key=link().port(UP).extract(1,s->true,false);
        check(!ItemStack.isEmpty(key) && locker().insert(key,false)==1,"put the removed link key in a separate chest");
        test.when(()->!linked() && provider(EAST).online() && provider(WEST).online(),100,()->{
            var spare=new ItemStack("Ingredient_Bar_Gold");
            check(provider(EAST).port(UP).insert(out(EAST),true)==1
                && provider(EAST).fluidPort(UP).insert("Water",volume(EAST),true)==volume(EAST)
                && provider(EAST).returnSlotsUsed()==0 && PatternDispatch.lock(provider(EAST))==PatternDispatch.Lock.STRICT_RETURN,
                "previewing held returns keeps the offline receipt locked without occupying a slot");
            check(provider(EAST).port(UP).insert(spare,false)==1 && count(outlet().port(UP),spare,true)==1,
                "untagged gold still reaches storage during the outage");
            // Both remaining bars and only one liquid are available during the outage.
            for (int side:new int[]{EAST,WEST}) check(provider(side).port(UP).insert(out(side),false)==1,
                "pipe the second bar back with no link "+side);
            check(provider(EAST).fluidPort(UP).insert("Water",volume(EAST),false)==volume(EAST),
                "return the eastern liquid first");
            test.later(12,()->{
                check(!linked() && stock(out(WEST))==0 && stock(out(EAST))==0 && outlet().fluidPort(UP).amount()==0
                    && provider(WEST).returnSlotsUsed()==1 && provider(EAST).returnSlotsUsed()==2,
                    "disconnect with two receipts and three buffered returns");
                if (dismantle) dismantleEast(done);
                else done.run();
            });
        });
    }

    private void dismantleEast(Runnable done) {
        var result=java.util.concurrent.CompletableFuture.supplyAsync(()->{
            var refund=new java.util.ArrayList<ItemStack>();
            return ScatterOnBreak.collect(peer(),BlockPos.pack(x+1,y,z-1),
                ()->Blocks.place(peer(),x+1,y,z-1,"air",UP),refund::add) && refund.equals(List.of(out(EAST)));
        },peer());
        test.when(result::isDone,100,()->{
            check(result.getNow(false),"dismantled owner refunds one held tagged bar");
            check(provider(EAST).returnSlotsUsed()==2 && stock(out(EAST))==0 && !linked(),
                "no cross-world release while the key is absent");
            done.run();
        });
    }

    private void recoverAfterBreak(Runnable done) {
        PeerWorld.await(test,peer(),150,()->cpu(EAST)==null && cpu(WEST)!=null && cpu(WEST).online()
            && cpu(WEST).pending()==1 && cpu(WEST).reserved(out(WEST))==1 ? true : null,ready->{
            check(ready && !linked() && provider(EAST).returnSlotsUsed()==2 && provider(WEST).returnSlotsUsed()==1,
                "one CPU and three buffered returns after restart");
            var key=locker().extract(1,s->true,false);
            if (!check(!ItemStack.isEmpty(key) && link().port(UP).insert(key,false)==1,"pair after loss of eastern CPU")) {
                done.run();
                return;
            }
            test.when(()->linked() && provider(EAST).returnSlotsUsed()==0 && provider(WEST).returnSlotsUsed()==0,150,()->{
                var tank=outlet().fluidPort(UP);
                check(linked() && provider(EAST).returnSlotsUsed()==0 && PatternDispatch.lock(provider(EAST))==PatternDispatch.Lock.OPEN
                    && stock(out(EAST))==1 && tank.amount()==volume(EAST),"unclaimed goods reach storage once ("
                    +provider(EAST).status()+", "+stock(out(EAST))+" bars, "+tank.amount()+" mB)");
                check(PatternDispatch.lock(provider(WEST))==PatternDispatch.Lock.STRICT_RETURN && stock(out(WEST))==0
                    && provider(WEST).fluidPort(UP).insert("Water",volume(WEST),false)==volume(WEST),
                    "western order still locked to its own provider");
                test.when(()->stock(out(WEST))==2,120,()->{
                    check(count(outlet().port(UP),out(WEST),true)==2 && count(outlet().port(UP),out(EAST),true)==1
                        && tank.extract("Water",2000,false)==1000 && tank.amount()==0
                        && count(machine(EAST),in(EAST),false)==0 && count(machine(WEST),in(WEST),false)==0
                        && stock(in(WEST))==0 && stock(in(EAST))==0 && stock(out(WEST))==0 && stock(out(EAST))==0,
                        "unrelated order remains payable with neither lost nor repeated outputs");
                    done.run();
                });
            });
        });
    }

    private void restore(Runnable done) {
        PeerWorld.await(test,peer(),150,()->held() ? true : null,ready->{
            check(ready && !linked() && provider(WEST).returnSlotsUsed()==1 && provider(EAST).returnSlotsUsed()==2
                && PatternDispatch.lock(provider(WEST))==PatternDispatch.Lock.STRICT_RETURN
                && provider(EAST).status().equals("Holding returns for linked CPU"),
                "both processors and three buffered returns still exist before pairing");
            check(provider(WEST).fluidPort(UP).insert("Water",125,false)==125 && provider(WEST).returnSlotsUsed()==2,
                "also buffer part of the western liquid before saving its receipt");
            var olderProvider=LatticeNodeTests.roundTrip(provider(WEST));
            var buffered=LatticeNodeTests.roundTrip(provider(EAST));
            var olderCpu=java.util.concurrent.CompletableFuture.supplyAsync(
                ()->List.of(LatticeNodeTests.roundTrip(cpu(WEST)),LatticeNodeTests.roundTrip(cpu(EAST))),peer());
            test.when(olderCpu::isDone,120,()->{
                var before=olderCpu.join();
                pair(olderProvider,before.getFirst(),buffered,before.getLast(),done);
            });
        });
    }

    private void pair(Device oldProvider,Device oldCpu,Device buffered,Device waiting,Runnable done) {
        var key=locker().extract(1,s->true,false);
        if (!check(!ItemStack.isEmpty(key) && link().port(UP).insert(key,false)==1,"pair using the original saved key")) {
            done.run();
            return;
        }
        test.when(()->linked() && provider(EAST).returnSlotsUsed()==0,130,()->{
            check(linked() && provider(EAST).returnSlotsUsed()==0,"east buffer clears on reconnect ("+link().status()
                +" / "+provider(EAST).networkStatus()+", "+provider(EAST).returnSlotsUsed()+" slots)");
            PeerWorld.await(test,peer(),120,()->cpu(EAST).pending()==0 && cpu(WEST).pending()==1
                && cpu(WEST).reserved(out(WEST))==2 ? true : null,east->{
                var tank=outlet().fluidPort(UP);
                check(east && stock(out(EAST))==2 && stock(out(WEST))==0 && tank.amount()==volume(EAST),
                    "only the eastern job has finished ("+stock(out(EAST))+" east, "+stock(out(WEST))+" west, "+tank.amount()+" mB visible)");
                restoreClosed(buffered,waiting,()->rollBackOneSide(oldProvider,oldCpu,done));
            });
        });
    }

    // The eastern order has no live ticket left on either side. Replay the
    // earlier provider once, then restore the processor and its pre-payout stock.
    private void restoreClosed(Device buffered,Device waiting,Runnable done) {
        LatticeNodeTests.install(home,x+1,y,z-2,buffered);
        test.when(()->linked() && provider(EAST)==buffered && buffered.returnSlotsUsed()==0,160,()->{
            var tank=outlet().fluidPort(UP);
            check(linked() && provider(EAST)==buffered && buffered.returnSlotsUsed()==0
                && PatternDispatch.lock(buffered)==PatternDispatch.Lock.OPEN
                && stock(out(EAST))==2 && tank.amount()==volume(EAST),
                "old buffer with a completed processor has no second payout");
            check(count(outlet().port(UP),out(EAST),true)==2 && tank.extract("Water",1000,false)==volume(EAST)
                && stock(out(EAST))==0 && tank.amount()==0,"reset the processor world to its earlier storage");
            var replay=java.util.concurrent.CompletableFuture.runAsync(
                ()->LatticeNodeTests.install(peer(),x+1,y,z-1,waiting),peer());
            test.when(replay::isDone,120,()->PeerWorld.await(test,peer(),170,()->cpu(EAST)==waiting
                && waiting.pending()==0 && waiting.reserved(out(EAST))==0 ? true : null,paid->{
                    check(paid && linked() && stock(out(EAST))==2 && outlet().fluidPort(UP).amount()==volume(EAST)
                        && stock(out(WEST))==0 && count(machine(EAST),in(EAST),false)==0,
                        "old processor recovers the final tagged bar and liquid without redispatch");
                    done.run();
                }));
        });
    }

    private boolean partial() {
        return cpu(WEST).online() && cpu(WEST).pending()==1 && cpu(WEST).reserved(out(WEST))==2
            && cpu(WEST).reserved(Crafting.fluidSample("Water",1))==125;
    }

    // Load only the provider's pre-transfer save, then only the CPU's. Keep
    // the same order ID and inventory on the newer side in each direction.
    private void rollBackOneSide(Device oldProvider,Device oldCpu,Runnable done) {
        LatticeNodeTests.install(home,x-1,y,z-2,oldProvider);
        test.when(()->linked() && provider(WEST)==oldProvider && oldProvider.returnSlotsUsed()==0,160,()->{
            check(linked() && provider(WEST)==oldProvider && oldProvider.returnSlotsUsed()==0 && stock(out(WEST))==0
                && outlet().fluidPort(UP).amount()==625,"older provider clears only the previously paid bar and 125 mB");
            PeerWorld.await(test,peer(),120,()->partial() ? true : null,paid->{
                check(paid,"newer processor holds both bars and 125 mB exactly once");
                var loaded=java.util.concurrent.CompletableFuture.runAsync(
                    ()->LatticeNodeTests.install(peer(),x-1,y,z-1,oldCpu),peer());
                test.when(loaded::isDone,120,()->PeerWorld.await(test,peer(),180,
                    ()->cpu(WEST)==oldCpu && partial() ? true : null,restored->{
                        check(restored && linked() && stock(out(WEST))==0 && outlet().fluidPort(UP).amount()==625,
                            "older processor reconciles the tagged bar and partial liquid from the newer provider");
                        finishWestern(done);
                    }));
            });
        });
    }

    private void finishWestern(Runnable done) {
        var tank=outlet().fluidPort(UP);
        check(provider(WEST).fluidPort(UP).insert("Water",volume(WEST)-125,false)==volume(WEST)-125,
            "deliver the final western liquid");
        test.when(()->stock(out(WEST))==2 && stock(out(EAST))==2 && tank.amount()==1000,120,()->{
            for (int side:new int[]{WEST,EAST}) check(count(machine(side),in(side),false)==0
                && stock(in(side))==0 && count(outlet().port(UP),out(side),true)==2
                && stock(out(side))==0 && provider(side).returnSlotsUsed()==0,"exact payout without repeat dispatch "+side);
            check(tank.extract("Water",1500,false)==1000 && tank.amount()==0,"one bucket across both orders");
            PeerWorld.await(test,peer(),90,()->cpu(WEST).pending()==0 && cpu(EAST).pending()==0
                && cpu(WEST).reserved(out(WEST))==0 && cpu(EAST).reserved(out(EAST))==0 ? true : null,empty->{
                check(empty && PatternDispatch.lock(provider(EAST))==PatternDispatch.Lock.OPEN
                    && PatternDispatch.lock(provider(WEST))==PatternDispatch.Lock.OPEN,
                    "both orders settled separately without held stock");
                new Ordinary().start(done);
            });
        });
    }

    /** Switch the same pair of providers back to ordinary operation. Taking
     * each input before the CPU rollback simulates a machine that already ran. */
    private final class Ordinary {
        private Device queuedEast,beforeWest;
        Device screen() { return Device.at(home,x+3,y,z); }

        void start(Runnable done) {
            if (!check(Blocks.place(home,x+3,y,z,"Lattice_Pattern_Terminal",UP),"replace empty workshop drive with terminal")) {
                done.run();
                return;
            }
            test.when(()->linked() && screen()!=null && screen().online() && outlet().online(),150,()->{
                for (int side:new int[]{WEST,EAST}) {
                    provider(side).configure(side==WEST ? Direction.WEST : Direction.EAST,null,0,0);
                    check(PatternDispatch.lock(provider(side))==PatternDispatch.Lock.OPEN
                        && outlet().port(UP).insert(in(side),false)==in(side).getQuantity(),"fund ordinary bill "+side);
                }
                test.later(12,()->dispatch(WEST,this,()->dispatch(EAST,this,()->finish(done))));
            });
        }

        void collect(int side,Runnable done) {
            int n=count(machine(side),in(side),true);
            check(n==(side==WEST ? 2 : 0) && stock(in(side))==0,
                "only an older workshop needs its original delivery "+side+" received "+n);
            if (side==WEST) beforeWest=LatticeNodeTests.roundTrip(provider(side));
            check(provider(side).port(UP).insert(out(side),false)==1,"first ordinary return "+side);
            done.run();
        }

        void finish(Runnable done) {
            PeerWorld.await(test,peer(),140,()->held() ? true : null,ready->{
                if (!check(ready && beforeWest!=null && queuedEast!=null,"separate ordinary receipts in both processors")) {
                    done.run();
                    return;
                }
                LatticeNodeTests.install(home,x+WEST,y,z-2,beforeWest);
                LatticeNodeTests.install(home,x+EAST,y,z-2,LatticeNodeTests.roundTrip(provider(EAST)));
                var restored=java.util.concurrent.CompletableFuture.runAsync(
                    ()->LatticeNodeTests.install(peer(),x+EAST,y,z-1,queuedEast),peer());
                test.when(restored::isDone,120,()->test.later(20,()->PeerWorld.await(test,peer(),140,
                    ()->held() ? true : null,ok->{
                        check(ok,"older processor recovers the returned bar and older provider recognizes payment");
                        finishReturns(done);
                    })));
            });
        }

        private void finishReturns(Runnable done) {
            for (int side:new int[]{WEST,EAST}) {
                check(count(machine(side),in(side),false)==0,"partial return never repeats input "+side);
                check(provider(side).fluidPort(UP).insert("Water",volume(side),false)==volume(side),
                    "return ordinary fluid "+side);
                check(machine(side).insert(out(side),false)==1,"machine supplies the remaining bar "+side);
            }
            test.when(()->stock(out(WEST))>=2 && stock(out(EAST))>=2 && outlet().fluidPort(UP).amount()>=1000,250,()->{
                check(stock(out(WEST))==2 && stock(out(EAST))==2 && stock(in(WEST))==0 && stock(in(EAST))==0
                    && count(machine(WEST),in(WEST),false)==0 && count(machine(EAST),in(EAST),false)==0,
                    "four ordinary tagged products for five bars");
                var tank=outlet().fluidPort(UP);
                check(tank.extract("Water",2000,false)==1000 && tank.amount()==0,"one bucket after ordinary receipts");
                done.run();
            });
        }
    }
}
