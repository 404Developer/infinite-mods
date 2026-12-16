package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3fc;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** A short server-side sight line. Every distance is measured along the same unit ray. */
record RailSeatSight(Vector3d eye, Vector3d look) {
    static final int REACH = 6;

    record Hit(Box part, double distance) {}

    @FunctionalInterface
    interface ClearCell {
        boolean test(int x, int y, int z);
    }

    /** The client selects one prop. The server tests its detailed shape, including the gaps. */
    static Box bounds(Rotation3fc turn, boolean controls) {
        // In entity coordinates the console spans Z -14..10. The chair's arms reach X ±13.
        var middle = turn.transform(new Vector3d(0, 0, controls ? -2 / 32d : 0));
        var span = turn.transform(new Vector3d(controls ? .5 : 14 / 32d, 0, 0)).absolute();
        span.add(turn.transform(new Vector3d(0, .5, 0)).absolute());
        span.add(turn.transform(new Vector3d(0, 0, controls ? 12 / 32d : .5)).absolute());
        return new Box(middle.x - span.x, middle.y - span.y, middle.z - span.z,
            middle.x + span.x, middle.y + span.y, middle.z + span.z);
    }

    /** Both glued and directly fitted props have their model +Z nose on entity -Z.
     * Undo the entire displayed rotation, including the roll of a sideways panel on a grade. */
    @Nullable
    Hit hit(Vector3d center, Rotation3fc turn, Box[] pieces) {
        var inverse = turn.getQuaternion(new Quaterniond()).invert();
        var from = inverse.transform(new Vector3d(eye).sub(center)).mul(-1, 1, -1).add(.5, .5, .5);
        var ray = inverse.transform(new Vector3d(look)).mul(-1, 1, -1);
        if (!from.isFinite() || !ray.isFinite()) return null;
        Hit nearest = null;
        for (var piece : pieces) {
            double distance = entry(from, ray, piece);
            if (distance <= REACH && (nearest == null || distance < nearest.distance)) {
                nearest = new Hit(piece, distance);
            }
        }
        return nearest;
    }

    @Nullable
    Hit hit(Vector3d center, Rotation3fc turn, String id) {
        var block = BlockType.getAssetMap().getAsset(id);
        var hit = block == null ? null : BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        var shape = hit == null ? null : hit.get(RotationTuple.NONE_INDEX);
        if (shape == null || !shape.hasDetailBoxes()) return null;
        return hit(center, turn, shape.getDetailBoxes());
    }

    /** Distance to the first solid point, also valid for axis-aligned and grazing rays. */
    static double entry(Vector3d from, Vector3d ray, Box box) {
        double near = 0, far = REACH;
        for (int i = 0; i < 3; i++) {
            double d = ray.get(i), a = box.min.get(i) - from.get(i), b = box.max.get(i) - from.get(i);
            if (Math.abs(d) < 1e-9) {
                if (a > 0 || b < 0) return Double.POSITIVE_INFINITY;
                continue;
            }
            near = Math.max(near, (d > 0 ? a : b) / d);
            far = Math.min(far, (d > 0 ? b : a) / d);
            if (far < near) return Double.POSITIVE_INFINITY;
        }
        return near;
    }

    /** Trace only to the selected surface. A wall behind the target cannot obscure it. */
    boolean visible(World world, double distance) {
        return distance >= 0 && distance <= REACH && clear(eye, new Vector3d(eye).fma(distance, look),
            (x, y, z) -> open(world, x, y, z, distance));
    }

    /** Moving decks, including a passing train on the next track, never occupy terrain cells. */
    boolean visible(World world, Hit hit) {
        if (hit.distance <= 0 || !visible(world, hit.distance)) return false;
        for (long pos : Railways.cars(world)) {
            var rail = Railways.at(world, pos);
            if (rail == null || rail.car == null || rail.car.spacer) continue;
            var wagon = rail.car;
            // A glued wall can be far from its pivot. Ordinary frames stay within three blocks.
            if (wagon.body == null && eye.distanceSquared(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5,
                    BlockPos.z(pos) + .5) > 81) continue;
            var boxes = RailPlatforms.localBoxes(wagon, rail.gauge());
            var frame = WagonPose.at(world, pos, wagon);
            if (blocked(frame, boxes, 0, 1, hit.distance)) return false;
            if (boxes.size() == 1) continue;
            var body = wagon.buddy == 0 ? frame : WagonPose.loadedBody(world, pos, wagon);
            if (body != null && blocked(body, boxes, 1, boxes.size(), hit.distance)) return false;
        }
        return true;
    }

    boolean blocked(WagonPose pose, List<Box> boxes, int first, int end, double distance) {
        var inverse = pose.rotation(Direction.SOUTH).getQuaternion(new Quaterniond()).invert();
        var from = inverse.transform(new Vector3d(eye).sub(pose.x(), pose.y(), pose.z())).add(0, .5, 0);
        var ray = inverse.transform(new Vector3d(look));
        // The target is one of these boxes. Allow for the two float rotations of that same face.
        for (int i = first; i < end; i++) {
            if (entry(from, ray, boxes.get(i)) < distance - .0001) return true;
        }
        return false;
    }

    /** Permit a real gap above a low block but never sight through a missing section. */
    private boolean open(World world, int x, int y, int z, double distance) {
        var block = Blocks.type(world, x, y, z);
        if (block == BlockType.EMPTY) return true;
        if (block == null || block.isUnknown()) return false;
        var from = new Vector3d(eye).sub(x, y, z);
        for (var piece : Blocks.boxes(world, x, y, z)) if (entry(from, look, piece) < distance) return false;
        return true;
    }

    static boolean clear(Vector3d eye, Vector3d seat, ClearCell cell) {
        if (!eye.isFinite() || !seat.isFinite() || eye.distanceSquared(seat) > 64) return false;
        double dx = seat.x - eye.x, dy = seat.y - eye.y, dz = seat.z - eye.z;
        int x = floor(eye.x), y = floor(eye.y), z = floor(eye.z);
        int endX = floor(seat.x), endY = floor(seat.y), endZ = floor(seat.z);
        int sx = Integer.compare(endX, x), sy = Integer.compare(endY, y), sz = Integer.compare(endZ, z);
        // Cross one cell boundary at a time. A missing section counts as a wall.
        while (cell.test(x, y, z)) {
            if (x == endX && y == endY && z == endZ) return true;
            double tx = x == endX ? Double.POSITIVE_INFINITY : (x + (sx > 0 ? 1d : 0d) - eye.x) / dx;
            double ty = y == endY ? Double.POSITIVE_INFINITY : (y + (sy > 0 ? 1d : 0d) - eye.y) / dy;
            double tz = z == endZ ? Double.POSITIVE_INFINITY : (z + (sz > 0 ? 1d : 0d) - eye.z) / dz;
            if (tx <= ty && tx <= tz) x += sx;
            else if (ty <= tz) y += sy;
            else z += sz;
        }
        return false;
    }

    private static int floor(double value) { return (int) Math.floor(value); }
}
