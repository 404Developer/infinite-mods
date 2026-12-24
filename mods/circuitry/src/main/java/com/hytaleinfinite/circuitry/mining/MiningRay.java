package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;
import org.joml.Intersectiond;
import org.joml.Vector2d;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** The moving lens, its point of contact, and the cells between them. Coordinates are in world blocks. */
final class MiningRay {
    private static final double HEIGHT = 22.0 / 32;
    private static final double REST = 1 + 6.15 / 32;
    private static final double CORE_RADIUS = .02;
    private static final double MAX_STEP = 1.5;
    // Mining_Laser_On, carriage translation along local +Z, in model units at 60 frames per second.
    private static final int[] FRAMES = {0, 8, 21, 28, 48, 62, 73, 93, 108, 116, 120};
    private static final double[] TRAVEL = {0, 1, 7.7, 8.85, 8.85, 5.5, 8.85, 8.85, 1.8, 0, 0};

    private MiningRay() {}

    static Vector3d aperture(long controller, Direction front, long age, int rate) {
        double frame = (age % (2L * rate)) * 60.0 / rate;
        int i = 1;
        while (frame > FRAMES[i]) {
            i++;
        }
        double fraction = (frame - FRAMES[i - 1]) / (FRAMES[i] - FRAMES[i - 1]);
        double travel = TRAVEL[i - 1] + fraction * (TRAVEL[i] - TRAVEL[i - 1]);
        double forward = REST + travel / 32;
        return new Vector3d(BlockPos.x(controller) + .5 + forward * front.dx, BlockPos.y(controller) + HEIGHT,
            BlockPos.z(controller) + .5 + forward * front.dz);
    }

    static Vector3d bezel(long controller, Vector3dc aperture) {
        var normal = new Vector3d(aperture.x() - BlockPos.x(controller) - .5, 0,
            aperture.z() - BlockPos.z(controller) - .5);
        return normal.normalize(.03).add(aperture);
    }

    /** Preserve the exact contact position once the leading edge reaches the end. */
    static Vector3d front(Vector3d from, Vector3d hit, double length) {
        return length >= 1 ? hit : new Vector3d(from).lerp(hit, length);
    }

    /** A shaft is always plumb, including its first frame and every intermediate prism position. */
    static Vector3d shaft(Vector3dc outlet, double depth) {
        return new Vector3d(outlet.x(), outlet.y() - depth, outlet.z());
    }

    /** Check a visual segment between arbitrary poses, including both end cells.
     * At an exact edge or corner visit only cells with a nonzero span on the path. */
    static boolean clearPath(Vector3dc from, Vector3dc to, LongPredicate clear) {
        int x = (int) Math.floor(from.x()), y = (int) Math.floor(from.y()), z = (int) Math.floor(from.z());
        int tx = (int) Math.floor(to.x()), ty = (int) Math.floor(to.y()), tz = (int) Math.floor(to.z());
        int sx = Integer.signum(tx - x), sy = Integer.signum(ty - y), sz = Integer.signum(tz - z);
        double dx = 1 / Math.abs(to.x() - from.x());
        double dy = 1 / Math.abs(to.y() - from.y());
        double dz = 1 / Math.abs(to.z() - from.z());
        double cx = first(from.x(), x, sx, dx);
        double cy = first(from.y(), y, sy, dy);
        double cz = first(from.z(), z, sz, dz);
        while (clear.test(BlockPos.pack(x, y, z))) {
            if (x == tx && y == ty && z == tz) return true;
            double crossing = Math.min(cx, Math.min(cy, cz)) + 1e-10;
            if (cx <= crossing) {
                x += sx;
                cx = x == tx ? Double.POSITIVE_INFINITY : cx + dx;
            }
            if (cy <= crossing) {
                y += sy;
                cy = y == ty ? Double.POSITIVE_INFINITY : cy + dy;
            }
            if (cz <= crossing) {
                z += sz;
                cz = z == tz ? Double.POSITIVE_INFINITY : cz + dz;
            }
        }
        return false;
    }

    /** Intersect the ray with the visible ore face. The node's matrix is inset from its corner clamps. */
    static Vector3d contact(Vector3dc source, long deposit, boolean quarry, boolean node) {
        var center = new Vector3d(BlockPos.x(deposit) + .5, BlockPos.y(deposit) + (quarry ? .5 : HEIGHT),
            BlockPos.z(deposit) + .5);
        var delta = new Vector3d(source).sub(center);
        double longest = Math.max(Math.abs(delta.x), Math.max(Math.abs(delta.y), Math.abs(delta.z)));
        return center.fma((node ? 15.0 / 32 : .5) / longest, delta);
    }

    /** Only the visible beam and sparks continue into a powered receiver's recessed fittings. */
    static Vector3d receiver(World world, Vector3dc source, long pos, Vector3d face) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var origin = new Vector3d(source).sub(x, y, z);
        var direction = new Vector3d(face).sub(source).normalize();
        var range = new Vector2d();
        double nearest = Double.POSITIVE_INFINITY;
        Box panel = null;
        for (var box : Blocks.boxes(world, x, y, z)) {
            // These are rotated copies. A multiblock may also have detail outside the selected cell.
            box.min.max(Box.UNIT.min);
            box.max.min(Box.UNIT.max);
            if (box.min.x >= box.max.x || box.min.y >= box.max.y || box.min.z >= box.max.z) continue;
            if (Intersectiond.intersectRayAab(origin, direction, box.min, box.max, range) && range.x > 0) {
                nearest = Math.min(nearest, Math.min(range.x + 1.0 / 512, (range.x + range.y) / 2));
            }
            if (panel == null || box.getVolume() > panel.getVolume()) panel = box;
        }
        if (Double.isFinite(nearest)) return new Vector3d(source).fma(nearest, direction);
        if (panel == null) return face;

        // A low or side-mounted receiver can sit completely off the original centreline.
        // Redirect the visual only if the adjusted path is also clear to the same receiver.
        var center = new Vector3d(panel.min).lerp(panel.max, .5).add(x, y, z);
        long lens = BlockPos.pack((int) Math.floor(source.x()), (int) Math.floor(source.y()), (int) Math.floor(source.z()));
        var sight = new QuarryWork.Sight(world, lens);
        return clearPath(source, center, p -> p == pos || "".equals(sight.apply(p))) ? center : face;
    }

    /** Clear the node's raised corner clamps, but stay inside even the shortest lens-to-face gap. */
    static Vector3d sparks(Vector3dc source, Vector3dc hit, boolean raisedEdge) {
        var towardLens = new Vector3d(source).sub(hit);
        double gap = Math.min(raisedEdge ? .065 : .02, towardLens.length() * .45);
        return towardLens.normalize(gap).add(hit);
    }

    /** Test the bright core against the player. Count a short step entirely across it, never a departure. */
    static boolean touches(Vector3dc source, Vector3dc hit, Box body, Vector3dc at, @Nullable Vector3dc previous) {
        if (intersects(source, hit, body, at, at)) {
            return true;
        }
        if (previous == null) {
            return false;
        }
        double step = at.distanceSquared(previous);
        return step > 0 && step <= MAX_STEP * MAX_STEP
            && intersects(source, hit, body, previous, at)
            && !intersects(source, hit, body, previous, previous);
    }

    /**
     * Separating axes for a finite segment and a box translated along one step. The three box axes,
     * their crosses with each segment, and the two segments' cross cover the swept shape exactly.
     * Double the center separation and both half lengths to keep this allocation-free.
     */
    private static boolean intersects(Vector3dc from, Vector3dc to, Box box, Vector3dc a, Vector3dc b) {
        double dx = (from.x() - a.x()) + (to.x() - b.x()) - box.min.x - box.max.x;
        double dy = (from.y() - a.y()) + (to.y() - b.y()) - box.min.y - box.max.y;
        double dz = (from.z() - a.z()) + (to.z() - b.z()) - box.min.z - box.max.z;
        double ex = box.max.x - box.min.x + 2 * CORE_RADIUS;
        double ey = box.max.y - box.min.y + 2 * CORE_RADIUS;
        double ez = box.max.z - box.min.z + 2 * CORE_RADIUS;
        double rx = to.x() - from.x(), ry = to.y() - from.y(), rz = to.z() - from.z();
        double mx = b.x() - a.x(), my = b.y() - a.y(), mz = b.z() - a.z();
        if (Math.abs(dx) > ex + Math.abs(rx) + Math.abs(mx)
                || Math.abs(dy) > ey + Math.abs(ry) + Math.abs(my)
                || Math.abs(dz) > ez + Math.abs(rz) + Math.abs(mz)) {
            return false;
        }
        double nx = ry * mz - rz * my, ny = rz * mx - rx * mz, nz = rx * my - ry * mx;
        if (Math.abs(dy * rz - dz * ry) > ey * Math.abs(rz) + ez * Math.abs(ry) + Math.abs(nx)
                || Math.abs(dz * rx - dx * rz) > ez * Math.abs(rx) + ex * Math.abs(rz) + Math.abs(ny)
                || Math.abs(dx * ry - dy * rx) > ex * Math.abs(ry) + ey * Math.abs(rx) + Math.abs(nz)) {
            return false;
        }
        return a == b || Math.abs(dy * mz - dz * my) <= ey * Math.abs(mz) + ez * Math.abs(my) + Math.abs(nx)
            && Math.abs(dz * mx - dx * mz) <= ez * Math.abs(mx) + ex * Math.abs(mz) + Math.abs(ny)
            && Math.abs(dx * my - dy * mx) <= ex * Math.abs(my) + ey * Math.abs(mx) + Math.abs(nz)
            && Math.abs(dx * nx + dy * ny + dz * nz) <= ex * Math.abs(nx) + ey * Math.abs(ny) + ez * Math.abs(nz);
    }

    /**
     * A marked quarry can look across or down into a plot. Walk exactly the cells pierced by the ray
     * to the center, excluding its two end cells. Crossing an edge or corner advances all tied axes.
     */
    static Status sight(Vector3dc from, long deposit, LongFunction<String> read) {
        int x = (int) Math.floor(from.x()), y = (int) Math.floor(from.y()), z = (int) Math.floor(from.z());
        int tx = BlockPos.x(deposit), ty = BlockPos.y(deposit), tz = BlockPos.z(deposit);
        int sx = Integer.signum(tx - x), sy = Integer.signum(ty - y), sz = Integer.signum(tz - z);
        double dx = 1 / Math.abs(tx + .5 - from.x());
        double dy = 1 / Math.abs(ty + .5 - from.y());
        double dz = 1 / Math.abs(tz + .5 - from.z());
        double crossingX = first(from.x(), x, sx, dx);
        double crossingY = first(from.y(), y, sy, dy);
        double crossingZ = first(from.z(), z, sz, dz);
        while (x != tx || y != ty || z != tz) {
            double crossing = Math.min(crossingX, Math.min(crossingY, crossingZ)) + 1e-10;
            if (crossingX <= crossing) {
                x += sx;
                crossingX += dx;
            }
            if (crossingY <= crossing) {
                y += sy;
                crossingY += dy;
            }
            if (crossingZ <= crossing) {
                z += sz;
                crossingZ += dz;
            }
            if (x == tx && y == ty && z == tz) {
                break;
            }
            String id = read.apply(BlockPos.pack(x, y, z));
            if (id == null) {
                return Status.UNLOADED;
            }
            if (!id.isEmpty() && !WorkArea.MARKER.equals(id)) {
                return Status.BLOCKED;
            }
        }
        return Status.WORKING;
    }

    private static double first(double at, int cell, int sign, double delta) {
        if (sign == 0) {
            return Double.POSITIVE_INFINITY;
        }
        return (sign > 0 ? cell + 1 - at : at - cell) * delta;
    }
}
