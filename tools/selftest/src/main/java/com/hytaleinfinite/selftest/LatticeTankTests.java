package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Exercise the installed block's Use chain with the active hotbar, including a nonempty state. */
record LatticeTankTests(SelfTest test,World world,int x,int y,int z) {
    private static final String ID="Lattice_Sky_Stone_Tank";
    private void check(boolean ok,String label) { test.expect(ok,"Lattice cistern • "+label); }
    void visit(PretendPlayer p,Runnable done) {
        test.place(x,y,z,ID,Direction.UP);
        test.later(12,()->exercise(p,done));
    }

    private void exercise(PretendPlayer p,Runnable done) {
        var actor=p.ref().getReference();
        var store=actor.getStore();
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        short slot=bar.getActiveSlot();
        var bag=InventoryComponent.getCombined(store,actor,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var items=new ItemStack[bag.getCapacity()];
        for (short i=0;i<items.length;i++) items[i]=bag.getItemStack(i);
        bag.clear();
        var pos=new Vector3d(store.getComponent(actor,TransformComponent.getComponentType()).getPosition());
        var head=store.getComponent(actor,HeadRotation.getComponentType());
        var saved=new Rotation3f(head.getRotation());
        p.stand(x+.5,y+.5-(BlockHit.eye(store,actor).y-pos.y),z-2.5);
        head.setRotation(Rotation3f.lookAt(0,0,1));
        var action=new BareControlTests(test,world,p,bar,slot,new Vector3i(x,y,z));
        var port=FluidLookup.find(world,x,y,z,Direction.NORTH);
        var water=new ItemStack(LiquidMeasure.WATER);
        var empty=new ItemStack(LiquidMeasure.BUCKET);
        var milk=new ItemStack(LiquidMeasure.MILK);
        check(port!=null && port.capacity()==16000 && port.amount()==0,"empty sixteen bucket tank");
        bag.setItemStackForSlot(slot,water,false);
        int[] denied={0};
        try (var guard=MachinePermissions.register(c->{
            if (c.world()!=world || c.x()!=x || c.y()!=y || c.z()!=z || !p.ref().getUuid().equals(c.builder())
                    || !ID.equals(c.action()) || !c.product().equals("Water") || !water.equals(c.hand()))
                return MachinePermissions.Decision.PASS;
            denied[0]++;
            return MachinePermissions.Decision.DENY;
        })) {
            action.use();
            check(denied[0]==1 && water.equals(bag.getItemStack(slot)) && port.amount()==0 && !p.hasPage(),
                "denied pour leaves both sides untouched");
        }
        short space=(short)(slot==0 ? 1 : 0);
        var named=empty.withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(Message.raw("Wellspring"),null));
        var motion=store.getComponent(actor,MovementStatesComponent.getComponentType());
        var states=new MovementStates(motion.getMovementStates());
        var pair=new ItemStack(FluidContainers.EMPTY,2);
        int delay=Math.max(10,world.getTps()/2+4);
        test.later(delay,action::use);
        test.later(2*delay,()->{
            check(empty.equals(bag.getItemStack(slot)) && port.amount()==1000 && port.fluid().equals("Water") && !p.hasPage(),
                "pour from the active hand");
            check(Blocks.state(world,x,y,z).equals("Level1"),"first fill changes the tank model");
            for (var face:Direction.values()) {
                var side=FluidLookup.find(world,x,y,z,face);
                check(side!=null && side.amount()==1000 && side.fluid().equals("Water"),"shared volume on "+face);
            }
            bag.setItemStackForSlot(slot,milk,false);
            action.use();
        });
        test.later(3*delay,()->{
            check(milk.equals(bag.getItemStack(slot)) && port.amount()==1000 && port.fluid().equals("Water"),
                "refuse mixed contents");
            bag.setItemStackForSlot(slot,new ItemStack(LiquidMeasure.TANKARD),false);
            action.use();
        });
        test.later(4*delay,()->{
            check(new ItemStack(LiquidMeasure.MUG).equals(bag.getItemStack(slot)) && port.amount()==750,
                "drink measure takes exactly 250 mB");
            bag.setItemStackForSlot(slot,empty,false);
            action.use();
        });
        test.later(5*delay,()->{
            check(empty.equals(bag.getItemStack(slot)) && port.amount()==750,"no partial bucket");
            bag.setItemStackForSlot(slot,new ItemStack(PortableTank.SMALL),false);
            action.use();
        });
        test.later(6*delay,()->{
            var movable=TankExchange.unpack(bag.getItemStack(slot));
            check(movable!=null && movable.contents().amount()==750 && port.amount()==0,
                "Circuitry reservoir collects the remainder");
            check(port.insert("Water",15700,false)==15700,"prepare nearly full tank");
            action.use();
        });
        test.later(7*delay,()->{
            var movable=TankExchange.unpack(bag.getItemStack(slot));
            check(movable!=null && movable.contents().amount()==450 && port.amount()==16000,
                "portable reservoir tops off 300 and keeps 450");
            bag.setItemStackForSlot(slot,water,false);
            action.use();
        });
        test.later(8*delay,()->{
            check(water.equals(bag.getItemStack(slot)) && port.amount()==16000,"full rejects a bucket");
            check(Blocks.state(world,x,y,z).equals("Level4"),"completely full tank model");
            for (short i=0;i<items.length;i++) bag.setItemStackForSlot(i,i==slot ? pair : milk,false);
            action.use();
        });
        test.later(9*delay,()->{
            check(pair.equals(bag.getItemStack(slot)) && port.amount()==16000,"full bag rejects a stacked exchange");
            bag.setItemStackForSlot(space,ItemStack.EMPTY,false);
            action.use();
        });
        test.later(10*delay,()->{
            check(pair.withQuantity(1).equals(bag.getItemStack(slot)) && port.amount()==15000
                && FluidContainers.fluid(bag.getItemStack(space)).equals("Water"),"stack spends one and returns one");
            bag.setItemStackForSlot(slot,empty,false);
            action.use();
        });
        test.later(11*delay,()->{
            check(water.equals(bag.getItemStack(slot)) && port.amount()==14000,"lone bucket works with no free slots");
            bag.setItemStackForSlot(slot,named,false);
            action.use();
        });
        test.later(12*delay,()->{
            check(named.equals(bag.getItemStack(slot)) && port.amount()==14000,"keep named vessels intact");
            var crouch=new MovementStates(states);
            crouch.crouching=true;
            motion.setMovementStates(crouch);
            bag.setItemStackForSlot(slot,water,false);
            action.use();
        });
        test.later(13*delay,()->{
            check(p.hasPage() && water.equals(bag.getItemStack(slot)) && port.amount()==14000,
                "crouch opens the page instead of pouring");
            if (p.hasPage()) p.dismiss();
            motion.setMovementStates(states);
            bag.clear();
        });
        test.later(14*delay,action::use);
        test.later(15*delay,()->{
            check(p.hasPage(),"empty hand opens the tank page");
            if (p.hasPage()) p.dismiss();
            head.setRotation(saved);
            p.stand(pos.x,pos.y,pos.z);
            for (short i=0;i<items.length;i++) if (!ItemStack.isEmpty(items[i])) bag.setItemStackForSlot(i,items[i],false);
            // The client's Dismiss event runs after this world callback. Do not
            // deliver it to the next test's freshly opened terminal.
            test.when(()->!p.hasPage(),world.getTps(),()->test.later(2,done));
        });
    }
}
