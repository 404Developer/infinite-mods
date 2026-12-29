package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeLinkedProviderTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private boolean check(boolean ok,String msg) {return test.expect(ok,"Lattice linked providers • "+msg);}
    private Device station(World w,int dz) {return Device.at(w,x-1,y,z-dz);}
    private boolean put(World w,int dz,String type) {return Blocks.place(w,x-1,y,z-dz,"Lattice_"+type,UP);}
    private Device link(){return Device.at(world,x,y,z);}
    private ItemContainer bag(PretendPlayer p) {
        var ref=p.ref().getReference();
        return ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
    }
    void run(Runnable done) {
        var player=new PretendPlayer(47);
        player.join();
        test.when(player::hasJoined,60*world.getTps(),()->{
            if (!check(player.hasJoined(),"access terminal operator joined")) {done.run();return;}
            player.keepUp(true);
            var names=new LatticeProviderNameTests(test,world,x-10,y-2,z);
            var moves=new LatticePatternMoveTests(test,world,x-10,y+1,z-6);
            var groups=new LatticeGroupTests(test,world,x-10,y+3,z);
            Runnable groupChecks=()->test.later(8,()->groups.visit(player,done));
            Runnable moveChecks=()->test.later(8,()->moves.visit(player,groupChecks));
            Runnable nameChecks=()->test.later(8,()->names.visit(player,moveChecks));
            test.later(2*world.getTps(),()->visit(player,nameChecks));
        });
    }
    private void visit(PretendPlayer player,Runnable done) {
        var peer=Universe.get().getWorld("farshore");
        var ring=new LatticeWorldTests(test,world,x,y,z,player);
        var guest=new PretendPlayer(46);
        guest.join();
        var key=new ItemStack("Lattice_Entangled_Singularity").withMetadata("LatticePair",Codec.STRING,java.util.UUID.randomUUID().toString());
        check(ring.build(world) && put(world,1,"Pattern_Terminal") && put(world,2,"Pattern_Access_Terminal"),"home access terminal");
        var ready=PeerWorld.prepare(peer,x,y,z,()->ring.build(peer) && put(peer,1,"Pattern_Provider") && ring.install(peer,key));
        test.when(()->ready.isDone() && guest.hasJoined(),60*world.getTps(),()->{
            if (!check(ready.getNow(false) && guest.hasJoined() && link().port(UP).insert(key,false)==1,"paired rings and both visitors")) {
                done.run();
                return;
            }
            guest.keepUp(true);
            test.when(()->link().status().equals("Linked across worlds") && station(world,2).online(),180,()->{
                var encoder=station(world,1);
                var recipe=MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
                    && "Lattice_Glass_Fibre".equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
                    .findFirst().orElseThrow().getId();
                encoder.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Blank_Pattern"),false);
                check(Crafting.encode(encoder,recipe),"encode a pattern");
                var pattern=encoder.result().getItemStack(SLOT);
                for (var p:java.util.List.of(player,guest)) {
                    p.stand(x-.5,y+1,z-3.5);
                    bag(p).clear();
                }
                check(Containers.move(encoder.result(),SLOT,bag(player),SLOT,1)==1,"physical card ready");
                test.later(8,()->open(player,guest,peer,pattern,done));
            });
        });
    }
    private boolean visible(PretendPlayer p) { return p.text("Page").startsWith("1 providers") && p.text("Provider0Title").contains("farshore"); }
    private boolean filled(PretendPlayer p) { return visible(p) && p.slots("Provider0").size()==9 && p.slots("Provider0").get(8).contains("Lattice_Glass_Fibre"); }
    private void open(PretendPlayer player,PretendPlayer guest,World peer,ItemStack pattern,Runnable done) {
        var guestId=guest.ref().getUuid();
        var restricted=MachinePermissions.register(c->c.world()==peer && c.y()==y && c.x()==x-1 && c.z()==z-1 && guestId.equals(c.builder())
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        for (var p:java.util.List.of(player,guest)) p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x-1,y,z-2)));
        test.when(()->visible(player),130,()->{
            check(visible(player) && !visible(guest),"remote listing only for authorized visitor "+player.text("Page")+player.text("Provider0Title")+" guest "+guest.text("Page"));
            restricted.close();
            test.when(()->visible(guest),130,()->{
                check(visible(guest),"newly authorized visitor sees the same block");
                player.click("Provider0",8,false);
                test.later(6,()->player.click("Storage",0,false));
                test.when(()->filled(player) && filled(guest),150,()->{
                    check(filled(player) && filled(guest) && bag(player).isEmpty(),"install in ninth remote slot and update both pages "+player.text("Reply"));
                    PeerWorld.await(test,peer,60,()->pattern.equals(station(peer,1).bays().getItemStack((short)8)) ? true : null,ok->{
                        check(ok,"original item present on destination world");
                        edit(player,guest,peer,pattern,done);
                    });
                });
            });
        });
    }

    private void edit(PretendPlayer player,PretendPlayer guest,World peer,ItemStack pattern,Runnable done) {
        player.click("Provider0",8,false);
        test.later(5,()->player.type("ProviderName","Optics"));
        test.later(10,()->player.click("Set"));
        test.when(()->guest.text("Provider0Title").contains("Optics"),120,()->{
            check(guest.text("Provider0Title").contains("Optics"),"rename the provider across worlds "+player.text("Reply"));
            var guestId=guest.ref().getUuid();
            var gate=MachinePermissions.register(c->c.world()==peer && c.y()==y && c.x()==x-1 && c.z()==z-1 && guestId.equals(c.builder())
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            guest.click("Provider0",8,true);
            test.when(()->!visible(guest),100,()->{
                check(!visible(guest) && bag(guest).isEmpty() && filled(player),"revoked permission prevents taking an already visible pattern");
                gate.close();
                test.when(()->filled(guest),130,()->listing(player,guest,peer,pattern,done));
            });
        });
    }

    private void listing(PretendPlayer p,PretendPlayer guest,World peer,ItemStack pattern,Runnable done) {
        p.click("Provider0",8,false);
        test.later(6,()->p.click("Mode"));
        test.when(()->!visible(p) && !visible(guest),130,()->{
            check(!visible(p) && !visible(guest),"hide a linked provider from both lists");
            p.type("Search","Glass_Fibre");
            for (int j=0;j<4;j++) test.later(5+5*j,()->p.click("Sort"));
            test.when(()->filled(p) && filled(guest) && "All".equals(guest.text("SortText")),100,()->{
                check(filled(p) && filled(guest) && "All".equals(p.text("SortText")) && "All".equals(guest.text("SortText")),
                    "search by output including hidden receivers on the shared All listing "+p.text("Page")+" / "+guest.text("Page"));
                p.click("Provider0",8,false);
                test.later(6,()->p.click("Mode"));
                test.when(()->"Listed".equals(p.text("ModeText")),110,()->{
                    p.click("Sort");
                    test.when(()->"Listed".equals(guest.text("SortText")) && filled(p) && filled(guest),110,()->{
                        check("Listed".equals(p.text("SortText")) && "Listed".equals(guest.text("SortText"))
                            && filled(p) && filled(guest),"restore the shared listing");
                        p.type("Search","");
                        test.later(8,()->face(p,guest,peer,pattern,done));
                    });
                });
            });
        });
    }
    private void face(PretendPlayer p,PretendPlayer guest,World peer,ItemStack pattern,Runnable done) {
        p.click("Provider0",8,false);
        test.later(6,()->{
            String face=p.text("FaceText");
            p.click("Face");
            test.when(()->visible(p) && !p.text("FaceText").equals(face),130,()->{
                check(visible(p) && !p.text("FaceText").equals(face),"change the delivery face "+face+" -> "+p.text("FaceText"));
                p.click("Reset");
                test.when(()->visible(guest) && !guest.text("Provider0Title").contains("Optics"),130,()->{
                    check(visible(guest) && !guest.text("Provider0Title").contains("Optics"),"clear the name");
                    test.when(()->filled(p) && filled(guest),100,()->race(p,guest,peer,pattern,done));
                });
            });
        });
    }
    private void race(PretendPlayer player,PretendPlayer guest,World peer,ItemStack pattern,Runnable done) {
        check(filled(player) && filled(guest),"two readers of the same slot");
        for (var p:java.util.List.of(player,guest)) p.click("Provider0",8,true);
        test.when(()->!filled(player) && !filled(guest),140,()->{
            var stock=new java.util.ArrayList<>(Containers.stacks(bag(player)));
            stock.addAll(Containers.stacks(bag(guest)));
            check(stock.equals(java.util.List.of(pattern)),"one visitor receives the exact original pattern "+player.text("Reply")+" / "+guest.text("Reply"));
            PeerWorld.await(test,peer,60,()->station(peer,1).bays().isEmpty()?true:null,empty->{
                check(empty,"the destination is empty");
                player.dismiss();
                guest.dismiss();
                link().port(UP).extract(1,s->true,false);
                done.run();
            });
        });
    }
}
