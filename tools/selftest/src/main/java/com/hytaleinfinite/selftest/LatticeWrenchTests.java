package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hytaleinfinite.api.item.Containers;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.side.WrenchRay;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.PatternDispatch;
import org.joml.Vector3d;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeWrenchTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String text) { test.expect(ok,"Lattice wrench • "+text); }

    void visit(PretendPlayer player,Runnable done) {
        test.place(x,y,z,"Lattice_Inscriber",UP);
        test.place(x+2,y,z,"Lattice_Pattern_Provider",UP);
        test.later(16,()->{
            var actor=player.ref().getReference();
            var store=actor.getStore();
            var hotbar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
            short slot=hotbar.getActiveSlot();
            var original=hotbar.getInventory().getItemStack(slot);
            var pos=new Vector3d(store.getComponent(actor,TransformComponent.getComponentType()).getPosition());
            var head=store.getComponent(actor,HeadRotation.getComponentType());
            var saved=new Rotation3f(head.getRotation());
            try {
                var ember=new ItemStack("Lattice_Ember_Wrench");
                var prism=new ItemStack("Lattice_Prism_Wrench");
                hotbar.getInventory().setItemStackForSlot(slot,ember,false);
                var h=y+.5-(BlockHit.eye(store,actor).y-pos.y);
                player.stand(x+.5,h,z-2.5);
                head.setRotation(Rotation3f.lookAt(0,0,1));
                var press=Device.at(world,x,y,z);
                var die=new ItemStack("Lattice_Logic_Press");
                press.configure(DOWN,null,0,1);
                check(press.port(UP).insert(die,false)==1,"fit the die before turning");
                int[] denied={0};
                try (var guard=MachinePermissions.register(c->{
                    if (c.world()!=world || c.x()!=x || c.y()!=y || c.z()!=z || c.direction()!=NORTH
                            || !player.ref().getUuid().equals(c.builder())) return MachinePermissions.Decision.PASS;
                    denied[0]++;
                    return MachinePermissions.Decision.DENY;
                })) {
                    click(player,ember,x);
                    check(denied[0]==1 && UP.toWorld(Blocks.rotation(world,x,y,z))==UP,
                        "an owner rule denies the exact north contact");
                }
                check(click(player,ember,x) && UP.toWorld(Blocks.rotation(world,x,y,z))==WEST
                    && die.equals(press.port(WEST).extract(1,s->true,true)),"Ember Wrench rotates the loaded press on the clicked face");
                hotbar.getInventory().setItemStackForSlot(slot,prism,false);
                player.stand(x+2.5,h,z-2.5);
                var d=Device.at(world,x+2,y,z);
                check(click(player,prism,x+2) && PatternDispatch.outputSide(d)==SOUTH,
                    "Prism Wrench points away from the north contact");
                check(click(player,prism,x+2) && PatternDispatch.outputSide(d)==NORTH,
                    "Prism Wrench points back at the same contact");
                check(click(player,prism,x+2) && PatternDispatch.outputSide(d)==null,
                    "Prism Wrench returns the provider to All sides");
            } finally {
                head.setRotation(saved);
                player.stand(pos.x,pos.y,pos.z);
                hotbar.getInventory().setItemStackForSlot(slot,ItemStack.isEmpty(original) ? ItemStack.EMPTY : original,false);
            }
            removal(player,done);
        });
    }

    private void removal(PretendPlayer player,Runnable done) {
        var actor=player.ref().getReference();
        var store=actor.getStore();
        var hotbar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hotbar.getInventory();
        short slot=hotbar.getActiveSlot();
        var pos=new Vector3d(store.getComponent(actor,TransformComponent.getComponentType()).getPosition());
        var head=store.getComponent(actor,HeadRotation.getComponentType());
        var saved=new Rotation3f(head.getRotation());
        var motion=store.getComponent(actor,MovementStatesComponent.getComponentType());
        var before=new MovementStates(motion.getMovementStates());
        var pockets=InventoryComponent.getCombined(store,actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var savedItems=new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer(pockets.getCapacity());
        Containers.copy(pockets,savedItems);
        Runnable finish=()->{
            motion.setMovementStates(before);
            head.setRotation(saved);
            player.stand(pos.x,pos.y,pos.z);
            pockets.clear();
            Containers.copy(savedItems,pockets);
            done.run();
        };
        int cx=x+2;
        test.place(cx,y,z,"Lattice_Glass_Cable",UP);
        var at=new Vector3i(cx,y,z);
        var target=new Vector3i(cx,y,z-1);
        var wrench=new ItemStack("Lattice_Prism_Wrench");
        var bus=new ItemStack("Lattice_Import_Bus",2);
        var facade=new ItemStack("Lattice_Facade");
        Runnable stand=()->{
            double offset=BlockHit.eye(store,actor).y-store.getComponent(actor,TransformComponent.getComponentType()).getPosition().y;
            player.stand(cx+.5,y+.5-offset,z-2.5);
            head.setRotation(Rotation3f.lookAt(0,0,1));
        };
        test.later(8,()->{
            stand.run();
            var d=Device.at(world,cx,y,z);
            bar.setItemStackForSlot(slot,bus,false);
            var initial=new PlaceBlockEvent(world.getChunkStore(),bus,new Vector3i(target),RotationTuple.NONE);
            store.invoke(actor,initial);
            check(initial.isCancelled() && !initial.isConsumeItem(),"native secondary redirects to the cable");
            test.later(4,()->{
                short face=(short)NORTH.ordinal();
                short cover=(short)(face+6);
                check(bus.withQuantity(1).equals(d.bays().getItemStack(face))
                    && bus.withQuantity(1).equals(bar.getItemStack(slot)) && Blocks.type(world,cx,y,z-1)==BlockType.EMPTY,
                    "one bus on the north face for one payment");
                var repeated=new PlaceBlockEvent(world.getChunkStore(),bus.withQuantity(1),new Vector3i(target),RotationTuple.NONE);
                store.invoke(actor,repeated);
                test.later(3,()->{
                    check(repeated.isCancelled() && bus.withQuantity(1).equals(bar.getItemStack(slot)),
                        "an occupied face refuses the duplicate and the freestanding block");
                    bar.setItemStackForSlot(slot,facade,false);
                    var applied=com.hytaleinfinite.lattice.Handheld.activate(player.ref(),true);
                    check(applied.isEmpty() && facade.equals(d.bays().getItemStack(cover)) && ItemStack.isEmpty(bar.getItemStack(slot)),
                        "the same face takes a cover over a functional part "+applied);
                    var reading=com.hytaleinfinite.api.inspect.Inspector.read(world,cx,y,z,player.ref(),true);
                    check(reading!=null && reading.lines().stream().anyMatch(line->line.contains("NORTH")
                        && line.contains("Import Bus") && line.contains("Facade")),"goggles see the fitted part and cover together "+reading);
                    var crouch=new MovementStates(before);
                    crouch.crouching=true;
                    motion.setMovementStates(crouch);
                    stand.run();
                    var beside=new PlaceBlockEvent(world.getChunkStore(),bus,new Vector3i(target),RotationTuple.NONE);
                    bar.setItemStackForSlot(slot,bus,false);
                    store.invoke(actor,beside);
                    check(!beside.isCancelled(),"crouch allows freestanding placement");
                    bar.setItemStackForSlot(slot,wrench,false);
                    var veto=BreakGuard.protect(world,at);
                    dismantle(player,cx);
                    test.later(3,()->{
                        veto.close();
                        check(veto.denied()==1 && facade.equals(d.bays().getItemStack(cover)),
                            "native break denial leaves the cover attached");
                        var moved=BreakGuard.observe(world,at,()->bar.setItemStackForSlot(slot,bus,false));
                        dismantle(player,cx);
                        test.later(3,()->{
                            moved.close();
                            check(bus.equals(bar.getItemStack(slot)) && facade.equals(d.bays().getItemStack(cover)),
                                "changing tools during the native callback cancels pickup");
                            bar.setItemStackForSlot(slot,wrench,false);
                            int covers=count(pockets,facade), parts=count(pockets,bus);
                            dismantle(player,cx);
                            test.later(3,()->{
                                check(count(pockets,facade)==covers+1 && ItemStack.isEmpty(d.bays().getItemStack(cover))
                                    && !ItemStack.isEmpty(d.bays().getItemStack(face)),"wrench retrieves only the outer cover");
                                dismantle(player,cx);
                                test.later(3,()->{
                                    check(count(pockets,bus)==parts+1 && d.bays().isEmpty() && Device.at(world,cx,y,z)==d,
                                        "wrench retrieves the fitted bus without breaking the cable");
                                    var cable=new ItemStack("Lattice_Glass_Cable");
                                    int cables=count(pockets,cable);
                                    dismantle(player,cx);
                                    test.later(4,()->{
                                        check(Blocks.type(world,cx,y,z)==BlockType.EMPTY && count(pockets,cable)==cables+1,
                                            "bare cable enters inventory once");
                                        shared(player,cx,stand,finish);
                                    });
                                });
                            });
                        });
                    });
                });
            });
        });
    }

    private void shared(PretendPlayer player,int cx,Runnable stand,Runnable done) {
        var actor=player.ref().getReference();
        var store=actor.getStore();
        var hotbar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var pockets=InventoryComponent.getCombined(store,actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var states=store.getComponent(actor,MovementStatesComponent.getComponentType());
        var wrench=new ItemStack(WrenchInteraction.ID);
        var cover=new ItemStack("Lattice_Facade_Sky_Stone");
        var bus=new ItemStack("Lattice_Import_Bus");
        int original=count(pockets,cover);
        short front=(short)NORTH.ordinal();
        short outer=(short)(6+front);
        short second=(short)(6+EAST.ordinal());
        hotbar.getInventory().setItemStackForSlot(hotbar.getActiveSlot(),wrench,false);
        test.place(cx,y,z,"Lattice_Smart_Cable",UP);
        test.later(9,()->{
            var cable=Device.at(world,cx,y,z);
            cable.bays().setItemStackForSlot(front,bus,false);
            cable.bays().setItemStackForSlot(outer,cover,false);
            cable.bays().setItemStackForSlot(second,cover,false);
            cable.changed();
            stand.run();
            var pose=store.getComponent(actor,TransformComponent.getComponentType());
            double h=pose.getPosition().y;
            test.later(8,()->{
                // Hit the thin west edge of the north plate. A face normal
                // alone selects WEST here and used to harvest the entire host.
                player.stand(cx-.75,h,z+.04);
                var head=store.getComponent(actor,HeadRotation.getComponentType());
                head.setRotation(Rotation3f.lookAt(1,0,0));
                var hit=BlockHit.of(world,store,actor,new Vector3i(cx,y,z));
                check(hit!=null && hit.face()==WEST && hit.z()<-.42,"sight line crosses the plate rim");
                dismantle(player,cx);
                test.later(3,()->{
                    check(Device.at(world,cx,y,z)==cable && ItemStack.isEmpty(cable.bays().getItemStack(outer))
                        && bus.equals(cable.bays().getItemStack(front)) && cover.equals(cable.bays().getItemStack(second))
                        && count(pockets,cover)==original+1,"shared wrench takes just the aimed rim");
                    player.stand(cx-.75,h,z+.5);
                    dismantle(player,cx);
                    test.later(3,()->{
                        check(Device.at(world,cx,y,z)==cable && bus.equals(cable.bays().getItemStack(front))
                            && cover.equals(cable.bays().getItemStack(second)),"empty side cannot dismantle a fitted cable");
                        var standing=new MovementStates(states.getMovementStates());
                        standing.crouching=false;
                        states.setMovementStates(standing);
                        player.stand(cx+3.5,h,z+.5);
                        head.setRotation(Rotation3f.lookAt(-1,0,0));
                        dismantle(player,cx);
                        test.later(3,()->{
                            check(Device.at(world,cx,y,z)==cable && ItemStack.isEmpty(cable.bays().getItemStack(second))
                                && count(pockets,cover)==original+2 && bus.equals(cable.bays().getItemStack(front)),
                                "standing shared wrench retrieves the east cover without a second item");
                            stand.run();
                            dismantle(player,cx);
                            test.later(3,()->{
                                check(Device.at(world,cx,y,z)==cable && bus.equals(cable.bays().getItemStack(front)),
                                    "standing repeat cannot pick up a bus or cable");
                                // Start the timing fixture from a known bare cable, even
                                // when running this test against a faulty pickup build.
                                test.place(cx,y,z,"air",UP);
                                test.place(cx,y,z,"Lattice_Smart_Cable",UP);
                                test.when(()->world.getTick()%world.getTps()==0,world.getTps()+2,()->response(cx,done));
                            });
                        });
                    });
                });
            });
        });
    }

    private void response(int cx,Runnable done) {
        test.place(cx+1,y,z,"Lattice_Glass_Cable",UP);
        test.later(1,()->{
            check("Join32".equals(Blocks.state(world,cx,y,z)) && "Join16".equals(Blocks.state(world,cx+1,y,z)),
                "both cable ends join in one tick between power steps");
            test.later(world.getTps(),()->{
                test.place(cx+1,y,z,"air",UP);
                test.later(1,()->{
                    check(Blocks.DEFAULT_STATE.equals(Blocks.state(world,cx,y,z)),"cable arm retracts in one tick");
                    test.place(cx,y,z,"air",UP);
                    done.run();
                });
            });
        });
    }

    private static int count(com.hypixel.hytale.server.core.inventory.container.ItemContainer pockets,ItemStack key) {
        return Containers.stacks(pockets).stream().filter(key::isStackableWith).mapToInt(ItemStack::getQuantity).sum();
    }

    private void dismantle(PretendPlayer player,int cx) {
        var actor=player.ref().getReference();
        actor.getStore().forEachChunk(PlayerRef.getComponentType(),(chunk,buffer)->{
            for (int i=0;i<chunk.size();i++) if (actor.equals(chunk.getReferenceTo(i))) {
                var manager=chunk.getComponent(i,InteractionModule.get().getInteractionManagerComponent());
                var chain=InteractionContext.forInteraction(manager,actor,InteractionType.Secondary,buffer);
                if (!WrenchRay.hit(world,buffer,actor))
                    new WrenchInteraction().interact(world,buffer,chain,chain.getHeldItem(),new Vector3i(cx,y,z));
            }
        });
    }

    private boolean click(PretendPlayer player,ItemStack held,int at) {
        var binding=HeldToolAssetTests.binding(held,InteractionType.Primary);
        if (binding==null || binding.getInteractionIds().length==0
                || !(Interaction.getAssetMap().getAsset(binding.getInteractionIds()[0]) instanceof WrenchInteraction wrench)) return false;
        var actor=player.ref().getReference();
        boolean[] used={false};
        actor.getStore().forEachChunk(PlayerRef.getComponentType(),(chunk,buffer)->{
            for (int i=0;i<chunk.size();i++) if (actor.equals(chunk.getReferenceTo(i))) {
                var manager=chunk.getComponent(i,InteractionModule.get().getInteractionManagerComponent());
                var chain=InteractionContext.forInteraction(manager,actor,InteractionType.Primary,buffer);
                used[0]=wrench.interact(world,buffer,chain,chain.getHeldItem(),new Vector3i(at,y,z));
            }
        });
        return used[0];
    }
}
