package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3fc;
import org.joml.Vector3d;

/** Check only the short segment from the player's eyes to a moving seat in otherwise empty space. */
final class RailSeatSight {
    private RailSeatSight() {}

    @FunctionalInterface
    interface ClearCell {
        boolean test(int x, int y, int z);
    }

    /** Rotate the chair's half-axes with the displayed part, then enclose all its corners. */
    static Box bounds(Rotation3fc turn) {
        // The arms extend to 13/32 either side. Leave a one-texel aiming margin and
        // cover the whole seat depth from the ticket at the back to the controls.
        var span = turn.transform(new Vector3d(14 / 32d, 0, 0)).absolute();
        span.add(turn.transform(new Vector3d(0, .5, 0)).absolute());
        span.add(turn.transform(new Vector3d(0, 0, .5)).absolute());
        return new Box(-span.x, -span.y, -span.z, span.x, span.y, span.z);
    }

    /** The backrest or console can be visible over a platform even when its centre is hidden. */
    static boolean visible(Vector3d eye, Vector3d seat, Rotation3fc turn, boolean cab, ClearCell cell) {
        if (!eye.isFinite() || !seat.isFinite() || eye.distanceSquared(seat) > 64) return false;
        if (clear(eye, seat, cell)) return true;
        if (!cell.test(floor(seat.x), floor(seat.y), floor(seat.z))) return false;
        if (clear(eye, turn.transform(new Vector3d(0, .375, -.32 * RailSeat.FRONT.dz)).add(seat), cell)) return true;
        return cab && clear(eye, turn.transform(new Vector3d(0, .2, .43 * RailSeat.FRONT.dz)).add(seat), cell);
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
