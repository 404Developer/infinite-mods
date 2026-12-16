package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** Passenger orientation follows bends while leaving the direction of gaze up to the player. */
final class RailView {
    private RailView() {}

    static void face(Ref<EntityStore> rider, float yaw) {
        var store = rider.getStore();
        var body = store.getComponent(rider, TransformComponent.getComponentType());
        var head = store.getComponent(rider, HeadRotation.getComponentType());
        body.teleportRotation(new Rotation3f(0, yaw, 0));
        if (head != null) head.teleportRotation(new Rotation3f(0, yaw, 0));
    }

    static void turn(Ref<EntityStore> rider, float previous, float yaw) {
        double change = Math.IEEEremainder((double) yaw - previous, Math.TAU);
        if (Math.abs(change) < 1e-5) return;
        var store = rider.getStore();
        var body = store.getComponent(rider, TransformComponent.getComponentType());
        body.setRotation(new Rotation3f(0, yaw, 0));
        var head = store.getComponent(rider, HeadRotation.getComponentType());
        if (head == null) return;
        var look = head.getRotation();
        float facing = (float) Math.IEEEremainder(look.yaw() + change, Math.TAU);
        head.setRotation(new Rotation3f(look.pitch(), facing, look.roll()));
    }
}
