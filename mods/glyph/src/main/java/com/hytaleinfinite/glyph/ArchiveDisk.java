package com.hytaleinfinite.glyph;

import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule.BlockStateInfo;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.Set;

/** Read the unopened stash's table before Hytale consumes it. Give the normal loot first pick of slots. */
final class ArchiveDisk extends RefSystem<ChunkStore> {
    static final String ID="Glyph_Archive_Disk";
    private static final Set<String> TABLES=Set.of(
        "Zone1_Goblin_Tier3","Portals_Hollows_Ancient_Chest","Portals_Goblin_Chest_Cache");
    private final Query<ChunkStore> query=Query.and(ItemContainerBlock.getComponentType(),BlockStateInfo.getComponentType());

    @Override public Set<Dependency<ChunkStore>> getDependencies() { return RootDependency.firstSet(); }
    @Override public Query<ChunkStore> getQuery() { return query; }

    @Override public void onEntityAdded(Ref<ChunkStore> ref,AddReason reason,Store<ChunkStore> store,
                                        CommandBuffer<ChunkStore> commands) {
        var chest=store.getComponent(ref,ItemContainerBlock.getComponentType());
        String table=chest.getDroplist();
        if (table==null || !TABLES.contains(table)
                || !store.getExternalData().getWorld().getWorldConfig().isBlockSpawnersResolved()) return;
        commands.run(s->{
            if (!ref.isValid() || s.getComponent(ref,ItemContainerBlock.getComponentType())!=chest
                    || chest.getDroplist()!=null && !chest.getDroplist().isBlank()) return;
            var info=s.getComponent(ref,BlockStateInfo.getComponentType());
            var items=chest.getItemContainer();
            if (info==null || items==null) return;
            short free=-1;
            for (short i=0;i<items.getCapacity();i++) {
                var item=items.getItemStack(i);
                if (ItemStack.isEmpty(item)) {
                    if (free<0) free=i;
                } else if (ID.equals(item.getItemId())) return;
            }
            if (free>=0 && items.addItemStackToSlot(free,new ItemStack(ID),false,true).succeeded())
                info.markNeedsSaving();
        });
    }

    @Override public void onEntityRemove(Ref<ChunkStore> ref,RemoveReason reason,Store<ChunkStore> store,
                                         CommandBuffer<ChunkStore> commands) {}
}
