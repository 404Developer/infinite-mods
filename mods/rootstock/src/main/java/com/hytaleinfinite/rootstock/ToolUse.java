package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.builtin.adventure.farming.FarmingUtil;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockStateFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockFace;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.*;
import org.joml.Vector3d;
import org.joml.Vector3i;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static com.hytaleinfinite.rootstock.Catalog.*;

public final class ToolUse extends BlockInteraction {
    static final BuilderCodec<ToolUse> CODEC=BuilderCodec.builder(ToolUse.class,ToolUse::new,SimpleBlockInteraction.CODEC).build();
    @Override protected boolean interact(World w,CommandBuffer<EntityStore> buffer,InteractionContext ctx,ItemStack held,Vector3i pos) {
        var hand=ctx.getHeldItemContainer();
        short slot=ctx.getHeldItemSlot();
        var actor=ctx.getEntity();
        var player=buffer.getComponent(actor,PlayerRef.getComponentType());
        if(hand==null || player==null || slot<0 || ItemStack.isEmpty(held) || !held.equals(hand.getItemStack(slot))) return false;
        if(!w.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()) return false;
        var motion=buffer.getComponent(actor,MovementStatesComponent.getComponentType());
        boolean crouching=motion!=null && motion.getMovementStates()!=null && motion.getMovementStates().crouching;
        var center=new Vector3i(pos);
        var client=ctx.getClientState();
        var face=client==null || client.blockFace==null?BlockFace.None:client.blockFace;
        // Native gathering invokes additional events, so perform the edit outside the interaction's command buffer.
        w.execute(()->activate(w,player,hand,slot,held,center,crouching,face));
        return true;
    }

    public static void activate(World w,PlayerRef player,ItemContainer hand,short slot,ItemStack held,
                                Vector3i center,boolean crouching,BlockFace face) {
        var actor=player.getReference();
        if(!w.isInThread() || actor==null || !actor.isValid() || actor.getStore()!=w.getEntityStore().getStore() ||
                !w.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed() || slot<0 || ItemStack.isEmpty(held) ||
                !held.equals(hand.getItemStack(slot))) return;
        var body=actor.getStore().getComponent(actor,TransformComponent.getComponentType());
        if(body==null || body.getPosition().distanceSquared(center.x+.5,center.y+.5,center.z+.5)>100) return;
        use(w,actor,player,hand,slot,held,center,crouching,face);
    }
    private static void use(World w,Ref<EntityStore> actor,PlayerRef player,ItemContainer hand,
                            short slot,ItemStack held,Vector3i pos,boolean crouching,BlockFace face) {
        String id=held.getItemId();
        int x=pos.x,y=pos.y,z=pos.z;
        int tier=level(id,"Essence");
        if(tier>0 && Settings.live.essenceFarmlandConversion) {
            if(permitted(w,actor,player,pos,held,true) && Fields.convert(w,x,y,z,hand,slot,held))
                sparkle(w,pos,"Dust_Sparkles_Fine");
            return;
        }
        if(id.equals("Rootstock_Fertilized_Essence") || id.equals("Rootstock_Mystical_Fertilizer")) {
            if(permitted(w,actor,player,pos,held,false) && Fields.fertilize(w,x,y,z,held)) {
                hand.removeItemStackFromSlot(slot,1);
                sparkle(w,pos,"Dust_Sparkles_Fine");
            }
            return;
        }
        if(id.endsWith("_Watering_Can")) return;
        String kind=Grafts.kind(held);
        for(String tool:new String[]{"Scythe","Sickle"})
            if(id.endsWith("_"+tool)) kind=tool;
        int grade=level(id,kind);
        if(held.getMaxDurability()>0 && held.getDurability()<=0) return;
        int path=kind.equals("Shovel")?Grafts.rank(held,"Pathing_AOE"):0;
        if(path>0) {
            var center=Blocks.type(w,x,y,z);
            if(center!=null && (center.getId().equals("Soil_Dirt") || center.getId().equals("Soil_Grass"))
                    && Blocks.isClear(Blocks.type(w,x,y+1,z))) kind="Path";
        }
        boolean mine=kind.equals("Pickaxe") || kind.equals("Shovel") || kind.equals("Axe");
        if(mine) {
            if(Grafts.rank(held,"Mining_AOE")==0) return;
            var first=Blocks.type(w,x,y,z);
            if(!mineable(first,held) || !permitted(w,actor,player,pos,held,false)) return;
            if(!strike(w,actor,held,pos,false)) return;
            if(!crouching && Blocks.type(w,x,y,z)==BlockType.EMPTY)
                expand(w,actor,player,hand,slot,held,pos,first,face,1);
            else wear(hand,slot,held,1);
            return;
        }
        // Only scythes harvest ripe crops. Sickles use the normal primary break event.
        boolean harvest=kind.equals("Scythe");
        if(!harvest && !kind.equals("Hoe") && !kind.equals("Path")) return;
        int radius=harvest?range(held):!crouching?0:kind.equals("Path")?path:Grafts.rank(held,"Tilling_AOE");
        var origin=harvest?pos:aim(actor,held,pos,radius,BlockFace.Up);
        int work=0;
        for(int a=-radius;a<=radius;a++) for(int b=-radius;b<=radius;b++) {
            if(!held.equals(hand.getItemStack(slot))) return;
            var at=cell(origin,a,b,0);
            if(at.y<0 || at.y>=320) continue;
            var target=Blocks.type(w,at.x,at.y,at.z);
            if(target==null || target.isUnknown()) continue;
            if(harvest) {
                if(!Blocks.withoutState(target).getId().startsWith("Plant_Crop_") || target.getGathering()==null ||
                        !target.getGathering().isHarvestable() || !permitted(w,actor,player,at,held,true)) continue;
                if(harvest(w,actor,at,target)) work++;
            } else if((kind.equals("Hoe") || kind.equals("Path")) && (target.getId().equals("Soil_Dirt") ||
                       target.getId().equals("Soil_Grass")) && Blocks.isClear(Blocks.type(w,at.x,at.y+1,at.z))
                       && permitted(w,actor,player,at,held,true)) {
                if(Blocks.placeOver(w,at.x,at.y,at.z,kind.equals("Path")?"Soil_Pathway":"Soil_Dirt_Tilled",Direction.UP)) work++;
            }
            if(held.getMaxDurability()>0 && work>=held.getDurability()) { wear(hand,slot,held,work); return; }
        }
        wear(hand,slot,held,work);
    }
    private static boolean harvest(World world,Ref<EntityStore> actor,Vector3i at,BlockType ripe) {
        if(!FarmingUtil.harvest(world.getChunkStore().getStore(),actor.getStore(),actor,at)) return false;
        // Native harvest can reset the clock before the visible state changes. A second
        // click must not be able to harvest the same ripe state while it waits for a tick.
        if(Blocks.type(world,at.x,at.y,at.z)!=ripe) return true;
        var farming=Blocks.withoutState(ripe).getFarming();
        if(farming==null || farming.getStageSetAfterHarvest()==null || farming.getStages()==null) return true;
        var set=farming.getStageSetAfterHarvest();
        var stages=farming.getStages().get(set);
        if(stages!=null && stages.length>0 && stages[0] instanceof BlockStateFarmingStageData first &&
                Blocks.setState(world,at.x,at.y,at.z,first.getState())) {
            var plant=BlockEntities.get(FarmingBlock.getComponentType(),world,at.x,at.y,at.z);
            if(plant!=null) {
                plant.setCurrentStageSet(set);
                plant.setExecutions(0);
                plant.setGrowthProgress(0);
                plant.setLastTickGameTime(actor.getStore().getResource(WorldTimeResource.getResourceType()).getGameTime());
                BlockEntities.markChanged(world,at.x,at.y,at.z);
            }
        }
        return true;
    }
    static int range(ItemStack tool) {
        String id=tool.getItemId();
        int grade=level(id,id.endsWith("_Sickle")?"Sickle":"Scythe");
        if(grade>0) return grade+2;
        if(id.contains("Diamond") || id.contains("Adamantite")) return 3;
        return id.contains("Iron") || id.contains("Gold")?2:1;
    }
    private static boolean plant(BlockType type) {
        if(BlockBreaking.hardness(type)<0 || type.getBench()!=null) return false;
        var base=Blocks.withoutState(type);
        if(type.getBlockEntity()!=null && type.getFarming()==null && base.getFarming()==null) return false;
        String id=base.getId();
        return id.startsWith("Plant_") || id.endsWith("_Leaves") || id.endsWith("_Sapling") ||
                id.endsWith("_Sugar_Cane") || id.endsWith("_Sponge") || id.endsWith("_Hay_Bale") ||
                base.getFarming()!=null || plantTag(base);
    }
    // Other packs can supply plants without adopting the native Plant_ ID convention.
    private static boolean plantTag(BlockType base) {
        int tag=AssetRegistry.getTagIndex("Type"+AssetExtraInfo.Data.TAG_VALUE_SEPARATOR+"Plant");
        if(tag==AssetRegistry.TAG_NOT_FOUND) return false;
        if(base.hasTag(tag)) return true;
        var item=base.getItem();
        var data=item==null?null:item.getData();
        return data!=null && data.getExpandedTagIndexes()!=null && data.getExpandedTagIndexes().contains(tag);
    }
    private static boolean mineable(BlockType type,ItemStack held) {
        return type!=null && type.getBlockEntity()==null && type.getBench()==null && BlockBreaking.effective(type,held);
    }
    private static Vector3i aim(Ref<EntityStore> actor,ItemStack held,Vector3i pos,int radius,BlockFace face) {
        if(radius==0) return pos;
        var dir=TargetUtil.getLook(actor,actor.getStore()).getDirection();
        return ToolAim.center(held,radius,pos,face,dir.x,dir.z);
    }
    private static BlockFace surface(Ref<EntityStore> actor,Vector3i pos) {
        // Native BreakBlockEvent has no face. Infer it from the player's view of the block.
        var eye=TargetUtil.getLook(actor,actor.getStore()).getPosition();
        double dx=pos.x+.5-eye.x,dy=pos.y+.5-eye.y,dz=pos.z+.5-eye.z;
        if(Math.abs(dy)>=Math.max(Math.abs(dx),Math.abs(dz))) return BlockFace.Up;
        if(Math.abs(dx)>Math.abs(dz)) return dx>0?BlockFace.West:BlockFace.East;
        return dz>0?BlockFace.North:BlockFace.South;
    }

    private static void expand(World w,Ref<EntityStore> actor,PlayerRef player,ItemContainer hand,short slot,ItemStack held,
                               Vector3i pos,BlockType first,BlockFace face,int work) {
        boolean sickle=held.getItemId().endsWith("_Sickle");
        int radius=sickle?range(held):Grafts.rank(held,"Mining_AOE");
        if(!sickle && face==BlockFace.None) face=surface(actor,pos);
        int plane=switch(face) { case East,West -> 1; case North,South -> 2; default -> 0; };
        var origin=sickle?pos:aim(actor,held,pos,radius,face);
        float limit=BlockBreaking.hardness(first)+5;
        int vertical=sickle?radius:0;
        var rng=ThreadLocalRandom.current();
        for(int h=-vertical;h<=vertical;h++) for(int a=-radius;a<=radius;a++) for(int b=-radius;b<=radius;b++) {
            if(held.getMaxDurability()>0 && work>=held.getDurability()) { wear(hand,slot,held,work); return; }
            var at=cell(origin,a,b,plane).add(0,h,0);
            if(at.y<0 || at.y>=320 || at.equals(pos)) continue;
            var target=Blocks.type(w,at.x,at.y,at.z);
            if(target==null || target==BlockType.EMPTY || target.isUnknown()) continue;
            float hardness=BlockBreaking.hardness(target);
            if(hardness<0 || hardness>limit || !(sickle?plant(target):mineable(target,held)) ||
                    !permitted(w,actor,player,at,held,false)) continue;
            var live=hand.getItemStack(slot);
            if(!sameTool(held,live) || live.isBroken()) return;
            if(strike(w,actor,live,at,true) && (!sickle || hardness>0 || rng.nextDouble()<.33)) work++;
        }
        wear(hand,slot,held,work);
    }
    // A gathering event runs inside the ECS command buffer. Capture its drop override
    // for this strike only, then resolve it before the next cell or the shared wear debit.
    private static final ScopedValue<Hit> HIT=ScopedValue.newInstance();
    private static final class Hit {
        final Ref<EntityStore> actor;
        final Vector3i cell;
        final ItemStack item;
        Replacement replacement;

        Hit(Ref<EntityStore> actor,Vector3i cell,ItemStack item) {
            this.actor=actor; this.cell=cell; this.item=item;
        }
    }
    private record Replacement(BlockType block,int fortune,int xp) {}
    private static boolean strike(World world,Ref<EntityStore> actor,ItemStack tool,Vector3i at,boolean extra) {
        var hit=new Hit(actor,at,tool);
        boolean damaged=ScopedValue.where(HIT,hit).call(()->{
            if(!extra) return BlockBreaking.strike(world,at.x,at.y,at.z,tool,actor);
            var section=Blocks.sectionRef(world,at.x,at.y,at.z);
            if(section==null) return false;
            BlockHarvestUtils.performBlockDamage(actor,actor,new Vector3i(at),tool,tool.getItem().getTool(),
                null,false,1000f,0,false,section,actor.getStore(),world.getChunkStore().getStore());
            return Blocks.type(world,at.x,at.y,at.z)==BlockType.EMPTY;
        });
        return hit.replacement==null?damaged:finishMine(actor,world,at,tool,hit.replacement,true);
    }
    // The native primary hit can be cancelled or retargeted by another system. Start
    // the area only after the original block is gone. Scoped secondary hits never fan out.
    static void broken(Ref<EntityStore> actor,World world,BreakBlockEvent event,ItemStack hand,boolean crouching,
                       int fortune,int xp) {
        var block=event.getBlockType();
        boolean sickle=hand.getItemId().startsWith(PREFIX) && hand.getItemId().endsWith("_Sickle");
        boolean area=!HIT.isBound() && (sickle?plant(block):!crouching && Grafts.rank(hand,"Mining_AOE")>0 && mineable(block,hand));
        boolean reroll=fortune!=0 && mineable(block,hand) && (fortune>0 || exists(block.getId()));
        if(!area && !reroll) return;
        var at=new Vector3i(event.getTargetBlock());
        var replacement=reroll?new Replacement(block,fortune,xp):null;
        if(reroll && HIT.isBound()) {
            var hit=HIT.get();
            if(hit.actor.equals(actor) && hit.cell.equals(at) && hit.item.equals(hand)) {
                event.setCancelled(true);
                hit.replacement=replacement;
            }
            return;
        }
        if(reroll) event.setCancelled(true);
        world.execute(()->{
            if(event.isCancelled()!=reroll || !at.equals(event.getTargetBlock()) || block!=event.getBlockType() ||
                    !actor.isValid() || actor.getStore()!=world.getEntityStore().getStore()) return;
            var store=actor.getStore();
            var player=store.getComponent(actor,PlayerRef.getComponentType());
            var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
            var body=store.getComponent(actor,TransformComponent.getComponentType());
            if(player==null || bar==null || bar.getActiveSlot()<0 || body==null ||
                    body.getPosition().distanceSquared(at.x+.5,at.y+.5,at.z+.5)>196) return;
            short slot=bar.getActiveSlot();
            var inv=bar.getInventory();
            var live=inv.getItemStack(slot);
            if(!sameTool(hand,live) || live.isBroken()) return;
            if(reroll && !finishMine(actor,world,at,live,replacement,false)) return;
            var current=inv.getItemStack(slot);
            if(area && !ItemStack.isEmpty(current) && !current.isBroken() && Blocks.type(world,at.x,at.y,at.z)==BlockType.EMPTY)
                expand(world,actor,player,inv,slot,current,at,block,BlockFace.None,0);
        });
    }
    private static boolean finishMine(Ref<EntityStore> actor,World world,Vector3i at,ItemStack hand,
                                      Replacement replacement,boolean area) {
        var block=replacement.block;
        int fortune=replacement.fortune,xp=replacement.xp;
        if(!actor.isValid() || actor.getStore()!=world.getEntityStore().getStore()) return false;
        var store=actor.getStore();
        var ref=store.getComponent(actor,PlayerRef.getComponentType());
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var body=store.getComponent(actor,TransformComponent.getComponentType());
        if(bar==null || ref==null || body==null || !area && body.getPosition().distanceSquared(at.x+.5,at.y+.5,at.z+.5)>196) return false;
        short slot=bar.getActiveSlot();
        if(slot<0 || !sameTool(hand,bar.getInventory().getItemStack(slot)) || block!=Blocks.type(world,at.x,at.y,at.z) ||
                !permitted(world,actor,ref,at,hand,true)) return false;
        var loot=fortune<0?List.of(new ItemStack(block.getId())):BlockBreaking.drops(block,block.getId());
        if(loot.isEmpty()) return false;
        var section=Blocks.sectionRef(world,at.x,at.y,at.z);
        if(section==null || !BlockOperations.setBlock(world.getChunkStore(),section,at.x,at.y,at.z,
                BlockType.EMPTY_ID,BlockType.EMPTY,RotationTuple.NONE_INDEX,FillerBlockUtil.NO_FILLER,
                SetBlockSettings.NO_DROP_ITEMS)) return false;
        int multiplier=Deposits.multiplier(fortune,ThreadLocalRandom.current());
        for(var item:loot) if(!ItemStack.isEmpty(item))
            DroppedItems.drop(world,at.x+.5,at.y+.5,at.z+.5,item.withQuantity(item.getQuantity()*multiplier));
        if(!area) wear(bar.getInventory(),slot,hand,1);
        if(xp>0) EssenceUse.award(actor,InventoryComponent.getCombined(store,actor,
            InventoryComponent.HOTBAR_STORAGE_BACKPACK),xp,ref);
        return true;
    }
    // A native strike may already have charged fractional durability. Accept only that
    // difference and settle the total once without repairing or double-charging the tool.
    private static boolean sameTool(ItemStack before,ItemStack live) {
        return !ItemStack.isEmpty(live) && (before.equals(live) ||
            (live.getDurability()<before.getDurability() && before.withDurability(live.getDurability()).equals(live)));
    }
    static void wear(ItemContainer hand,short slot,ItemStack held,int used) {
        if(used<=0 || held.getMaxDurability()<=0) return;
        var live=hand.getItemStack(slot);
        double next=Math.max(0,held.getDurability()-used);
        if(sameTool(held,live) && live.getDurability()>next)
            hand.setItemStackForSlot(slot,live.withDurability(next),false);
    }
    private static Vector3i cell(Vector3i p,int a,int b,int plane) {
        return new Vector3i(p.x+(plane==1?0:a),p.y+(plane==0?0:b),p.z+(plane==2?0:plane==1?a:b));
    }
    static void sparkle(World w,Vector3i at,String effect) {
        ParticleUtil.spawnParticleEffect(effect,new Vector3d(at.x+.5,at.y+1.02,at.z+.5),w.getEntityStore().getStore());
    }
    static boolean permitted(World w,Ref<EntityStore> actor,PlayerRef player,Vector3i at,ItemStack held,boolean replace) {
        var block=Blocks.type(w,at.x,at.y,at.z);
        var rules=w.getGameplayConfig().getWorldConfig();
        if(block==null || block.isUnknown() || !rules.isBlockBreakingAllowed(block)) return false;
        if(MachinePermissions.registered() && MachinePermissions.check(new MachinePermissions.Contact(w,player.getUuid(),
                at.x,at.y,at.z,Direction.DOWN,MachinePermissions.Kind.USE,"Rootstock",block,held,""))==MachinePermissions.Decision.DENY) return false;
        if(!replace) return true;
        var event=new BreakBlockEvent(w.getChunkStore(),held,new Vector3i(at),block);
        BlockBreaks.consult(actor,event);
        return !event.isCancelled() && at.equals(event.getTargetBlock()) && held.equals(event.getItemInHand()) &&
            block==Blocks.type(w,at.x,at.y,at.z) && block==event.getBlockType() && event.getChunkGrid()==w.getChunkStore();
    }
}
