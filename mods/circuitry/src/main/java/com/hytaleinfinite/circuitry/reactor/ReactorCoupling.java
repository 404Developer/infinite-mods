package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.ActiveAnimationsUpdate;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** One transient mechanical coupling. Its housing and the neighbouring line remain ordinary blocks. */
final class ReactorCoupling {
    enum Motion {
        EXTENDING("Extend"), OPEN(null), RETRACTING("Retract");

        final String clip;

        Motion(@Nullable String clip) {
            this.clip = clip;
        }

        /** Reverse only at a shared pose, even if a player switches a connection several times. */
        @Nullable
        Motion after(boolean connected) {
            return switch (this) {
                case EXTENDING, OPEN -> connected ? OPEN : RETRACTING;
                case RETRACTING -> connected ? EXTENDING : null;
            };
        }
    }

    private final Ref<EntityStore> ref;
    private Motion motion = Motion.EXTENDING;
    private long until;

    private ReactorCoupling(Ref<EntityStore> ref, long until) {
        this.ref = ref;
        this.until = until;
    }

    static int duration(int tps) {
        // Each stroke is 15 frames at 60 Hz.
        return Math.max(1, Math.ceilDiv(tps, 4));
    }

    static Rotation3f rotation(Direction face) {
        // At yaw zero an entity model's -Z nose points towards world +Z.
        float yaw = face.dy == 0 ? (float) Math.atan2(face.dx, face.dz) : 0;
        return new Rotation3f(0, yaw, 0);
    }

    @Nullable
    static ReactorCoupling attach(World world, int x, int y, int z, Direction face, String model) {
        var asset = ModelAsset.getAssetMap().getAsset(model);
        if (asset == null || !model.equals(asset.getId())) return null;
        var entities = world.getEntityStore();
        var holder = EntityStore.REGISTRY.newHolder();
        holder.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(entities.takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(),
            new TransformComponent(new Vector3d(x + .5, y + .5, z + .5), rotation(face)));
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(Model.createUnitScaleModel(asset)));
        // The artist uses the same 32 units per cell as the fitted block models.
        holder.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(2f));
        var animation = new ActiveAnimationComponent();
        animation.setPlayingAnimation(AnimationSlot.Action, Motion.EXTENDING.clip);
        holder.addComponent(ActiveAnimationComponent.getComponentType(), animation);
        holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
        holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        var ref = entities.getStore().addEntity(holder, AddReason.SPAWN);
        if (ref == null || !ref.isValid()) return null;
        return new ReactorCoupling(ref, world.getTick() + duration(world.getTps()));
    }

    boolean visible() {
        return ref.isValid();
    }

    boolean tick(World world, boolean connected) {
        if (!visible()) return false;
        long tick = world.getTick();
        if (tick < until) return true;
        Motion next = motion.after(connected);
        if (next == motion) return true;
        if (next == null) {
            remove();
            return false;
        }
        var store = ref.getStore();
        var animation = store.getComponent(ref, ActiveAnimationComponent.getComponentType());
        if (animation == null) {
            remove();
            return false;
        }
        motion = next;
        until = next == Motion.OPEN ? tick : tick + duration(world.getTps());
        // Preserve the entity. New viewers get the component, existing viewers get just the clip change.
        animation.setPlayingAnimation(AnimationSlot.Action, next.clip);
        var seen = store.getComponent(ref, EntityTrackerSystems.Visible.getComponentType());
        if (seen != null && !seen.visibleTo.isEmpty()) {
            var update = new ActiveAnimationsUpdate(animation.getActiveAnimations().clone());
            for (var viewer : seen.visibleTo.values()) viewer.queueUpdate(ref, update);
        }
        return true;
    }

    void remove() {
        if (visible()) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
    }
}
