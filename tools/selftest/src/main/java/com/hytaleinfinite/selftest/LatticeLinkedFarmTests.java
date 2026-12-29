package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** A home emitter receives an order from the other world and supplies a physical process there. */
record LatticeLinkedFarmTests(SelfTest test,World home,World peer,int x,int y,int z,Runnable done) {
    private static final short ZERO=0;
    private static final ItemStack IN=new ItemStack("Ingredient_Bar_Copper").withMetadata("Order",Codec.INTEGER,188);
    private static final ItemStack OUT=new ItemStack("Ingredient_Bar_Gold").withMetadata("Order",Codec.INTEGER,188);
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice linked farm • "+text); }
    private Device provider() { return Device.at(home,x-1,y,z-2); }
    private Device terminal() { return Device.at(home,x-1,y,z-1); }
    private Device cpu() { return Device.at(peer,x-1,y,z-2); }
    private Device socket() { return Device.at(home,x,y,z); }
    private Device access() { return Device.at(home,x+2,y,z); }
    private ItemPort machine() { return ItemLookup.find(home,x-2,y,z-2,Direction.UP); }
    private ItemPort store() { return access().port(Direction.UP); }
    private int count(ItemPort port,ItemStack key,boolean take) {
        var found=port.extract(99,key::isStackableWith,!take);
        return ItemStack.isEmpty(found) ? 0 : found.getQuantity();
    }
    private Device emitter() { return Device.at(home,x-1,y,z-3); }
    private boolean linked() { return "Linked across worlds".equals(socket().status()); }
    void run() {
        if (!check(Blocks.place(home,x-1,y,z-3,"Lattice_Level_Emitter",Direction.UP),"replace assembler with a home emitter")) {
            done.run(); return;
        }
        test.later(8,()->{
            emitter().card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Crafting_Card"),false);
            emitter().configure(Direction.UP,IN,0,1);
            test.when(()->linked() && emitter().online() && !Crafting.emitterOrder(emitter()).isEmpty(),150,()->test.later(15,this::order));
        });
    }

    private void order() {
        String key=Crafting.emitterOrder(emitter());
        if (!check(store().insert(IN.withQuantity(2),false)==2 && Crafting.request(terminal(),key,3).startsWith("Sent "),
                "two existing items, request three new items from the remote CPU")) { done.run(); return; }
        test.when(()->emitter().signal()>0,150,()->{
            check(count(store(),IN,false)==2 && store().insert(IN.withQuantity(3),true)==3 && emitter().signal()>0
                && store().insert(IN,false)==1 && count(store(),IN,false)==2,"ignore old stock and previews, receive just one");
            PeerWorld.await(test,peer,100,()->cpu().reserved(IN)==1 && cpu().pending()==3 ? true : null,ok->{
                if (!check(ok,"one new unit in the far CPU")) { done.run(); return; }
                var crystal=socket().port(Direction.UP).extract(1,s->true,false);
                test.later(16,()->{
                    check(!ItemStack.isEmpty(crystal) && emitter().signal()==0 && !linked(),"disconnect drops the farm signal");
                    socket().port(Direction.UP).insert(crystal,false);
                    test.when(()->linked() && emitter().signal()>0,180,()->{
                        check(store().insert(IN.withQuantity(3),false)==3 && emitter().signal()==0,
                            "two owed items and one excess stop the signal");
                        test.when(()->count(store(),IN,false)==6,120,()->{
                            check(count(store(),IN,true)==6,"old two plus four new physical deposits");
                            subOrder();
                        });
                    });
                });
            });
        });
    }

    private void subOrder() {
        var pattern=CompletableFuture.supplyAsync(()->{
            var encoder=Device.at(peer,x-1,y,z-1);
            encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"),false);
            if (!Crafting.encodeProcess(encoder,List.of(IN),List.of(OUT))) return null;
            var item=encoder.result().getItemStack(ZERO);
            encoder.result().clear();
            encoder.changed();
            return item;
        },peer);
        test.when(pattern::isDone,100,()->{
            var item=pattern.getNow(null);
            if (!check(!ItemStack.isEmpty(item),"encode one remote farm intermediate")) { done.run(); return; }
            provider().bays().setItemStackForSlot((short)1,item,false);
            provider().changed();
            String key=item.getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
            test.later(16,()->{
                if (!check(Crafting.request(terminal(),key,1).startsWith("Sent "),"send process requiring the farm to far CPU")) {
                    done.run(); return;
                }
                test.when(()->emitter().signal()>0,140,()->{
                    check(store().insert(IN,false)==1 && emitter().signal()==0,"fulfill intermediate only");
                    test.when(()->count(machine(),IN,false)==1,160,()->{
                        check(count(machine(),IN,true)==1 && provider().port(Direction.UP).insert(OUT,false)==1,
                            "pay the machine with exactly that intermediate");
                        test.when(()->count(store(),OUT,false)==1,140,()->{
                            check(count(store(),OUT,true)==1 && count(store(),IN,false)==0 && emitter().signal()==0,
                                "one finished product and no extra material");
                            liquid();
                        });
                    });
                });
            });
        });
    }

    private Device watcher() { return Device.at(home,x-2,y,z-3); }
    private Device twin() { return Device.at(peer,x-1,y,z-3); }

    private void twins() {
        emitter().configure(Direction.UP,IN,0,1);
        if (!check(Blocks.place(home,x-2,y,z-3,"Lattice_Level_Emitter",Direction.UP),"add remote job monitor")) {
            done.run(); return;
        }
        watcher().card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Crafting_Card"),false);
        watcher().configure(Direction.UP,IN,0,0);
        var built=CompletableFuture.supplyAsync(()->{
            if (!Blocks.place(peer,x-1,y,z-3,"Lattice_Level_Emitter",Direction.UP)) return false;
            twin().card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Crafting_Card"),false);
            twin().configure(Direction.UP,IN,0,1);
            return true;
        },peer);
        test.when(built::isDone,100,()->{
            if (!check(built.getNow(false),"fit an identical farm at the same coordinates")) { done.run(); return; }
            test.when(()->linked() && Crafting.craftable(terminal()).values().stream().filter(IN::equals).count()==2,150,()->{
                var key=Crafting.emitterOrder(emitter());
                if (!check(Crafting.craftable(terminal()).values().stream().filter(IN::equals).count()==2
                        && Crafting.request(terminal(),key,1).startsWith("Sent "),"distinct orders for identical sites")) {
                    done.run(); return;
                }
                test.when(()->emitter().signal()>0 && watcher().signal()>0,120,()->{
                    PeerWorld.await(test,peer,60,()->cpu().pending()>0 ? twin().signal()==0 : null,quiet->{
                        if (!check(quiet && emitter().signal()>0 && watcher().signal()>0,
                                "only the addressed farm runs, local monitor sees far CPU")) { done.run(); return; }
                        watcher().watchIncoming(true);
                        test.when(()->watcher().signal()>0,85,this::remoteDemand);
                    });
                });
            });
        });
    }

    private void remoteDemand() {
        if (!check(watcher().signal()>0 && watcher().status().equals("Awaiting delivery"),
                "delivery monitor follows remote CPU")) { done.run(); return; }
        PeerWorld.await(test,peer,80,()->{
            if (twin().signal()>0) return true;
            twin().watchIncoming(true);
            return null;
        },shared->{
            if (!check(shared && emitter().signal()>0 && watcher().signal()>0,
                    "opt in second farm to the same outstanding delivery")) { done.run(); return; }
            emitter().watchIncoming(true);
            watcher().configure(Direction.UP,OUT,0,0);
            test.when(()->emitter().signal()>0 && watcher().signal()==0,60,()->{
                check(emitter().signal()>0 && watcher().signal()==0 && store().insert(IN,false)==1,
                    "unrelated sample is quiet while delivery remains open");
                check(emitter().signal()==0,"shared output stops before a second linked delivery can enter");
                test.when(()->count(store(),IN,false)==1,130,()->{
                    check(count(store(),IN,true)==1 && emitter().signal()==0,"one call across two identical farms");
                    PeerWorld.await(test,peer,80,()->twin().signal()==0 ? true : null,quiet->{
                        check(quiet,"shared signal releases when the original farm delivers");
                        done.run();
                    });
                });
            });
        });
    }

    private void liquid() {
        emitter().configure(Direction.UP,new ItemStack("Infinite_Canister_Water"),0,1);
        test.later(18,()->{
            var tank=access().fluidPort(Direction.UP);
            var water=Crafting.fluidSample("Water",1);
            if (!check(tank.amount()==0 && Crafting.request(terminal(),Crafting.emitterOrder(emitter()),2).startsWith("Sent "),
                    "request two liquid lots")) { done.run(); return; }
            test.when(()->emitter().signal()>0,150,()->{
                check(tank.insert("Water",641,false)==641 && tank.amount()==0,"deposit 641 mB towards a remote order");
                PeerWorld.await(test,peer,120,()->cpu().reserved(water)==641 ? Crafting.cancelJob(cpu()) : null,cancelled->{
                    check(cancelled,"cancel from the CPU side");
                    test.when(()->emitter().signal()==0 && tank.amount()==641,140,()->{
                        check(tank.extract("Water",2000,false)==641 && tank.amount()==0,"return exactly 641 mB on cancellation");
                        twins();
                    });
                });
            });
        });
    }
}
