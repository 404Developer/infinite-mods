package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.vehicle.MinecartComponent;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.*;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import org.joml.Vector3d;

/** Carry a real container between two separate Rovers using a native Hytale rail kart. */
record GlyphVehicleTests(SelfTest test,World world,int x,int y,int z) {
    private static final String CASE="Glyph_Field_Case";
    private static final String LOAD="Soil_Dirt";

    void run() {
        for (int i=-1;i<=5;i++) for (int j=0;j<=2;j++) test.place(x+i,y-1,z+j,"Rock_Stone",Direction.UP);
        test.place(x,y,z,"Glyph_Rover",Direction.UP);
        test.place(x+4,y,z,"Glyph_Rover",Direction.UP);
        var entity=EntityStore.REGISTRY.newHolder();
        entity.addComponent(TransformComponent.getComponentType(),new TransformComponent(
            new Vector3d(x+.5,y+.15,z+1.5),Rotation3f.ZERO));
        entity.addComponent(MinecartComponent.getComponentType(),new MinecartComponent("Rail_Kart"));
        entity.addComponent(Velocity.getComponentType(),new Velocity(new Vector3d()));
        entity.addComponent(UUIDComponent.getComponentType(),UUIDComponent.randomUUID());
        var store=world.getEntityStore().getStore();
        var kart=store.addEntity(entity,AddReason.SPAWN);
        var sender=GlyphNode.at(world,x,y,z);
        var receiver=GlyphNode.at(world,x+4,y,z);
        var bag=sender.inventory();
        var item=new ItemStack(CASE);
        bag.setItemStackForSlot((short)0,item);
        var tray=ItemStackItemContainer.ensureConfiguredContainer(bag,(short)0,item.getItem().getItemStackContainerConfig());
        tray.setItemStackForSlot((short)0,new ItemStack(LOAD,16));
        bag.setItemStackForSlot((short)1,new ItemStack(LOAD,64));
        bag.setItemStackForSlot((short)2,new ItemStack(CASE));
        sender.save(world,"startup.lua","""
            assert(turtle.place() and turtle.getItemCount()==0)
            assert(turtle.select(3) and not turtle.place() and not turtle.drop())
            assert(turtle.getItemCount()==1)
            assert(turtle.select(2) and turtle.drop(32) and turtle.getItemCount()==32)
            print("loaded")
            """);
        sender.boot(world,null);
        test.when(()->sender.screen().contains("loaded") || sender.status().equals("Ready"),140,()->{
            var tag=kart.isValid()?store.getComponent(kart,Nameplate.getComponentType()):null;
            var ok=sender.screen().contains("loaded") && tag!=null && "Field Case".equals(tag.getText());
            test.expect(ok,"Glyph / load 32 into a rail kart with 16 and reject a nested case / "+summary(sender));
            sender.powerOff(world);
            if (!ok) return;
            var travel=store.removeEntity(kart,RemoveReason.UNLOAD);
            travel.getComponent(TransformComponent.getComponentType()).setPosition(new Vector3d(x+4.5,y+.15,z+1.5));
            var arrived=store.addEntity(travel,AddReason.LOAD);
            receiver.save(world,"startup.lua","""
                assert(turtle.place() and turtle.getItemDetail().name=="Glyph_Field_Case")
                assert(turtle.equipLeft())
                local case=assert(peripheral.wrap("left"))
                assert(case.list()[1].count==48)
                assert(turtle.unequipLeft() and turtle.place())
                assert(turtle.suck(8) and turtle.getItemCount()==8)
                print("received")
                """);
            receiver.boot(world,null);
            test.when(()->receiver.screen().contains("received") || receiver.status().equals("Ready"),175,()->{
                test.expect(receiver.screen().contains("received") && bag.getItemStack((short)1).getQuantity()==32,
                    "Glyph / move the kart, recover 48 in the Field Case, refit it and take eight / "+summary(receiver));
                receiver.powerOff(world);
                if (arrived.isValid()) store.removeEntity(arrived,RemoveReason.REMOVE);
                test.later(5,()->{
                    var found=new SimpleItemContainer((short)8);
                    DroppedItems.collect(world,new Vector3d(x-1,y-2,z),new Vector3d(x+6,y+4,z+3),ContainerPort.of(found));
                    var items=Containers.stacks(found);
                    int count=0;
                    if (items.size()==1 && CASE.equals(items.getFirst().getItemId())) {
                        var returned=ItemStackItemContainer.ensureConfiguredContainer(found,(short)0,item.getItem().getItemStackContainerConfig());
                        for (var stack:Containers.stacks(returned)) if (LOAD.equals(stack.getItemId())) count+=stack.getQuantity();
                    }
                    test.expect(count==40,"Glyph / broken kart releases one Field Case with all remaining cargo / "+items.size()+" / "+count);
                });
            });
        });
    }

    private static String summary(GlyphNode node) { return node.status()+" "+node.screen().replaceAll("\\s+"," ").strip(); }
}
