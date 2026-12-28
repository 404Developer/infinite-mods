package com.hytaleinfinite.glyph;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.WorldSupport;
import com.hypixel.hytale.server.npc.storage.AlarmStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.fluid.*;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.interaction.MachineUse.Cost;
import com.hytaleinfinite.api.world.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.joml.Vector3d;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.result;

/** Use the animal's own persistent regrowth timer so a player and two machines
 * cannot all harvest the same animal. Only adult tamed roles are eligible. */
final class RoverLivestock {
    private static final String READY="Harvest_Ready";
    private static final String SHEARS="Tool_Shears_Basic";
    private static final Map<String,String> CLIP=Map.of(
        "Tamed_Sheep","Drop_Sheep_Harvest",
        "Tamed_Chicken","Drop_Chicken_Harvest",
        "Tamed_Chicken_Desert","Drop_Chicken_Harvest",
        "Tamed_Skrill","Drop_Skrill_Harvest");
    private record Animal(Ref<EntityStore> ref,String role,String drops,String milk) {}

    private static boolean friendly(World w,String owner,Ref<EntityStore> ref) {
        if (owner.isBlank()) return true;
        var store=ref.getStore();
        var group=store.getComponent(ref,WorldSupport.getComponentType());
        if (group==null) return false;
        var attitude=group.getDefaultPlayerAttitude();
        for (var visitor:w.getPlayerRefs()) {
            if (!visitor.getUuid().toString().equals(owner)) continue;
            var player=visitor.getReference();
            if (player==null || !player.isValid() || player.getStore()!=store) return false;
            attitude=group.getAttitude(ref,player,store);
            break;
        }
        return attitude!=null && switch (attitude) {
            case FRIENDLY,REVERED,IGNORE -> true;
            default -> false;
        };
    }

    private static Animal locate(World w,long p,boolean clip) {
        var store=w.getEntityStore().getStore();
        var lo=new Vector3d(x(p)+.04,y(p)+.04,z(p)+.04);
        var hi=new Vector3d(x(p)+.96,y(p)+.96,z(p)+.96);
        Animal found=null;
        for (var ref:Creatures.touching(w,lo,hi)) {
            if (store.getComponent(ref,Player.getComponentType())!=null) return null;
            var npc=store.getComponent(ref,NPCComponent.getComponentType());
            if (npc==null || npc.isReserved() || npc.isDespawning() || npc.getRole()==null ||
                npc.getRole().isRoleChangeRequested() || npc.getRoleName()==null ||
                store.getComponent(ref,DeathComponent.getComponentType())!=null ||
                store.getComponent(ref,Invulnerable.getComponentType())!=null) continue;
            if (MountPlugin.getInstance()!=null && (store.getComponent(ref,MountedComponent.getComponentType())!=null ||
                store.getComponent(ref,MountedByComponent.getComponentType())!=null)) continue;
            String role=npc.getRoleName();
            String milk=switch(role) {
                case "Tamed_Cow" -> "Milk";
                case "Tamed_Mosshorn","Tamed_Mosshorn_Plain" -> "MosshornMilk";
                default -> "";
            };
            if (clip ? !CLIP.containsKey(role) : milk.isEmpty()) continue;
            if (found!=null) return null;
            String drops=clip?CLIP.get(role):milk.equals("Milk")?"Drop_Cow_Harvest":"Drop_Mosshorn_Poop";
            found=new Animal(ref,role,drops,milk);
        }
        return found;
    }

    static String[] use(World w,Machine m,long p,Direction toward,ItemStack held) {
        if (ItemStack.isEmpty(held)) return null;
        boolean clip=held.getItemId().equals(SHEARS);
        if (!clip && !LiquidMeasure.empty(held)) return null;
        Animal animal=locate(w,p,clip);
        if (animal==null) return null;
        var vessel=clip?null:LiquidMeasure.fill(held,animal.milk);
        if (!clip && vessel==null) return null;
        if (!m.allows(w,p,toward,Kind.USE,held,animal.drops)) return result(false,"Protected");
        var rover=m.node;
        var ref=animal.ref;
        if (!animal.equals(locate(w,p,clip)) || !held.equals(rover.inventory().getItemStack((short)rover.selected)))
            return result(false,"Action changed");
        if (!friendly(w,rover.operator,ref)) return result(false,"Animal not friendly");
        var store=ref.getStore();
        var alarms=store.getComponent(ref,AlarmStore.getComponentType());
        var ready=alarms==null?null:alarms.get(READY);
        if (ready==null || ready.isSet()) return result(false,"Animal not ready");
        if (ItemDropList.getAssetMap().getAsset(animal.drops)==null) return result(false,"No harvest");
        var payment=!clip?Cost.CONSUME:held.getMaxDurability()>0?Cost.WEAR:Cost.KEEP;
        var trial=RoverUse.plan(rover,payment,1,clip?null:vessel.result());
        if (trial==null) return result(false,clip?"Cannot use shears":"No space for container");
        boolean any=!clip;
        for (var item:ItemModule.get().getRandomItemDrops(animal.drops)) {
            if (ItemStack.isEmpty(item)) continue;
            if (RoverDrops.insert(trial,(short)rover.selected,item,false)!=item.getQuantity())
                return result(false,"No space for items");
            any=true;
        }
        if (!any) return result(false,"No harvest");
        var now=store.getResource(WorldTimeResource.getResourceType()).getGameTime();
        ready.set(ref,now.plusSeconds(ThreadLocalRandom.current().nextLong(11*3600,14*3600+1)),store);
        RoverUse.commit(w,rover,trial);
        if (animal.role.equals("Tamed_Sheep") && ref.isValid()) removeFleece(ref);
        return result(true);
    }

    private static void removeFleece(Ref<EntityStore> ref) {
        var store=ref.getStore();
        var current=store.getComponent(ref,ModelComponent.getComponentType());
        if (current==null) return;
        var before=current.getModel();
        var asset=ModelAsset.getAssetMap().getAsset(before.getModelAssetId());
        if (asset==null || before.getRandomAttachmentIds()==null) return;
        var keep=new HashMap<>(before.getRandomAttachmentIds());
        if (keep.remove("Fleece")==null) return;
        var after=Model.createScaledModel(asset,before.getScale(),keep);
        store.putComponent(ref,ModelComponent.getComponentType(),new ModelComponent(after));
        var record=store.getComponent(ref,PersistentModel.getComponentType());
        if (record!=null) record.setModelReference(after.toReference());
    }
}
