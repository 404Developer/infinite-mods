package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The line a cart follows through one rail, in the shape the block itself gives. Lengths are level ones. */
final class RailTrack {
    /** Where two rails meet: the middle of an edge between cells, in half blocks across and whole blocks up. */
    record End(int x, int y, int z) {}

    final long pos;
    private final Vector3d[] points;
    private final double[] reached;

    private RailTrack(long pos, Vector3d[] points) {
        this.pos = pos;
        this.points = points;
        reached = new double[points.length];
        for (int i = 1; i < points.length; i++) {
            reached[i] = reached[i - 1] + Math.hypot(points[i].x - points[i - 1].x, points[i].z - points[i - 1].z);
        }
    }

    /** Null without a rail here. A crossing leads straight on, whichever way a cart is heading. */
    @Nullable
    static RailTrack at(World world, long pos, @Nullable Direction heading) {
        int x = x(pos), y = y(pos), z = z(pos);
        var type = Blocks.type(world, x, y, z);
        if (type == null) return null;
        var turn = Blocks.rotation(world, x, y, z);
        var rail = type.getRailConfig(turn.index());
        if (rail == null || rail.points == null || rail.points.length < 2) return null;
        String state = Blocks.state(world, x, y, z);
        if (heading != null && heading.dy == 0 && ("Cross".equals(state)
                || "T".equals(state) && Direction.of(Blocks.rotate(turn, 1, 0, 0)).dx != 0 == (heading.dx != 0))) {
            return new RailTrack(pos, new Vector3d[] {middle(pos, heading, -.5), middle(pos, heading, .5)});
        }
        var points = new Vector3d[rail.points.length];
        for (int i = 0; i < points.length; i++) points[i] = new Vector3d(rail.points[i].point).add(x, y, z);
        var track = new RailTrack(pos, points);
        return track.length() < .1 ? null : track;
    }

    private static Vector3d middle(long pos, Direction way, double far) {
        return new Vector3d(x(pos) + .5 + way.dx * far, y(pos) + .1, z(pos) + .5 + way.dz * far);
    }

    double length() { return reached[reached.length - 1]; }

    /** One of the two ends, the first or the last. */
    End end(boolean last) {
        var p = points[last ? points.length - 1 : 0];
        return new End((int) Math.round(p.x * 2), (int) Math.floor(p.y + .4), (int) Math.round(p.z * 2));
    }

    /** The way out of the cell at one end. */
    Direction out(boolean last) {
        var p = points[last ? points.length - 1 : 0];
        double dx = p.x - x(pos) - .5, dz = p.z - z(pos) - .5;
        return Math.abs(dx) > Math.abs(dz) ? Direction.of((int) Math.signum(dx), 0, 0) : Direction.of(0, 0, (int) Math.signum(dz));
    }

    /** The cells whose rail can carry on from one end. The same height comes before the slope that leads down. */
    long[] beyond(boolean last) {
        var out = out(last);
        int y = end(last).y;
        return new long[] {pack(x(pos) + out.dx, y, z(pos) + out.dz), pack(x(pos) + out.dx, y - 1, z(pos) + out.dz)};
    }

    /** How far along the line someone is. */
    double project(Vector3d at) {
        double best = 0, nearest = Double.MAX_VALUE;
        for (int i = 1; i < points.length; i++) {
            var a = points[i - 1];
            var b = points[i];
            double dx = b.x - a.x, dz = b.z - a.z, length = reached[i] - reached[i - 1];
            if (length < 1e-6) continue;
            double along = Math.clamp(((at.x - a.x) * dx + (at.z - a.z) * dz) / (length * length), 0, 1);
            double off = Math.hypot(at.x - a.x - dx * along, at.z - a.z - dz * along);
            if (off < nearest) {
                nearest = off;
                best = reached[i - 1] + length * along;
            }
        }
        return best;
    }

    private int segment(double along) {
        int i = 1;
        while (i < points.length - 1 && along > reached[i]) i++;
        return i;
    }

    Vector3d point(double along) {
        int i = segment(along);
        double share = Math.clamp((along - reached[i - 1]) / Math.max(1e-6, reached[i] - reached[i - 1]), 0, 1);
        return new Vector3d(points[i - 1]).lerp(points[i], share);
    }

    /** One level block toward the last end, and how much that climbs. */
    Vector3d ahead(double along) {
        int i = segment(along);
        double length = Math.max(1e-6, reached[i] - reached[i - 1]);
        return new Vector3d(points[i]).sub(points[i - 1]).div(length);
    }
}
