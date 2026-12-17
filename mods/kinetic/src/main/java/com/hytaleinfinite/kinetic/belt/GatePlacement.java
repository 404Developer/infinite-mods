package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Model +Z is the short socket against the inventory. Keep the latch at the top on walls. */
public final class GatePlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    public GatePlacement() { super(PlaceBlockEvent.class); }

    @Override
    public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    public static RotationTuple towards(Direction direction) {
        for (RotationTuple rotation : RotationTuple.VALUES) {
            if (Direction.of(Blocks.rotate(rotation, 0, 0, 1)) == direction
                && (direction.axis() == 1 || Blocks.rotate(rotation, 0, 1, 0).y == 1)) {
                return rotation;
            }
        }
        return RotationTuple.NONE;
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled() || com.hytaleinfinite.api.kinetic.KineticPlacement.planned(event)
                || !event.getChunkGrid().isMainChunkGrid()) {
            return;
        }
        ItemStack held = event.getItemInHand();
        String key = held == null ? null : held.getBlockKey();
        Vector3i pos = event.getTargetBlock();
        if (pos == null || !("Kinetic_Funnel".equals(key) || "Kinetic_Filtered_Funnel".equals(key))) {
            return;
        }
        World world = store.getExternalData().getWorld();
        Vector3i hit = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), pos);
        Direction side = hit == null ? null : Direction.of(hit.x - pos.x, hit.y - pos.y, hit.z - pos.z);
        // Placing on the belt itself also works if a chest is already beside the space.
        if ((side == null || side == Direction.DOWN) && Belts.at(world, pos.x, pos.y - 1, pos.z) != null) {
            for (Direction d : BeltGate.SIDES) {
                if (Belts.at(world, pos.x + d.dx, pos.y, pos.z + d.dz) == null
                        && ItemLookup.find(world, pos.x + d.dx, pos.y, pos.z + d.dz, d.opposite()) != null) {
                    side = d;
                    break;
                }
            }
            if (side == Direction.DOWN) {
                side = null;
            }
        }
        if (side != null) {
            event.setRotation(towards(side));
        }
    }
}
