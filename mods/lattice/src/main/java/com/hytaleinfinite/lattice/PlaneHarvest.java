package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import org.joml.Vector3d;
import com.hytaleinfinite.api.world.BlockBreaking;
import java.util.ArrayList;
import java.util.List;

/** Only the entities created by this native break belong to the plane. The server
 * handles container contents, saved energy, machine parts and random crop yields. */
final class PlaneHarvest extends RefSystem<EntityStore> {
    private static final ScopedValue<List<Ref<EntityStore>>> DROPS=ScopedValue.newInstance();

    @Override public Query<EntityStore> getQuery() { return ItemComponent.getComponentType(); }

    @Override public void onEntityAdded(Ref<EntityStore> ref,AddReason reason,Store<EntityStore> store,
                                        CommandBuffer<EntityStore> buffer) {
        if (reason==AddReason.SPAWN && DROPS.isBound()) DROPS.get().add(ref);
    }

    @Override public void onEntityRemove(Ref<EntityStore> ref,RemoveReason reason,Store<EntityStore> store,
                                         CommandBuffer<EntityStore> buffer) {}

    // A removed network member invalidates the current grid mid-break. Only
    // retry the exact untouched drop on the first rebuilt, powered grid.
    record Pending(Device plane,Ref<EntityStore> ref,ItemStack original) {
        void collect(World world) {
            if (!plane.attached() || !plane.online() || !ref.isValid()) return;
            var item=ref.getStore().getComponent(ref,ItemComponent.getComponentType());
            if (item!=null && original.equals(item.getItemStack()))
                DroppedItems.collect(world,ref,new TerminalTransfer(plane,null));
        }
    }

    private static boolean harvest(World world,int x,int y,int z,List<ItemStack> cargo) {
        long pos=BlockPos.pack(x,y,z);
        // Native chest contents spawn later, outside the break call. Empty only
        // closed, ordinary boxes. A rejected break restores every original slot.
        var chest=BlockMotion.storageTemplate(Blocks.type(world,x,y,z))==null
            ? null : SpatialCargo.closedChest(world,pos);
        if (chest==null || chest.isEmpty()) return BlockBreaking.shatter(world,x,y,z);
        var contents=new SlotEdit(chest);
        for (int i=0;i<contents.size();i++) {
            var stack=contents.get(i);
            if (!ItemStack.isEmpty(stack)) cargo.add(stack);
            contents.put(i,null);
        }
        return SlotEdit.commitWith(()->BlockBreaking.shatter(world,x,y,z),contents);
    }

    /** Wrench returns only this removal's drops to the player. Existing
     * loose items stay put, as does any overflow that cannot fit. */
    static void pickup(World world,org.joml.Vector3i p,Device target,short bay,com.hytaleinfinite.api.item.ItemPort inventory) {
        var found=new ArrayList<Ref<EntityStore>>();
        var cargo=new ArrayList<ItemStack>();
        if (target==null) {
            long pos=BlockPos.pack(p.x,p.y,p.z);
            var tank=com.hytaleinfinite.api.world.BlockEntities.get(SkyTank.type,world,p.x,p.y,p.z);
            if (tank!=null) {
                var liquid=tank.fluidPort(com.hytaleinfinite.api.world.Direction.UP);
                if (liquid.amount()>0) cargo.add(FluidParcel.seal(liquid.fluid(),liquid.amount()));
            } else if (SpatialCargo.closedChest(world,pos)==null) return;
        }
        boolean removed=ScopedValue.where(DROPS,found).call(()->{
            if (bay<0) return ScatterOnBreak.collect(world,BlockPos.pack(p.x,p.y,p.z),
                ()->harvest(world,p.x,p.y,p.z,cargo),cargo::add);
            var part=target.bays().getItemStack(bay);
            if (ItemStack.isEmpty(part) || !target.bays().removeItemStackFromSlot(bay,1).succeeded()) return false;
            cargo.add(part.withQuantity(1));
            target.changed();
            return true;
        });
        if (!removed) return;
        for (var stack:cargo) {
            int n=inventory.insert(stack,false);
            if (n<stack.getQuantity()) DroppedItems.scatter(world,p.x,p.y,p.z,List.of(stack.withQuantity(stack.getQuantity()-n)));
        }
        for (var ref:found) if (ref.isValid()) DroppedItems.collect(world,ref,inventory);
    }

    static boolean breakBlock(Device d,int x,int y,int z,int credit) {
        var grid=d.grid;
        var found=new ArrayList<Ref<EntityStore>>();
        var world=grid.world;
        var cargo=new ArrayList<ItemStack>();
        boolean removed=ScopedValue.where(DROPS,found).call(()->ScatterOnBreak.collect(world,BlockPos.pack(x,y,z),
            ()->harvest(world,x,y,z,cargo),cargo::add));
        if (!removed) return false;
        if (d.transferCredit!=credit) { d.transferCredit=credit; d.persist(); }
        // Materialize every real stack once. Rejected items and partial
        // transfers keep their physical remainder, including nonempty cells.
        for (var stack:cargo) {
            var ref=DroppedItems.spawn(world,new Vector3d(x+.5,y+.5,z+.5),new Vector3d(),stack);
            if (ref!=null) found.add(ref);
            else DroppedItems.scatter(world,x,y,z,List.of(stack));
        }
        var sink=d.grid==grid && d.online() && d.attached() ? new TerminalTransfer(d,null) : null;
        for (var ref:found) {
            if (sink!=null && d.online() && d.grid==grid) DroppedItems.collect(world,ref,sink);
            else if (ref.isValid()) {
                var item=ref.getStore().getComponent(ref,ItemComponent.getComponentType());
                if (item!=null && !ItemStack.isEmpty(item.getItemStack()))
                    Networks.local(world).planeDrops.add(new Pending(d,ref,item.getItemStack()));
            }
        }
        return true;
    }
}
