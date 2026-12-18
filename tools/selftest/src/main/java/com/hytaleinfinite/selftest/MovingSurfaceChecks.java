package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import org.joml.Quaterniond;
import org.joml.Vector3d;

final class MovingSurfaceChecks {
    private MovingSurfaceChecks() {}

    static String check(List<Ref<EntityStore>> refs) {
        if (refs.isEmpty()) return "missing moving contacts";
        for (var ref : refs) {
            var bounds = ref.getStore().getComponent(ref, BoundingBox.getComponentType());
            if (bounds == null) return "missing moving bounds";
            var b = bounds.getBoundingBox();
            String issue = RailPlatformTests.hard(ref, b.max.x, b.max.y, b.max.z);
            if (issue != null) return issue;
        }
        return null;
    }

    static boolean solid(List<Ref<EntityStore>> refs, Vector3d at) {
        for (var ref : refs) {
            var store = ref.getStore();
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            var b = store.getComponent(ref, BoundingBox.getComponentType()).getBoundingBox();
            var p = new Vector3d(at).sub(transform.getPosition());
            transform.getRotation().getQuaternion(new Quaterniond()).transformInverse(p);
            if (p.x > b.min.x && p.x < b.max.x && p.y > b.min.y && p.y < b.max.y && p.z > b.min.z && p.z < b.max.z)
                return true;
        }
        return false;
    }
}
