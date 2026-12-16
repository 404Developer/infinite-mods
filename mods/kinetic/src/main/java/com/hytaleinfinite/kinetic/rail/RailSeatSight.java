package com.hytaleinfinite.kinetic.rail;

import org.joml.Vector3d;

/** Check only the short segment from the player's eyes to a moving seat in otherwise empty space. */
final class RailSeatSight {
    private RailSeatSight() {}

    @FunctionalInterface
    interface ClearCell {
        boolean test(int x, int y, int z);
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
