package com.hytaleinfinite.signals;

import com.hypixel.hytale.builtin.mounts.vehicle.BoatComponent;
import com.hypixel.hytale.builtin.mounts.vehicle.MinecartComponent;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Sample feet once per step for all plates in this world. Items and display props have no feet, so only a wooden
 * plate looks for them. */
final class PlateContacts {
    private PlateContacts() {}

    /** Loose items, arrows, boats and karts lying on a wooden plate. A display or a stack on its way to a player isn't. */
    static boolean loaded(World world, long pos) {
        var min = new Vector3d(x(pos) + .07, y(pos) - .1, z(pos) + .07);
        var max = new Vector3d(x(pos) + .93, y(pos) + .36, z(pos) + .93);
        var store = world.getEntityStore().getStore();
        for (var ref : DroppedItems.within(world, min, max)) {
            var drop = store.getComponent(ref, ItemComponent.getComponentType());
            if (drop != null && !ItemStack.isEmpty(drop.getItemStack())
                    && store.getComponent(ref, PickupItemComponent.getComponentType()) == null
                    && store.getComponent(ref, PropComponent.getComponentType()) == null) return true;
        }
        if (TargetContacts.within(world, min, max)) return true;
        boolean[] found = {false};
        for (Query<EntityStore> vehicle : java.util.List.<Query<EntityStore>>of(BoatComponent.getComponentType(), MinecartComponent.getComponentType())) {
            store.forEachChunk(vehicle, (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) found[0] |= Creatures.isIn(store, chunk.getReferenceTo(i), min, max);
            });
        }
        return found[0];
    }

    static void sample(World world, LongOpenHashSet pressed) {
        pressed.clear();
        var store = world.getEntityStore().getStore();
        for (Query<EntityStore> who : java.util.List.<Query<EntityStore>>of(Player.getComponentType(), NPCComponent.getComponentType())) {
            store.forEachChunk(Query.and(who, TransformComponent.getComponentType()), (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    Vector3d feet = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                    int y = (int) Math.floor(feet.y + .05);
                    if (feet.y - y > .25) {
                        continue;
                    }
                    for (int x = (int) Math.floor(feet.x - .15); x <= Math.floor(feet.x + .15); x++) {
                        for (int z = (int) Math.floor(feet.z - .15); z <= Math.floor(feet.z + .15); z++) {
                            pressed.add(BlockPos.pack(x, y, z));
                        }
                    }
                }
            });
        }
    }
}
