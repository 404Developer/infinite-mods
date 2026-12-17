package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** All tool targets come from the server player's eye. An unloaded cell stops the ray. */
public final class WorkshopAim {
    public static final int REACH = 10;

    private WorkshopAim() {}

    static boolean visible(World world, Ref<EntityStore> ref, Vector3i block) {
        var eye = BlockHit.eye(ref.getStore(), ref);
        if (eye == null) {
            return false;
        }
        var toward = new Vector3d(block.x + .5, block.y + .5, block.z + .5).sub(eye);
        return toward.lengthSquared() <= 36 && block.equals(trace(world, eye, toward, 6));
    }

    @Nullable
    public static Vector3i find(World world, Ref<EntityStore> ref, int limit) {
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        var eye = BlockHit.eye(ref.getStore(), ref);
        return head == null || eye == null ? null : trace(world, eye, new Vector3d(head.getDirection()), limit);
    }

    @Nullable
    public static Vector3i trace(World world, Vector3d eye, Vector3d look, int limit) {
        if (!world.isInThread()) {
            return null;
        }
        return trace(eye, look, limit, (x, y, z) -> {
            if (!world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x),
                ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z))) {
                return Cell.UNKNOWN;
            }
            var type = Blocks.type(world, x, y, z);
            return type == null ? Cell.UNKNOWN : type == BlockType.EMPTY ? Cell.CLEAR : Cell.TARGET;
        });
    }

    enum Cell { UNKNOWN, CLEAR, TARGET }

    @FunctionalInterface
    interface Grid {
        Cell at(int x, int y, int z);
    }

    @Nullable
    static Vector3i trace(Vector3d eye, Vector3d look, int limit, Grid grid) {
        double len = look.lengthSquared();
        if (!eye.isFinite() || !Double.isFinite(len) || len < 1e-8 || limit < 1 || limit > REACH) {
            return null;
        }
        var dir = new Vector3d(look).normalize();
        var cell = new Vector3i((int) Math.floor(eye.x), (int) Math.floor(eye.y), (int) Math.floor(eye.z));
        var next = new Vector3d();
        for (int axis = 0; axis < 3; axis++) {
            double delta = dir.get(axis);
            double face = cell.get(axis) + (delta > 0 ? 1d : 0d);
            next.setComponent(axis, delta == 0 ? Double.POSITIVE_INFINITY : (face - eye.get(axis)) / delta);
        }
        // Cross one face at a time, conservatively checking even a cell grazed at an exact corner.
        for (int crossed = 0; crossed <= 3 * (limit + 1); crossed++) {
            long position = BlockPos.pack(cell.x, cell.y, cell.z);
            if (cell.y < 0 || BlockPos.y(position) != cell.y || BlockPos.x(position) != cell.x || BlockPos.z(position) != cell.z) {
                return null;
            }
            var state = grid.at(cell.x, cell.y, cell.z);
            if (state != Cell.CLEAR) {
                return state == Cell.TARGET ? cell : null;
            }
            int axis = next.x <= next.y && next.x <= next.z ? 0 : next.y <= next.z ? 1 : 2;
            if (next.get(axis) > limit) {
                break;
            }
            double step = dir.get(axis);
            cell.setComponent(axis, cell.get(axis) + (step > 0 ? 1 : -1));
            next.setComponent(axis, next.get(axis) + Math.abs(1 / step));
        }
        return null;
    }
}
