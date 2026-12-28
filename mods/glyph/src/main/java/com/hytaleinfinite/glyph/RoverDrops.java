package com.hytaleinfinite.glyph;

import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockBreaking;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;

/** A freshly harvested item can enter the spatial index after Lua has moved the Rover.
 * Record only spawns from this action. Full cargo leaves remaining drops in the world. */
final class RoverDrops extends RefSystem<EntityStore> {
    private static final ScopedValue<ArrayList<Ref<EntityStore>>> SPAWNS=ScopedValue.newInstance();

    // Native chests, processing benches and pack machines enqueue their contents
    // with World.execute during removal. Bracket those tasks on this world's
    // queue. Never sweep existing ground items or wait for an arbitrary tick.
    private record Removal(World world,int x,int y,int z,ArrayList<Ref<EntityStore>> spawned) {}
    private static final ThreadLocal<Removal> REMOVAL=new ThreadLocal<>();

    static boolean shatter(World world,Machine machine,int x,int y,int z) {
        var rover=machine.node;
        if (BlockModule.getBlockEntity(world,x,y,z)==null)
            return gather(world,rover,()->BlockBreaking.shatter(world,x,y,z));

        var removal=new Removal(world,x,y,z,new ArrayList<>());
        world.execute(()->REMOVAL.set(removal));
        boolean success=false;
        try {
            success=gather(world,rover,()->BlockBreaking.shatter(world,x,y,z));
            machine.collecting=success;
            return success;
        } finally {
            boolean collect=success;
            world.execute(()->{
                REMOVAL.remove();
                if (!collect) return;
                try {
                    collect(world,rover,removal.spawned);
                } finally {
                    machine.finishDrops();
                }
            });
        }
    }

    /** Fill from the selected slot, wrapping to the start of the cargo grid. */
    static int insert(GlyphNode rover,ItemStack stack,boolean simulate) {
        return insert(rover.inventory(),rover.selected,stack,simulate);
    }

    static int insert(SimpleItemContainer bag,int selected,ItemStack stack,boolean simulate) {
        if (ItemStack.isEmpty(stack)) return 0;
        int remaining=stack.getQuantity();
        for (int i=0;i<16 && remaining>0;i++) {
            short slot=(short)((selected+i)%16);
            remaining-=Inventory.insert(bag,slot,stack,remaining,simulate);
        }
        return stack.getQuantity()-remaining;
    }

    static ItemPort receiver(GlyphNode rover) {
        return new ItemPort() {
            @Override public int insert(ItemStack stack,boolean simulate) { return RoverDrops.insert(rover,stack,simulate); }
            @Override public ItemStack extract(int n,java.util.function.Predicate<ItemStack> match,boolean simulate) { return null; }
        };
    }

    static boolean gather(World world,GlyphNode rover,BooleanSupplier action) {
        var items=new ArrayList<Ref<EntityStore>>();
        boolean ok=ScopedValue.where(SPAWNS,items).call(action::getAsBoolean);
        // A block reaction or NPC counter-attack may have broken this Rover.
        // Its inventory has already dropped. Never collect into a detached component.
        if (ok) collect(world,rover,items);
        return ok;
    }

    private static void collect(World world,GlyphNode rover,ArrayList<Ref<EntityStore>> items) {
        if (items.isEmpty()) return;
        var cargo=receiver(rover);
        int taken=0;
        for (var ref:items) {
            if (GlyphNode.at(world,rover.pos)!=rover) return;
            if (ref.isValid()) taken+=DroppedItems.collect(world,ref,cargo);
        }
        if (taken>0) rover.changed(world);
    }

    @Override public Query<EntityStore> getQuery() { return ItemComponent.getComponentType(); }

    @Override public void onEntityAdded(Ref<EntityStore> ref,AddReason reason,Store<EntityStore> store,
                                        CommandBuffer<EntityStore> buffer) {
        if (reason!=AddReason.SPAWN) return;
        if (SPAWNS.isBound()) { SPAWNS.get().add(ref); return; }
        var removal=REMOVAL.get();
        if (removal==null || removal.world!=store.getExternalData().getWorld()) return;
        var transform=buffer.getComponent(ref,TransformComponent.getComponentType());
        if (transform==null) return;
        var at=transform.getPosition();
        if (Math.abs(at.x()-removal.x-.5)<=2 && Math.abs(at.y()-removal.y-.5)<=2
                && Math.abs(at.z()-removal.z-.5)<=2) removal.spawned.add(ref);
    }

    @Override public void onEntityRemove(Ref<EntityStore> ref,RemoveReason reason,Store<EntityStore> store,
                                         CommandBuffer<EntityStore> buffer) {}
}
