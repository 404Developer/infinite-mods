package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.lang.ref.WeakReference;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A stationary outer wall while the actual pipe block draws the flowing liquid. */
public final class GlassSleeve {
    private static final String[] SLEEVES = {"Kinetic_Glass_Sleeve_X", "Kinetic_Glass_Sleeve_Y", "Kinetic_Glass_Sleeve_Z"};
    // Item displays draw at half the size of a placed block. The mesh is centered on all axes.
    private static final float BLOCK_SCALE = 2f;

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
        String name = SLEEVES[travel.axis()];
        Item asset = Item.getAssetMap().getAsset(name);
        if (asset == null || !name.equals(asset.getId()) || !asset.isVariant() || asset.hasBlockType()
                || asset.getModel() == null || asset.getTexture() == null) {
            return null;
        }

        // Keep the active fluid on the block. A standalone model prop can reach the viewer
        // without being drawn, so render the fittings through the same path as belt cargo.
        var store = world.getEntityStore().getStore();
        var shown = new ItemDisplays.Shown(new ItemStack(name, 1), center(pos), 0, BLOCK_SCALE);
        Ref<EntityStore> ref = ItemDisplays.spawn(store, shown);
        if (ref == null || !ref.isValid()) {
            return null;
        }
        var uuid = store.getComponent(ref, UUIDComponent.getComponentType());
        if (uuid == null) {
            store.removeEntity(ref, RemoveReason.REMOVE);
            return null;
        }
        return new GlassSleeve(ref, uuid.getUuid(), travel);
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
