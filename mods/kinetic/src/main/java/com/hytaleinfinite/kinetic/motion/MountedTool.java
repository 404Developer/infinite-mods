package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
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
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Objects;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** One visual per moving tool. Action changes animate its nodes without replacing its model. */
public final class MountedTool {
    private MountedTool() {}

    @Nullable
    public static Ref<EntityStore> spawn(Store<EntityStore> store, String key, Vector3d center, Rotation3f turn) {
        var asset = ModelAsset.getAssetMap().getAsset(key);
        if (asset == null || !key.equals(asset.getId())) return null;
        var holder = EntityStore.REGISTRY.newHolder();
        holder.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(),
            new TransformComponent(new Vector3d(center), new Rotation3f(turn)));
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(Model.createUnitScaleModel(asset)));
        holder.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(GantryDisplays.HARDWARE_SCALE));
        holder.addComponent(ActiveAnimationComponent.getComponentType(), new ActiveAnimationComponent());
        holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
        holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        return store.addEntity(holder, AddReason.SPAWN);
    }

    public static boolean pose(Ref<EntityStore> ref, String action) {
        var active = ref.getStore().getComponent(ref, ActiveAnimationComponent.getComponentType());
        if (active == null) return false;
        var slot = AnimationSlot.Action;
        String clip = Blocks.DEFAULT_STATE.equals(action) ? null : action;
        if (!Objects.equals(active.getActiveAnimations()[slot.getValue()], clip)) {
            // The component gives new viewers the right clip. Existing viewers need the
            // change on their next transform update, without resending the model.
            active.setPlayingAnimation(slot, clip);
            var seen = ref.getStore().getComponent(ref, EntityTrackerSystems.Visible.getComponentType());
            if (seen != null && !seen.visibleTo.isEmpty()) {
                var update = new ActiveAnimationsUpdate(active.getActiveAnimations().clone());
                for (var viewer : seen.visibleTo.values()) viewer.queueUpdate(ref, update);
            }
        }
        return true;
    }
}
