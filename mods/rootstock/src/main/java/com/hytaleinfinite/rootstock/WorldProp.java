package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.modules.entity.component.AudioComponent;
import com.hytaleinfinite.api.world.Blocks;
import org.joml.Vector3d;

/** Temporary, non-colliding world visuals and positional audio. Never written into a save. */
record WorldProp(Ref<EntityStore> ref) {
    static WorldProp spawn(World world,String kind,Vector3d point) {
        return create(world,kind,point,-1,null);
    }
    static WorldProp tethered(World world,String kind,Vector3d point,FishingLine.Link beam) {
        return create(world,kind,point,-1,beam);
    }
    static WorldProp play(World world,Vector3d point,int sound) {
        return sound<0?null:create(world,null,point,sound,null);
    }
    private static WorldProp create(World world,String kind,Vector3d point,int sound,FishingLine.Link beam) {
        String id="Rootstock_"+kind;
        var asset=kind==null?null:ModelAsset.getAssetMap().getAsset(id);
        if(kind!=null && (asset==null || !id.equals(asset.getId()))) return null;
        var store=world.getEntityStore().getStore();
        var holder=EntityStore.REGISTRY.newHolder();
        holder.addComponent(UUIDComponent.getComponentType(),UUIDComponent.randomUUID());
        holder.addComponent(NetworkId.getComponentType(),new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(),new TransformComponent(new Vector3d(point),new Rotation3f()));
        if(asset!=null) {
            holder.addComponent(ModelComponent.getComponentType(),new ModelComponent(Model.createUnitScaleModel(asset)));
            holder.addComponent(EntityScaleComponent.getComponentType(),new EntityScaleComponent(1));
        }
        if(beam!=null) holder.addComponent(FishingLine.Link.type,beam);
        if(sound>=0) {
            var audio=new AudioComponent();
            audio.addSound(sound);
            holder.addComponent(AudioComponent.getComponentType(),audio);
        }
        holder.addComponent(PropComponent.getComponentType(),PropComponent.get());
        holder.addComponent(Intangible.getComponentType(),Intangible.INSTANCE);
        holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(),NonSerialized.get());
        var ref=store.addEntity(holder,AddReason.SPAWN);
        return ref!=null && ref.isValid()?new WorldProp(ref):null;
    }
    static boolean solid(World w,Vector3d p) {
        int x=(int)Math.floor(p.x),y=(int)Math.floor(p.y),z=(int)Math.floor(p.z);
        if(y<0 || y>=320) return true;
        var type=Blocks.type(w,x,y,z);
        if(type==null) return true;
        if(Blocks.isClear(type)) return false;
        for(var box:Blocks.boxes(w,x,y,z))
            if(p.x-x>=box.min.x && p.x-x<=box.max.x && p.y-y>=box.min.y && p.y-y<=box.max.y &&
               p.z-z>=box.min.z && p.z-z<=box.max.z) return true;
        return false;
    }
    void remove() {
        if(ref.isValid()) ref.getStore().removeEntity(ref,RemoveReason.REMOVE);
    }
    boolean move(Vector3d point,Rotation3f angle,float size) {
        if(!ref.isValid()) return false;
        var store=ref.getStore();
        var pose=store.getComponent(ref,TransformComponent.getComponentType());
        var scale=store.getComponent(ref,EntityScaleComponent.getComponentType());
        if(pose==null || scale==null) return false;
        if(!pose.getPosition().equals(point)) pose.setPosition(new Vector3d(point));
        if(!pose.getRotation().equals(angle)) pose.setRotation(angle);
        if(Math.abs(size-scale.getScale())>.0001f) scale.setScale(size);
        return true;
    }
}
