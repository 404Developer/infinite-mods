package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.kinetic.freight.StockKeeper;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.joml.Vector3d;

/** Temporary work caps identify staffed seats without changing the creature's equipment or loot. */
final class CrewCaps {
    private static final Query<EntityStore> SEATED = Query.and(NPCComponent.getComponentType(),
        MountedComponent.getComponentType(), TransformComponent.getComponentType());
    private static final ItemStack CONDUCTOR = new ItemStack("Kinetic_Conductor_Cap");
    private static final ItemStack KEEPER = new ItemStack("Kinetic_Stockkeeper_Cap");
    private final ItemDisplays hats = new ItemDisplays();

    void show(World world) {
        var store = world.getEntityStore().getStore();
        var shown = new Long2ObjectOpenHashMap<ItemDisplays.Shown>();
        store.forEachChunk(SEATED, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var actor = chunk.getReferenceTo(i);
                var item = RailRiders.conducting(world, actor) ? CONDUCTOR
                    : StockKeeper.serving(world, actor) ? KEEPER : null;
                if (item == null) continue;
                var armor = chunk.getComponent(i, InventoryComponent.Armor.getComponentType());
                if (armor != null && armor.getInventory().getCapacity() > Headgear.HEAD
                    && !ItemStack.isEmpty(armor.getInventory().getItemStack(Headgear.HEAD))) continue;
                var pose = chunk.getComponent(i, TransformComponent.getComponentType());
                var bounds = chunk.getComponent(i, BoundingBox.getComponentType());
                var box = bounds == null ? null : bounds.getBoundingBox();
                double height = box == null ? 1.65 : box.max.y;
                if (!Double.isFinite(height) || height <= 0 || !pose.getPosition().isFinite()) continue;
                float scale = (float) Math.clamp(height * .52, .28, 1.1);
                var origin = new Vector3d(pose.getPosition()).add(0, height - .78 * scale, 0);
                shown.put(actor.getIndex(), new ItemDisplays.Shown(item, origin, pose.getRotation().yaw(), scale));
            }
        });
        // Spawn and remove display entities only after the iteration over passengers has finished.
        for (var entry : shown.long2ObjectEntrySet()) hats.show(world, entry.getLongKey(), entry.getValue());
        hats.keep(world, shown.keySet().toLongArray());
    }
}
