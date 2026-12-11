package com.hytaleinfinite.api.interaction;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Where a player is pointing on a block.
 *
 * @param face the face they're pointing at
 * @param x where on it, from the middle of the block space; likewise {@code y} and {@code z}
 */
public record BlockHit(@Nonnull Direction face, double x, double y, double z) {
    /** Where a player's eyes are above their feet when their model doesn't say. */
    private static final double EYE_HEIGHT = 1.6;

    /** Where a player is pointing on a block, by which way they look; null if that can't be told. */
    @Nullable
    public static BlockHit of(
        @Nonnull World world,
        @Nonnull ComponentAccessor<EntityStore> entities,
        @Nonnull Ref<EntityStore> player,
        @Nonnull Vector3i block
    ) {
        Vector3d eye = eye(entities, player);
        HeadRotation head = entities.getComponent(player, HeadRotation.getComponentType());
        return eye == null || head == null ? null : of(world, block, eye, new Vector3d(head.getDirection()));
    }

    /** Where a player's eyes are; null if that can't be told. */
    @Nullable
    public static Vector3d eye(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> player) {
        TransformComponent transform = entities.getComponent(player, TransformComponent.getComponentType());
        if (transform == null) {
            return null;
        }
        ModelComponent modelComponent = entities.getComponent(player, ModelComponent.getComponentType());
        Model model = modelComponent == null ? null : modelComponent.getModel();
        Vector3d eye = new Vector3d(transform.getPosition());
        eye.y += model == null ? EYE_HEIGHT : model.getEyeHeight();
        return eye;
    }

    /**
     * Where the line of sight of someone with their eyes at {@code eye}, looking along {@code look},
     * meets a block. If it just misses, as when they turned since they clicked, the face toward them.
     */
    @Nonnull
    public static BlockHit of(@Nonnull World world, @Nonnull Vector3i block, @Nonnull Vector3d eye, @Nonnull Vector3d look) {
        // The block's boxes lie round its place, which for a big one may be another block space.
        long origin = Blocks.origin(world, block.x, block.y, block.z);
        int bx = BlockPos.x(origin);
        int by = BlockPos.y(origin);
        int bz = BlockPos.z(origin);
        Vector3d from = new Vector3d(eye).sub(bx, by, bz);
        double near = Double.MAX_VALUE;
        Direction face = null;
        for (Box box : boxes(world, bx, by, bz)) {
            double enter = 0;
            double leave = Double.MAX_VALUE;
            Direction through = null;
            for (int i = 0; i < 3 && enter <= leave; i++) {
                double d = look.get(i);
                if (Math.abs(d) < 1.0e-9) {
                    if (from.get(i) < box.min.get(i) || from.get(i) > box.max.get(i)) {
                        leave = -1;
                    }
                    continue;
                }
                double in = ((d > 0 ? box.min : box.max).get(i) - from.get(i)) / d;
                double out = ((d > 0 ? box.max : box.min).get(i) - from.get(i)) / d;
                if (in > enter) {
                    enter = in;
                    through = facing(i, d > 0 ? -1 : 1);
                }
                leave = Math.min(leave, out);
            }
            if (through != null && enter <= leave && enter < near) {
                near = enter;
                face = through;
            }
        }
        if (face == null) {
            return new BlockHit(toward(look).opposite(), 0, 0, 0);
        }
        Vector3d hit = new Vector3d(look).mul(near).add(eye).sub(block.x + 0.5, block.y + 0.5, block.z + 0.5);
        return new BlockHit(face, hit.x, hit.y, hit.z);
    }

    /** What a block fills, from the corner of its place. */
    private static Box[] boxes(World world, int x, int y, int z) {
        BlockType type = Blocks.type(world, x, y, z);
        BlockBoundingBoxes boxes = type == null ? null : BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (boxes == null) {
            return new Box[] {Box.UNIT};
        }
        BlockBoundingBoxes.RotatedVariantBoxes turned = boxes.get(Blocks.rotation(world, x, y, z).index());
        return turned.hasDetailBoxes() ? turned.getDetailBoxes() : new Box[] {turned.getBoundingBox()};
    }

    private static Direction facing(int axis, int sign) {
        return Direction.of(axis == 0 ? sign : 0, axis == 1 ? sign : 0, axis == 2 ? sign : 0);
    }

    /** The way nearest to this one. */
    private static Direction toward(Vector3d way) {
        Direction best = Direction.DOWN;
        double most = -Double.MAX_VALUE;
        for (Direction d : Direction.ALL) {
            double along = way.x * d.dx + way.y * d.dy + way.z * d.dz;
            if (along > most) {
                most = along;
                best = d;
            }
        }
        return best;
    }
}
