package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.ColorLight;
import com.hypixel.hytale.protocol.FlyMode;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.DynamicLight;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Vector3d;
import static com.hytaleinfinite.rootstock.Combat.worn;

final class Wearables extends RefSystem<EntityStore> {
    private static final String HEALTH="Rootstock_Health";
    private static final VelocityConfig ASSIST=new VelocityConfig();
    private static final Map<Ref<EntityStore>,Wearables> ACTIVE=new ConcurrentHashMap<>();
    private MovementSettings settings;
    private float jump,run,sprint,crouch,swim,appliedJump,appliedRun,appliedSprint,appliedCrouch,appliedSwim;
    private int frost,depth,soul;
    private boolean onSoulstone;
    private long nextGrowth;
    private boolean granted,step,slow;
    private DynamicLight source;
    private ColorLight beam,prior;
    private long nextStep;
    private long iceCell=Long.MIN_VALUE;
    private boolean diving;
    private int absorption;

    @Override public Query<EntityStore> getQuery(){ return PlayerRef.getComponentType(); }
    @Override public void onEntityAdded(Ref<EntityStore> ref,AddReason reason,Store<EntityStore> store,CommandBuffer<EntityStore> buffer) {}
    @Override public void onEntityRemove(Ref<EntityStore> ref,RemoveReason reason,Store<EntityStore> store,CommandBuffer<EntityStore> buffer) {
        var session=ACTIVE.remove(ref);
        if(session!=null) { session.reset(); session.dim(); }
    }
    private void reset() {
        if(settings==null) return;
        if(granted && settings.fly==FlyMode.Allowed) settings.fly=FlyMode.Disabled;
        if(settings.forwardCrouchSpeedMultiplier==appliedCrouch) settings.forwardCrouchSpeedMultiplier=crouch;
        if(settings.swimJumpForce==appliedSwim) settings.swimJumpForce=swim;
        if(settings.jumpForce==appliedJump) settings.jumpForce=jump;
        if(settings.forwardRunSpeedMultiplier==appliedRun) settings.forwardRunSpeedMultiplier=run;
        if(settings.forwardSprintSpeedMultiplier==appliedSprint) settings.forwardSprintSpeedMultiplier=sprint;
        granted=false;
        settings=null;
    }
    private void move(PlayerRef player,MovementManager manager,InventoryComponent.Armor armor) {
        var next=manager==null?null:manager.getSettings();
        if(next!=settings) reset();
        if(next==null) return;
        boolean flight=worn(armor,"Flight")>0;
        boolean dirty=false;
        if(granted && next.fly!=FlyMode.Allowed) granted=false;
        if(flight && next.fly==FlyMode.Disabled) { next.fly=FlyMode.Allowed; granted=true; dirty=true; }
        else if(!flight && granted) { next.fly=FlyMode.Disabled; granted=false; dirty=true; }
        if(settings==null || next.jumpForce!=appliedJump) jump=next.jumpForce;
        if(settings==null || next.forwardRunSpeedMultiplier!=appliedRun) run=next.forwardRunSpeedMultiplier;
        if(settings==null || next.forwardSprintSpeedMultiplier!=appliedSprint) sprint=next.forwardSprintSpeedMultiplier;
        if(settings==null || next.forwardCrouchSpeedMultiplier!=appliedCrouch) crouch=next.forwardCrouchSpeedMultiplier;
        if(settings==null || next.swimJumpForce!=appliedSwim) swim=next.swimJumpForce;
        settings=next;
        appliedCrouch=crouch*(1+.5f*worn(armor,"Swift_Sneak"));
        appliedSwim=swim*(1+.22f*depth);
        if(next.forwardCrouchSpeedMultiplier!=appliedCrouch || next.swimJumpForce!=appliedSwim) {
            next.forwardCrouchSpeedMultiplier=appliedCrouch;
            next.swimJumpForce=appliedSwim;
            dirty=true;
        }
        float speed=1+.2f*worn(armor,"Speed")+(onSoulstone?.15f*soul:0);
        appliedJump=jump*(1+.14f*worn(armor,"Jump_Boost"));
        appliedSprint=sprint*speed;
        appliedRun=run*speed;
        if(next.jumpForce!=appliedJump || next.forwardRunSpeedMultiplier!=appliedRun || next.forwardSprintSpeedMultiplier!=appliedSprint) {
            next.jumpForce=appliedJump;
            next.forwardRunSpeedMultiplier=appliedRun;
            next.forwardSprintSpeedMultiplier=appliedSprint;
            dirty=true;
        }
        if(dirty) manager.update(player.getPacketHandler());
    }
    private void dim() {
        if(source!=null && source.getColorLight()==beam) source.setColorLight(prior);
        source=null;
    }
    private void light(Ref<EntityStore> ref,boolean active) {
        var store=ref.getStore();
        var light=store.getComponent(ref,DynamicLight.getComponentType());
        if(!active || source!=light) dim();
        if(!active || light!=null && light.getColorLight().radius!=0) return;
        if(light==null) {
            light=new DynamicLight();
            store.putComponent(ref,DynamicLight.getComponentType(),light);
        }
        prior=light.getColorLight();
        beam=new ColorLight();
        beam.red=11; beam.green=15; beam.blue=12; beam.radius=13;
        source=light;
        light.setColorLight(beam);
    }
    private static String immunity(String effect) {
        String id=effect.toLowerCase(Locale.ROOT);
        if(id.contains("poison")) return "Poison";
        if(id.contains("wither")) return "Wither";
        if(id.contains("burn")) return "Fire";
        if(id.contains("slow") || id.equals("freeze")) return "Slowness";
        if(id.contains("weak") || id.equals("vulnerable")) return "Weakness";
        if(id.contains("nausea") || id.contains("dizzy")) return "Nausea";
        if(id.contains("blind")) return "Blindness";
        if(id.contains("fatigue")) return "Mining_Fatigue";
        if(id.contains("hunger") || id.contains("starving")) return "Hunger";
        return null;
    }
    private void refresh(World w,Ref<EntityStore> ref,PlayerRef player,InventoryComponent.Armor gear) {
        var store=ref.getStore();
        var stats=store.getComponent(ref,EntityStatMap.getComponentType());
        if(stats!=null) {
            int hp=DefaultEntityStatTypes.getHealth();
            int extra=worn(gear,"Health_Boost")*20;
            var current=stats.getModifier(hp,HEALTH);
            if(extra==0) { if(current!=null) stats.removeModifier(hp,HEALTH); }
            else if(!(current instanceof StaticModifier value) || value.getAmount()!=extra)
                stats.putModifier(hp,HEALTH,new StaticModifier(Modifier.ModifierTarget.MAX,StaticModifier.CalculationType.ADDITIVE,extra));
            int oxygen=DefaultEntityStatTypes.getOxygen();
            if(oxygen>=0 && stats.get(oxygen)!=null) {
                float air=stats.get(oxygen).get();
                if(worn(gear,"Water_Breathing")>0)
                    stats.addStatValue(oxygen,stats.get(oxygen).getMax()-air);
                else if(lastAir>air && worn(gear,"Respiration")>0) {
                    int level=worn(gear,"Respiration");
                    stats.addStatValue(oxygen,(lastAir-air)*level/(1+level));
                }
                lastAir=stats.get(oxygen).get();
            }
        }
        absorption=worn(gear,"Absorption");
        step=worn(gear,"Step_Assist")>0;
        slow=worn(gear,"Slow_Falling")>0;
        frost=worn(gear,"Frost_Walker");
        depth=worn(gear,"Depth_Strider");
        soul=worn(gear,"Soul_Speed");
        var transform=store.getComponent(ref,TransformComponent.getComponentType());
        if(transform!=null && gear!=null) {
            var pos=transform.getPosition();
            int x=(int)Math.floor(pos.x),y=(int)Math.floor(pos.y-.01),z=(int)Math.floor(pos.z);
            var floor=soul==0?null:Blocks.type(w,x,y,z);
            onSoulstone=floor!=null && floor.getId().startsWith("Rootstock_Soulstone");
            if(Settings.live.awakenedSupremiumSetBonus && nextGrowth<=w.getTick() && Grafts.awakened(gear.getInventory())) {
                nextGrowth=w.getTick()+Math.max(1,w.getTps());
                Fields.growAround(w,x,y,z,player);
            }
        }
        move(player,store.getComponent(ref,MovementManager.getComponentType()),gear);
        light(ref,worn(gear,"Night_Vision")>0);
        var fx=store.getComponent(ref,EffectControllerComponent.getComponentType());
        if(fx!=null && gear!=null) for(int id:fx.getActiveEffectIndexes()) {
            var effect=EntityEffect.getAssetMap().getAsset(id);
            var family=effect==null?null:immunity(effect.getId());
            if(family!=null && worn(gear,family+"_Resistance")>0) fx.removeEffect(ref,id,store);
        }
    }
    private float lastAir;

    private void assist(World world,Ref<EntityStore> ref) {
        if(!step && !slow && frost+depth==0) return;
        var store=ref.getStore();
        var motion=store.getComponent(ref,MovementStatesComponent.getComponentType());
        var s=motion==null?null:motion.getMovementStates();
        if(s==null || s.flying || s.climbing || s.passenger || s.gliding || s.mantling) return;
        if(frost>0 && s.onGround) {
            var body=store.getComponent(ref,TransformComponent.getComponentType());
            var player=store.getComponent(ref,PlayerRef.getComponentType());
            if(body!=null && player!=null) {
                var p=body.getPosition();
                int x=(int)Math.floor(p.x),y=(int)Math.floor(p.y+.01),z=(int)Math.floor(p.z);
                long cell=com.hytaleinfinite.api.world.BlockPos.pack(x,y,z);
                if(iceCell!=cell || diving!=s.crouching) {
                    iceCell=cell;
                    diving=s.crouching;
                    Frost.walk(world,player.getUuid(),x,y,z,frost,diving);
                }
            }
        } else iceCell=Long.MIN_VALUE;
        if(s.crouching) return;
        var v=store.getComponent(ref,Velocity.getComponentType());
        if(v==null) return;
        if(s.inFluid) {
            var body=store.getComponent(ref,TransformComponent.getComponentType());
            if(body==null) return;
            var pos=body.getPosition();
            int ax=(int)Math.floor(pos.x),ay=(int)Math.floor(pos.y),az=(int)Math.floor(pos.z);
            if(!com.hytaleinfinite.api.world.Fluids.isWater(com.hytaleinfinite.api.world.Fluids.fluid(world,ax,ay,az))) return;
            if(depth>0 && (s.walking || s.running || s.sprinting || s.swimming)) {
                double yaw=body.getRotation().yaw(),n=.075*depth;
                v.addInstruction(new Vector3d(-n*Math.sin(yaw),0,-n*Math.cos(yaw)),ASSIST,ChangeVelocityType.Add);
            }
            if(frost>0 && !s.jumping && com.hytaleinfinite.api.world.Fluids.fluid(world,ax,ay+1,az)==null) {
                var current=new Vector3d(v.getClientVelocity());
                current.y=Math.clamp((ay+1-pos.y)*8,.25,2.5+frost);
                v.addInstruction(current,ASSIST,ChangeVelocityType.Set);
                if(world.getTick()%5==0) com.hypixel.hytale.server.core.universe.world.ParticleUtil.spawnParticleEffect(
                    "Dust_Sparkles_Fine",new Vector3d(pos.x,ay+1,pos.z),store);
            }
            return;
        }
        if(slow && !s.onGround && (s.falling || s.fallingFar)) {
            v.addInstruction(new Vector3d(0,7.5/Math.max(1,world.getTps()),0),ASSIST,ChangeVelocityType.Add);
            var user=store.getComponent(ref,Player.getComponentType());
            if(user!=null && user.getCurrentFallDistance()>1) user.setCurrentFallDistance(1);
        }
        if(!step || !s.onGround || s.jumping || world.getTick()<nextStep || !(s.walking || s.running || s.sprinting)) return;
        var body=store.getComponent(ref,TransformComponent.getComponentType());
        if(body==null) return;
        var p=body.getPosition();
        double yaw=body.getRotation().yaw();
        int x=(int)Math.floor(p.x-.72*Math.sin(yaw)),y=(int)Math.floor(p.y+.01),z=(int)Math.floor(p.z-.72*Math.cos(yaw));
        var block=Blocks.type(world,x,y,z);
        if(block==null || Blocks.isClear(block)) return;
        for(int i=1;i<=2;i++) {
            var above=Blocks.type(world,x,y+i,z);
            if(above==null || !Blocks.isClear(above)) return;
        }
        v.addInstruction(new Vector3d(0,5.2,0),ASSIST,ChangeVelocityType.Add);
        nextStep=world.getTick()+Math.max(1,world.getTps()/2);
    }
    static void tick(World world) {
        var store=world.getEntityStore().getStore();
        int steps=com.hytaleinfinite.api.tick.WorldTicks.steps(world.getTick(),world.getTps(),20);
        for(var player:world.getPlayerRefs()) {
            var ref=player.getReference();
            if(ref==null || !ref.isValid() || ref.getStore()!=store) continue;
            if(com.hytaleinfinite.api.tick.WorldTicks.steps(world.getTick()+player.getUuid().hashCode(),world.getTps(),4)>0 &&
                    store.getComponent(ref,DeathComponent.getComponentType())==null) WateringCan.tick(world,ref,player);
            var session=ACTIVE.get(ref);
            if((world.getTick()+player.getUuid().hashCode())%Math.max(1,world.getTps()/5)==0) {
                var armor=store.getComponent(ref,InventoryComponent.Armor.getComponentType());
                boolean active=false;
                if(armor!=null && store.getComponent(ref,DeathComponent.getComponentType())==null) {
                    var inv=armor.getInventory();
                    for(short i=0;i<inv.getCapacity();i++) {
                        var stack=inv.getItemStack(i);
                        if(!ItemStack.isEmpty(stack) && (stack.getFromMetadataOrNull(Grafts.SOCKETS)!=null ||
                                stack.getFromMetadataOrNull(Grafts.MAGIC)!=null || stack.getItemId().startsWith("Rootstock_Awakened_Supremium_"))) { active=true; break; }
                    }
                }
                if(active && session==null) { session=new Wearables(); ACTIVE.put(ref,session); }
                if(session!=null) session.refresh(world,ref,player,active?armor:null);
                if(!active && session!=null) { ACTIVE.remove(ref); session=null; }
            }
            int rank=session==null?0:session.absorption;
            var shield=store.getComponent(ref,Absorption.type);
            if(shield==null && rank>0) {
                shield=new Absorption();
                store.putComponent(ref,Absorption.type,shield);
            }
            if(shield!=null) shield.advance(steps,rank,store.getComponent(ref,DeathComponent.getComponentType())!=null);
            if(session!=null) session.assist(world,ref);
        }
    }
}
