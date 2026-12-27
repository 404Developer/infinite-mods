package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.builtin.adventure.farming.FarmingUtil;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.*;
import org.joml.Vector3i;

/** Capture the server's own roll before those new entities enter the spatial index. */
final class Harvest extends RefSystem<EntityStore> {
    private static final ScopedValue<List<Ref<EntityStore>>> ROLL=ScopedValue.newInstance();
    static boolean pick(World world,Vector3i at,GraftStation machine) {
        var block=Blocks.type(world,at.x,at.y,at.z);
        if(block==null || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(block)) return false;
        if(MachinePermissions.check(new MachinePermissions.Contact(world,null,at.x,at.y,at.z,Direction.DOWN,
                MachinePermissions.Kind.USE,"Rootstock_Harvester",block,ItemStack.EMPTY,""))==MachinePermissions.Decision.DENY) return false;
        var items=new ArrayList<Ref<EntityStore>>();
        boolean picked=ScopedValue.where(ROLL,items).call(()->FarmingUtil.harvest(world.getChunkStore().getStore(),
                world.getEntityStore().getStore(),null,at));
        if(!picked) return false;
        var port=ContainerPort.of(machine.out);
        for(var item:items) DroppedItems.collect(world,item,port);
        return true;
    }
    @Override public Query<EntityStore> getQuery(){ return ItemComponent.getComponentType(); }
    @Override public void onEntityAdded(Ref<EntityStore> ref,AddReason reason,Store<EntityStore> store,CommandBuffer<EntityStore> buffer) {
        if(reason==AddReason.SPAWN && ROLL.isBound()) ROLL.get().add(ref);
    }
    @Override public void onEntityRemove(Ref<EntityStore> ref,RemoveReason reason,Store<EntityStore> store,CommandBuffer<EntityStore> buffer) {}
}
