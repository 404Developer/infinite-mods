package com.hytaleinfinite.glyph;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.interactions.SpawnBoatInteraction;
import com.hypixel.hytale.builtin.mounts.vehicle.BoatComponent;
import com.hypixel.hytale.builtin.mounts.vehicle.BoatConstants;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.*;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.*;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.interaction.MachineUse;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.*;
import java.util.EnumMap;
import org.joml.Vector3d;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.result;

/** Launch the game's vehicle from cargo without borrowing a player's active hotbar slot. */
final class RoverBoat {
    private RoverBoat() {}
    private static final String BOAT="Vehicle_Wood_Boat";

    static boolean accepts(ItemStack held) {
        return !ItemStack.isEmpty(held) && BOAT.equals(held.getItemId());
    }

    private static boolean source(World w,long p) {
        var liquid=Fluids.fluid(w,x(p),y(p),z(p));
        return liquid!=null && WorldLiquids.source(liquid) && "Water".equals(WorldLiquids.liquid(liquid));
    }

    private static String obstruction(World w,Machine machine,Vector3d at,Model model,float yaw,Direction face,ItemStack held) {
        for (var hull:SpawnBoatInteraction.getHullCollisionBoxes(model.getBoundingBox(),yaw)) {
            var min=new Vector3d(hull.min).add(at);
            var max=new Vector3d(hull.max).add(at);
            for (int i=(int)Math.floor(min.x);i<max.x;i++) for (int j=(int)Math.floor(min.y);j<max.y;j++)
                for (int k=(int)Math.floor(min.z);k<max.z;k++) {
                    long cell=pack(i,j,k);
                    var block=Blocks.type(w,i,j,k);
                    if (block==null) return "Launch area unloaded";
                    if (!machine.allows(w,cell,face,Kind.PLACE,held,BOAT)) return "Protected";
                    if (!Blocks.isClear(block) && SpawnBoatInteraction.isHardBlock(block)) return "Blocked by "+block.getId();
                    if (BlockMotion.partOfLoad(w,cell) || KineticPlacement.isInWheel(w,new Vector3i(i,j,k)))
                        return "Moving machinery in the way";
                    if (BlockMotion.occupied(w,cell)) return "Launch area occupied";
                }
        }
        var store=w.getEntityStore().getStore();
        boolean overlapping=store.forEachChunk(BoatComponent.getComponentType(),(chunk,buffer)->{
            for (int i=0;i<chunk.size();i++) {
                var transform=chunk.getComponent(i,TransformComponent.getComponentType());
                if (transform!=null && transform.getPosition().distanceSquared(at)<2.56) return true;
            }
            return false;
        });
        return overlapping?"Boat in the way":null;
    }

    static String[] launch(World w,Machine machine,long p,Direction face,ItemStack held) {
        if (MountPlugin.getInstance()==null || !w.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed() ||
            !machine.allows(w,p,face,Kind.PLACE,held,BOAT)) return result(false,"Cannot place item here");
        if (!Blocks.isClear(Blocks.type(w,x(p),y(p),z(p))) ||
            !(MachineUse.operation(held) instanceof SpawnBoatInteraction spawn)) return result(false,"Cannot launch here");
        long water=source(w,p)?p:offset(p,Direction.DOWN);
        if (!source(w,water)) return result(false,"Water required");
        // Resolve the model and the current boarding action from the native item definition.
        var def=SpawnBoatInteraction.CODEC.encode(spawn,new ExtraInfo()).asDocument();
        if (!def.containsKey("Model") || !def.containsKey("ModelInteractions")) return result(false,"Boat unavailable");
        var asset=ModelAsset.getAssetMap().getAsset(def.getString("Model").getValue());
        var bindings=def.getDocument("ModelInteractions");
        var use=bindings.get("Use");
        if (use==null) use=bindings.get("USE");
        // Embedded Use definitions have a registered root under the owning spawn operation.
        String boarding=use!=null && use.isString()?use.asString().getValue():"*"+spawn.getId()+"_ModelInteractions_Use";
        if (asset==null || RootInteraction.getAssetMap().getAsset(boarding)==null) return result(false,"Boarding unavailable");
        var front=Devices.face(w,machine.node,"front");
        float yaw=(float)Math.atan2(-front.dx,-front.dz);
        var at=new Vector3d(x(water)+.5,y(water)+1-BoatConstants.DRAFT,z(water)+.5);
        var model=Model.createUnitScaleModel(asset);
        String blocked=obstruction(w,machine,at,model,yaw,face,held);
        if (blocked!=null) return result(false,blocked);
        var bag=machine.node.inventory();
        short slot=(short)machine.node.selected;
        if (!source(w,water) || !held.equals(bag.getItemStack(slot))) return result(false,"Action changed");
        var store=w.getEntityStore().getStore();
        var holder=EntityStore.REGISTRY.newHolder();
        var turn=new Rotation3f(0,yaw,0);
        holder.addComponent(UUIDComponent.getComponentType(),UUIDComponent.randomUUID());
        holder.addComponent(NetworkId.getComponentType(),new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(),new TransformComponent(at,turn));
        holder.addComponent(HeadRotation.getComponentType(),new HeadRotation(turn));
        holder.addComponent(Velocity.getComponentType(),new Velocity());
        holder.addComponent(PersistentModel.getComponentType(),new PersistentModel(model.toReference()));
        holder.addComponent(ModelComponent.getComponentType(),new ModelComponent(model));
        holder.addComponent(BoundingBox.getComponentType(),new BoundingBox(model.getBoundingBox()));
        holder.addComponent(Interactable.getComponentType(),Interactable.INSTANCE);
        var actions=new EnumMap<InteractionType,String>(InteractionType.class);
        actions.put(InteractionType.Use,boarding);
        holder.addComponent(Interactions.getComponentType(),new Interactions(actions));
        holder.addComponent(BoatComponent.getComponentType(),new BoatComponent(BOAT));
        if (!bag.removeItemStackFromSlot(slot,held,1).succeeded()) return result(false,"Item moved");
        boolean launched=false;
        try {
            var ref=store.addEntity(holder,AddReason.SPAWN);
            launched=ref!=null && ref.isValid();
            return launched?result(true):result(false,"Boat unavailable");
        } finally {
            if (!launched) bag.setItemStackForSlot(slot,held,false);
            machine.node.changed(w);
        }
    }
}
