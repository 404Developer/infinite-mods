package com.hytaleinfinite.kinetic.fluid;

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
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;

/** Follow an existing line. Crouching keeps the player's chosen axis, as on a cogwheel. */
public final class PumpPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    PumpPlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled() || com.hytaleinfinite.api.kinetic.KineticPlacement.planned(event)
                || !event.getChunkGrid().isMainChunkGrid() || event.getItemInHand() == null) {
            return;
        }
        String id = event.getItemInHand().getBlockKey();
        if (!MechanicalPump.BLOCK.equals(id) && !FluidPipe.GLASS.equals(id)) {
            return;
        }
        var movement = chunk.getComponent(index, MovementStatesComponent.getComponentType());
        var state = movement == null ? null : movement.getMovementStates();
        var target = event.getTargetBlock();
        if (target == null || state != null && state.crouching) {
            return;
        }
        var turn = event.getRotation();
        Direction chosen = turn == null ? Direction.UP : Direction.of(Blocks.rotate(turn, 0, 1, 0));
        Direction along = align(store.getExternalData().getWorld(), target.x, target.y, target.z, chosen);
        if (along != chosen) {
            event.setRotation(RotationTuple.get(Blocks.rotationFacing(along)));
        }
    }

    /** A pipe on each side beats a single port. Preserve the original facing when it fits. */
    public static Direction align(World world, int x, int y, int z, Direction chosen) {
        long pos = BlockPos.pack(x, y, z);
        int[] matches = new int[3];
        Direction best = chosen;
        for (Direction side : Direction.ALL) {
            if (MechanicalPumps.connects(world, pos, side)) {
                int n = ++matches[side.axis()];
                if (n > matches[best.axis()] || n == matches[best.axis()] && side.axis() == chosen.axis()) {
                    best = side.axis() == chosen.axis() ? chosen : side.opposite();
                }
            }
        }
        return best;
    }
}
