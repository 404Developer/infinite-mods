package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Two visitors open each Sky Stone finish and share the same last slot. */
record LatticeLidTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String text) { test.expect(ok,"Lattice lids • "+text); }
    private ItemContainerBlock at() {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,x,y,z);
    }
    private String state() { return Blocks.state(world,x,y,z); }

    void visit(PretendPlayer first,PretendPlayer other,Runnable done) {
        test.place(x,y,z,"Lattice_Sky_Stone_Chest",Direction.UP);
        test.place(x+2,y,z,"Lattice_Smooth_Sky_Stone_Chest",Direction.UP);
        test.later(12,()->operate(first,other,()->new LatticeLidTests(test,world,x+2,y,z).operate(other,first,done)));
    }
    private Runnable position(PretendPlayer p,double offset) {
        var actor=p.ref().getReference();
        var store=actor.getStore();
        var pos=new Vector3d(store.getComponent(actor,TransformComponent.getComponentType()).getPosition());
        var rotation=store.getComponent(actor,HeadRotation.getComponentType());
        var saved=new Rotation3f(rotation.getRotation());
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        short slot=(short)bar.getActiveSlot();
        var item=bar.getInventory().getItemStack(slot);
        bar.getInventory().setItemStackForSlot(slot,ItemStack.EMPTY,false);
        p.stand(x+.5+offset,y+.5-(BlockHit.eye(store,actor).y-pos.y),z+2.5);
        rotation.setRotation(Rotation3f.lookAt(-offset,0,-2));
        return ()->{
            rotation.setRotation(saved);
            p.stand(pos.x,pos.y,pos.z);
            bar.getInventory().setItemStackForSlot(slot,ItemStack.isEmpty(item) ? ItemStack.EMPTY : item,false);
        };
    }
    private void use(PretendPlayer p) {
        var actor=p.ref().getReference();
        var bar=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        new BareControlTests(test,world,p,bar,(short)bar.getActiveSlot(),new Vector3i(x,y,z)).use(false);
    }
    private void close(PretendPlayer p) {
        var actor=p.ref().getReference();
        var store=actor.getStore();
        var window=at().getWindows().get(p.ref().getUuid());
        if (window!=null) store.getComponent(actor,Player.getComponentType()).getWindowManager().closeWindow(actor,window.getId(),store);
    }
    private void operate(PretendPlayer first,PretendPlayer other,Runnable done) {
        var back=position(first,-.55);
        var returnOther=position(other,.55);
        int step=Math.max(12,world.getTps()/2+4);
        var cargo=new ItemStack("Lattice_Prism",7);
        var name=Blocks.withoutState(Blocks.type(world,x,y,z)).getId();
        check(at()!=null && at().getItemContainer().getCapacity()==36 && at().getWindows().isEmpty(),
            name+" native 36 slots");
        test.later(3,()->use(first));
        test.later(step,()->{
            var window=at().getWindows().get(first.ref().getUuid());
            check(window!=null && state().equals("OpenWindow"),"first opens "+name+" "+state());
            if (window!=null) window.getItemContainer().setItemStackForSlot((short)35,cargo,false);
            use(other);
        });
        test.later(2*step,()->{
            var second=at().getWindows().get(other.ref().getUuid());
            check(second!=null && at().getWindows().size()==2 && cargo.equals(second.getItemContainer().getItemStack((short)35)),
                "both see the same last slot "+at().getWindows().size());
            close(first);
        });
        test.later(3*step,()->{
            check(at().getWindows().size()==1 && at().getWindows().containsKey(other.ref().getUuid())
                && state().equals("OpenWindow"),"lid stays raised for second viewer "+state());
            close(other);
        });
        test.later(4*step,()->{
            check(at().getWindows().isEmpty() && state().equals("CloseWindow")
                && cargo.equals(at().getItemContainer().getItemStack((short)35)),"last close keeps cargo "+state());
            back.run();
            returnOther.run();
            done.run();
        });
    }
}
