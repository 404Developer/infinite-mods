package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.lang.ref.WeakReference;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A stationary outer wall while the actual pipe block draws the flowing liquid. */
public final class GlassSleeve {
    private static final String[] MODELS = {"Kinetic_Glass_Sleeve_X", "Kinetic_Glass_Sleeve_Y", "Kinetic_Glass_Sleeve_Z"};

    // A strong entity reference would keep the world alive through the pump network's weak keys.
    private final WeakReference<Ref<EntityStore>> reference;
    private final UUID id;
    private Direction direction;

    private GlassSleeve(Ref<EntityStore> ref, UUID id, Direction direction) {
        this.reference = new WeakReference<>(ref);
        this.id = id;
        this.direction = direction;
    }

    /** The live cosmetic entity at this sight glass. Call on the world thread. */
    @Nullable
    public static Ref<EntityStore> at(World world, int x, int y, int z) {
        GlassSleeve sleeve = MechanicalPumps.sleeve(world, BlockPos.pack(x, y, z));
        return sleeve == null ? null : sleeve.live(world);
    }

    /** Actual travel, including pump reversals. The model only depends on its axis. */
    @Nullable
    public static Direction direction(World world, int x, int y, int z) {
        GlassSleeve sleeve = MechanicalPumps.sleeve(world, BlockPos.pack(x, y, z));
        return sleeve == null || sleeve.live(world) == null ? null : sleeve.direction;
    }

    @Nullable
    private Ref<EntityStore> live(World world) {
        Ref<EntityStore> ref = reference.get();
        if (ref == null || !ref.isValid()) {
            ref = world.getEntityStore().getRefFromUUID(id);
        }
        return ref != null && ref.isValid() && ref.getStore() == world.getEntityStore().getStore() ? ref : null;
    }

    void remove(World world) {
        Ref<EntityStore> ref = live(world);
        if (ref != null) {
            ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        }
    }

    @Nullable
    static GlassSleeve show(World world, long pos, Direction travel, @Nullable GlassSleeve previous) {
        if (previous != null) {
            Ref<EntityStore> ref = previous.live(world);
            if (ref != null) {
                if (previous.direction.axis() == travel.axis() && center(ref, pos)) {
                    previous.direction = travel;
                    return previous;
                }
                ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
        }
        String name = MODELS[travel.axis()];
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(name);
        if (asset == null || !name.equals(asset.getId()) || asset.getModel() == null || asset.getTexture() == null) {
            return null;
        }

        // No item, physical body or interaction target. Only the block owns the hitbox.
        Model model = Model.createUnitScaleModel(asset);
        var holder = EntityStore.REGISTRY.newHolder();
        var uuid = UUIDComponent.randomUUID();
        holder.addComponent(UUIDComponent.getComponentType(), uuid);
        holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(center(pos), Rotation3f.ZERO));
        holder.addComponent(HeadRotation.getComponentType(), new HeadRotation(Rotation3f.ZERO));
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(model));
        holder.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(1));
        holder.addComponent(BoundingBox.getComponentType(), new BoundingBox(new Box(model.getBoundingBox())));
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(world.getEntityStore().takeNextNetworkId()));
        holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
        holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        holder.addComponent(PreventPickup.getComponentType(), PreventPickup.INSTANCE);
        holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        Ref<EntityStore> ref = world.getEntityStore().getStore().addEntity(holder, AddReason.SPAWN);
        return ref == null || !ref.isValid() ? null : new GlassSleeve(ref, uuid.getUuid(), travel);
    }

    private static Vector3d center(long pos) {
        return new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
    }

    /** Repair a displaced prop without sending transform updates while it stands still. */
    private static boolean center(Ref<EntityStore> ref, long pos) {
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) {
            return false;
        }
        var p = transform.getPosition();
        if (p.x != BlockPos.x(pos) + .5 || p.y != BlockPos.y(pos) + .5 || p.z != BlockPos.z(pos) + .5) {
            transform.setPosition(center(pos));
        }
        var rotation = transform.getRotation();
        if (rotation.x != 0 || rotation.y != 0 || rotation.z != 0) {
            transform.setRotation(new Rotation3f());
        }
        return true;
    }
}
