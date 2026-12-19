package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Closest point on a visible strand. The driver keeps this strand as rotation changes. */
record ChainTarget(long owner, long token, int side, int strand, double along, double distance) {
    static final double END = .875;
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
        if (!clear(wheel.world(), eye, point, ZERO, ZERO)) return null;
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
        return height + .25 + 1.8 * Math.max(0, distance - .75);
    }

    static Vector3d suspend(Vector3d point, Ref<EntityStore> actor) {
        var box = actor.getStore().getComponent(actor, BoundingBox.getComponentType());
        double high = box == null ? 1.9 : Math.max(1.9, box.getBoundingBox().max.y);
        return point.sub(0, high + .2, 0);
    }

    static boolean passage(World world, Vector3d from, Vector3d to, Ref<EntityStore> actor) {
        var bounds = actor.getStore().getComponent(actor, BoundingBox.getComponentType());
        var low = new Vector3d(-.3, 0, -.3);
        var high = new Vector3d(.3, 1.9, .3);
        if (bounds != null) {
            var box = bounds.getBoundingBox();
            low.min(box.min);
            high.max(box.max);
        }
        return clear(world, from, to, low, high);
    }

    /** Sweep the whole body, including the first movement from the ground onto a line.
     * Expanding each collision box by the body extents reduces this to a segment test. */
    private static boolean clear(World world, Vector3d a, Vector3d b, Vector3d min, Vector3d max) {
        if (!a.isFinite() || !b.isFinite() || !min.isFinite() || !max.isFinite()
                || a.distanceSquared(b) > 64 || max.distanceSquared(min) > 64) return false;
        var low = new Vector3d(a).min(b).add(min).floor();
        var high = new Vector3d(a).max(b).add(max).floor();
        var delta = new Vector3d(b).sub(a);
        for (int x = (int) low.x; x <= high.x; x++) {
            for (int z = (int) low.z; z <= high.z; z++) {
                for (int y = (int) low.y; y <= high.y; y++) {
                    var type = Blocks.type(world, x, y, z);
                    if (type == null) return false;
                    if (Blocks.isClear(type)) continue;
                    for (var box : Blocks.boxes(world, x, y, z)) {
                        double near = 0, far = 1;
                        for (int i = 0; i < 3; i++) {
                            double offset = (i == 0 ? x : i == 1 ? y : z) - a.get(i);
                            double lo = offset + box.min.get(i) - max.get(i) + 1e-5;
                            double hi = offset + box.max.get(i) - min.get(i) - 1e-5;
                            double d = delta.get(i);
                            if (Math.abs(d) < 1e-9) {
                                if (lo > 0 || hi < 0) { far = -1; break; }
                            } else {
                                near = Math.max(near, (d > 0 ? lo : hi) / d);
                                far = Math.min(far, (d > 0 ? hi : lo) / d);
                                if (far < near) break;
                            }
                        }
                        if (near <= far) return false;
                    }
                }
            }
        }
        return true;
    }
}
