package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityVisibilityFilter;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** A fitted cover and the equipment behind it have different audiences.
 * All entities and collision boxes stay in place when players change hands. */
final class FacadeView extends EntityVisibilityFilter {
    private static ComponentType<EntityStore,Layer> type;

    private record Layer(boolean outer) implements Component<EntityStore> {
        @Override public Layer clone() { return this; }
    }

    static void register(LatticePlugin plugin) {
        var entities=plugin.getEntityStoreRegistry();
        type=entities.registerComponent(Layer.class,()->new Layer(true));
        entities.registerSystem(new FacadeView());
    }

    static void mark(Ref<EntityStore> entity,boolean covered,boolean outer) {
        if (entity==null || !entity.isValid()) return;
        var store=entity.getStore();
        var layer=store.getComponent(entity,type);
        if (covered) {
            if (layer==null || layer.outer()!=outer) store.putComponent(entity,type,new Layer(outer));
        } else if (layer!=null) store.removeComponent(entity,type);
    }

    private static boolean tool(ItemStack item) {
        return !ItemStack.isEmpty(item) && item.getItemId().equals("Lattice_Network_Tool");
    }

    static boolean holding(InventoryComponent.Hotbar bar,InventoryComponent.Utility off) {
        if (bar!=null && bar.getActiveSlot()>=0 && bar.getActiveSlot()<bar.getInventory().getCapacity()
                && tool(bar.getInventory().getItemStack(bar.getActiveSlot()))) return true;
        return off!=null && off.getActiveSlot()>=0 && off.getActiveSlot()<off.getInventory().getCapacity()
            && tool(off.getInventory().getItemStack(off.getActiveSlot()));
    }

    @Override public Query<EntityStore> getQuery() { return type; }

    @Override public boolean appliesTo(ArchetypeChunk<EntityStore> viewers,int index,CommandBuffer<EntityStore> commands) {
        return viewers.getComponent(index,PlayerRef.getComponentType())!=null;
    }

    @Override public boolean isHidden(ArchetypeChunk<EntityStore> viewers,int index,Ref<EntityStore> entity,
                                      CommandBuffer<EntityStore> commands) {
        var layer=commands.getComponent(entity,type);
        return layer!=null && layer.outer()==holding(viewers.getComponent(index,InventoryComponent.Hotbar.getComponentType()),
            viewers.getComponent(index,InventoryComponent.Utility.getComponentType()));
    }
}
