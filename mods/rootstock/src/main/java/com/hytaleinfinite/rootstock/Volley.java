package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.projectile.ProjectileModule;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import org.joml.Vector3d;
import static com.hytaleinfinite.rootstock.Grafts.rank;

public final class Volley extends SimpleInstantInteraction {
    static final BuilderCodec<Volley> CODEC=BuilderCodec.builder(Volley.class,Volley::new,SimpleInstantInteraction.CODEC).build();
    static final VelocityConfig PUSH=new VelocityConfig();

    /** Server-authoritative release. The client supplies the charge branch only.
     * No separate fire-staff ammo or client projectile preview is required. */
    public static final class Bolt extends SimpleInstantInteraction {
        static final BuilderCodec<Bolt> CODEC=BuilderCodec.builder(Bolt.class,Bolt::new,SimpleInstantInteraction.CODEC)
            .append(new KeyedCodec<>("Charge",Codec.INTEGER),(v,n)->v.charge=n,v->v.charge).add().build();
        int charge;
        @Override public com.hypixel.hytale.protocol.WaitForDataFrom getWaitForDataFrom() {
            return com.hypixel.hytale.protocol.WaitForDataFrom.Server;
        }
        @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
            ctx.getState().state=InteractionState.Failed;
            var actor=ctx.getEntity();
            var buffer=ctx.getCommandBuffer();
            var weapon=ctx.getHeldItem();
            var hand=ctx.getHeldItemContainer();
            short slot=ctx.getHeldItemSlot();
            if(actor==null || buffer==null || hand==null || slot<0 || weapon==null || weapon.isBroken()
                    || !weapon.equals(hand.getItemStack(slot))) return;
            int tier=Catalog.level(weapon.getItemId(),"Staff");
            if(tier<=0 || charge<0 || charge>3) return;
            var player=buffer.getComponent(actor,com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
            var config=ProjectileConfig.getAssetMap().getAsset("Rootstock_Bolt_"+tier+"_"+charge);
            if(config==null || player==null) return;
            var look=com.hypixel.hytale.server.core.util.TargetUtil.getLook(actor,buffer);
            var eye=new Vector3d(look.getPosition());
            var dir=new Vector3d(look.getDirection()).normalize();
            if(!eye.isFinite() || !dir.isFinite()) return;
            if(ProjectileModule.get().spawnProjectile(actor,buffer,config,eye,dir)==null) return;
            if(player.getGameMode()!=com.hypixel.hytale.protocol.GameMode.Creative) ToolUse.wear(hand,slot,weapon,1);
            ctx.getState().state=InteractionState.Finished;
        }
    }

    public static final class Rank extends SimpleInstantInteraction {
        static final BuilderCodec<Rank> CODEC=BuilderCodec.builder(Rank.class,Rank::new,SimpleInstantInteraction.CODEC)
            .append(new KeyedCodec<>("Family",Codec.STRING),(v,s)->v.family=s,v->v.family).add()
            .append(new KeyedCodec<>("Level",Codec.INTEGER),(v,n)->v.level=n,v->v.level).add().build();
        String family="";
        int level=1;
        @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
            ctx.getState().state=rank(ctx.getHeldItem(),family)>=level?InteractionState.Finished:InteractionState.Failed;
        }
    }
    @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
        var ref=ctx.getEntity();
        var buffer=ctx.getCommandBuffer();
        var weapon=ctx.getHeldItem();
        if(ref==null || buffer==null) return;
        var aim=buffer.getComponent(ref,HeadRotation.getComponentType());
        var transform=buffer.getComponent(ref,TransformComponent.getComponentType());
        if(aim==null || transform==null) return;
        if(rank(weapon,"Multishot")>0) {
            var config=ProjectileConfig.getAssetMap().getAsset("Projectile_Config_Arrow_Crossbow");
            if(config!=null) for(int side:new int[]{-1,1}) {
                var start=new Vector3d(transform.getPosition()).add(0,1.5,0);
                var dir=new Vector3d(aim.getDirection()).rotateY(side*Math.PI/18);
                ProjectileModule.get().spawnProjectile(ref,buffer,config,start,dir);
            }
        }
        var states=buffer.getComponent(ref,MovementStatesComponent.getComponentType());
        int tide=states!=null && states.getMovementStates()!=null && states.getMovementStates().inFluid?rank(weapon,"Riptide"):0;
        int lunge=rank(weapon,"Lunge");
        if(tide+lunge>0) {
            var velocity=buffer.getComponent(ref,Velocity.getComponentType());
            if(velocity!=null) velocity.addInstruction(new Vector3d(aim.getDirection()).mul(3+3*tide+1.5*lunge),PUSH,ChangeVelocityType.Add);
        }
    }
}
