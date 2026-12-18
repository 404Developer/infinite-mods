package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import org.joml.Vector3d;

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

    /** Place the passenger once, keeping the view independent of the chair's heading. */
    static void stepOff(Ref<EntityStore> rider, TransformComponent body, Vector3d at) {
        var store = rider.getStore();
        var head = store.getComponent(rider, HeadRotation.getComponentType());
        if (store.getComponent(rider, NPCComponent.getComponentType()) != null) {
            Creatures.put(store.getExternalData().getWorld(), rider, at);
            return;
        }
        var move = Teleport.createForPlayer(at, body.getRotation());
        if (head != null) move.setHeadRotation(new Rotation3f(head.getRotation()));
        body.teleportPosition(at);
        store.putComponent(rider, Teleport.getComponentType(), move);
    }
}
