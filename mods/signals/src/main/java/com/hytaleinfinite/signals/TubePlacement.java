package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Build away from a source. A hopper instead points its narrow outlet into the clicked block. */
final class TubePlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    TubePlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid() || KineticPlacement.planned(event)) {
            return;
        }
        ItemStack item = event.getItemInHand();
        String id = item == null ? null : item.getBlockKey();
        Vector3i target = event.getTargetBlock();
        if (id == null || target == null) {
            return;
        }
        Tube tube = Blocks.template(BlockType.getAssetMap().getAsset(id), Tube.type);
        if (tube == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        Vector3i hit = tube.junction() ? null : KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), target);
        Direction away = hit == null ? null : Direction.of(target.x - hit.x, target.y - hit.y, target.z - hit.z);
        event.setRotation(away == null ? RotationTuple.NONE : RotationTuple.get(Blocks.rotationFacing(away)));
    }
}
