package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ItemDisplays.Shown;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

/** Lay the running heads on the two wheel paths and the sleepers across the centreline. */
final class FlexRailMesh {
    private static final double CONTACT = 4 / 32.0 - .5;
    private static final double ERROR = 1 / 96.0;
    private static final double HALF_TURN = Math.toRadians(6);
    private static final double COS_TURN = Math.cos(HALF_TURN);
    private static final int STEPS = 16;
    private static final int MAX_DEPTH = 5;
    private static final float SCALE = 2f;

    private static final ItemStack[] SMALL = bars("Kinetic_Flex_Rail_");
    private static final ItemStack[] LARGE = bars("Kinetic_Standard_Flex_Rail_");
    private static final ItemStack[] SLEEPERS = {
        new ItemStack("Kinetic_Flex_Sleeper"),
        new ItemStack("Kinetic_Standard_Flex_Sleeper"),
        new ItemStack("Kinetic_Wide_Flex_Sleeper")
    };

    private static ItemStack[] bars(String prefix) {
        var models = new ItemStack[33];
        for (int n = 1; n <= 32; n++) models[n] = new ItemStack(prefix + n);
        return models;
    }

    private final FlexSpan span;
    private final double offset;
    private final ItemStack[] bars;
    private final List<Shown> pieces = new ArrayList<>();

    private FlexRailMesh(FlexSpan span, int gauge) {
        this.span = span;
        this.offset = switch (gauge) {
            case Rail.COMPACT -> 4.5 / 32;
            case Rail.STANDARD -> 22 / 32.0;
            case Rail.WIDE -> 31 / 32.0;
            default -> throw new IllegalArgumentException("Unknown track gauge");
        };
        bars = gauge == Rail.COMPACT ? SMALL : LARGE;
    }

    static List<Shown> layout(FlexSpan span, int gauge) {
        var mesh = new FlexRailMesh(span, gauge);
        mesh.sleepers(gauge);
        mesh.join(mesh.sample(0), mesh.sample(1), 0);
        if (span.crossing()) {
            var mid = span.point(.5);
            long pos = com.hytaleinfinite.api.world.BlockPos.pack((int) Math.floor(mid.x),
                (int) Math.floor(mid.y), (int) Math.floor(mid.z));
            int width = span.otherGauge(gauge);
            var second = new FlexRailMesh(span.other(pos), width);
            second.sleepers(width);
            second.join(second.sample(0), second.sample(1), 0);
            // Separate coplanar faces on the two overlapping sets of ties and running heads.
            for (var part : second.pieces) {
                mesh.pieces.add(new Shown(part.item(), new Vector3d(part.at()).add(0, .001, 0),
                    part.yaw(), part.pitch(), part.scale()));
            }
        }
        return List.copyOf(mesh.pieces);
    }

    private static Vector3d bed(WagonPose pose) {
        // The cubic is the grade line. WagonPose lifts the axle for the grade.
        // Offsetting along the normal here would slide the inside rail ahead on a climb.
        return new Vector3d(pose.x(), pose.y() + CONTACT, pose.z());
    }

    /** Sample by distance. Cubic parameters alone bunch ties together on the slow end of a bend. */
    private void sleepers(int gauge) {
        double[] distance = new double[STEPS + 1];
        var previous = span.sample(0);
        var prev = bed(previous);
        boolean tight = false;
        for (int i = 1; i <= STEPS; i++) {
            var pose = span.sample((double) i / STEPS);
            var p = bed(pose);
            double turn = Math.abs(previous.dx() * pose.dz() - previous.dz() * pose.dx());
            if (2.5 * turn > Math.hypot(p.x - prev.x, p.z - prev.z)) tight = true;
            distance[i] = distance[i - 1] + p.distance(prev);
            previous = pose;
            prev = p;
        }
        double length = distance[STEPS];
        int count = Math.clamp(Math.round(length * (gauge == Rail.COMPACT ? 4 : 2)), 1, STEPS);
        // On a tight turn the inner ends of long ties converge well before their centres.
        if (tight && gauge != Rail.COMPACT) count = 1;
        int k = 1;
        for (int i = 0; i < count; i++) {
            double target = length * (i + .5) / count;
            while (k < STEPS && distance[k] < target) k++;
            double step = distance[k] - distance[k - 1];
            double fraction = step > 0 ? (target - distance[k - 1]) / step : .5;
            var pose = span.sample((k - 1 + fraction) / STEPS);
            var at = bed(pose);
            if (tight && gauge == Rail.WIDE) {
                // Recess the timber by at most 1/16 texel where inner tips can overlap.
                at.y -= pose.dx() * pose.dx() / 512;
            }
            pieces.add(new Shown(SLEEPERS[gauge], at, (float) pose.turn(Direction.NORTH),
                (float) pose.pitch(), SCALE));
        }
    }

    private record Section(double t, WagonPose pose, Vector3d right, Vector3d left) {}

    private Section sample(double t) {
        var pose = span.sample(t);
        double x = -offset * pose.dz(), z = offset * pose.dx();
        return new Section(t, pose, bed(pose).add(x, 0, z), bed(pose).sub(x, 0, z));
    }

    /** Both running heads share the same cuts, but the outside of a turn needs longer steel. */
    private void join(Section a, Section b, int depth) {
        if (depth < MAX_DEPTH) {
            var mid = sample((a.t + b.t) * .5);
            if (turns(a.pose, mid.pose) || turns(mid.pose, b.pose)
                    || split(a.right, mid.right, b.right) || split(a.left, mid.left, b.left)) {
                join(a, mid, depth + 1);
                join(mid, b, depth + 1);
                return;
            }
        }
        bar(a.right, b.right);
        // Model +X is the outer shoulder. Reversing both yaw and grade keeps it on the outside.
        bar(b.left, a.left);
    }

    private static boolean turns(WagonPose a, WagonPose b) {
        return a.dx() * b.dx() + a.dz() * b.dz() < COS_TURN || Math.abs(a.pitch() - b.pitch()) > HALF_TURN;
    }

    private static boolean split(Vector3d a, Vector3d mid, Vector3d b) {
        double length2 = a.distanceSquared(b);
        if (length2 > 1 + 1e-8) return true;
        if (length2 == 0) return a.distanceSquared(mid) > ERROR * ERROR;
        // On a rising turn the inside head can climb more steeply than the bed.
        var first = new Vector3d(mid).sub(a);
        var last = new Vector3d(b).sub(mid);
        if (first.dot(last) < COS_TURN * Math.sqrt(first.lengthSquared() * last.lengthSquared())) return true;
        var chord = new Vector3d(b).sub(a);
        double fraction = Math.clamp(first.dot(chord) / length2, 0, 1);
        return chord.mul(fraction).add(a).distanceSquared(mid) > ERROR * ERROR;
    }

    private void bar(Vector3d a, Vector3d b) {
        double dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
        // Each end lap adds .75 texel. Nearest-length rounding costs at most .25 per end.
        int n = Math.clamp(Math.round(a.distance(b) * 32), 1, 32);
        float yaw = (float) Math.atan2(-dx, -dz);
        float pitch = (float) Math.atan2(dy, Math.hypot(dx, dz));
        pieces.add(new Shown(bars[n], new Vector3d(a).lerp(b, .5), yaw, pitch, SCALE));
    }
}
