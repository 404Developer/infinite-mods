package com.hytaleinfinite.glyph;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.PlaceBlockInteraction;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.*;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.result;

/** A Rover plants against the same native seed packet and soil types as a workshop planter. */
final class Planting {
    private Planting() {}

    private static boolean free(World w,long p) {
        return y(p)>0 && Blocks.type(w,x(p),y(p),z(p))==BlockType.EMPTY && BlockMotion.clear(w,p)
            && !KineticPlacement.isInWheel(w,new Vector3i(x(p),y(p),z(p)));
    }

    private static boolean base(World w,long p) {
        return y(p)>0 && Blocks.base(w,x(p),y(p),z(p))==p && !BlockMotion.partOfLoad(w,p)
            && Fluids.fluid(w,x(p),y(p),z(p))==null && !KineticPlacement.isInWheel(w,new Vector3i(x(p),y(p),z(p)));
    }

    static String[] till(World w,Machine m,long target,Direction face,String side) {
        var node=m.node;
        var rules=w.getGameplayConfig().getWorldConfig();
        boolean left=!side.equals("right") && Equipment.canHarvest(node,"left");
        var tool=Equipment.fitted(node,left?"left":"right");
        var here=Blocks.type(w,x(target),y(target),z(target));
        long bed=here==BlockType.EMPTY?offset(target,Direction.DOWN):target;
        var floor=Blocks.type(w,x(bed),y(bed),z(bed));
        String product="Soil_Dirt_Tilled";
        if (floor==null || !(floor.getId().equals("Soil_Dirt") || floor.getId().equals("Soil_Grass"))
            || !rules.isBlockPlacementAllowed() || !rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(floor)
            || !base(w,bed) || BlockModule.getBlockEntity(w,x(bed),y(bed),z(bed))!=null
            || !free(w,offset(bed,Direction.UP))) return result(false,"Choose bare dirt or grass with air above");
        if (!m.allows(w,bed,Direction.DOWN,Kind.USE,tool,product)
            || !m.allows(w,bed,face,Kind.BREAK,tool,product) || !m.allows(w,bed,face,Kind.PLACE,tool,product))
            return result(false,"Protected");
        if (floor!=Blocks.type(w,x(bed),y(bed),z(bed)) || !base(w,bed) || !free(w,offset(bed,Direction.UP))
            || !Blocks.placeOver(w,x(bed),y(bed),z(bed),product,Direction.UP)) return result(false,"Cannot till");
        Equipment.stroke(w,m,left);
        return result(true);
    }

    // Read the packet's one placement target. A packet never runs an arbitrary interaction.
    private static BlockType seed(ItemStack held) {
        var item=held.getItem();
        if (item.getInteractionVars()==null || item.getInteractions()==null ||
            !"Seed_Condition".equals(item.getInteractions().get(InteractionType.Secondary))) return null;
        String key=item.getInteractionVars().get("SeedId");
        var root=key==null?null:RootInteraction.getAssetMap().getAsset(key);
        if (root==null || root.getInteractionIds()==null || root.getInteractionIds().length!=1) return null;
        var step=Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
        if (step==null || !(step.toPacket() instanceof PlaceBlockInteraction place)
            || !place.removeItemInHand || place.blockId<=0) return null;
        return BlockType.getAssetMap().getAsset(place.blockId);
    }

    /** Growing stems, collision webs and lit pumpkins have state unsuitable for moving as building blocks.
     * Allow the native break action only on a single occupied space with no storage or machine data. */
    static boolean cuttable(World w,long p,BlockType block,BlockType base) {
        String id=base.getId();
        var actions=block.getInteractions();
        boolean contact=(Equipment.web(id) || id.startsWith("Plant_Cactus_"))
            && actions!=null && actions.size()==1 && actions.containsKey(InteractionType.Collision);
        if (!Equipment.specialCut(id) || block.isUnknown() || block.getBench()!=null
            || block.getExplosionConfig()!=null || block.getFallingBlockSettings()!=null
            || block.getSeats()!=null || block.getBeds()!=null || block.isTrigger() && !contact
            || BlockBreaking.hardness(block)<0 || !base(w,p) || Blocks.spaces(w,x(p),y(p),z(p)).length!=1) return false;
        var data=BlockModule.getBlockEntity(w,x(p),y(p),z(p));
        if (base.getFarming()==null) return data==null && base.getBlockEntity()==null && block.getBlockEntity()==null;
        var template=base.getBlockEntity();
        return Equipment.stem(id) && template!=null && template.getArchetype().count()==1
            && template.getArchetype().contains(FarmingBlock.getComponentType())
            && (data==null || w.getChunkStore().getStore().getComponent(data,FarmingBlock.getComponentType())!=null);
    }

    private static boolean plant(BlockType crop) {
        if (crop==null || crop.isUnknown() || crop.isState() || crop.getFarming()==null
            || crop.getBlockEntity()==null || crop.getBlockEntity().getArchetype().count()!=1
            || !crop.getBlockEntity().getArchetype().contains(FarmingBlock.getComponentType())) return false;
        String id=crop.getId();
        if (!(id.startsWith("Plant_Crop_") || id.startsWith("Plant_Sapling_") || id.equals("Plant_Sunflower_Stage_0"))) return false;
        var hit=BlockBoundingBoxes.getAssetMap().getAsset(crop.getHitboxTypeIndex());
        return hit!=null && !hit.protrudesUnitBox();
    }

    private static boolean supports(World w,long bed,BlockType floor,boolean sapling) {
        if (floor==null || !base(w,bed)) return false;
        int x=x(bed),y=y(bed),z=z(bed);
        if (sapling) return (floor.getId().equals("Soil_Dirt") || floor.getId().equals("Soil_Grass"))
            && BlockModule.getBlockEntity(w,x,y,z)==null;
        var soil=BlockEntities.get(TilledSoilBlock.getComponentType(),w,x,y,z);
        if (soil!=null) return !soil.isPlanted();
        int planter=AssetRegistry.getTagIndex("SubType=Planter"),tilled=AssetRegistry.getTagIndex("SubType=Tilled");
        return planter!=AssetRegistry.TAG_NOT_FOUND && tilled!=AssetRegistry.TAG_NOT_FOUND
            && floor.hasTag(planter) && floor.hasTag(tilled) && BlockModule.getBlockEntity(w,x,y,z)==null;
    }

    static String[] sow(World w,Machine m,long target,Direction face,ItemStack packet,short slot) {
        var node=m.node;
        var bag=node.inventory();
        boolean tree=packet.getItemId().startsWith("Plant_Sapling_");
        var crop=tree?BlockType.getAssetMap().getAsset(packet.getItemId()):seed(packet);
        if (!plant(crop) || !packet.isStackableWith(new ItemStack(packet.getItemId())))
            return result(false,"Unsupported seed or sapling");
        var bed=offset(target,Direction.DOWN);
        var floor=Blocks.type(w,x(bed),y(bed),z(bed));
        if (!supports(w,bed,floor,tree)) return result(false,tree?"A sapling needs soil":"Seeds need a tilled bed");
        if (!w.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
            || !m.allows(w,target,face,Kind.PLACE,packet,crop.getId())
            || !m.allows(w,bed,Direction.DOWN,Kind.USE,packet,crop.getId())) return result(false,"Protected");
        if (floor!=Blocks.type(w,x(bed),y(bed),z(bed)) || !supports(w,bed,floor,tree) || !free(w,target)
            || bag.getItemStack(slot)!=packet || !bag.removeItemStackFromSlot(slot,1).succeeded())
            return result(false,"Planting blocked");
        boolean ok=Blocks.placeOver(w,x(target),y(target),z(target),crop.getId(),Direction.UP);
        if (!ok) bag.setItemStackForSlot(slot,packet,false);
        node.changed(w);
        if (!ok) return result(false,"Could not plant here");
        node.animate(w,Equipment.canHarvest(node,"left")?1:2);
        return result(true);
    }
}
