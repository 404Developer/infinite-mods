package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Direction;
import java.util.Objects;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** One transient mechanical coupling. Its housing and the neighbouring line remain ordinary blocks. */
final class ReactorCoupling {
    enum Motion {
        EXTENDING("Extend", 15), OPEN(null, 0), RETRACTING("Retract", 21);

        final String clip;
        final int frames;

        Motion(@Nullable String clip, int frames) {
            this.clip = clip;
            this.frames = frames;
        }

        long ticks(int tps) {
            // Animation is authored at 60 Hz. Allow one tick for the change to reach viewers.
            return frames == 0 ? 0 : 1 + Math.ceilDiv((long) Math.max(1, tps) * frames, 60);
        }
    }

    /** Reverse at a shared pose. A disconnect during deployment must still get its inward stroke. */
    static final class Stroke {
        private Motion motion;
        private boolean released;
        private long untilTick, untilNanos;

        Stroke(long tick, int tps, long now) {
            start(Motion.EXTENDING, tick, tps, now);
        }

        private void start(Motion next, long tick, int tps, long now) {
            motion = next;
            released = false;
            untilTick = tick + next.ticks(tps);
            // A burst of catch-up ticks after a stall cannot finish real-time client playback.
            untilNanos = now + next.frames * 1_000_000_000L / 60;
        }

        @Nullable
        Motion advance(boolean connected, long tick, int tps, long now) {
            if (motion == Motion.EXTENDING && !connected) released = true;
            if (motion != Motion.OPEN && (tick < untilTick || now - untilNanos < 0)) return motion;
            if (motion == Motion.RETRACTING) {
                if (!connected) return null;
                start(Motion.EXTENDING, tick, tps, now);
            } else if (released || !connected) {
                start(Motion.RETRACTING, tick, tps, now);
            } else if (motion != Motion.OPEN) {
                start(Motion.OPEN, tick, tps, now);
            }
            return motion;
        }
    }

    private final Ref<EntityStore> ref;
    private final Stroke stroke;

    private ReactorCoupling(Ref<EntityStore> ref, World world) {
        this.ref = ref;
        stroke = new Stroke(world.getTick(), world.getTps(), System.nanoTime());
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
        return new ReactorCoupling(ref, world);
    }

    boolean visible() {
        return ref.isValid();
    }

    boolean tick(World world, boolean connected) {
        if (!visible()) return false;
        Motion before = stroke.motion;
        if (before == Motion.OPEN && connected) return true;
        Motion next = stroke.advance(connected, world.getTick(), world.getTps(), System.nanoTime());
        if (next == before) return true;
        if (next == null) {
            remove();
            return false;
        }
        var store = ref.getStore();
        // A fixed prop may have no transform updates. Play the action explicitly for current
        // viewers and keep its component in sync for anyone entering the area mid-stroke.
        var slot = AnimationSlot.Action;
        if (next.clip == null) AnimationUtils.stopAnimation(ref, slot, store);
        else AnimationUtils.playAnimation(ref, slot, next.clip, store);
        var animation = store.ensureAndGetComponent(ref, ActiveAnimationComponent.getComponentType());
        if (!Objects.equals(animation.getActiveAnimations()[slot.getValue()], next.clip)) {
            animation.setPlayingAnimation(slot, next.clip);
        }
        return true;
    }

    void remove() {
        if (visible()) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
    }
}
