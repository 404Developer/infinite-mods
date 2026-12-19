package com.hytaleinfinite.kinetic.glue;

import com.hypixel.hytale.math.shape.Box;
import org.joml.Vector3d;

/** Unit rays in the player's view, shared by fitted train parts and moving blocks. */
public final class MovingSight {
    public static final int REACH = 6;

    private MovingSight() {}

    @FunctionalInterface
    public interface ClearCell {
        boolean test(int x, int y, int z);
    }

    /** Distance to the first solid point, also valid for axis-aligned and grazing rays. */
    public static double entry(Vector3d from, Vector3d ray, Box box) {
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

    public static boolean clear(Vector3d eye, Vector3d target, ClearCell cell) {
        if (!eye.isFinite() || !target.isFinite() || eye.distanceSquared(target) > 64) return false;
        double dx = target.x - eye.x, dy = target.y - eye.y, dz = target.z - eye.z;
        int x = floor(eye.x), y = floor(eye.y), z = floor(eye.z);
        int endX = floor(target.x), endY = floor(target.y), endZ = floor(target.z);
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
