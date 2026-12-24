package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldContacts;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** The connector (+Y in model space) points into the block clicked during placement. */
final class TransportPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    TransportPlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) {
            return;
        }
        ItemStack item = event.getItemInHand();
        String key = item == null ? null : item.getBlockKey();
        Vector3i target = event.getTargetBlock();
        if (target == null || !("Circuitry_Item_Filter".equals(key) || "Circuitry_Pipe_Booster".equals(key))) {
            return;
        }
        World world = store.getExternalData().getWorld();
        if (FieldContacts.placing(event)) return;
        Vector3i hit = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), target);
        if (hit != null) {
            Direction face = Direction.of(hit.x - target.x, hit.y - target.y, hit.z - target.z);
            if (face != null) {
                event.setRotation(com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple.get(Blocks.rotationFacing(face)));
            }
        }
    }
}
