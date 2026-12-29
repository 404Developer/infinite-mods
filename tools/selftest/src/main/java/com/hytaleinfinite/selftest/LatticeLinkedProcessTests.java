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

/** The machine is at home. The CPU and both storage cells are on farshore. */
record LatticeLinkedProcessTests(SelfTest test,World home,World peer,int x,int y,int z,Runnable done) {
    private static final short ZERO=0;
    private static final ItemStack IN=new ItemStack("Ingredient_Bar_Copper",2).withMetadata("Order",Codec.INTEGER,87);
    private static final ItemStack OUT=new ItemStack("Ingredient_Bar_Gold").withMetadata("Order",Codec.INTEGER,87);
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice linked process • "+text); }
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
    private String order() {
        return provider().bays().getItemStack(ZERO).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
    }
    private boolean linked() { return "Linked across worlds".equals(socket().status()); }

    void freeze() {
        check(Blocks.place(home,x-1,y,z-1,"Lattice_Terminal",Direction.UP)
            && Blocks.place(home,x-1,y,z-2,"Lattice_Pattern_Provider",Direction.UP),"prepare a home provider before shutdown");
        var build=CompletableFuture.supplyAsync(()->Blocks.place(peer,x-1,y,z-1,"Lattice_Pattern_Terminal",Direction.UP)
            && Blocks.place(peer,x-1,y,z-2,"Lattice_Crafting_Storage_1K",Direction.UP),peer);
        test.when(()->build.isDone() && linked() && provider().online(),140,()->{
            if (!check(build.getNow(false),"prepare a physical CPU in the other world")) { done.run(); return; }
            PeerWorld.await(test,peer,140,()->cpu().online() && Device.at(peer,x-1,y,z-1).online() ? true : null,
                ready->encode(true));
        });
    }

    void restore(PretendPlayer player) {
        if (player==null) { restore(); return; }
        player.stand(x-.5,y+1,z-.5);
        player.open(com.hytaleinfinite.lattice.Console.open(player.ref(),
            com.hypixel.hytale.server.core.modules.block.BlockModule.getBlockEntity(home,x-1,y,z-1)));
        for (int i=1;i<=3;i++) test.later(i*5,()->player.click("Source"));
        test.later(22,()->{
            int row=player.slots("Index").indexOf("1 "+OUT.getItemId());
            check(row>=0,"select the restored order from another world");
            if (row>=0) player.click("Index",row,false);
        });
        test.later(29,()->{
            check(player.text("CostMore").startsWith("42%") && player.text("Summary").contains("farshore"),
                "one gold returned of two plus 375 mB "+player.text("CostMore"));
            player.click("Traffic");
        });
        test.later(36,()->player.click("Action"));
        test.later(43,()->{
            var rows=player.slots("Index");
            check(rows.contains("1 "+OUT.getItemId()) && rows.stream().anyMatch(s->s.startsWith("375 ")),
                "the remote delivery still owes one bar and 375 mB "+rows);
            player.dismiss();
            test.later(5,this::restore);
        });
    }

    void restore() {
        PeerWorld.await(test,peer,140,()->cpu()!=null && cpu().online() && cpu().pending()==1 && cpu().reserved(OUT)==1 ? true : null,ok->{
            check(ok && count(machine(),IN,false)==0 && count(store(),IN,false)==0 && count(store(),OUT,false)==0,
                "the linked CPU retained half the tagged product and never reissued the payment");
            check(machine().insert(OUT,false)==1 && provider().fluidPort(Direction.UP).insert("Water",375,false)==375,
                "a machine and a fluid pipe finish the restored receipt");
            // The CPU publishes distinct results in order. The home thread can observe
            // the item commit before the liquid commit on farshore.
            test.when(()->count(store(),OUT,false)==2 && access().fluidPort(Direction.UP).amount()==4076,140,()->{
                var liquid=access().fluidPort(Direction.UP);
                int before=liquid.amount();
                int returned=count(store(),OUT,true);
                int drawn=liquid.extract("Water",375,false);
                int after=liquid.amount();
                check(returned==2 && count(machine(),OUT,false)==0 && before==4076
                    && drawn==375 && after==3701 && count(store(),IN,false)==0,
                    "retrieve both tagged outputs and exactly the added water ("+returned+" bars, "+before+" - "+drawn+" → "+after+" mB)");
                for (int i=1;i<=2;i++) Blocks.place(home,x-1,y,z-i,"air",Direction.UP);
                Blocks.place(home,x-2,y,z-2,"air",Direction.UP);
                var clear=CompletableFuture.supplyAsync(()->Blocks.place(peer,x-1,y,z-2,"air",Direction.UP)
                    && Blocks.place(peer,x-1,y,z-1,"air",Direction.UP),peer);
                test.when(()->clear.isDone() && linked(),120,()->{
                    check(clear.getNow(false),"remove the saved workshop");
                    test.later(12,()->test.when(()->linked() && access().online() && access().fluidPort(Direction.UP).amount()>0,120,done));
                });
            });
        });
    }

    void run() { encode(false); }

    private void encode(boolean save) {
        var pattern=CompletableFuture.supplyAsync(()->{
            var encoder=Device.at(peer,x-1,y,z-1);
            encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
            if (!Crafting.encodeProcess(encoder,List.of(IN),List.of(OUT.withQuantity(2),Crafting.fluidSample("Water",375)))) return null;
            var written=encoder.result().getItemStack(ZERO);
            encoder.result().clear();
            encoder.changed();
            return written;
        },peer);
        check(Blocks.place(home,x-2,y,z-2,"Lattice_Sky_Stone_Chest",Direction.UP),"fit a physical machine beside the provider");
        test.when(()->pattern.isDone() && linked() && provider().online(),130,()->{
            var paper=pattern.getNow(null);
            if (!check(!ItemStack.isEmpty(paper),"encode an item and liquid contract")) { finish(); return; }
            provider().bays().setItemStackForSlot(ZERO,paper,false);
            provider().configure(Direction.WEST,null,save ? 0 : 1,0);
            check(store().insert(IN,false)==2,"insert one tagged payment");
            test.later(20,()->{ if (save) dispatch(true); else cancelQueued(); });
        });
    }

    private void cancelQueued() {
        var reply=Crafting.request(terminal(),order(),1);
        check(reply.startsWith("Sent "),"queue a linked job on a locked provider ("+reply+")");
        PeerWorld.await(test,peer,140,()->cpu().status().contains("locked") ? Crafting.cancelJob(cpu()) : null,ok->{
            check(ok && count(machine(),IN,false)==0,"cancelling before dispatch leaves the machine empty");
            test.when(()->count(store(),IN,false)==2,100,()->{
                check(count(store(),IN,false)==2,"recover the exact tagged input once");
                provider().configure(Direction.WEST,null,4,0);
                test.later(20,()->dispatch(false));
            });
        });
    }

    private void dispatch(boolean save) {
        var reply=Crafting.request(terminal(),order(),1);
        check(reply.startsWith("Sent "),save ? "begin a physical cross-world order before shutdown" : "retry with all returns required at the original provider ("+reply+")");
        test.when(()->count(machine(),IN,false)==2,150,()->{
            if (!check(count(machine(),IN,true)==2 && count(store(),IN,false)==0,"send the tagged order to the home chest once")) {
                finish();
                return;
            }
            var inlet=provider().port(Direction.UP);
            check(inlet.insert(OUT,true)==1 && inlet.insert(OUT,false)==1,"preview and return half the item result");
            PeerWorld.await(test,peer,100,()->cpu().reserved(OUT)==1 ? true : null,received->{
                check(received && count(store(),OUT,false)==0,"first product stays in the remote CPU");
                if (save) {
                    test.later(15,done);
                    return;
                }
                var key=socket().port(Direction.UP).extract(1,s->true,false);
                check(!ItemStack.isEmpty(key),"remove the link during the outstanding receipt");
                test.later(22,()->{
                    check(count(machine(),IN,false)==0 && count(store(),OUT,false)==0,"the disconnected machine still has no replacement ingredients");
                    socket().port(Direction.UP).insert(key,false);
                    test.when(this::linked,160,()->test.later(18,this::deliver));
                });
            });
        });
    }

    private void deliver() {
        check(count(machine(),IN,false)==0 && count(store(),IN,false)==0,"reconnecting does not repeat a paid delivery");
        check(provider().fluidPort(Direction.UP).insert("Water",375,false)==375
            && provider().port(Direction.UP).insert(OUT,false)==1,"complete the remote item and fluid receipt");
        var liquid=access().fluidPort(Direction.UP);
        test.when(()->count(store(),OUT,false)==2 && liquid.extract("Water",500,true)==375,140,()->{
            check(count(store(),OUT,true)==2 && liquid.extract("Water",500,false)==375
                && count(store(),IN,false)==0 && count(machine(),IN,false)==0,"exactly two tagged products and 375 mB reach storage");
            test.later(15,this::cancelPaid);
        });
    }

    private void cancelPaid() {
        if (!check(store().insert(IN.withQuantity(4),false)==4
                && Crafting.request(terminal(),order(),2).startsWith("Sent "),"fund two batches for a remote cancellation")) {
            finish();
            return;
        }
        test.when(()->count(machine(),IN,false)==2,140,()->{
            if (!check(count(machine(),IN,true)==2 && count(store(),IN,false)==0,
                    "only the first payment left the remote CPU")) { finish(); return; }
            check(provider().port(Direction.UP).insert(OUT,false)==1,"return one tagged bar before disconnecting");
            PeerWorld.await(test,peer,110,()->cpu().reserved(OUT)==1 && cpu().reserved(IN)==2
                && cpu().pending()==2 ? true : null,ready->{
                check(ready,"the second payment and partial return are both reserved");
                var key=socket().port(Direction.UP).extract(1,s->true,false);
                check(!ItemStack.isEmpty(key),"disconnect the machine from the paid batch");
                PeerWorld.await(test,peer,130,()->{
                    if ("Linked across worlds".equals(Device.at(peer,x,y,z).status()) || !cpu().online()) return null;
                    var stock=Device.at(peer,x+2,y,z).port(Direction.UP);
                    return Crafting.cancelJob(cpu()) && cpu().pending()==0 && cpu().reserved(IN)==0 && cpu().reserved(OUT)==0
                        && count(stock,IN,false)==2 && count(stock,OUT,false)==1;
                },cancelled->{
                    check(cancelled,"cancelling while disconnected frees the CPU and returns only the actual refund to its local Drive");
                    check(socket().port(Direction.UP).insert(key,false)==1,"restore the machine link after cancellation");
                    test.when(this::linked,150,()->test.later(16,this::returnPaid));
                });
            });
        });
    }

    private void returnPaid() {
        check(count(machine(),IN,false)==0 && count(store(),IN,false)==2 && count(store(),OUT,false)==1,
            "reconnection releases the partial return and unused inputs without resending");
        check(provider().port(Direction.UP).insert(OUT,false)==1
            && provider().fluidPort(Direction.UP).insert("Water",375,false)==375,"finish only the already paid batch");
        var liquid=access().fluidPort(Direction.UP);
        test.when(()->count(store(),OUT,false)==2 && count(store(),IN,false)==2 && liquid.amount()==375,140,()->
            test.later(15,()->{
                check(count(store(),IN,true)==2 && count(store(),OUT,true)==2 && liquid.extract("Water",750,false)==375
                    && count(machine(),IN,false)==0 && count(store(),IN,false)==0 && count(store(),OUT,false)==0,
                    "one exact refund, two tagged bars and one water payment, with no repeat delivery");
                PeerWorld.await(test,peer,100,()->cpu().pending()==0 && cpu().reserved(IN)==0 && cpu().reserved(OUT)==0,ok->{
                    check(ok,"the disconnected cancellation leaves no job or held stock");
                    finish();
                });
            }));
    }

    private void finish() {
        new LatticeLinkedFarmTests(test,home,peer,x,y,z,()->{
            Blocks.place(home,x-2,y,z-2,"air",Direction.UP);
            done.run();
        }).run();
    }
}
