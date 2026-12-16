package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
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
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** One suspended, non-persistent redirector per working shaft. Its pivot is the centre of the mirror. */
final class QuarryPrism {
    private static final String MODEL = "Circuitry_Quarry_Prism";
    // Entity meshes render at 64 units per block. Match the laser's block mesh at 32.
    private static final float SCALE = 2f;
    private static final double PORT = 12.0 / 32;
    private static final double RADIUS = .45;

    final Ref<EntityStore> ref;
    long seen = Long.MIN_VALUE;
    private Vector3d origin;
    private Vector3d goal;
    private long departure;
    private int duration;

    private QuarryPrism(Ref<EntityStore> ref, Vector3d center) {
        this.ref = ref;
        goal = center;
    }

    record Pose(Rotation3f turn, Vector3d inlet, Vector3d outlet) {}

    private static Rotation3f facing(Vector3dc aperture, Vector3dc center) {
        // The entity renderer inverts both horizontal model axes. The local -Z lens faces world +Z at yaw zero.
        float yaw = (float) Math.atan2(aperture.x() - center.x(), aperture.z() - center.z());
        return new Rotation3f(0, yaw, 0);
    }

    static Pose pose(Vector3dc aperture, Vector3dc center) {
        var turn = facing(aperture, center);
        var inlet = turn.transform(new Vector3d(0, 0, PORT)).add(center);
        return new Pose(turn, inlet, new Vector3d(center).sub(0, PORT, 0));
    }

    @Nullable
    static QuarryPrism spawn(Store<EntityStore> store, Vector3d center, Pose pose) {
        var asset = ModelAsset.getAssetMap().getAsset(MODEL);
        if (asset == null || !MODEL.equals(asset.getId())) {
            return null;
        }
        var holder = EntityStore.REGISTRY.newHolder();
        holder.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(center, pose.turn()));
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(Model.createUnitScaleModel(asset)));
        holder.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(SCALE));
        var animation = new ActiveAnimationComponent();
        animation.setPlayingAnimation(AnimationSlot.Action, "Working");
        holder.addComponent(ActiveAnimationComponent.getComponentType(), animation);
        holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
        holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        var ref = store.addEntity(holder, AddReason.SPAWN);
        return ref == null || !ref.isValid() ? null : new QuarryPrism(ref, center);
    }

    boolean moving() {
        return origin != null;
    }

    /** Ease to the next column in at most half a work cycle. The head stays put for deeper work in one shaft. */
    boolean track(World world, Vector3dc aperture, Vector3d center, Pose pose, boolean delivered) {
        var store = ref.getStore();
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        var model = store.getComponent(ref, ModelComponent.getComponentType());
        if (transform == null || model == null || !MODEL.equals(model.getModel().getModelAssetId())) {
            return false;
        }

        long tick = world.getTick();
        var at = transform.getPosition();
        if (!goal.equals(center)) {
            origin = new Vector3d(at);
            goal = center;
            departure = tick - 1;
            duration = Math.max(2, (int) Math.round(Math.clamp(origin.distance(goal) / 12, .1, .2) * world.getTps()));
        }
        var next = center;
        if (moving()) {
            // Send the final pose one tick before reopening the shutter, unless this is the delivery tick.
            if (delivered || tick - departure > duration) {
                origin = null;
            } else {
                next = travel(origin, goal, tick - departure, duration);
            }
            if (!clear(world, at, next)) {
                // Never interpolate through a wall or an unloaded cell. The new shaft was checked by survey().
                transform.teleportPosition(center);
                origin = null;
            } else {
                transform.setPosition(next);
            }
        }
        var rotation = moving() ? facing(aperture, next) : pose.turn();
        if (!transform.getRotation().equals(rotation)) {
            transform.setRotation(rotation);
        }
        seen = tick;
        return true;
    }

    static Vector3d travel(Vector3dc from, Vector3dc to, long elapsed, int duration) {
        double t = Math.clamp((double) elapsed / duration, 0, 1);
        return new Vector3d(from).lerp(to, t * t * (3 - 2 * t));
    }

    private static boolean clear(World world, Vector3dc a, Vector3dc b) {
        int y = (int) Math.floor(a.y());
        int minX = (int) Math.floor(Math.min(a.x(), b.x()) - RADIUS);
        int maxX = (int) Math.floor(Math.max(a.x(), b.x()) + RADIUS);
        int minZ = (int) Math.floor(Math.min(a.z(), b.z()) - RADIUS);
        int maxZ = (int) Math.floor(Math.max(a.z(), b.z()) + RADIUS);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (Blocks.type(world, x, y, z) != BlockType.EMPTY || Fluids.fluid(world, x, y, z) != null) {
                    return false;
                }
            }
        }
        return true;
    }

    void remove() {
        if (ref.isValid()) {
            ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        }
    }
}
