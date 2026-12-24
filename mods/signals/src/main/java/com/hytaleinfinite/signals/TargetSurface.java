package com.hytaleinfinite.signals;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.modules.projectile.config.StandardPhysicsProvider;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;
import org.joml.Intersectiond;
import org.joml.Vector2d;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One server step. Explicit block contacts take precedence over inferred crossings. */
record TargetSurface(Vector3d from, Vector3d to, double north, double south, double west, double east,
                     @Nullable Contact contact) {
    static final double EPS = .002; // Includes rounding of collision boxes in the block asset.

    TargetSurface(Vector3d from, Vector3d to, @Nullable Box bounds, @Nullable Contact contact) {
        this(from, to, bounds == null ? 0 : bounds.max.z, bounds == null ? 0 : -bounds.min.z,
            bounds == null ? 0 : bounds.max.x, bounds == null ? 0 : -bounds.min.x, contact);
    }

    /** How far a body reaches from its own position on each axis, on whichever side it is longer. */
    static Vector3d reach(@Nullable Box bounds) {
        double least = 1.0 / 32;
        if (bounds == null) return new Vector3d(least, least, least);
        return new Vector3d(Math.clamp(Math.max(bounds.max.x, -bounds.min.x), least, .5),
            Math.clamp(Math.max(bounds.max.y, -bounds.min.y), least, .5),
            Math.clamp(Math.max(bounds.max.z, -bounds.min.z), least, .5));
    }

    Vector3d reach() {
        double least = 1.0 / 32;
        return new Vector3d(Math.clamp(Math.max(west, east), least, .5), least, Math.clamp(Math.max(north, south), least, .5));
    }

    record Contact(long pos, Vector3d point, Vector3d normal) {
        @Nullable
        static Contact read(@Nullable StandardPhysicsProvider physics) {
            if (physics == null) return null;
            var bounce = physics.isBounced() ? physics.bounceBlockPosition() : null;
            var block = physics.getContactBlock();
            if (bounce == null && block == null) return null;
            long pos = bounce == null ? pack(block.x, block.y, block.z) : pack(bounce.x, bounce.y, bounce.z);
            var point = physics.getContactPosition();
            var normal = physics.getContactNormal();
            if (point == null || !point.isFinite() || normal == null || !normal.isFinite()
                    || normal.lengthSquared() < .5 || point.distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5) > 2.25) {
                return null;
            }
            return new Contact(pos, new Vector3d(point), new Vector3d(normal));
        }
    }

    record Hit(long pos, int score, double time) {}

    private static double depth(long pos, Direction front, Vector3d point) {
        return (point.x - x(pos) - .5) * front.dx + (point.z - z(pos) - .5) * front.dz;
    }

    private double touch(Direction front) {
        double reach = switch (front) {
            case NORTH -> north;
            case SOUTH -> south;
            case WEST -> west;
            case EAST -> east;
            default -> 0;
        };
        return ControlTarget.FACE + Math.clamp(reach, 0, .5);
    }

    @Nullable
    Hit reported(@Nullable Direction front) {
        if (contact == null || front == null || front.dy != 0) return null;
        long pos = contact.pos;
        var relative = new Vector3d(contact.point).sub(x(pos) + .5, y(pos) + .5, z(pos) + .5);
        int score = Controls.contactScore(front, relative, contact.normal, touch(front));
        return score > 0 ? new Hit(pos, score, 1) : null;
    }

    @Nullable
    Hit crossing(long pos, @Nullable Direction front) {
        if (front == null || front.dy != 0) return null;
        double start = depth(pos, front, from), end = depth(pos, front, to);
        double plane = touch(front);
        if (!(start > plane && end <= plane + EPS && start > end)) return null;
        double t = Math.min(1, (start - plane) / (start - end));
        double dx = from.x - x(pos) - .5 + t * (to.x - from.x);
        double dy = from.y - y(pos) - .5 + t * (to.y - from.y);
        double dz = from.z - z(pos) - .5 + t * (to.z - from.z);
        int score = ControlTarget.printed(dx * front.dz - dz * front.dx, dy);
        return score > 0 ? new Hit(pos, score, t) : null;
    }

    @Nullable
    Hit hit(World world, long[] positions) {
        if (contact != null) {
            return Controls.PAD.equals(Controls.id(world, contact.pos)) ? reported(Controls.front(world, contact.pos)) : null;
        }
        // Some components expose only a transform, including the final pose on removal.
        // Ignore teleports and resolve the first printed face along the segment deterministically.
        if (!from.isFinite() || !to.isFinite() || from.distanceSquared(to) > 32 * 32) return null;
        // Controls sorts packed positions by signed X first. Search only the columns traversed
        // this tick, allowing half a block for the leading edge of the body.
        double minX = Math.min(from.x, to.x) - 1.5, maxX = Math.max(from.x, to.x) + .5;
        int low = 0, high = positions.length;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (x(positions[mid]) < minX) low = mid + 1;
            else high = mid;
        }
        Hit first = null;
        for (int index = low; index < positions.length && x(positions[index]) <= maxX; index++) {
            long pos = positions[index];
            if (!near(z(pos), from.z, to.z) || !near(y(pos), from.y, to.y)
                    || !Controls.PAD.equals(Controls.id(world, pos))) continue;
            Hit hit = crossing(pos, Controls.front(world, pos));
            if (hit != null && (first == null || hit.time < first.time || hit.time == first.time && pos < first.pos)) {
                first = hit;
            }
        }
        return first != null && clear(world, first) ? first : null;
    }

    private static boolean near(int block, double a, double b) {
        return Math.min(a, b) <= block + 1.5 && Math.max(a, b) >= block - .5;
    }

    /** Walk only the cells before first contact, stopping at solid geometry or an unloaded section. */
    private boolean clear(World world, Hit hit) {
        var end = new Vector3d(from).lerp(to, hit.time);
        var clip = new Vector2d();
        double dx = end.x - from.x, dy = end.y - from.y, dz = end.z - from.z;
        int a = (int) Math.floor(from.x), b = (int) Math.floor(from.y), c = (int) Math.floor(from.z);
        while (true) {
            if (pack(a, b, c) != hit.pos) {
                var type = Blocks.type(world, a, b, c);
                if (type == null) return false;
                if (!Blocks.isClear(type)) {
                    for (var box : Blocks.boxes(world, a, b, c)) {
                        if (Intersectiond.intersectLineSegmentAab(from.x, from.y, from.z, end.x, end.y, end.z,
                                a + box.min.x, b + box.min.y, c + box.min.z, a + box.max.x, b + box.max.y,
                                c + box.max.z, clip) != Intersectiond.OUTSIDE) return false;
                    }
                }
            }
            double tx = boundary(a, from.x, dx), ty = boundary(b, from.y, dy), tz = boundary(c, from.z, dz);
            double next = Math.min(tx, Math.min(ty, tz));
            if (next >= 1) return true;
            if (tx == next) a += dx > 0 ? 1 : -1;
            if (ty == next) b += dy > 0 ? 1 : -1;
            if (tz == next) c += dz > 0 ? 1 : -1;
        }
    }

    private static double boundary(int cell, double start, double delta) {
        if (delta == 0) return Double.POSITIVE_INFINITY;
        return (cell + (delta > 0 ? 1 : 0) - start) / delta;
    }
}
