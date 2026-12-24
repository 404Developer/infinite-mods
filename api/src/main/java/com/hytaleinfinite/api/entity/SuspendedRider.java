package com.hytaleinfinite.api.entity;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import org.joml.Vector3d;

/** Clearance and continuous collision checks for a suspended passenger on a wire or chain. */
public final class SuspendedRider {
    private SuspendedRider() {}

    public static Vector3d suspend(Vector3d point, Ref<EntityStore> actor) {
        var box = actor.getStore().getComponent(actor, BoundingBox.getComponentType());
        double high = box == null ? 1.9 : Math.max(1.9, box.getBoundingBox().max.y);
        return point.sub(0, high + .2, 0);
    }

    public static boolean passage(World world, Vector3d from, Vector3d to, Ref<EntityStore> actor) {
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
    public static boolean clear(World world, Vector3d a, Vector3d b, Vector3d min, Vector3d max) {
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
