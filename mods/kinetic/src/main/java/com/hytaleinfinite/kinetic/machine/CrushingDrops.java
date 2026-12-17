package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/** One extra material roll on a live crushing death. Never read or copy the victim's inventory. */
public final class CrushingDrops extends DeathSystems.OnDeathSystem {
    @Override @Nonnull
    public Query<EntityStore> getQuery() {
        return Query.and(NPCComponent.getComponentType(), TransformComponent.getComponentType());
    }

    @Override
    public void onComponentAdded(@Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent death,
                                 @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
        int cap = KineticSettings.current().crushingBonus();
        if (cap == 0 || death.getDeathInfo() == null || death.getDeathCause() == null
            || !Crushers.CAUSE.equals(death.getDeathCause().getId())
            || buffer.getComponent(ref, Player.getComponentType()) != null) return;
        var npc = buffer.getComponent(ref, NPCComponent.getComponentType());
        var transform = buffer.getComponent(ref, TransformComponent.getComponentType());
        if (npc == null || npc.getRole() == null || transform == null) return;
        String table = npc.getRole().getDropListId();
        if (table == null || table.isBlank() || ItemDropList.getAssetMap().getAsset(table) == null) return;
        var bonus = new ArrayList<ItemStack>();
        var seen = new HashSet<String>();
        for (var drop : ItemModule.get().getRandomItemDrops(table)) {
            if (ItemStack.isEmpty(drop) || !drop.isValid() || drop.getItem() == null || drop.getItem().getMaxStack() <= 1
                || drop.getMaxDurability() > 0
                || drop.getItem().getItemStackContainerConfig() != null && drop.getItem().getItemStackContainerConfig().getCapacity() > 0
                || !seen.add(drop.getItemId())) continue;
            int size = Math.min(cap, drop.getItem().getMaxStack());
            bonus.add(drop.withQuantity(1 + ThreadLocalRandom.current().nextInt(size)));
        }
        if (!bonus.isEmpty()) {
            var drops = ItemComponent.generateItemDrops(buffer, bonus, new Vector3d(transform.getPosition()), Rotation3f.ZERO);
            buffer.addEntities(drops, AddReason.SPAWN);
        }
    }
}
