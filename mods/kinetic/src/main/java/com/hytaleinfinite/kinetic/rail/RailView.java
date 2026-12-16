package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.ApplyLookType;
import com.hypixel.hytale.protocol.AttachedToType;
import com.hypixel.hytale.protocol.ClientCameraView;
import com.hypixel.hytale.protocol.Direction;
import com.hypixel.hytale.protocol.MovementForceRotationType;
import com.hypixel.hytale.protocol.PositionDistanceOffsetType;
import com.hypixel.hytale.protocol.PositionType;
import com.hypixel.hytale.protocol.RotationType;
import com.hypixel.hytale.protocol.ServerCameraSettings;
import com.hypixel.hytale.protocol.packets.camera.SetServerCamera;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nullable;

/** Keep the mount, visible rider and driver's view in the same seat frame. */
final class RailView {
    private static final double EPSILON = 1e-5;
    private final Ref<EntityStore> rider;
    @Nullable private PlayerRef cab;
    private float lastYaw = Float.NaN;

    RailView(Ref<EntityStore> rider) {
        this.rider = rider;
    }

    private static float delta(float a, float b) {
        return (float) Math.IEEEremainder((double) a - b, Math.TAU);
    }

    /** Give the rider the chair's facing, regardless of where they clicked from. */
    void face(float yaw) {
        var store = rider.getStore();
        var body = store.getComponent(rider, TransformComponent.getComponentType());
        var head = store.getComponent(rider, HeadRotation.getComponentType());
        body.teleportRotation(new Rotation3f(0, yaw, 0));
        if (head != null) head.teleportRotation(new Rotation3f(0, yaw, 0));
    }

    void show(PlayerRef owner, float yaw) {
        face(yaw);
        cab = owner;
        point(yaw);
    }

    void turn(float previous, float yaw) {
        var store = rider.getStore();
        float change = delta(yaw, previous);
        var body = store.getComponent(rider, TransformComponent.getComponentType());
        if ((cab != null || Math.abs(change) > EPSILON)
                && Math.abs(delta(yaw, body.getRotation().yaw())) > EPSILON) {
            body.setRotation(new Rotation3f(0, yaw, 0));
        }
        var head = store.getComponent(rider, HeadRotation.getComponentType());
        if (cab != null) {
            if (head != null && Math.abs(delta(yaw, head.getRotation().yaw())) > EPSILON) {
                head.setRotation(new Rotation3f(0, yaw, 0));
            }
            point(yaw);
        } else if (head != null && Math.abs(change) > EPSILON) {
            // A passenger looking out of a side window keeps that relative view through a bend.
            var look = head.getRotation();
            head.setRotation(new Rotation3f(look.pitch(), delta(look.yaw(), -change), look.roll()));
        }
    }

    /** Use the local player's eyes. Only the viewing angle changes, never the camera's world position. */
    static SetServerCamera panel(float yaw) {
        var camera = new ServerCameraSettings();
        camera.attachedToType = AttachedToType.LocalPlayer;
        camera.positionType = PositionType.AttachedToPlusOffset;
        camera.positionDistanceOffsetType = PositionDistanceOffsetType.None;
        camera.positionLerpSpeed = 1;
        camera.rotationLerpSpeed = 1;
        camera.isFirstPerson = true;
        camera.displayCursor = true;
        // While the panel owns input the native passenger controller owns position.
        // Predicting a walking character here would collide with the passing deck.
        camera.skipCharacterPhysics = true;
        camera.eyeOffset = true;
        camera.hideHeldItem = true;
        camera.followAttachedEntity = true;
        camera.rotationType = RotationType.Custom;
        camera.rotation = new Direction();
        camera.rotation.yaw = yaw;
        camera.applyLookType = ApplyLookType.Rotation;
        camera.movementForceRotationType = MovementForceRotationType.CameraRotation;
        return new SetServerCamera(ClientCameraView.Custom, true, camera);
    }

    private void point(float yaw) {
        if (cab == null || Math.abs(delta(yaw, lastYaw)) <= EPSILON) return;
        cab.getPacketHandler().writeNoCache(panel(yaw));
        lastYaw = yaw;
    }

    void hide() {
        var owner = cab;
        if (owner == null) return;
        cab = null;
        lastYaw = Float.NaN;
        if (owner.isValid()) {
            owner.getPacketHandler().writeNoCache(new SetServerCamera(ClientCameraView.FirstPerson, false, null));
        }
    }
}
