package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeHandoffTests(SelfTest test,World world,int x,int y,int z) {
    private Device radio(int dy) { return Device.at(world,x+1,y+dy,z-1); }
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice roaming • "+text); }

    void walk(ItemStack paired,PretendPlayer player,Runnable done) {
        var ref=player.ref().getReference();
        var hot=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var original=bar.getItemStack(slot);
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        short key=0;
        var saved=bag.getItemStack(key);
        var radio=ItemEnergy.with(paired,5000,5000);
        bar.setItemStackForSlot(slot,radio,false);
        var copper=new ItemStack("Ingredient_Bar_Copper",3);
        bag.setItemStackForSlot(key,copper,false);
        Runnable cleanup=()->{
            player.dismiss();
            bar.setItemStackForSlot(slot,original,false);
            bag.setItemStackForSlot(key,saved,false);
            player.stand(x+2.5,y+1,z+.5);
            done.run();
        };
        double px=x+1.5,pz=z-.5;
        player.stand(px,y-15.25,pz);
        check(Handheld.link(world,radio,px,y-15.25,pz)==radio(0)
                && Handheld.link(world,radio,px,y+17.25,pz)==radio(1)
                && Handheld.link(world,radio,px,y+17.51,pz)==null,"the two outer edges need different radios");
        var page=Handheld.open(player.ref(),bar,slot);
        if (!check(page!=null && ItemEnergy.get(bar.getItemStack(slot))==4685,"open via the lower radio at 315 E")) {
            cleanup.run();
            return;
        }
        player.open(page);
        var manager=ref.getStore().getComponent(ref,com.hypixel.hytale.server.core.entity.entities.Player.getComponentType()).getPageManager();
        int[] section={0};
        test.later(4,()->player.stand(px,y+1,pz));
        test.later(7,()->player.stand(px,y+17.25,pz));
        test.later(11,()->player.click("Storage",key,false));
        test.later(17,()->{
            var port=Device.at(world,x+2,y,z).port(UP);
            var deposited=port.extract(3,copper::isStackableWith,false);
            check(copper.equals(deposited) && ItemStack.isEmpty(bag.getItemStack(key))
                && ItemEnergy.get(bar.getItemStack(slot))==4682,"one page crosses coverage and deposits three bars once");
            player.stand(px,y+3.5,pz);
        });
        test.later(world.getTps()+9,()->{
            check(ItemEnergy.get(bar.getItemStack(slot))==4642,
                "renew at the nearest radio for 40 E ("+ItemEnergy.get(bar.getItemStack(slot))+")");
            bag.setItemStackForSlot(key,copper,false);
            section[0]=player.dragSection(102);
            player.stand(px,y+17.51,pz);
            player.click("Storage",key,false);
        });
        test.later(world.getTps()+18,()->{
            var port=Device.at(world,x+2,y,z).port(UP);
            check(ItemStack.isEmpty(port.extract(3,copper::isStackableWith,true)) && copper.equals(bag.getItemStack(key))
                && ItemEnergy.get(bar.getItemStack(slot))==4642,"outside coverage the same page cannot spend or transfer");
            check(player.hasPage() && player.text("RadioReason").contains("range"),"outage identifies the lost connection");
            check(manager.getCustomPage()==page && player.seen().contains("#Disconnected") && !player.seen().contains("#Dock"),
                "lost coverage keeps the same page with all item controls hidden");
            player.click("Source");
            player.stand(px,y+17.25,pz);
            test.later(10,()->{
                check(player.hasPage() && player.text("SourceText").equals("Items")
                    && ItemEnergy.get(bar.getItemStack(slot))==4642,"automatic reconnect reuses the prepaid second");
                check(manager.getCustomPage()==page && player.seen().contains("#Dock") && !player.seen().contains("#Disconnected")
                    && player.text("SourceText").equals("Items"),"same page returns without replaying the offline tab switch");
                check(player.dragSection(102)!=section[0],"old drag sections expire across the radio outage");
                player.dismiss();
            });
            test.later(16,()->{
                player.stand(px,y+17.25,pz);
                var reverse=Handheld.open(player.ref(),bar,slot);
                if (!check(reverse!=null && ItemEnergy.get(bar.getItemStack(slot))==4327,
                        "reopen on the upper radio")) { cleanup.run(); return; }
                player.open(reverse);
                test.later(6,()->{
                    var seen=new java.util.concurrent.atomic.AtomicBoolean();
                    var policy=MachinePermissions.register(c->{
                        if (c.world()!=world || c.x()!=x+1 || c.y()!=y || c.z()!=z-1
                            || c.kind()!=MachinePermissions.Kind.USE || !player.ref().getUuid().equals(c.builder()))
                            return MachinePermissions.Decision.PASS;
                        seen.set(true);
                        return MachinePermissions.Decision.DENY;
                    });
                    player.stand(px,y-15.25,pz);
                    player.click("Storage",key,false);
                    test.later(8,()->{
                        policy.close();
                        check(seen.get() && copper.equals(bag.getItemStack(key)) && ItemEnergy.get(bar.getItemStack(slot))==4327
                            && ItemStack.isEmpty(port.extract(3,copper::isStackableWith,true)),
                            "a claim on the newly reached radio blocks the move without charging");
                        cleanup.run();
                    });
                });
            });
        });
    }
}
