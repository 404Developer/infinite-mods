package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Monitor;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

record LatticeCpuRefitTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice refit • "+what); }
    private Device unit() { return Device.at(world,x,y,z); }
    private Device component(int i) { return Device.at(world,x-1,y,z+i); }
    private boolean use(PretendPlayer user,boolean crouch) {
        return Monitor.use(user.ref(),world,new Vector3i(x,y,z),EAST,crouch);
    }
    private static ItemStack part(String name) { return new ItemStack("Lattice_"+name); }
    private static int count(ItemContainer bag,String name) {
        return Containers.stacks(bag).stream().filter(s->s.getItemId().equals("Lattice_"+name)).mapToInt(ItemStack::getQuantity).sum();
    }

    void visit(PretendPlayer user,Runnable done) {
        user.stand(x+1.5,y+.1,z+.5);
        var actor=user.ref().getReference();
        var store=actor.getStore();
        var mode=store.getComponent(actor,Player.getComponentType()).getGameMode();
        var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bag=InventoryComponent.getCombined(store,actor,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var saved=new ItemStack[bag.getCapacity()];
        for (short i=0;i<saved.length;i++) saved[i]=bag.getItemStack(i);
        bag.clear();
        if (mode!=GameMode.Adventure) Player.setGameMode(actor,GameMode.Adventure,store);
        Runnable restore=()->{
            if (user.hasPage()) user.dismiss();
            bag.clear();
            for (short i=0;i<saved.length;i++) if (!ItemStack.isEmpty(saved[i])) bag.setItemStackForSlot(i,saved[i],false);
            if (mode!=GameMode.Adventure) Player.setGameMode(actor,mode,store);
            done.run();
        };
        for (int i=0;i<4;i++) test.place(x-1,y,z+i,"Lattice_"+List.of("Crafting_Storage_1K","Pattern_Terminal",
            "Pattern_Provider","Creative_Energy_Cell").get(i),UP);
        test.place(x,y,z,"Lattice_Crafting_Unit",UP);
        test.when(()->unit()!=null && unit().online(),75,()->{
            if (!check(unit()!=null && unit().online() && unit().craftingMemory()==1024,"idle two-block CPU")) {
                restore.run();
                return;
            }
            var origin=unit();
            short slot=hot.getActiveSlot();
            var bar=hot.getInventory();
            var processor=part("Engineering_Processor");
            bar.setItemStackForSlot(slot,processor,false);
            try (var veto=MachinePermissions.register(c->c.world()==world && c.x()==x && c.y()==y && c.z()==z
                    && c.kind()==MachinePermissions.Kind.PLACE ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                check(use(user,false) && unit()==origin && processor.equals(bar.getItemStack(slot)),"protected unit keeps component");
            }
            var encoder=component(1);
            encoder.bays().setItemStackForSlot(ZERO,part("Blank_Pattern"),false);
            encoder.changed();
            boolean encoded=Crafting.encodeProcess(encoder,List.of(part("Prism")),List.of(part("Prism_Dust")));
            if (encoded) Containers.move(encoder.result(),ZERO,component(2).bays(),ZERO,1);
            component(2).changed();
            var jobs=Crafting.craftable(encoder);
            if (!check(jobs.size()==1 && Crafting.request(encoder,jobs.keySet().iterator().next(),1).startsWith("Queued")
                    && origin.pending()==1,"queue job on adjacent storage")) { restore.run(); return; }
            check(use(user,false) && unit()==origin && processor.equals(bar.getItemStack(slot))
                && origin.pending()==1 && Crafting.cancelJob(origin),"active neighbour blocks refit and keeps job");
            test.later(4,()->{
                if (!check(use(user,false) && unit()!=origin && unit().kind().equals("Crafting_Accelerator")
                        && count(bag,"Engineering_Processor")==0,"install one processor")) { restore.run(); return; }
                test.when(()->unit().online(),60,()->{
                    check(unit().craftingThreads()==2 && unit().craftingMemory()==1024,"second thread active");
                    for (short i=0;i<bag.getCapacity();i++) bag.setItemStackForSlot(i,new ItemStack("Rock_Stone"),false);
                    var memory=part("Memory_1K").withQuantity(2);
                    bar.setItemStackForSlot(slot,memory,false);
                    check(use(user,false) && unit().kind().equals("Crafting_Accelerator")
                        && memory.equals(bar.getItemStack(slot)),"full inventory refuses a split stack");
                    bag.clear();
                    cycle(user,bag,bar,slot,0,restore);
                });
            });
        });
    }

    private static final int[] TIERS={1,4,16,64,256};

    private void cycle(PretendPlayer user,ItemContainer bag,ItemContainer bar,short slot,int index,Runnable done) {
        boolean remove=index>TIERS.length, monitor=index==TIERS.length;
        String next=remove ? "Crafting_Unit" : monitor ? "Crafting_Monitor" : "Crafting_Storage_"+TIERS[index]+"K";
        String old=index==0 ? "Engineering_Processor" : remove ? "Storage_Monitor" : "Memory_"+TIERS[index-1]+"K";
        if (!remove) bar.setItemStackForSlot(slot,part(monitor ? "Storage_Monitor" : "Memory_"+TIERS[index]+"K"),false);
        int memory=1024*(1+(monitor || remove ? 0 : TIERS[index]));
        if (!check(use(user,remove) && unit()!=null && unit().kind().equals(next) && count(bag,old)==1
                && Containers.stacks(bag).size()==1,"recover "+old+" when fitting "+next)) { done.run(); return; }
        bag.clear();
        test.when(()->unit().online(),60,()->{
            if (!check(unit().online() && unit().craftingMemory()==memory && unit().craftingThreads()==1,
                    "rebuilt with "+memory+" bytes and one thread")) { done.run(); return; }
            if (monitor) check(Direction.SOUTH.toWorld(Blocks.rotation(world,x,y,z))==EAST,"monitor faces clicked side");
            if (remove) {
                check(!user.hasPage() && unit().kind().equals("Crafting_Unit"),"remove monitor with empty crouched hand");
                done.run();
            } else cycle(user,bag,bar,slot,index+1,done);
        });
    }
}
