package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;
import org.joml.Intersectiond;
import org.joml.Vector2d;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** All tool targets come from the server player's eye. An unloaded cell stops the ray. */
public final class WorkshopAim {
    public static final int REACH = 10;
    static final int PAIRED_REACH = 12;

    private WorkshopAim() {}

    public static boolean visible(World world, Ref<EntityStore> ref, Vector3i block) {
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
    public static Vector3i survey(World world, Ref<EntityStore> ref, int limit) {
        if (limit <= 0 || limit > 128) return null;
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        var eye = BlockHit.eye(ref.getStore(), ref);
        return head == null || eye == null ? null : traceWorld(world, eye, new Vector3d(head.getDirection()), limit);
    }

    @Nullable
    public static Vector3i trace(World world, Vector3d eye, Vector3d look, int limit) {
        return limit <= PAIRED_REACH ? traceWorld(world, eye, look, limit) : null;
    }

    @Nullable
    private static Vector3i traceWorld(World world, Vector3d eye, Vector3d look, int limit) {
        if (!world.isInThread()) {
            return null;
        }
        return ray(eye, look, limit, (x, y, z) -> {
            if (!world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x),
                ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z))) {
                return Cell.UNKNOWN;
            }
            var type = Blocks.type(world, x, y, z);
            return type == null ? Cell.UNKNOWN : type == BlockType.EMPTY ? Cell.CLEAR : Cell.TARGET;
        });
    }

    static boolean clear(World world, Vector3d eye, Vector3d toward, Vector3i at, int reach) {
        return at.equals(trace(eye, toward, reach, (x, y, z) -> {
            if (Blocks.type(world, x, y, z) != BlockType.EMPTY) return Cell.UNKNOWN;
            return at.equals(x, y, z) ? Cell.TARGET : Cell.CLEAR;
        }));
    }

    /** First creature or player on the sight line. A nearer body shields whatever is behind it. */
    @Nullable
    static Ref<EntityStore> living(World world, Ref<EntityStore> ref, int reach) {
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var eye = BlockHit.eye(store, ref);
        if (head == null || eye == null) return null;
        var look = new Vector3d(head.getDirection()).normalize();
        if (!look.isFinite() || !eye.isFinite()) return null;
        var end = new Vector3d(eye).fma(reach, look);
        var min = new Vector3d(eye).min(end).sub(.01, .01, .01);
        var max = new Vector3d(eye).max(end).add(.01, .01, .01);
        double nearest = Double.POSITIVE_INFINITY;
        Ref<EntityStore> chosen = null;
        var hit = new Vector2d();
        for (var target : Creatures.touching(world, min, max)) {
            if (ref.equals(target)) continue;
            var transform = store.getComponent(target, TransformComponent.getComponentType());
            var bounds = store.getComponent(target, BoundingBox.getComponentType());
            var box = bounds == null ? null : bounds.getBoundingBox();
            if (transform == null || box == null) continue;
            var pos = transform.getPosition();
            if (!Intersectiond.intersectRayAab(eye, look, new Vector3d(pos).add(box.min),
                    new Vector3d(pos).add(box.max), hit)) continue;
            double d = Math.max(.001, hit.x);
            if (d <= reach && d < nearest) {
                nearest = d;
                chosen = target;
            }
        }
        if (chosen == null) return null;
        var p = new Vector3d(eye).fma(nearest, look).floor();
        var cell = new Vector3i((int) p.x, (int) p.y, (int) p.z);
        return clear(world, eye, look, cell, reach) ? chosen : null;
    }

    enum Cell { UNKNOWN, CLEAR, TARGET }

    @FunctionalInterface
    interface Grid {
        Cell at(int x, int y, int z);
    }

    @Nullable
    static Vector3i trace(Vector3d eye, Vector3d look, int limit, Grid grid) {
        return limit <= PAIRED_REACH ? ray(eye, look, limit, grid) : null;
    }

    @Nullable
    private static Vector3i ray(Vector3d eye, Vector3d look, int limit, Grid grid) {
        double len = look.lengthSquared();
        if (!eye.isFinite() || !Double.isFinite(len) || len < 1e-8 || limit < 1 || limit > 128) {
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
