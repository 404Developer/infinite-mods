package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.SuspendedRider;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Closest point on a visible strand. The driver keeps this strand as rotation changes. */
record ChainTarget(long owner, long token, int side, int strand, double along, double distance) {
    static final double END = .875;
    // The lower spindle reaches the bottom of the hub. The suspension keeps the rider's
    // head .2 below the hook, including throughout a bend on the high side of a slope.
    static final double HUB_HOOK = .125;
    private static final double REACH = 6;
    private static final double MARGIN = .16;
    private static final Vector3d ZERO = new Vector3d();

    @Nullable
    static ChainTarget hit(Site wheel, int side, int strand, Vector3d eye, Vector3d look, double nearest) {
        var span = wheel.node().spans[side];
        var start = span.point(wheel, 0, strand * ChainDisplays.RADIUS);
        var offset = new Vector3d(start).sub(eye);
        var axis = new Vector3d(span.dx(), span.dy(), span.dz()).div(span.length());
        double alignment = look.dot(axis);
        double normal = 1 - alignment * alignment;
        double along = normal < 1e-8 ? -offset.dot(axis) : (alignment * offset.dot(look) - offset.dot(axis)) / normal;
        along = Math.clamp(along, END, span.length() - END);
        var point = start.fma(along, axis);
        double t = new Vector3d(point).sub(eye).dot(look);
        if (t <= 0 || t > REACH || t >= nearest) return null;
        var aim = new Vector3d(eye).fma(t, look);
        if (point.distanceSquared(aim) > MARGIN * MARGIN) return null;
        if (!SuspendedRider.clear(wheel.world(), eye, point, ZERO, ZERO)) return null;
        return new ChainTarget(wheel.pos(), wheel.node().links[side], side, strand, along, t);
    }

    Vector3d feet(Site wheel, double at, Ref<EntityStore> actor) {
        var span = wheel.node().spans[side];
        var point = span.point(wheel, at, strand * ChainDisplays.RADIUS);
        // Let the hook hang lower near the hub, including on the high side of a sloping run.
        double left = at * span.horizontal() / span.length();
        double right = span.horizontal() - left;
        point.y = Math.min(point.y, Math.min(clearance(wheel.y(), left), clearance(wheel.y() + span.dy(), right)));
        return suspend(point, actor);
    }

    private static double clearance(int height, double distance) {
        return height + HUB_HOOK + 1.8 * Math.max(0, distance - .75);
    }

    static Vector3d suspend(Vector3d point, Ref<EntityStore> actor) {
        return SuspendedRider.suspend(point, actor);
    }

    static boolean passage(World world, Vector3d from, Vector3d to, Ref<EntityStore> actor) {
        return SuspendedRider.passage(world, from, to, actor);
    }
}
