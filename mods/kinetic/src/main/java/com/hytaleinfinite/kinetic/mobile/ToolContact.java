package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Contact is checked before a living obstruction can hold the carrier back. */
final class ToolContact {
    // One target can overlap several blades during a single sweep.
    private static final Map<Ref<EntityStore>, Long> NEXT = Collections.synchronizedMap(new WeakHashMap<>());

    private ToolContact() {}

    static Direction impact(String name, Direction face, Direction way) {
        if (face == way.opposite()) return null;
        if (ROLLER.equals(name)) return face == Direction.DOWN && way.dy == 0 ? way : null;
        return PLOUGH.equals(name) || DRILL.equals(name) || SAW.equals(name) ? face : null;
    }

    static void apply(WorkshopJobs jobs, long head, String name, Direction face) {
        if (!KineticSettings.current().movingToolContact()) return;
        face = impact(name, face, jobs.way());
        if (face == null) return;
        boolean plough = name.equals(PLOUGH);
        var world = jobs.world();
        long pos = BlockPos.offset(head, face);
        if (jobs.frame().contains(pos) || !Blocks.isClear(jobs.block(pos))) return;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var min = new Vector3d(x + .08, y + .08, z + .08);
        var max = new Vector3d(x + .92, y + .92, z + .92);
        var store = world.getEntityStore().getStore();
        long tick = world.getTick();
        double speed = Math.clamp(Math.abs(jobs.blocksPerSecond()), 2, 10);
        for (var target : Creatures.touching(world, min, max)) {
            if (!target.isValid() || Creatures.isCreative(store, target)
                    || MountPlugin.getInstance() != null && store.getComponent(target, MountedComponent.getComponentType()) != null
                    || tick < NEXT.getOrDefault(target, 0L)) continue;
            NEXT.put(target, tick + Math.max(1, world.getTps() / 2));
            if (plough) {
                // A short forward and upward kick leaves room for the next attempt.
                double push = 10 + speed;
                Pushing.push(world, target, new Vector3d(face.dx * push, 9 + speed / 2, face.dz * push), false);
            } else if (WorkshopDrops.attack(world, target, jobs.freight(), (float) speed) && target.isValid()) {
                double push = 3 + speed * .6;
                Pushing.push(world, target, new Vector3d(face.dx * push,
                    face.dy == 0 ? 2 + speed * .25 : face.dy * push, face.dz * push), false);
            }
        }
    }
}
