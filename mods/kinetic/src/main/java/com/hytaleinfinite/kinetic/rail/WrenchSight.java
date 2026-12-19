package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.shape.Box;
import javax.annotation.Nullable;
import org.joml.Matrix3d;
import com.hytaleinfinite.kinetic.glue.MovingSight;
import org.joml.Vector3d;

/** Transform the eye ray into each moving part's own axes, keeping distances in blocks. */
record WrenchSight(Vector3d eye, Vector3d look) {
    static final double REACH = RailSeatSight.REACH;
    private static final double MISS = Double.POSITIVE_INFINITY;
    private static final Box[] BAR = {box(0, 2, 2, 11)};
    private static final Box[] SLEEVE = {box(0, 3, 3, 11)};
    private static final Box[] HOOK = {box(0, 1.5, 3, 5)};
    private static final Box[] JOINT = {box(0, 4, 4, 5)};
    private static final Box[] LOCK = {box(0, 6, 5, 5)};
    private static final Box[] STANDARD_LOCK = jaws(30);
    private static final Box[] WIDE_LOCK = jaws(40);

    // The collision deck leaves foot room for riders. The raised mounting pads are still visible.
    private static final Box[] SADDLE = {
        pad(3, 24, 25, 11),
        new Box(-4d / 32, 25d / 32, -11d / 32, 4d / 32, 1, -9d / 32),
        new Box(-4d / 32, 25d / 32, 9d / 32, 4d / 32, 1, 11d / 32)
    };
    private static final Box[] PLATE = {pad(2, 16, 27, 2), pad(6, 27, 32, 6)};
    private static final Box[] STANDARD = {pad(30, 24, 28, 15), pad(24, 28, 30, 13), pad(30, 30, 32, 16)};
    private static final Box[] WIDE = {pad(40, 24, 28, 15), pad(32, 28, 30, 13), pad(40, 30, 32, 16)};
    private static final Box[] BEARING = {pad(16, 24, 30, 15), pad(14, 30, 32, 14)};

    @Nullable
    static WrenchSight of(Vector3d eye, Vector3d direction) {
        if (eye == null || direction == null || !eye.isFinite() || !direction.isFinite()) return null;
        double length = direction.length();
        if (!(length > 0 && Double.isFinite(length))) return null;
        return new WrenchSight(new Vector3d(eye), new Vector3d(direction).div(length));
    }

    Vector3d at(double distance) {
        return new Vector3d(eye).fma(distance, look);
    }

    WrenchSight local(WagonPose pose) {
        // Platform shapes put zero at rail level. The rotation pivot is half a block higher.
        var at = new Vector3d(pose.x(), pose.y(), pose.z());
        return local(at, Math.atan2(pose.dx(), pose.dz()), -pose.pitch(), .5);
    }

    WrenchSight local(Vector3d at, double yaw, double pitch, double height) {
        var inverse = new Matrix3d().rotationYXZ(yaw, pitch, 0).transpose();
        var from = inverse.transform(new Vector3d(eye).sub(at)).add(0, height, 0);
        return new WrenchSight(from, inverse.transform(new Vector3d(look)));
    }

    private static Box box(double x, double dx, double dy, double dz) {
        return new Box((x - dx) / 32, -dy / 32, -dz / 32, (x + dx) / 32, dy / 32, dz / 32);
    }

    private static Box[] jaws(double width) {
        return new Box[]{box(0, 3, 5, 5), box(0, width, 1, 1),
            box(-width - 2.5, 2.5, 5, 5), box(width + 2.5, 2.5, 5, 5)};
    }

    private static Box pad(double width, double floor, double top, double depth) {
        return new Box(-width / 32, floor / 32, -depth / 32, width / 32, top / 32, depth / 32);
    }

    double mount(Wagon wagon, int gauge) {
        if (wagon.extended) return first(BEARING, 0);
        if (wagon.body == null && wagon.fitting == null && wagon.buddy == 0) return MISS;
        return first(switch (gauge) {
            case Rail.COMPACT -> CartWorks.rolling(wagon) ? SADDLE : PLATE;
            case Rail.STANDARD -> STANDARD;
            default -> WIDE;
        }, 0);
    }

    /** A broad lock has two exposed cheeks. The air above the thin tie is still a gap. */
    double coupler(String id, double margin) {
        var pieces = switch (id) {
            case "Kinetic_Coupler_Bar" -> BAR;
            case "Kinetic_Coupler_Sleeve" -> SLEEVE;
            case "Kinetic_Coupler_Joint" -> JOINT;
            case "Kinetic_Coupler_Hook" -> HOOK;
            case "Kinetic_Coupler_Lock" -> LOCK;
            case "Kinetic_Standard_Coupler_Lock" -> STANDARD_LOCK;
            case "Kinetic_Wide_Coupler_Lock" -> WIDE_LOCK;
            default -> null;
        };
        return pieces == null ? MISS : first(pieces, margin);
    }

    private double first(Box[] pieces, double margin) {
        double first = MISS;
        for (var piece : pieces) first = Math.min(first, entry(piece, margin));
        return first;
    }

    /** Tolerance may widen a target but never extend the player's reach to its real surface. */
    double entry(Box box, double margin) {
        if (margin == 0) return MovingSight.entry(eye, look, box);
        var padded = new Box(box);
        padded.min.sub(margin, margin, margin);
        padded.max.add(margin, margin, margin);
        double near = MovingSight.entry(eye, look, padded);
        if (!Double.isFinite(near)) return MISS;
        var nearest = at(near + margin).max(box.min).min(box.max);
        double distance = eye.distance(nearest);
        return distance <= REACH ? distance : MISS;
    }
}
