package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.concurrent.CompletableFuture;

/** A real terminal and player in the first world, all production in the second. */
record LatticeRemoteTests(SelfTest test,World home,World peer,int x,int y,int z,PretendPlayer player) {
    private static final String PRISM="Lattice_Prism", BLUE="Ingredient_Crystal_Blue", CYAN="Ingredient_Crystal_Cyan";
    private static final String[] STATIONS={"Pattern_Terminal","Pattern_Provider","Assembler","Crafting_Storage_1K"};
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice remote • "+what); }
    private Device station(int i) { return Device.at(peer,x-1,y,z-i); }
    private Device terminal() { return Device.at(home,x-1,y,z-1); }
    private ItemPort storage() { return Device.at(home,x+2,y,z).port(Direction.UP); }
    private int count(String id) {
        var found=storage().extract(99,s->s.getItemId().equals(id),true);
        return ItemStack.isEmpty(found) ? 0 : found.getQuantity();
    }
    private boolean build(boolean add) {
        for (int i=0;i<STATIONS.length;i++) {
            if (!add && Blocks.type(peer,x-1,y,z-1-i)==BlockType.EMPTY) continue;
            if (!Blocks.place(peer,x-1,y,z-1-i,add ? "Lattice_"+STATIONS[i] : "air",Direction.UP)) return false;
        }
        return true;
    }
    void run(Runnable done) {
        var line=CompletableFuture.supplyAsync(()->build(true),peer);
        check(Blocks.place(home,x-1,y,z-1,"Lattice_Terminal",Direction.UP)
            && Blocks.place(home,x+3,y,z,"Lattice_Drive",Direction.UP),"fit terminal and local input drive");
        String recipe=MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->
            r.getPrimaryOutput()!=null && PRISM.equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
            .findFirst().orElseThrow().getId();
        test.when(()->line.isDone() && terminal()!=null && terminal().online(),100,()->{
            var drive=Device.at(home,x+3,y,z);
            if (!check(line.getNow(false) && drive!=null && terminal()!=null,"physical provider and processor across the link")) {
                clear(done); return;
            }
            drive.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            drive.changed();
            PeerWorld.await(test,peer,120,()->{
                var encoder=station(1);
                var provider=station(2);
                if (encoder==null || provider==null || !encoder.online() || !station(4).online()) return null;
                encoder.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Blank_Pattern"),false);
                boolean ok=Crafting.encode(encoder,recipe)
                    && Containers.move(encoder.result(),(short)0,provider.bays(),(short)0,1)==1;
                provider.changed();
                return ok;
            },ok->{
                check(ok,"encode on the far side");
                test.when(()->Crafting.craftable(terminal()).containsKey(recipe),100,()->{
                    var sent=Crafting.request(terminal(),recipe,1);
                    if (!check(sent.startsWith("Sent "),"ask a remote processor for a missing product ("+sent+")")) {
                        clear(done); return;
                    }
                    PeerWorld.await(test,peer,80,()->station(4).pending()==1 ? true : null,waiting->{
                        check(waiting,"the far CPU waits for its inputs");
                        select(done);
                    });
                });
            });
        });
    }
    private void select(Runnable done) {
        player.stand(x-1.5,y+1,z-2.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(home,x-1,y,z-1)));
        for (int i=1;i<=3;i++) test.later(i*5,()->player.click("Source"));
        test.later(20,()->{
            check(player.text("SourceText").equals("Jobs") && player.slots("Index").contains("1 "+PRISM),
                "the home terminal lists the active job in the other world");
            player.click("Index",0,false);
        });
        test.later(25,()->{
            check(player.text("Summary").contains("farshore") && player.text("Detail").contains("1 batches"),
                "select a remote processor by world and position ("+player.text("Summary")+")");
            player.click("Mode");
        });
        test.later(30,()->PeerWorld.await(test,peer,80,()->station(4).jobSuspended() ? true : null,held->{
            check(held,"suspend the remote job on its own world");
            test.when(()->player.text("ModeText").equals("Resume job"),50,()->{
                check(player.text("ModeText").equals("Resume job"),"remote suspension visible at home");
                player.click("Reset");
            });
        }));
        test.later(50,()->PeerWorld.await(test,peer,130,()->station(4).pending()==0 ? true : null,idle->{
            check(idle && count(PRISM)==0,"cancel the waiting order without creating any items");
            request(done);
        }));
    }
    private void request(Runnable done) {
        player.orderNotices.clear();
        check(storage().insert(new ItemStack(BLUE,2),false)==2 && storage().insert(new ItemStack(CYAN,2),false)==2,
            "supply two batches from the home grid");
        player.click("Action");
        test.later(6,()->player.click("Index",0,false));
        test.later(12,()->player.click("Plus"));
        test.later(18,()->player.click("Action"));
        test.later(23,()->test.when(()->count(PRISM)==8,140,()->{
            check(count(PRISM)==8 && count(BLUE)==0 && count(CYAN)==0,
                "two remote batches consume four crystals and return eight prisms ("+player.text("Reply")+")");
            player.dismiss();
            check(player.orderNotices.size()==1 && player.orderNotices.getFirst().startsWith("2 batches"),
                "farshore processor notifies only the requester back home "+player.orderNotices);
            var result=storage().extract(32,s->s.getItemId().equals(PRISM),false);
            check(!ItemStack.isEmpty(result) && result.getQuantity()==8 && count(PRISM)==0,"collect exactly once");
            split(done);
        }));
    }

    private Device local(int index) { return Device.at(home,x-1,y,z-index); }
    private boolean connected() {
        return "Linked across worlds".equals(Device.at(home,x,y,z).status()) && terminal()!=null && terminal().online();
    }
    private void split(Runnable done) {
        String id=Crafting.craftable(terminal()).keySet().iterator().next();
        var moving=CompletableFuture.supplyAsync(()->{
            station(2).configure(Direction.DOWN,null,5,0);
            return Blocks.place(peer,x-1,y,z-4,"air",Direction.UP);
        },peer);
        check(Blocks.place(home,x-1,y,z-2,"Lattice_Crafting_Storage_1K",Direction.UP),"move only the CPU to the home world");
        test.when(()->moving.isDone() && connected() && local(2).online() && Crafting.craftable(terminal()).containsKey(id),160,()->{
            if (!check(moving.getNow(false) && local(2).online() && storage().insert(new ItemStack(BLUE,2),false)==2
                    && storage().insert(new ItemStack(CYAN,2),false)==2,"reconnect the split workshop and fund two batches")) {
                clear(done);
                return;
            }
            var status=Crafting.request(terminal(),id,2);
            check(status.startsWith("Queued"),"queue on a home CPU using the far provider and assembler ("+status+")");
            PeerWorld.await(test,peer,130,()->station(2).status().startsWith("Waiting") ? true : null,locked->{
                check(locked && local(2).pending()==1 && local(2).reserved(new ItemStack(PRISM))==4,
                    "a remote pulse lock permits exactly one local operation ("+local(2).status()+")");
                var extracted=CompletableFuture.supplyAsync(()->{
                    var machine=station(2);
                    var pattern=machine.bays().getItemStack((short)0);
                    machine.bays().clear();
                    machine.configure(Direction.DOWN,null,0,0);
                    return pattern;
                },peer);
                test.when(()->extracted.isDone() && !Crafting.craftable(terminal()).containsKey(id),100,()->{
                    check(local(2).pending()==1 && count(PRISM)==0 && local(2).reserved(new ItemStack(BLUE))==1,
                        "removing a peer pattern pauses a paid order");
                    var pattern=extracted.getNow(null);
                    CompletableFuture.runAsync(()->{
                        station(2).bays().setItemStackForSlot((short)0,pattern,false);
                        station(2).changed();
                    },peer);
                    test.when(()->count(PRISM)==8,120,()->{
                        check(count(PRISM)==8 && count(BLUE)==0 && count(CYAN)==0 && local(2).pending()==0,
                            "restoring the far instruction releases both local results exactly once");
                        storage().extract(8,s->s.getItemId().equals(PRISM),false);
                        paired(id,done);
                    });
                });
            });
        });
    }

    private void paired(String id,Runnable done) {
        check(Blocks.place(home,x-1,y,z-3,"Lattice_Crafting_Accelerator",Direction.UP)
            && Blocks.place(home,x-1,y,z-4,"Lattice_Assembler",Direction.UP),"add a second thread and a local assembler");
        test.when(()->connected() && local(2).craftingThreads()==2 && local(4).online()
            && Crafting.craftable(terminal()).containsKey(id),160,()->{
            if (!check(local(2).craftingThreads()==2 && storage().insert(new ItemStack(BLUE,2),false)==2
                && storage().insert(new ItemStack(CYAN,2),false)==2,"supply two simultaneous assembly steps")) {
                Blocks.place(home,x-1,y,z-4,"air",Direction.UP);
                clear(done);
                return;
            }
            var request=Crafting.request(terminal(),id,2);
            check(request.startsWith("Queued"),"launch both threads "+request);
            boolean[] localWorked={false},remoteWorked={false};
            PeerWorld.await(test,peer,90,()->{
                var head=station(3);
                return head!=null && head.processingSteps()>0 && head.processingSteps()<100 ? true : null;
            },active->remoteWorked[0]=active);
            test.when(()->{
                localWorked[0]|=local(4).processingSteps()>0 && local(4).processingSteps()<100;
                return count(PRISM)==8 && remoteWorked[0];
            },140,()->{
                check(localWorked[0] && remoteWorked[0],"both worlds contribute to one two-thread order");
                check(count(PRISM)==8 && count(BLUE)==0 && count(CYAN)==0 && local(2).pending()==0,
                    "both finished steps committed exactly once");
                storage().extract(8,s->s.getItemId().equals(PRISM),false);
                Blocks.place(home,x-1,y,z-4,"air",Direction.UP);
                reverse(id,done);
            });
        });
    }

    private void reverse(String id,Runnable done) {
        var move=CompletableFuture.supplyAsync(()->{
            var provider=station(2);
            var pattern=provider.bays().getItemStack((short)0);
            provider.bays().clear();
            provider.changed();
            if (!Blocks.place(peer,x-1,y,z-2,"Lattice_Crafting_Storage_1K",Direction.UP)
                    || !Blocks.place(peer,x-1,y,z-3,"air",Direction.UP)) return null;
            return pattern;
        },peer);
        check(Blocks.place(home,x-1,y,z-2,"Lattice_Pattern_Provider",Direction.UP)
            && Blocks.place(home,x-1,y,z-3,"Lattice_Assembler",Direction.UP),"move the CPU to the far side and keep all instructions at home");
        test.when(()->move.isDone() && connected() && local(2).online() && local(3).online(),160,()->{
            var pattern=move.getNow(null);
            if (!check(!ItemStack.isEmpty(pattern),"transfer the encoded instruction once")) { clear(done); return; }
            local(2).bays().setItemStackForSlot((short)0,pattern,false);
            local(2).changed();
            test.later(22,()->{
                check(storage().insert(new ItemStack(BLUE),false)==1 && storage().insert(new ItemStack(CYAN),false)==1,
                    "insert one fresh batch");
                var result=Crafting.request(terminal(),id,1);
                check(result.startsWith("Sent "),"send a local pattern to the other world's processor ("+result+")");
                boolean[] pressing={false};
                test.when(()->{
                    var head=local(3);
                    if (head!=null && head.processingSteps()>0 && head.processingSteps()<100 && count(PRISM)==0)
                        pressing[0]=true;
                    return count(PRISM)==4 && "Printing".equals(Blocks.state(home,x-1,y,z-3));
                },150,()->{
                    check(pressing[0],"home head advances before a remote processor can deliver the product");
                    check(count(PRISM)==4 && count(BLUE)==0 && count(CYAN)==0,"far CPU uses the home provider and home assembler");
                    check("Printing".equals(Blocks.state(home,x-1,y,z-3)),"the home assembler lights for a remote CPU");
                    storage().extract(4,s->s.getItemId().equals(PRISM),false);
                    new LatticeLinkedProcessTests(test,home,peer,x,y,z,()->clear(done)).run();
                });
            });
        });
    }

    private void clear(Runnable done) {
        var removed=CompletableFuture.supplyAsync(()->build(false),peer);
        for (int i=1;i<=3;i++) Blocks.place(home,x-1,y,z-i,"air",Direction.UP);
        Blocks.place(home,x+3,y,z,"air",Direction.UP);
        test.when(()->removed.isDone() && Device.at(home,x,y,z).status().equals("Linked across worlds"),120,()->{
            check(removed.getNow(false) && Device.at(home,x,y,z).status().equals("Linked across worlds"),"disconnect remote workshop");
            done.run();
        });
    }
}
