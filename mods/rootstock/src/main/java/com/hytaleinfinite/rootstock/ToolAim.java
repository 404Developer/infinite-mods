package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.BlockFace;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import org.joml.Vector3i;

/** Horizontal and vertical offsets follow the tool across hotbar slots, not the player. */
public final class ToolAim extends SimpleInstantInteraction {
    static final BuilderCodec<ToolAim> CODEC=BuilderCodec.builder(ToolAim.class,ToolAim::new,SimpleInstantInteraction.CODEC).build();
    static final KeyedCodec<Integer> RIGHT=new KeyedCodec<>("RootstockRight",Codec.INTEGER);
    static final KeyedCodec<Integer> FORWARD=new KeyedCodec<>("RootstockForward",Codec.INTEGER);

    private static int range(ItemStack item) {
        return Math.max(Grafts.rank(item,"Mining_AOE"),Math.max(Grafts.rank(item,"Pathing_AOE"),Grafts.rank(item,"Tilling_AOE")));
    }
    private static int value(ItemStack item,KeyedCodec<Integer> key,int radius) {
        Integer v=item.getFromMetadataOrNull(key);
        return v==null?0:Math.clamp(v,-radius,radius);
    }
    static ItemStack reset(ItemStack item) {
        return item.withMetadata(RIGHT,null).withMetadata(FORWARD,null);
    }
    public static ItemStack shift(ItemStack item,boolean horizontal,boolean reverse) {
        int r=range(item);
        if(r==0) return item;
        var key=horizontal?RIGHT:FORWARD;
        int n=Math.clamp(value(item,key,r)+(reverse?-1:1),-r,r);
        return item.withMetadata(key,n==0?null:Integer.valueOf(n));
    }
    // Clamp per use as a shovel can have different pathing and mining radii.
    public static Vector3i center(ItemStack item,int radius,Vector3i point,BlockFace face,double dx,double dz) {
        int a=value(item,RIGHT,radius), b=value(item,FORWARD,radius);
        var p=new Vector3i(point);
        return switch(face) {
            case West -> p.add(0,b,a);
            case East -> p.add(0,b,-a);
            case North -> p.add(-a,b,0);
            case South -> p.add(a,b,0);
            default -> Math.abs(dx)>Math.abs(dz)
                ? (dx>0?p.add(b,0,a):p.add(-b,0,-a))
                : (dz>0?p.add(-a,0,b):p.add(a,0,-b));
        };
    }
    @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
        var actor=ctx.getEntity();
        var buffer=ctx.getCommandBuffer();
        var hand=ctx.getHeldItemContainer();
        var item=ctx.getHeldItem();
        short slot=ctx.getHeldItemSlot();
        ctx.getState().state=InteractionState.Failed;
        if(type!=InteractionType.Ability2 && type!=InteractionType.Ability3) return;
        if(actor==null || buffer==null || hand==null || slot<0 || ItemStack.isEmpty(item) ||
                !item.equals(hand.getItemStack(slot)) || range(item)==0) return;
        var player=buffer.getComponent(actor,PlayerRef.getComponentType());
        if(player==null) return;
        var motion=buffer.getComponent(actor,MovementStatesComponent.getComponentType());
        boolean reverse=motion!=null && motion.getMovementStates()!=null && motion.getMovementStates().crouching;
        var store=actor.getStore();
        store.getExternalData().getWorld().execute(()->{
            if(!actor.isValid() || actor.getStore()!=store || !actor.equals(player.getReference()) ||
                    !item.equals(hand.getItemStack(slot))) return;
            var next=shift(item,type==InteractionType.Ability2,reverse);
            hand.setItemStackForSlot(slot,next,false);
            int r=range(next);
            player.sendMessage(Message.raw("↔ "+value(next,RIGHT,r)+"   ↕ "+value(next,FORWARD,r)));
        });
        ctx.getState().state=InteractionState.Finished;
    }
}
