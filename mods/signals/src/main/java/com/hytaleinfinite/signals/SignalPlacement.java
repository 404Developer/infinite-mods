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

/** The positive Y axis points out from the mounting surface. */
public final class SignalPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    public SignalPlacement() {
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
        if (target == null || key == null || SignalPart.of(BlockType.getAssetMap().getAsset(key)) == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        Vector3i hit = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), target);
        if (hit != null) {
            event.setRotation(facing(world, target, hit));
        }
    }

    public static RotationTuple facing(World world, Vector3i target, Vector3i hit) {
        Direction face = Direction.of(target.x - hit.x, target.y - hit.y, target.z - hit.z);
        BlockType base = Blocks.type(world, hit.x, hit.y, hit.z);
        if (face != null && SignalPart.of(base) != null) {
            RotationTuple rotation = Blocks.rotation(world, hit.x, hit.y, hit.z);
            Direction normal = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
            if (normal != null && normal.axis() != face.axis()) {
                return rotation; // Extend an existing floor, wall or ceiling run.
            }
        }
        return RotationTuple.get(Blocks.rotationFacing(face == null ? Direction.UP : face));
    }
}
