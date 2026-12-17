package com.hytaleinfinite.kinetic.vault;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Follow a neighbouring vault. When two axes meet, preserve the player's choice. */
public final class VaultPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    VaultPlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        var item = event.getItemInHand();
        var at = event.getTargetBlock();
        if (event.isCancelled() || com.hytaleinfinite.api.kinetic.KineticPlacement.planned(event)
                || !event.getChunkGrid().isMainChunkGrid() || item == null || at == null
            || !ItemVault.BLOCK.equals(item.getBlockKey())) {
            return;
        }
        var movement = chunk.getComponent(index, MovementStatesComponent.getComponentType());
        var state = movement == null ? null : movement.getMovementStates();
        if (state != null && state.crouching) {
            return;
        }
        RotationTuple rotation = align(store.getExternalData().getWorld(), at);
        if (rotation != null) {
            event.setRotation(rotation);
        }
    }

    @Nullable
    public static RotationTuple align(World world, Vector3i at) {
        Direction axis = null;
        for (Direction side : Direction.ALL) {
            ItemVault neighbour = ItemVault.at(world, at.x + side.dx, at.y + side.dy, at.z + side.dz);
            if (neighbour == null) {
                continue;
            }
            if (axis != null && neighbour.axis() != axis) {
                return null;
            }
            axis = neighbour.axis();
        }
        if (axis != null) {
            for (RotationTuple rotation : RotationTuple.VALUES) {
                if (Direction.of(Blocks.rotate(rotation, 0, 1, 0)) == Direction.UP
                    && Direction.of(Blocks.rotate(rotation, 0, 0, 1)) == axis) {
                    return rotation;
                }
            }
        }
        return null;
    }
}
