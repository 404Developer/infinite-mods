package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Collect contacts during a movement check. A failed route or a dry run has no impact. */
final class TrainImpact {
    static final class Cooldown {
        private final Map<Ref<EntityStore>, Long> next = new WeakHashMap<>();

        boolean ready(Ref<EntityStore> ref, long tick, int rate) {
            if (tick < next.getOrDefault(ref, 0L)) return false;
            next.put(ref, tick + Math.max(1, rate / 2));
            return true;
        }
    }

    private final Map<Ref<EntityStore>, WagonPose> hits = new HashMap<>();
    private final Set<Ref<EntityStore>> aboard = new HashSet<>();

    @Nullable static TrainImpact moving(Train train) {
        return KineticSettings.current().trainImpacts() && train.head().wagon().drive.speed() > 5
            ? new TrainImpact() : null;
    }

    void rider(Ref<EntityStore> ref) { aboard.add(ref); }
    void hit(Ref<EntityStore> ref, WagonPose pose) { hits.putIfAbsent(ref, pose); }

    void apply(Train train) {
        if (hits.isEmpty()) return;
        var world = train.world();
        var cooldown = RailRiders.of(world).impacts;
        double speed = train.head().wagon().drive.speed();
        for (var hit : hits.entrySet()) {
            var ref = hit.getKey();
            if (aboard.contains(ref) || !ref.isValid()) continue;
            var store = ref.getStore();
            if (Creatures.isCreative(store, ref)
                || MountPlugin.getInstance() != null && store.getComponent(ref, MountedComponent.getComponentType()) != null
                || !cooldown.ready(ref, world.getTick(), world.getTps())) continue;
            var pose = hit.getValue();
            double forward = Math.min(27, 6 + speed);
            Pushing.push(world, ref, new Vector3d(pose.dx() * forward, 7 + Math.min(6, speed / 3),
                pose.dz() * forward), false);
            Creatures.hurt(world, ref, "Physical", (float) Math.min(80, 2 * speed));
        }
    }
}
