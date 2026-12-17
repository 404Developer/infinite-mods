package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.GearAxles;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Line up with neighbouring pipes and shafts. Place a free valve with its pointer up. */
public final class FluidValvePlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    FluidValvePlacement() {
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
                || !event.getChunkGrid().isMainChunkGrid()) {
            return;
        }
        ItemStack item = event.getItemInHand();
        Vector3i at = event.getTargetBlock();
        if (item == null || !FluidValves.BLOCK.equals(item.getBlockKey()) || at == null) {
            return;
        }
        var movement = chunk.getComponent(index, MovementStatesComponent.getComponentType());
        var state = movement == null ? null : movement.getMovementStates();
        if (state != null && state.crouching) {
            return;
        }
        HeadRotation head = chunk.getComponent(index, HeadRotation.getComponentType());
        int along = head != null && Math.abs(head.getDirection().x()) > Math.abs(head.getDirection().z()) ? 0 : 2;
        event.setRotation(align(store.getExternalData().getWorld(), at, along));
    }

    /** Prefer existing connections, using the player's horizontal look axis to decide a tie. */
    public static RotationTuple align(World world, Vector3i at, int along) {
        int[] pipe = new int[3];
        int[] shaft = new int[3];
        long pos = BlockPos.pack(at.x, at.y, at.z);
        for (Direction d : Direction.ALL) {
            if (MechanicalPumps.connects(world, pos, d)) {
                pipe[d.axis()]++;
                continue;
            }
            int x = at.x + d.dx, y = at.y + d.dy, z = at.z + d.dz;
            var type = Blocks.type(world, x, y, z);
            var drive = KineticBlock.of(type);
            Direction front = drive == null ? null : drive.front(Blocks.rotation(world, x, y, z));
            if (front != null && GearAxles.of(type).allows(front == d.opposite()) && switch (drive.shape()) {
                    case FACE, FACE_COG -> front == d.opposite();
                    case BACK, BACK_COG -> front == d;
                    case GEARBOX -> front.axis() != d.axis();
                    case NONE -> false;
                    default -> front.axis() == d.axis();
                }) {
                shaft[d.axis()]++;
            }
        }
        int best = -1;
        RotationTuple chosen = RotationTuple.NONE;
        for (RotationTuple turn : RotationTuple.VALUES) {
            Direction axle = Direction.of(Blocks.rotate(turn, 0, 1, 0));
            Direction line = Direction.of(Blocks.rotate(turn, 1, 0, 0));
            if (axle == null || line == null || axle.sign() < 0) {
                continue;
            }
            int score = 16 * pipe[line.axis()] + 8 * shaft[axle.axis()]
                + (line.axis() == along ? 2 : 0) + (Blocks.rotate(turn, 0, 0, 1).y == 1 ? 1 : 0);
            if (score > best) {
                best = score;
                chosen = turn;
            }
        }
        return chosen;
    }
}
