package com.hytaleinfinite.circuitry.mining;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import java.util.function.LongFunction;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** The moving lens, its point of contact, and the cells between them. Coordinates are in world blocks. */
final class MiningRay {
    private static final double HEIGHT = 22.0 / 32;
    private static final double REST = 6.15 / 32;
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

    /** Intersect the ray with the visible ore face. The node's matrix is inset from its corner clamps. */
    static Vector3d contact(Vector3dc source, long deposit, boolean quarry, boolean node) {
        var center = new Vector3d(BlockPos.x(deposit) + .5, BlockPos.y(deposit) + (quarry ? .5 : HEIGHT),
            BlockPos.z(deposit) + .5);
        var delta = new Vector3d(source).sub(center);
        double longest = Math.max(Math.abs(delta.x), Math.max(Math.abs(delta.y), Math.abs(delta.z)));
        return center.fma((node ? 15.0 / 32 : .5) / longest, delta);
    }

    /** Clear the node's raised corner clamps, but stay inside even the shortest lens-to-face gap. */
    static Vector3d sparks(Vector3dc source, Vector3dc hit, boolean raisedEdge) {
        var towardLens = new Vector3d(source).sub(hit);
        double gap = Math.min(raisedEdge ? .065 : .02, towardLens.length() * .45);
        return towardLens.normalize(gap).add(hit);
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
