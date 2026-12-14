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
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Local +Y points away from a mount, or into the block being watched by an observer. */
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
        if (target == null || key == null) {
            return;
        }
        BlockType type = BlockType.getAssetMap().getAsset(key);
        SignalLogic logic = Blocks.template(type, SignalLogic.type);
        SignalPart part = SignalPart.of(type);
        if (logic != null && logic.directional() || part != null && part.selector()) {
            HeadRotation head = chunk.getComponent(index, HeadRotation.getComponentType());
            if (head != null) {
                var look = head.getDirection();
                event.setRotation(along(look.x(), look.z()));
            }
            return;
        }
        if (logic != null && (logic.kind == SignalLogic.Kind.PLATE || logic.kind == SignalLogic.Kind.DAYLIGHT)) {
            event.setRotation(RotationTuple.NONE);
            return;
        }
        if (logic == null && part == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        Vector3i hit = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), target);
        if (logic != null && logic.kind == SignalLogic.Kind.OBSERVER) {
            Direction watch = hit == null ? null : Direction.of(hit.x - target.x, hit.y - target.y, hit.z - target.z);
            if (watch == null) {
                HeadRotation head = chunk.getComponent(index, HeadRotation.getComponentType());
                if (head == null) {
                    return;
                }
                var look = head.getDirection();
                watch = Math.abs(look.y()) >= Math.max(Math.abs(look.x()), Math.abs(look.z()))
                    ? (look.y() > 0 ? Direction.UP : Direction.DOWN)
                    : Direction.of(Blocks.rotate(along(look.x(), look.z()), 0, 0, 1));
            }
            event.setRotation(RotationTuple.get(Blocks.rotationFacing(watch)));
        } else if (hit != null && logic != null) {
            Direction side = Direction.of(target.x - hit.x, target.y - hit.y, target.z - hit.z);
            event.setRotation(RotationTuple.get(Blocks.rotationFacing(side == null ? Direction.UP : side)));
        } else if (hit != null) {
            event.setRotation(facing(world, target, hit));
        }
    }

    /** The tip marked on the top points away from the player, along local +Z. */
    public static RotationTuple along(double x, double z) {
        Direction forward = Math.abs(x) > Math.abs(z) ? (x > 0 ? Direction.EAST : Direction.WEST)
            : (z > 0 ? Direction.SOUTH : Direction.NORTH);
        for (RotationTuple r : RotationTuple.VALUES) {
            if (Blocks.rotate(r, 0, 1, 0).y == 1 && Direction.of(Blocks.rotate(r, 0, 0, 1)) == forward) {
                return r;
            }
        }
        return RotationTuple.NONE;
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
