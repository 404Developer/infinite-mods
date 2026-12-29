package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3d;

/** An intangible instrument readout. Its owning block is the only saved entity. */
final class IndicatorProp {
    private IndicatorProp() {}

    static Ref<EntityStore> spawn(World world,Model model,Vector3d at,float yaw) {
        var store=world.getEntityStore().getStore();
        var entity=EntityStore.REGISTRY.newHolder();
        entity.addComponent(UUIDComponent.getComponentType(),UUIDComponent.randomUUID());
        entity.addComponent(NetworkId.getComponentType(),new NetworkId(world.getEntityStore().takeNextNetworkId()));
        entity.addComponent(TransformComponent.getComponentType(),new TransformComponent(at,new Rotation3f(0,yaw,0)));
        entity.addComponent(ModelComponent.getComponentType(),new ModelComponent(model));
        entity.addComponent(PropComponent.getComponentType(),PropComponent.get());
        entity.addComponent(Intangible.getComponentType(),Intangible.INSTANCE);
        entity.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(),NonSerialized.get());
        return store.addEntity(entity,AddReason.SPAWN);
    }
}
