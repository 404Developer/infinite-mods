package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.codec.Codec;
import java.util.HashMap;
import java.util.concurrent.ThreadLocalRandom;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.world.*;
import org.joml.Vector3i;

/** Fill once. The selected can stores the mode, so putting it away stops automatic watering. */
public final class WateringCan extends SimpleInstantInteraction {
    static final BuilderCodec<WateringCan> CODEC=BuilderCodec.builder(WateringCan.class,WateringCan::new,SimpleInstantInteraction.CODEC).build();
    static final KeyedCodec<Integer> MODE=new KeyedCodec<>("RootstockWatering",Codec.INTEGER);
    private static final int MANUAL=1, AUTO=2;

    public static int mode(ItemStack can) {
        if(ItemStack.isEmpty(can) || can.getQuantity()!=1 || !can.getItemId().startsWith(Catalog.PREFIX) ||
            !can.getItemId().endsWith("_Watering_Can")) return 0;
        Integer value=can.getFromMetadataOrNull(MODE);
        return value!=null && (value==MANUAL || value==AUTO)?value:0;
    }
    private static boolean source(World w,int x,int y,int z) {
        var fluid=Fluids.fluid(w,x,y,z);
        return Fluids.isWater(fluid) && Fluids.isSource(fluid);
    }
    public static ItemStack fill(World w,Vector3i p,ItemStack can) {
        if(p==null || p.y<0 || p.y>=320 || mode(can)!=0 || ItemStack.isEmpty(can) ||
                !can.getItemId().endsWith("_Watering_Can")) return can;
        if(!source(w,p.x,p.y,p.z) && (p.y>=319 || !source(w,p.x,p.y+1,p.z))) return can;
        return can.withMetadata(MODE,MANUAL);
    }
    public static ItemStack toggle(ItemStack can) {
        int current=mode(can);
        if(current==0 || Catalog.level(can.getItemId(),"Watering_Can")==0) return can;
        return can.withMetadata(MODE,current==MANUAL?AUTO:MANUAL);
    }
    private static Vector3i aim(World w,Ref<EntityStore> actor) {
        var view=TargetUtil.getLook(actor,actor.getStore());
        var p=view.getPosition();
        var dir=view.getDirection();
        if(!p.isFinite() || !dir.isFinite()) return null;
        return TargetUtil.getTargetBlock(w.getChunkStore(),(block,fluid)->block!=0 || fluid!=0,
            p.x,p.y,p.z,dir.x,dir.y,dir.z,8);
    }
    @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
        var buffer=ctx.getCommandBuffer();
        var actor=ctx.getEntity();
        var hand=ctx.getHeldItemContainer();
        var held=ctx.getHeldItem();
        short slot=ctx.getHeldItemSlot();
        ctx.getState().state=InteractionState.Failed;
        if(actor==null || buffer==null || hand==null || slot<0 || ItemStack.isEmpty(held) || !held.equals(hand.getItemStack(slot))) return;
        var player=buffer.getComponent(actor,PlayerRef.getComponentType());
        if(player==null) return;
        var motion=buffer.getComponent(actor,MovementStatesComponent.getComponentType());
        boolean crouch=motion!=null && motion.getMovementStates()!=null && motion.getMovementStates().crouching;
        var w=actor.getStore().getExternalData().getWorld();
        w.execute(()->{
            if(!actor.isValid() || actor.getStore()!=w.getEntityStore().getStore() || !actor.equals(player.getReference()) ||
               !held.equals(hand.getItemStack(slot)) || held.isBroken()) return;
            var point=aim(w,actor);
            if(mode(held)==0) {
                var filled=fill(w,point,held);
                if(filled==held || !ToolUse.permitted(w,actor,player,point,held,false)) {
                    if(PULSES.computeIfAbsent(w,key->new Pulses()).first(w,player.getUuid()))
                        player.sendMessage(Message.raw("Fill the can at water first."));
                    return;
                }
                if(hand.setItemStackForSlot(slot,filled,false).succeeded()) {
                    ToolUse.sparkle(w,point,"Water_Can_Splash");
                    player.sendMessage(Message.raw("Watering can filled"));
                }
            } else if(type==InteractionType.Ability1 || point==null && crouch) {
                // A sustained click in air toggles only once. Ability 1 already requires a fresh press.
                if(type!=InteractionType.Ability1 && !PULSES.computeIfAbsent(w,key->new Pulses()).first(w,player.getUuid())) return;
                var changed=toggle(held);
                if(changed!=held && hand.setItemStackForSlot(slot,changed,false).succeeded())
                    player.sendMessage(Message.raw(mode(changed)==AUTO?"Automatic watering on":"Automatic watering off"));
            } else if(mode(held)==MANUAL && point!=null) {
                spray(w,actor,player,held,point,crouch);
            }
        });
        ctx.getState().state=InteractionState.Finished;
    }
    static void tick(World w,Ref<EntityStore> actor,PlayerRef player) {
        var bar=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if(bar==null || bar.getActiveSlot()<0) return;
        var can=bar.getInventory().getItemStack(bar.getActiveSlot());
        if(mode(can)!=AUTO || can.isBroken() || Catalog.level(can.getItemId(),"Watering_Can")==0) return;
        var center=aim(w,actor);
        if(center!=null) spray(w,actor,player,can,center,false);
    }
    private static final WorldCache<Pulses> PULSES=new WorldCache<>();
    private static final class Pulses {
        final HashMap<Object,Long> until=new HashMap<>();
        final HashMap<java.util.UUID,Long> held=new HashMap<>();
        long clean;
        void trim(long tick,int tps) {
            if(tick>=clean) {
                until.values().removeIf(end->end<=tick);
                held.values().removeIf(end->end<=tick);
                clean=tick+tps;
            }
        }
        boolean first(World w,java.util.UUID identity) {
            long tick=w.getTick();
            int tps=Math.max(1,w.getTps());
            trim(tick,tps);
            Long last=held.put(identity,tick+Math.max(1,tps/2));
            return last==null || last<=tick;
        }
        boolean allow(World w,Object identity,boolean automated) {
            long tick=w.getTick();
            int tps=Math.max(1,w.getTps());
            trim(tick,tps);
            if(tick<until.getOrDefault(identity,0L)) return false;
            until.put(identity,tick+Math.max(1,tps/(automated?2:4)));
            return true;
        }
    }

    @FunctionalInterface interface Access { boolean allow(int x,int y,int z,BlockType block); }
    static boolean bed(BlockType block) {
        var base=Blocks.withoutState(block);
        return base!=null && (base.getId().equals("Soil_Dirt_Tilled") || Fields.infused(base.getId()));
    }
    static boolean plant(BlockType block) {
        var base=Blocks.withoutState(block);
        return base!=null && (base.getId().startsWith("Plant_Crop_") || base.getId().startsWith("Plant_Sapling_"));
    }

    // One roll covers the whole spray. Hydration is independent of that roll and follows the
    // can's radius vertically. Growth attempts reach three blocks above and below the aim.
    static boolean pulse(World w,Object user,boolean automated,ItemStack can,Vector3i aim,boolean single,Access access) {
        if(aim.y<0 || aim.y>=320 || !w.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()) return false;
        var center=Blocks.type(w,aim.x,aim.y,aim.z);
        if(center==null || !PULSES.computeIfAbsent(w,key->new Pulses()).allow(w,user,automated)) return false;
        int tier=Math.max(1,Catalog.level(can.getItemId(),"Watering_Can"));
        int radius=single?0:tier;
        boolean grow=ThreadLocalRandom.current().nextDouble()<.2+.05*tier;
        int ground=aim.y-(plant(center)?1:0);
        int low=single?ground:aim.y-Math.max(radius,grow?4:0);
        int high=single?ground:aim.y+Math.max(radius,grow?2:0);
        var now=w.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        var deadline=now.plusSeconds(WorldTimeResource.SECONDS_PER_DAY);
        boolean touched=false;
        for(int x=aim.x-radius;x<=aim.x+radius;x++) for(int z=aim.z-radius;z<=aim.z+radius;z++) {
            for(int y=Math.max(0,low);y<=Math.min(high,319);y++) {
                var soil=Blocks.type(w,x,y,z);
                if(soil==null) continue;
                boolean wet=(single || Math.abs(y-aim.y)<=radius) && bed(soil);
                boolean attempt=grow && (single || Math.abs(y+1-aim.y)<=3);
                if(!wet && !attempt) continue;
                var crop=y==319?null:Blocks.type(w,x,y+1,z);
                boolean planted=plant(crop);
                if(!wet && !planted) continue;
                if(planted && !access.allow(x,y+1,z,crop) || !access.allow(x,y,z,soil)) continue;
                if(wet) {
                    var data=BlockEntities.get(TilledSoilBlock.getComponentType(),w,x,y,z);
                    if(data!=null) {
                        data.setWateredUntil(deadline);
                        BlockEntities.markChanged(w,x,y,z);
                        touched=true;
                    }
                }
                if(attempt && planted) {
                    Fields.randomGrowth(w,x,y+1,z);
                    touched=true;
                }
            }
        }
        return touched;
    }
    private static void spray(World w,Ref<EntityStore> actor,PlayerRef player,ItemStack can,Vector3i pos,boolean single) {
        if(pulse(w,player.getUuid(),false,can,pos,single,
                (x,y,z,block)->ToolUse.permitted(w,actor,player,new Vector3i(x,y,z),can,false)))
            ToolUse.sparkle(w,pos,"Water_Can_Splash");
    }
}
