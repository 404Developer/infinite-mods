package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.world.BlockPos;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.joml.Vector3d;

/** Sample feet once per step for all plates in this world. Items and display props have no feet. */
final class PlateContacts {
    private PlateContacts() {}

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
