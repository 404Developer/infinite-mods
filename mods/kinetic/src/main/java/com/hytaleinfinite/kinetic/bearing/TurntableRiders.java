package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Rotation3fc;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.Pushing;
import org.joml.Vector3d;

/** Rotate grounded creatures, and apply the surface velocity to players without moving their camera. */
final class TurntableRiders {
    private TurntableRiders() {}

    static void turn(World world, int x, double top, int z, float rpm) {
        int ticks = Math.max(1, world.getTps());
        double angle = rpm * Math.TAU / (60 * ticks);
        var store = world.getEntityStore().getStore();
        var low = new Vector3d(x, top - .04, z);
        var high = new Vector3d(x + 1, top + .12, z + 1);
        for (var ref : Creatures.touching(world, low, high)) {
            if (!ref.isValid()) continue;
            var pose = store.getComponent(ref, TransformComponent.getComponentType());
            if (pose == null) continue;
            var at = pose.getPosition();
            double dx = at.x - x - .5, dz = at.z - z - .5;
            var bounds = store.getComponent(ref, BoundingBox.getComponentType());
            double sole = at.y + (bounds == null ? 0 : bounds.getBoundingBox().min.y);
            if (Math.abs(sole - top) > .09 || Math.abs(dx) > .49 || Math.abs(dz) > .49) continue;
            var states = Pushing.states(store, ref);
            if (states != null && (states.crouching || states.forcedCrouching || states.jumping || states.flying
                || states.climbing || states.swimming || states.sitting || states.sleeping || states.falling
                || states.mounting || states.passenger || states.gliding || states.mantling)) continue;
            var velocity = store.getComponent(ref, Velocity.getComponentType());
            if (velocity != null && Math.abs(velocity.getY()) > .25) continue;

            if (store.getComponent(ref, Player.getComponentType()) != null) {
                // Match the platter round the rim, capping the impulse on very fast shafts.
                var speed = surface(dx, dz, angle, ticks);
                if (speed.lengthSquared() > 1e-6) Pushing.push(world, ref, speed, !Pushing.isMoving(store, ref));
            } else {
                pose.setRotation(rotate(pose.getRotation(), angle));
                var head = store.getComponent(ref, HeadRotation.getComponentType());
                if (head != null) head.setRotation(rotate(head.getRotation(), angle));
            }
        }
    }

    static Vector3d surface(double dx, double dz, double angle, int ticks) {
        double cap = Math.toRadians(320) / ticks;
        double delta = Math.clamp(angle, -cap, cap);
        // The retained impulse still points along the previous tangent. Cancel
        // its outward component or a stationary rider spirals off the platter.
        double sin = Math.sin(delta), shift = (Math.cos(delta) - 1) * (1 + Pushing.KEEP) / (1 - Pushing.KEEP);
        return new Vector3d(dx * shift + dz * sin, 0, dz * shift - dx * sin).mul(ticks);
    }

    private static Rotation3f rotate(Rotation3fc pose, double angle) {
        return new Rotation3f(pose.pitch(), (float) Math.IEEEremainder(pose.yaw() + angle, Math.TAU), pose.roll());
    }
}
