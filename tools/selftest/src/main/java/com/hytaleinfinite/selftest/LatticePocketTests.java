package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterType;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Console;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.lattice.SpatialTransfer;
import java.util.UUID;
import org.joml.Vector3d;

record LatticePocketTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice rooms • "+msg); }
    private void place(int a,int b,int c,String id) { test.place(x+a,y+b,z+c,id,Direction.UP); }
    private Device port() { return Device.at(world,x+1,y,z-1); }
    private ItemStack out() { return port().result().getItemStack(SLOT); }
    private ItemStack in() { return port().bays().getItemStack(SLOT); }
    private String at(int a,int b,int c) { return Blocks.type(world,x+a,y+b,z+c).getId(); }

    void build() {
        for (int i=0;i<6;i++) {
            place(0,0,i,"Lattice_Spatial_Pylon");
            place(5,5,i,"Lattice_Spatial_Pylon");
            place(5,i,-1,"Lattice_Glass_Cable");
        }
        place(0,0,-1,"Lattice_Glass_Cable");
        place(1,0,-1,"Lattice_Spatial_IO_Port");
        place(2,0,-1,"Lattice_Creative_Energy_Cell");
        place(3,0,-1,"Lattice_Glass_Cable");
        place(4,0,-1,"Lattice_Glass_Cable");
        for (int a=1;a<=4;a++) for (int c=1;c<=4;c++) {
            place(a,1,c,"Rock_Stone");
            if (a==1 || c==1 || a==4 || c==4) {
                place(a,2,c,"Rock_Stone");
                if (!(a==1 && c==1 || a==4 && c==4)) place(a,3,c,"Rock_Stone");
            }
        }
        place(1,3,1,"Lattice_Sky_Stone_Chest");
    }

    private void swap(Runnable finish) {
        String result=SpatialTransfer.swap(port(),null);
        if (!check(result.equals("Opening live room"),"open on the world thread ("+result+")")) { finish.run(); return; }
        check(SpatialTransfer.swap(port(),null).equals("Transfer in progress"),"reject duplicate activation");
        test.when(()->!port().status().equals("Transfer in progress"),650,finish);
    }

    void capture(Runnable done) {
        check(SpatialTransfer.energyCost(port())==1708378 && SpatialTransfer.field(port()).contains("43%"),
            "twelve pylons power a 4 cubed live field "+SpatialTransfer.field(port()));
        var store=world.getEntityStore().getStore();
        var bird=NPCPlugin.get().spawnNPC(store,"Chicken",null,new Vector3d(x+2.5,y+2.01,z+2.5),new Rotation3f());
        if (!check(port().online() && bird!=null,"powered room with a live animal")) { done.run(); return; }
        UUID id=store.getComponent(bird.first(),UUIDComponent.getComponentType()).getUuid();
        var sample=new ItemStack("Lattice_Prism",3).withMetadata("Passenger",Codec.STRING,id.toString());
        check(ItemLookup.find(world,x+1,y+3,z+1,null).insert(sample,false)==3,"three marked prisms in the room chest");
        var cell=new ItemStack("Lattice_Spatial_Cell_128").withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw("Courtyard / β"),null));
        port().bays().setItemStackForSlot(SLOT,cell,false);
        test.later(4,()->{
            check(cell.equals(in()),"fresh carried cell starts with the occupant in the field");
            swap(()->{
                port().configure(Direction.UP,null,0,1);
                var remote=Universe.get().getWorld("lattice_spatial");
                if (!check(port().status().equals("Exchanged 64 live blocks") && !ItemStack.isEmpty(out())
                    && at(1,1,1).equals(BlockType.EMPTY_KEY) && remote!=null,
                    "live capture emptied the field ("+port().status()+")")) { done.run(); return; }
                var display=out().getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
                check(display!=null && "Courtyard / β".equals(display.getName().getRawText())
                    && display.getDescription().getRawText().contains("Live room #1"),"keep a named live room key");
                PeerWorld.await(test,remote,180,()->{
                    if (remote.getEntityStore().getRefFromUUID(id)==null) return null;
                    var chest=ItemLookup.find(remote,257,131,257,null);
                    return chest!=null && sample.equals(chest.extract(3,sample::isStackableWith,true))
                        && Blocks.type(remote,256,129,257).getId().equals("Rock_Bedrock")
                        && Blocks.place(remote,260,131,260,"Lattice_Phase_Block",Direction.UP);
                },ok->{
                    check(ok && world.getEntityStore().getRefFromUUID(id)==null,"original animal, cargo and walls live across worlds, edit inside");
                    place(1,1,1,"Lattice_Prism_Block");
                    LatticeSurveyTests.emptyWorld(test,remote,()->test.later(10,done));
                });
            });
        });
    }

    void resume(PretendPlayer player,Runnable done) {
        var permissions=PermissionsModule.get();
        var granted=java.util.Set.of("lattice.admin");
        var id=player.ref().getUuid();
        boolean add=!player.ref().hasPermission("lattice.admin");
        if (add) permissions.addUserPermission(id,granted);
        Runnable finish=()->{
            if (add) permissions.removeUserPermission(id,granted);
            screen(player,done);
        };
        player.forgetMessages();
        var manager=CommandManager.get();
        var info=manager.handleCommand(player.ref(),"lattice spatial info 1");
        test.when(info::isDone,210,()->{
            check(player.messages().stream().anyMatch(m->m.contains("Room #1") && m.contains("Last exchange")
                && m.contains((x+1)+", "+(y+1)+", "+(z+1))),"persist the original live field "+player.messages());
            var issue=manager.handleCommand(player.ref(),"lattice spatial givecell 1");
            test.when(issue::isDone,100,()->{
                var actor=player.ref().getReference();
                var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
                var copy=ContainerPort.of(bag).extract(1,s->s.getItemId().equals("Lattice_Spatial_Cell_128"),false);
                check(out()!=null && out().equals(copy),"recover the exact live key while the original stays in its port "+player.messages());
                var remote=Universe.get().getWorld("lattice_spatial");
                if (remote==null) { finish.run(); return; }
                player.nextWorld();
                manager.handleCommand(player.ref(),"lattice spatial tp 1");
                var away=remote.getWorldConfig().getUuid();
                test.when(()->player.arrived(away),190,()->{
                    if (!check(player.arrived(away),"visit a loaded room by number "+player.messages())) { finish.run(); return; }
                    test.later(18,()->{
                        player.forgetMessages();
                        var inside=manager.handleCommand(player.ref(),"lattice spatial info");
                        test.when(inside::isDone,90,()->{
                            check(player.messages().stream().anyMatch(m->m.contains("Room #1")),"identify the occupied room");
                            player.nextWorld();
                            manager.handleCommand(player.ref(),"lattice spatial tpback");
                            var home=world.getWorldConfig().getUuid();
                            test.when(()->player.arrived(home),190,()->{
                                if (!check(player.arrived(home),"return to the recorded field "+player.messages())) { done.run(); return; }
                                test.later(18,finish);
                            });
                        });
                    });
                });
            });
        });
    }

    private void screen(PretendPlayer player,Runnable done) {
        player.stand(x+1.5,y+1,z-2.5);
        var page=Console.open(player.ref(),BlockModule.getBlockEntity(world,x+1,y,z-1));
        player.open(page);
        var before=out();
        player.fieldOutlines.clear();
        test.later(5,()->{
            check(player.text("ModeText").equals("Live room"),"saved port mode appears on the screen");
            check(player.text("TrafficText").equals("Preview field"),"field preview available with no input cell");
            player.click("Traffic");
        });
        test.later(10,()->{
            var marks=player.fieldOutlines;
            boolean valid=marks.size()==9;
            if (valid) {
                var cube=marks.getFirst();
                var m=cube.matrix;
                valid=cube.color.y()>.8f && m[12]==x+3 && m[13]==y+3 && m[14]==z+3
                    && m[0]==4.02f && m[5]==4.02f && m[10]==4.02f;
                int ends=0,sides=0;
                for (var mark:marks.subList(1,9)) {
                    var plane=mark.matrix;
                    valid&=mark.color.x()==1;
                    if (plane[10]==.03f && plane[0]==1.03f && plane[5]==1.03f
                            && (plane[14]==z || plane[14]==z+6)) ends++;
                    if (plane[10]==6.03f && plane[14]==z+3
                            && (plane[0]==.03f && plane[5]==1.03f || plane[5]==.03f && plane[0]==1.03f)) sides++;
                }
                valid&=ends==4 && sides==4;
            }
            check(valid && player.text("Reply").contains("12 s"),"4×4×4 private outline, four end faces and four merged pylon strips "+marks.size());
            check(before.equals(out()) && ItemStack.isEmpty(in()),"preview keeps the room key in its original slot");
            check(at(1,1,1).equals("Lattice_Prism_Block"),"preview leaves the field untouched");
            check(page.previewField().equals("Preview active"),"repeated input observes the same cooldown");
        });
        // The live grid also charges for channel distance in fractional steps.
        // Compare immediately on both sides of one draw, between grid ticks.
        test.later(10+world.getTps(),()->{
            var energy=port().networkEnergy();
            long balance=energy.getAmount();
            var result=page.previewField();
            check(result.contains("12 s") && balance>0 && balance==energy.getAmount(),
                "private preview costs no energy "+balance+" -> "+energy.getAmount()+" "+result);
            player.click("Mode");
        });
        test.later(15+world.getTps(),()->{
            check(player.text("ModeText").equals("Carried cell"),"select carried mode on the screen");
            player.dismiss();
            test.later(5,()->recall(player,done));
        });
    }

    private void passenger(PretendPlayer player,Runnable done) {
        var guest=new PretendPlayer(41);
        guest.join();
        test.when(guest::hasJoined,60*world.getTps(),()->{
            if (!check(guest.hasJoined(),"second passenger joined")) { done.run();return; }
            guest.keepUp(true);
            test.later(world.getTps(),()->{
                player.stand(x+3.5,y+2.01,z+3.5);
                guest.stand(x+2.5,y+2.01,z+2.5);
                test.later(10,()->denyGuest(player,guest,done));
            });
        });
    }

    private static boolean inside(PretendPlayer player,World w,int x,int y,int z) {
        var ref=player.ref().getReference();
        return ref!=null && ref.isValid() && ref.getStore()==w.getEntityStore().getStore()
            && Creatures.isIn(ref.getStore(),ref,new Vector3d(x,y,z),new Vector3d(x+1,y+1,z+1));
    }

    private void denyGuest(PretendPlayer player,PretendPlayer guest,Runnable done) {
        var away=Universe.get().getWorld("lattice_spatial");
        var guestId=guest.ref().getUuid();
        var gate=MachinePermissions.register(c->c.world()==away && "Passenger".equals(c.product()) && guestId.equals(c.builder())
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        var key=out();
        port().result().removeItemStackFromSlot(SLOT);
        port().bays().setItemStackForSlot(SLOT,key,false);
        swap(()->{
            gate.close();
            if (!check("Access denied".equals(port().status()) && key.equals(in()) && ItemStack.isEmpty(out())
                && inside(player,world,x+3,y+2,z+3) && inside(guest,world,x+2,y+2,z+2)
                && at(1,1,1).equals("Rock_Stone"),"destination denied one passenger, retained the whole group and key ("+port().status()+")")) {
                done.run();return;
            }
            test.later(12,()->ride(player,guest,away,()->{
                PeerWorld.await(test,away,100,()->inside(player,away,259,130,259) && inside(guest,away,258,130,258) ? true : null,ok->{
                    check(ok,"both passengers arrive at their own offsets inside the bound room");
                    port().result().removeItemStackFromSlot(SLOT);
                    port().bays().setItemStackForSlot(SLOT,key,false);
                    test.later(24,()->ride(player,guest,world,()->{
                        check(inside(player,world,x+3,y+2,z+3) && inside(guest,world,x+2,y+2,z+2)
                            && key.equals(out()),"original connected passengers return with the field and the same key");
                        for (var p:java.util.List.of(player,guest)) {
                            check(com.hytaleinfinite.lattice.LatticeProgress.of(p.ref()).has(
                                com.hytaleinfinite.lattice.Milestone.EXPLORER),"completed live transfer credits the passenger "+p.ref().getUuid());
                        }
                        player.stand(x+1.5,y+1,z-2.5);
                        guest.stand(x+4.5,y+1,z-2.5);
                        test.later(5,done);
                    },done));
                });
            },done));
        });
    }

    private void ride(PretendPlayer player,PretendPlayer guest,World target,Runnable arrived,Runnable failed) {
        var id=target.getWorldConfig().getUuid();
        var key=in();
        player.nextWorld();
        guest.nextWorld();
        swap(()->{
            if (!check(key.equals(out()),"keep cell through passenger crossing ("+port().status()+")")) { failed.run(); return; }
            // Both visitors must be allowed to send their independent ready packets each tick.
            test.when(()->player.arrived(id) & guest.arrived(id),260,()->{
                if (check(player.arrived(id) && guest.arrived(id),"passengers entered "+target.getName())) arrived.run();
                else failed.run();
            });
        });
    }

    private void recall(PretendPlayer player,Runnable done) {
        var key=out();
        if (!check(!ItemStack.isEmpty(key) && key.getFromMetadataOrNull("LatticePocket",Codec.STRING)!=null,
                "the live room key survived shutdown")) { done.run(); return; }
        port().result().removeItemStackFromSlot(SLOT);
        var foreign=key.withMetadata("LatticePocket",Codec.STRING,UUID.randomUUID()+"/"+UUID.randomUUID());
        port().bays().setItemStackForSlot(SLOT,foreign,false);
        swap(()->{
            check(port().status().equals("Room belongs to another save") && foreign.equals(in()) && ItemStack.isEmpty(out()),
                "a different save cannot select a local room ("+port().status()+")");
            retry(player,key,done);
        });
    }

    private void retry(PretendPlayer player,ItemStack key,Runnable done) {
        port().bays().setItemStackForSlot(SLOT,key,false);
        port().result().setGlobalFilter(FilterType.DENY_ALL);
        swap(()->{
            port().result().setGlobalFilter(FilterType.ALLOW_ALL);
            check(port().status().equals("Output unavailable") && key.equals(in()) && ItemStack.isEmpty(out())
                && at(1,1,1).equals("Lattice_Prism_Block"),"a late output refusal restores both sites ("+port().status()+")");
            test.later(6,()->swap(()->{
                if (!check(port().status().equals("Exchanged 64 live blocks") && key.equals(out())
                    && at(1,1,1).equals("Rock_Stone") && at(4,3,4).equals("Lattice_Phase_Block"),
                    "the bound room wins over the mode switch and retains remote edits ("+port().status()+")")) { done.run(); return; }
                var chest=ItemLookup.find(world,x+1,y+3,z+1,null);
                var sample=chest==null ? null : chest.extract(4,s->true,false);
                if (!check(!ItemStack.isEmpty(sample) && sample.getQuantity()==3 && chest.extract(1,s->true,true)==null,
                    "one exact cargo parcel after rollback, restart and recall")) { done.run(); return; }
                var id=UUID.fromString(sample.getFromMetadataOrNull("Passenger",Codec.STRING));
                test.when(()->world.getEntityStore().getRefFromUUID(id)!=null,150,()->{
                    var bird=world.getEntityStore().getRefFromUUID(id);
                    check(bird!=null && Creatures.isIn(bird.getStore(),bird,new Vector3d(x+1,y+1,z+1),new Vector3d(x+5,y+5,z+5)),
                        "the same creature returns inside the field after restart");
                    if (bird!=null && bird.isValid()) bird.getStore().removeEntity(bird,com.hypixel.hytale.component.RemoveReason.REMOVE);
                    test.later(12,()->passenger(player,done));
                });
            }));
        });
    }
}
