package com.hytaleinfinite.kinetic.glue;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.lang.ref.WeakReference;
import java.util.UUID;
import javax.annotation.Nullable;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * One full-size, transient block in a moving assembly. The caller owns collision,
 * inventory and the lifetime of the display. Use on the owning world thread.
 */
public final class BlockProp {
    private UUID uuid;
    private WeakReference<Ref<EntityStore>> reference;

    /** No strong reference from a display cache back to its world. */
    @Nullable
    public Ref<EntityStore> live(World world) {
        if (uuid == null) return null;
        var ref = reference.get();
        if (ref == null || !ref.isValid()) {
            ref = world.getEntityStore().getRefFromUUID(uuid);
            if (ref == null || !ref.isValid()) return null;
            reference = new WeakReference<>(ref);
        }
        return ref.getStore() == world.getEntityStore().getStore() ? ref : null;
    }

    public void remove(World world) {
        var ref = live(world);
        if (ref != null) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        uuid = null;
        reference = null;
    }

    /** Native block basis with an additional world-space turn in radians. */
    static Rotation3f orientation(RotationTuple rotation, double yaw) {
        return new Rotation3f((float) rotation.pitch().getRadians(), (float) (rotation.yaw().getRadians() + yaw),
            (float) rotation.roll().getRadians());
    }

    /** Keeps the same entity across cell boundaries, bends and changes of direction. */
    public boolean move(World world, String block, int rotation, Vector3d center, double yaw) {
        return move(world, block, rotation, center, yaw, Direction.UP);
    }

    public boolean move(World world, String block, int rotation, Vector3d center, double yaw, Direction axis) {
        if (rotation < 0 || rotation >= RotationTuple.VALUES.length || !center.isFinite() || !Double.isFinite(yaw)) {
            remove(world);
            return false;
        }
        var turn = orientation(RotationTuple.get(rotation), yaw * axis.dy);
        if (axis.dy == 0) turn.premul(new Quaterniond().rotationAxis(yaw, axis.dx, 0, axis.dz));
        var store = world.getEntityStore().getStore();
        var ref = live(world);
        if (ref != null) {
            var model = store.getComponent(ref, BlockEntity.getComponentType());
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            // Opening a gate or changing a cargo indicator is still the same physical part.
            if (model != null && !block.equals(model.getBlockTypeKey())) {
                var types = BlockType.getAssetMap();
                var old = types.getAsset(model.getBlockTypeKey());
                var next = types.getAsset(block);
                if (old != null && next != null && !next.isUnknown() && Blocks.withoutState(old) == Blocks.withoutState(next)) {
                    model.setBlockTypeKey(block, ref, store);
                }
            }
            // Native blocks keep rotation on their transform. The store removes a
            // head component on spawn, so it cannot be used to validate a live prop.
            if (model != null && block.equals(model.getBlockTypeKey()) && transform != null) {
                if (!transform.getPosition().equals(center)) transform.setPosition(center);
                if (!transform.getRotation().equals(turn)) transform.setRotation(turn);
                return true;
            }
            remove(world);
        }

        var type = BlockType.getAssetMap().getAsset(block);
        if (type == null || type == BlockType.EMPTY || type.isUnknown()) return false;
        // Use the placed block directly. A dropped stack can have a different
        // mesh and pivot. No inventory, velocity or despawn timer is needed.
        var identity = UUIDComponent.randomUUID();
        var entity = EntityStore.REGISTRY.newHolder();
        entity.addComponent(UUIDComponent.getComponentType(), identity);
        entity.addComponent(BlockEntity.getComponentType(), new BlockEntity(block));
        entity.addComponent(TransformComponent.getComponentType(), new TransformComponent(center, turn));
        entity.addComponent(PropComponent.getComponentType(), PropComponent.get());
        entity.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        entity.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        ref = store.addEntity(entity, AddReason.SPAWN);
        if (ref == null || !ref.isValid()) return false;
        uuid = identity.getUuid();
        reference = new WeakReference<>(ref);
        // A native block can acquire falling physics when inserted into the store.
        // Its motion and contacts belong solely to the assembly.
        var model = store.getComponent(ref, BlockEntity.getComponentType());
        var physics = model == null ? null : model.getSimplePhysicsProvider();
        if (physics != null) {
            physics.setProvideCharacterCollisions(false);
            physics.setMoveOutOfSolid(false);
            physics.setComputeYaw(false);
            physics.setComputePitch(false);
            physics.setGravity(0, model.createBoundingBoxComponent());
            physics.setResting(true);
        }
        return true;
    }
}
