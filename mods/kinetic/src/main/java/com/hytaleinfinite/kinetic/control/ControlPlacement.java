package com.hytaleinfinite.kinetic.control;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;

/** Timed plates follow the player. Levers sit on the face the player touched. */
final class ControlPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    ControlPlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled() || KineticPlacement.planned(event)
                || !event.getChunkGrid().isMainChunkGrid()) {
            return;
        }
        ItemStack item = event.getItemInHand();
        String key = item == null ? null : item.getBlockKey();
        if (key == null || Controls.kind(BlockType.getAssetMap().getAsset(key)) == null) {
            return;
        }
        if (ControlLogic.Kind.LEVER.block.equals(key) && event.getTargetBlock() != null) {
            var at = event.getTargetBlock();
            var hit = KineticPlacement.clicked(store.getExternalData().getWorld(), buffer, chunk.getReferenceTo(index), at);
            Direction face = hit == null ? null : Direction.of(at.x - hit.x, at.y - hit.y, at.z - hit.z);
            if (face != null && face != Direction.UP) {
                event.setRotation(Controls.mountLever(face));
                return;
            }
        }
        HeadRotation head = chunk.getComponent(index, HeadRotation.getComponentType());
        if (head != null) {
            var look = head.getDirection();
            event.setRotation(along(look.x(), look.z()));
        }
    }

    static RotationTuple along(double x, double z) {
        Direction front = Math.abs(x) > Math.abs(z) ? (x > 0 ? Direction.EAST : Direction.WEST)
            : (z > 0 ? Direction.SOUTH : Direction.NORTH);
        for (RotationTuple turn : RotationTuple.VALUES) {
            if (Blocks.rotate(turn, 0, 1, 0).y == 1 && Controls.front(turn) == front) {
                return turn;
            }
        }
        return RotationTuple.NONE;
    }
}
