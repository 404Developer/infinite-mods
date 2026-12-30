package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import java.lang.ref.WeakReference;
import java.util.UUID;

/** A transient drawing. It holds neither the stock nor a reference to the hosting world. */
final class FrontProp {
    private Fronts.Piece piece;
    private WeakReference<Ref<EntityStore>> handle;
    private UUID uuid;

    Ref<EntityStore> live(World world) {
        if (uuid == null) return null;
        var ref = handle.get();
        if (ref == null || !ref.isValid()) {
            ref = world.getEntityStore().getRefFromUUID(uuid);
            if (ref == null || !ref.isValid()) return null;
            handle = new WeakReference<>(ref);
        }
        return ref;
    }

    void remove(World world) {
        var ref = live(world);
        if (ref != null) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        uuid = null;
        handle = null;
        piece = null;
    }

    boolean paint(World world, Fronts.Piece next) {
        var store = world.getEntityStore().getStore();
        var ref = live(world);
        if (ref != null && next.equals(piece)) return true;
        BlockType state = null;
        if (!next.item()) {
            var base = BlockType.getAssetMap().getAsset(Cabinet.DRAWER);
            state = base == null ? null : base.getBlockForState(next.key());
            if (state == null || state.isUnknown()) {
                remove(world);
                return false;
            }
            if (ref != null && !piece.item() && next.at().equals(piece.at()) && next.scale() == piece.scale()
                    && next.yaw() == piece.yaw() && next.pitch() == piece.pitch() && next.roll() == piece.roll()) {
                var glyph = store.getComponent(ref, BlockEntity.getComponentType());
                if (glyph != null) {
                    glyph.setBlockTypeKey(state.getId(), ref, store);
                    piece = next;
                    return true;
                }
            }
        }
        remove(world);
        if (state == null) {
            // The API adds PreventPickup and PreventItemMerging and discards all metadata.
            ref = ItemDisplays.spawn(store, new ItemDisplays.Shown(new ItemStack(next.key()), next.at(),
                next.yaw(), next.pitch(), next.scale()));
            if (next.roll() != 0 && ref != null && ref.isValid())
                store.getComponent(ref, TransformComponent.getComponentType())
                    .setRotation(new Rotation3f(next.pitch(), next.yaw(), next.roll()));
        } else {
            var holder = EntityStore.REGISTRY.newHolder();
            holder.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
            holder.addComponent(BlockEntity.getComponentType(), new BlockEntity(state.getId()));
            holder.addComponent(TransformComponent.getComponentType(),
                new TransformComponent(next.at(), new Rotation3f(next.pitch(), next.yaw(), next.roll())));
            holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
            holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
            holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
            ref = store.addEntity(holder, AddReason.SPAWN);
        }
        if (ref == null || !ref.isValid()) return false;
        handle = new WeakReference<>(ref);
        uuid = store.getComponent(ref, UUIDComponent.getComponentType()).getUuid();
        piece = next;
        if (state != null) {
            store.addComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(next.scale()));
            var model = store.getComponent(ref, BlockEntity.getComponentType());
            var physics = model.getSimplePhysicsProvider();
            if (physics != null) {
                physics.setProvideCharacterCollisions(false);
                physics.setMoveOutOfSolid(false);
                physics.setComputeYaw(false);
                physics.setComputePitch(false);
                physics.setGravity(0, model.createBoundingBoxComponent());
                physics.setResting(true);
            }
        }
        return true;
    }
}
