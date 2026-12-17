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
import com.hytaleinfinite.api.kinetic.GearAxles;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Keep the winch upright and point its brass coupling away from the shaft. */
public final class HosePlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    HosePlacement() {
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
        Vector3i at = event.getTargetBlock();
        if (event.isCancelled() || com.hytaleinfinite.api.kinetic.KineticPlacement.planned(event)
                || !event.getChunkGrid().isMainChunkGrid() || item == null || at == null
                || !HosePulley.BLOCK.equals(item.getBlockKey())) {
            return;
        }
        var movement = chunk.getComponent(index, MovementStatesComponent.getComponentType());
        var state = movement == null ? null : movement.getMovementStates();
        if (state != null && state.crouching) {
            return;
        }
        RotationTuple chosen = align(store.getExternalData().getWorld(), at);
        if (chosen != null) {
            event.setRotation(chosen);
        }
    }

    @Nullable
    public static RotationTuple align(World world, Vector3i at) {
        long pos = BlockPos.pack(at.x, at.y, at.z);
        int best = 0;
        RotationTuple chosen = null;
        for (RotationTuple turn : RotationTuple.VALUES) {
            // The same upright facing also occurs with both pitch and roll inverted.
            // Only score each of the four ordinary yaw rotations once.
            if (turn.pitch() != RotationTuple.NONE.pitch() || turn.roll() != RotationTuple.NONE.roll()) {
                continue;
            }
            Direction port = Direction.of(Blocks.rotate(turn, 0, 0, 1));
            int x = at.x - port.dx, z = at.z - port.dz;
            var type = Blocks.type(world, x, at.y, z);
            var drive = KineticBlock.of(type);
            Direction front = drive == null ? null : drive.front(Blocks.rotation(world, x, at.y, z));
            boolean shaft = front != null && GearAxles.of(type).allows(front == port) && switch (drive.shape()) {
                case FACE, FACE_COG -> front == port;
                case BACK, BACK_COG -> front == port.opposite();
                case GEARBOX -> front.axis() != port.axis();
                case NONE -> false;
                default -> front.axis() == port.axis();
            };
            int score = (shaft ? 2 : 0) + (MechanicalPumps.connects(world, pos, port) ? 1 : 0);
            if (score > best) {
                best = score;
                chosen = turn;
            } else if (score == best) {
                chosen = null;
            }
        }
        return chosen;
    }
}
