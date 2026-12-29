package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.BlockFrame;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Monitor;
import org.joml.Vector3d;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.*;

/** Manual retrieval can cancel a charge. The extraction port still cannot. */
record LatticeHandChargeTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String text) { test.expect(ok,"Lattice hand charging • "+text); }
    private boolean use(PretendPlayer player,int offset,boolean settings) {
        return Monitor.use(player.ref(),world,new Vector3i(x+offset,y,z),NORTH,settings);
    }
    private void receive(ItemStack expected,Runnable next) {
        var chest=new SimpleItemContainer((short)4);
        var sink=ContainerPort.of(chest);
        var from=new Vector3d(x-1,y-.3,z);
        var to=new Vector3d(x,y+1,z+1);
        test.when(()->DroppedItems.collect(world,from,to,sink)>0,2*world.getTps(),()->{
            check(expected.equals(chest.getItemStack((short)0)) && DroppedItems.collect(world,from,to,sink)==0,
                "one exact stack at the west opening "+expected.getItemId());
            next.run();
        });
    }
    void visit(PretendPlayer player,Runnable done) {
        test.place(x,y,z,"Lattice_Charger",UP);
        test.place(x+1,y,z,"Lattice_Crank",UP);
        test.place(x-1,y-1,z,"Rock_Stone",UP);
        Blocks.reorient(world,x,y,z,new BlockFrame(WEST,UP).rotation());
        test.later(18,()->{
            var actor=player.ref().getReference();
            var store=actor.getStore();
            var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
            short slot=hot.getActiveSlot();
            var bar=hot.getInventory();
            var old=bar.getItemStack(slot);
            var pos=new Vector3d(store.getComponent(actor,TransformComponent.getComponentType()).getPosition());
            var charger=Device.at(world,x,y,z);
            var crank=Device.at(world,x+1,y,z);
            var blank=new ItemStack("Lattice_Blank_Book",3).withMetadata("Notebook",Codec.STRING,"Survey");
            bar.setItemStackForSlot(slot,blank,false);
            player.stand(x+.5,y,z-9.5);
            check(!use(player,0,false) && !use(player,1,false),"too far to load or turn");
            player.stand(x+.5,y,z-3.5);
            try (var guard=MachinePermissions.register(c->c.world()==world && c.y()==y && c.z()==z
                    && (c.x()==x || c.x()==x+1) && player.ref().getUuid().equals(c.builder())
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                check(!use(player,0,false) && !use(player,1,false) && bar.getItemStack(slot).equals(blank)
                    && charger.bays().isEmpty() && crank.networkEnergy().getAmount()==0,"station protection covers both shortcuts");
            }
            check(use(player,0,false) && !player.hasPage() && bar.getItemStack(slot).equals(blank.withQuantity(2))
                && charger.bays().getItemStack((short)0).equals(blank.withQuantity(1))
                && ItemStack.isEmpty(charger.port(UP).extract(1,s->true,false)),
                "load one of three, preserve metadata and hide the unfinished input");
            bar.setItemStackForSlot(slot,ItemStack.EMPTY,false);
            check(use(player,0,false) && !player.hasPage() && charger.bays().isEmpty(),"bare hand cancels an unpowered charge");
            receive(blank.withQuantity(1),()->{
                var compass=new ItemStack("Lattice_Survey_Compass");
                bar.setItemStackForSlot(slot,compass,false);
                check(use(player,0,true) && player.hasPage() && bar.getItemStack(slot).equals(compass)
                    && charger.bays().isEmpty(),"crouch opens the console with an eligible item");
                test.later(4,()->{
                    check(player.seen().contains("#WorkTrack") && !player.seen().contains("#WorkFill")
                        && player.text("WorkStatus").equals("Idle"),"empty Charger has an idle meter");
                    player.dismiss();
                });
                test.later(10,()->{
                    check(use(player,0,false) && ItemStack.isEmpty(bar.getItemStack(slot)) && !player.hasPage(),
                        "hand in a Survey Compass");
                    long before=crank.networkEnergy().getAmount();
                    check(use(player,1,false) && !player.hasPage() && crank.networkEnergy().getAmount()==before+160,
                        "one turn supplies exactly 160 E without opening the page");
                    check("Turning".equals(Blocks.state(world,x+1,y,z)),"manual turn lights the bearing");
                    for (int i=2;i<=10;i++) check(use(player,1,false) && !player.hasPage()
                        && crank.networkEnergy().getAmount()==before+160*i,"turn "+i+" before the next machine step");
                    test.when(()->!charger.result().isEmpty(),70*world.getTps(),()->{
                        test.place(x-1,y,z,"Rock_Stone",UP);
                        check(use(player,0,false) && player.hasPage() && !charger.result().isEmpty(),
                            "a blocked opening keeps the product in the console");
                        player.dismiss();
                        test.place(x-1,y,z,"air",UP);
                        test.later(6,()->{
                            check(use(player,0,false) && !player.hasPage() && charger.result().isEmpty(),"release the finished compass");
                            receive(new ItemStack("Lattice_Meteorite_Compass"),()->{
                                check(use(player,1,true) && player.hasPage(),"crouch opens the Crank console");
                                player.dismiss();
                                player.stand(pos.x,pos.y,pos.z);
                                bar.setItemStackForSlot(slot,ItemStack.isEmpty(old) ? ItemStack.EMPTY : old,false);
                                test.later(4,done);
                            });
                        });
                    });
                });
            });
        });
    }
}
