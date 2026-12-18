package com.hytaleinfinite.kinetic.glue;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.CollisionType;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollision;
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollisionConfig;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import java.lang.ref.WeakReference;
import java.util.AbstractList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import com.hypixel.hytale.math.vector.Rotation3f;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** A moving hard surface. Its native model and server broad phase use the same dimensions. */
public class MovingContact {
    private static final String MODEL = "Kinetic_Rail_Contact";
    private UUID uuid;
    private WeakReference<Ref<EntityStore>> reference;
    private WeakReference<Ref<ChunkStore>> section;
    private boolean rotates;
    private double width, height, depth;

    @Nullable public final Ref<EntityStore> live(World world) {
        if (uuid == null) return null;
        var ref = reference.get();
        if (ref == null || !ref.isValid()) {
            ref = world.getEntityStore().getRefFromUUID(uuid);
            if (ref == null || !ref.isValid()) return null;
            reference = new WeakReference<>(ref);
        }
        return ref.getStore() == world.getEntityStore().getStore() ? ref : null;
    }

    public final void collect(World world, List<Ref<EntityStore>> result) {
        var ref = live(world);
        if (ref != null) result.add(ref);
    }

    public void remove(World world) {
        var ref = live(world);
        if (ref != null) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        uuid = null;
        reference = null;
        section = null;
    }

    protected final boolean loaded(World world) {
        var previous = section == null ? null : section.get();
        return previous != null && previous.isValid() && live(world) != null;
    }

    /** The supplied point is the rotated bottom center. Retain identity across chunk and cell boundaries. */
    public final boolean move(World world, Vector3d at, Rotation3f rotation, Box local) {
        var ref = live(world);
        var current = at.isFinite() ? Blocks.sectionRef(world, (int) Math.floor(at.x),
            (int) Math.floor(at.y), (int) Math.floor(at.z)) : null;
        if (current == null) {
            remove(world);
            return false;
        }
        var transform = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        HitboxCollisionConfig profile = null;
        if (transform == null) {
            remove(world);
            // Both are native Hard profiles. The ordinary elevator profile does not rotate its box.
            profile = HitboxCollisionConfig.getAssetMap().getAsset("RotatedCollision");
            if (!anchorable(profile) || !profile.getRotateHitbox()) {
                profile = HitboxCollisionConfig.getAssetMap().getAsset("HardCollision");
            }
            if (!anchorable(profile)) return false;
            rotates = profile.getRotateHitbox();
        }
        double w = (local.max.x - local.min.x) * .5;
        double h = local.max.y - local.min.y;
        double d = (local.max.z - local.min.z) * .5;
        if (!rotates) {
            // Project all three axes on older worlds that have only an axis-aligned Hard profile.
            var m = new Matrix3d().rotation(rotation.getQuaternion(new Quaterniond()));
            var center = new Vector3d(0, h * .5, 0).mul(m).add(at);
            double across = Math.abs(m.m00) * w + Math.abs(m.m10) * h * .5 + Math.abs(m.m20) * d;
            double along = Math.abs(m.m02) * w + Math.abs(m.m12) * h * .5 + Math.abs(m.m22) * d;
            h = Math.abs(m.m01) * w * 2 + Math.abs(m.m11) * h + Math.abs(m.m21) * d * 2;
            w = across;
            d = along;
            at = center.sub(0, h * .5, 0);
        }
        if (transform == null || Math.abs(w - width) > 1e-7 || Math.abs(h - height) > 1e-7
                || Math.abs(d - depth) > 1e-7) {
            var asset = ModelAsset.getAssetMap().getAsset(MODEL);
            if (asset == null) return false;
            var box = new Box(-w, 0, -d, w, h, d);
            var model = new ModelComponent(Model.createUnitScaleModel(asset, box));
            width = w;
            height = h;
            depth = d;
            if (transform == null) {
                spawn(world, new TransformComponent(at, rotation), model, box, profile);
            } else {
                // A load or deck change updates the native model and broad phase on the same identity.
                ref.getStore().replaceComponent(ref, ModelComponent.getComponentType(), model);
                ref.getStore().replaceComponent(ref, BoundingBox.getComponentType(), new BoundingBox(box));
            }
        }
        if (transform != null) {
            if (!transform.getPosition().equals(at)) transform.setPosition(at);
            if (!transform.getRotation().equals(rotation)) transform.setRotation(rotation);
        }
        if (section == null || section.get() != current) section = new WeakReference<>(current);
        return live(world) != null;
    }

    private static boolean anchorable(HitboxCollisionConfig profile) {
        if (profile == null || profile.getCollisionType() != CollisionType.Hard || !profile.getAllowEntityAnchoring()) {
            return false;
        }
        var packet = profile.toPacket();
        return packet.collisionType == CollisionType.Hard && packet.allowEntityAnchoring
            && packet.rotateHitbox == profile.getRotateHitbox();
    }

    private void spawn(World world, TransformComponent transform, ModelComponent model, Box box,
                       HitboxCollisionConfig profile) {
        var store = world.getEntityStore().getStore();
        var holder = EntityStore.REGISTRY.newHolder();
        var identity = UUIDComponent.randomUUID();
        holder.addComponent(UUIDComponent.getComponentType(), identity);
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(), transform);
        holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
        holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        // Both ends need the same dimensions. Clients take their collision shape from the model.
        holder.addComponent(ModelComponent.getComponentType(), model);
        holder.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(1f));
        holder.addComponent(BoundingBox.getComponentType(), new BoundingBox(box));
        holder.addComponent(HitboxCollision.getComponentType(), new HitboxCollision(profile));
        var ref = store.addEntity(holder, AddReason.SPAWN);
        if (ref != null && ref.isValid()) {
            uuid = identity.getUuid();
            reference = new WeakReference<>(ref);
        }
    }
}
