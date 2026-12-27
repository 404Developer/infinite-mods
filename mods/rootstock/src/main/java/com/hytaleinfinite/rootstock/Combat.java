package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.Comparator;
import java.util.ArrayList;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import java.util.concurrent.ThreadLocalRandom;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.damage.*;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import org.joml.Vector3d;
import static com.hytaleinfinite.rootstock.Grafts.rank;

final class Combat extends DamageEventSystem {
    static int worn(InventoryComponent.Armor armor,String key) {
        return armor==null?0:Grafts.worn(armor.getInventory(),key);
    }
    static int luck(ItemStack held,InventoryComponent.Armor armor) {
        // Keep legacy tool sockets functional until removed, without stacking the same effect.
        return Math.max(rank(held,"Luck"),worn(armor,"Luck"));
    }
    // Explosions pass a tool specification but no held item and dispatch world block damage.
    static final class BlastShield extends com.hypixel.hytale.component.system.WorldEventSystem<EntityStore,DamageBlockEvent> {
        BlastShield() { super(DamageBlockEvent.class); }
        @Override public void handle(Store<EntityStore> store,CommandBuffer<EntityStore> commands,DamageBlockEvent event) {
            if (ItemStack.isEmpty(event.getItemInHand()) && event.getBlockType()!=null &&
                    event.getBlockType().getId().startsWith("Rootstock_Witherproof_")) event.setCancelled(true);
        }
    }

    static final class Mining extends EntityEventSystem<EntityStore,DamageBlockEvent> {
        Mining(){ super(DamageBlockEvent.class); }
        @Override public Query<EntityStore> getQuery(){ return PlayerRef.getComponentType(); }
        @Override public void handle(int index,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                     CommandBuffer<EntityStore> commands,DamageBlockEvent event) {
            if(event.isCancelled() || !Float.isFinite(event.getDamage()) || event.getDamage()<=0) return;
            int haste=worn(chunk.getComponent(index,InventoryComponent.Armor.getComponentType()),"Haste");
            int efficiency=rank(event.getItemInHand(),"Efficiency");
            var movement=chunk.getComponent(index,MovementStatesComponent.getComponentType());
            boolean affinity=movement!=null && movement.getMovementStates()!=null && movement.getMovementStates().inFluid &&
                worn(chunk.getComponent(index,InventoryComponent.Armor.getComponentType()),"Aqua_Affinity")>0;
            if(haste+efficiency>0 || affinity) event.setDamage(event.getDamage()*(1+.2f*haste+.25f*efficiency)*(affinity?5:1));
        }
    }

    static final class Fortune extends EntityEventSystem<EntityStore,BreakBlockEvent> {
        Fortune(){ super(BreakBlockEvent.class); }
        @Override public Query<EntityStore> getQuery(){ return Player.getComponentType(); }
        @Override public void handle(int index,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                     CommandBuffer<EntityStore> commands,BreakBlockEvent event) {
            if(event.isCancelled() || BlockBreaks.consulting(event) || event.getTargetBlock()==null ||
                    chunk.getComponent(index,Player.getComponentType()).getGameMode()==GameMode.Creative) return;
            var hand=event.getItemInHand();
            if(ItemStack.isEmpty(hand) || hand.isBroken()) return;
            var type=event.getBlockType();
            var world=store.getExternalData().getWorld();
            if(type==null || event.getChunkGrid()!=world.getChunkStore()) return;
            String id=type.getId();
            boolean ore=id.startsWith("Ore_") || id.contains("_Ore_") || id.endsWith("_Ore");
            var movement=chunk.getComponent(index,MovementStatesComponent.getComponentType());
            boolean crouching=movement!=null && movement.getMovementStates()!=null && movement.getMovementStates().crouching;
            var actor=chunk.getReferenceTo(index);
            int roll=0,xp=ore?Deposits.experience(id,ThreadLocalRandom.current()):0;
            if((ore || id.startsWith("Rock_") || id.equals("Rootstock_Soulstone")) &&
                    Grafts.equipment(hand).equals("Pickaxe") && BlockBreaking.effective(type,hand)) {
                if(rank(hand,"Silk_Touch")>0 && Catalog.exists(id)) {
                    roll=-1;
                    xp=0;
                } else if(ore) roll=rank(hand,"Fortune")+luck(hand,chunk.getComponent(index,InventoryComponent.Armor.getComponentType()));
            }
            ToolUse.broken(actor,world,event,hand,crouching,roll,xp);
            if(xp<=0 || event.isCancelled() || !BlockBreaking.effective(type,hand)) return;
            int award=xp;
            var p=new Vector3i(event.getTargetBlock());
            world.execute(()->{
                if(event.isCancelled() || type!=event.getBlockType() || !p.equals(event.getTargetBlock()) ||
                        Blocks.type(world,p.x,p.y,p.z)!=com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY ||
                        !actor.isValid() || actor.getStore()!=store) return;
                var ref=store.getComponent(actor,PlayerRef.getComponentType());
                if(ref!=null) EssenceUse.award(actor,InventoryComponent.getCombined(store,actor,
                    InventoryComponent.HOTBAR_STORAGE_BACKPACK),award,ref);
            });
        }
    }

    // Cucumber's -2.8 speed gives 1.2 attacks/s. Check the 95% threshold at half a
    // Minecraft tick, using server ticks so one native multi-target swing sweeps once.
    private final java.util.Map<Ref<EntityStore>,Long> lastSwing=
        java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private boolean recovered(Ref<EntityStore> actor,World world) {
        long now=world.getTick();
        Long last=lastSwing.put(actor,now);
        return last==null || ((now-last)/(double)Math.max(1,world.getTps())+.025)*1.2>=.95;
    }

    // Secondary hits still pass through normal NPC damage processing, with no recursive sweep.
    private static final class Sweep extends Damage.EntitySource {
        Sweep(Ref<EntityStore> actor){ super(actor); }
    }
    @Override public SystemGroup<EntityStore> getGroup(){ return DamageModule.get().getFilterDamageGroup(); }
    @Override public Query<EntityStore> getQuery(){ return Query.any(); }
    @Override public void handle(int index,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                 CommandBuffer<EntityStore> commands,Damage hit) {
        if(hit.isCancelled() || !(hit.getAmount()>0)) return;
        float damage=hit.getAmount();
        var cause=DamageCause.getAssetMap().getAsset(hit.getDamageCauseIndex());
        if(hit.getSource() instanceof Damage.EntitySource source && !(source instanceof Sweep) && !(source instanceof Fishing.HookImpact)) {
            var actor=source.getRef();
            if(actor!=null && actor.isValid() && actor.getStore()==store) {
                var bar=commands.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
                var held=source instanceof ReturningSpear.Impact spear?spear.weapon:
                    bar==null||bar.getActiveSlot()<0?null:bar.getInventory().getItemStack(bar.getActiveSlot());
                var gear=commands.getComponent(actor,InventoryComponent.Armor.getComponentType());
                int strength=Grafts.strengthDamage(Math.max(rank(held,"Strength"),worn(gear,"Strength")));
                boolean arrow=source instanceof Damage.ProjectileSource;
                // Bow damage belongs to the launched projectile. Swapping to a sword cannot amplify it.
                float base=arrow?damage:damage*Grafts.meleeMultiplier(held);
                damage=base+strength+3*rank(held,"Sharpness");
                var npc=chunk.getComponent(index,NPCComponent.getComponentType());
                var role=npc==null?"":String.valueOf(npc.getRoleName());
                if(role.startsWith("Skeleton") || role.startsWith("Zombie") || role.contains("Undead"))
                    damage+=2.5f*rank(held,"Smite");
                if(role.contains("Spider") || role.contains("Scarak") || role.contains("Scorpion") || role.contains("Crab"))
                    damage+=2.5f*rank(held,"Bane_Of_Arthropods");
                var targetMotion=chunk.getComponent(index,MovementStatesComponent.getComponentType());
                boolean wet=targetMotion!=null && targetMotion.getMovementStates()!=null && targetMotion.getMovementStates().inFluid;
                if(wet || role.contains("Fish") || role.contains("Jellyfish")) damage+=2.5f*rank(held,"Impaling");
                var user=commands.getComponent(actor,Player.getComponentType());
                float fall=user==null?0:(float)Math.clamp(user.getCurrentFallDistance(),0,30);
                damage+=.5f*fall*rank(held,"Density");
                damage*=1+.15f*rank(held,"Breach");
                if(arrow) damage*=1+.25f*rank(held,"Power");
                if(held!=null && held.getItemId().equals("Rootstock_Creative_Soulium_Dagger")) damage+=65;
                int burn=arrow?5*rank(held,"Flame"):4*rank(held,"Fire_Aspect");
                int knock=rank(held,arrow?"Punch":"Knockback");
                int wind=fall>1?rank(held,"Wind_Burst"):0;
                var world=store.getExternalData().getWorld();
                boolean scythe=!arrow && user!=null && !ItemStack.isEmpty(held) && !held.isBroken() &&
                    held.getItemId().startsWith("Rootstock_") && held.getItemId().endsWith("_Scythe") &&
                    recovered(actor,world);
                int sweep=rank(held,"Sweeping_Edge");
                int area=arrow?0:rank(held,"Attack_AOE");
                int radius=arrow?0:Math.max(sweep>0?1:0,area);
                int pierce=arrow?rank(held,"Piercing"):0;
                boolean bolt=arrow && rank(held,"Channeling")>0;
                if(bolt) damage+=5;
                if(cause!=null && ((npc!=null && (burn+knock+wind+radius+pierce>0 || bolt)) ||
                        scythe && (npc!=null || chunk.getComponent(index,Player.getComponentType())!=null))) {
                    var original=chunk.getReferenceTo(index);
                    var body=chunk.getComponent(index,TransformComponent.getComponentType());
                    var origin=commands.getComponent(actor,TransformComponent.getComponentType());
                    if(body!=null && origin!=null) {
                        var pos=new Vector3d(body.getPosition());
                        var direction=new Vector3d(pos).sub(origin.getPosition());
                        if(direction.lengthSquared()>.00001) direction.normalize();
                        float amount=scythe?base*.67f:area>0?5f+5f*area:damage*(pierce>0?1:Math.max(.6f,(float)sweep/(sweep+1)));
                        int r=pierce>0?8:radius;
                        var min=new Vector3d(pos).sub(r,1,r);
                        var max=new Vector3d(pos).add(r,2,r);
                        if(area>0 || scythe) {
                            min.set(pos);
                            max.set(pos);
                            var bounds=chunk.getComponent(index,BoundingBox.getComponentType());
                            var box=bounds==null?null:bounds.getBoundingBox();
                            if(box!=null) {
                                min.set(pos).add(box.min.x,box.min.y,box.min.z);
                                max.set(pos).add(box.max.x,box.max.y,box.max.z);
                            }
                            double horizontal=scythe?1+(ToolUse.range(held)-1)*.25:1.5*area;
                            double vertical=scythe?.25:.25*area;
                            min.sub(horizontal,vertical,horizontal);
                            max.add(horizontal,vertical,horizontal);
                        }
                        world.execute(()->{
                            if(hit.isCancelled() || !actor.isValid() || actor.getStore()!=store) return;
                            if(original.isValid() && original.getStore()==store) {
                                if(burn>0) {
                                    var effects=store.getComponent(original,EffectControllerComponent.getComponentType());
                                    var effect=EntityEffect.getAssetMap().getAsset("Burn");
                                    if(effects!=null && effect!=null) effects.addEffect(original,effect,burn,OverlapBehavior.OVERWRITE,store);
                                }
                                if(knock>0) push(original,new Vector3d(direction).mul(4*knock).add(0,1.5,0));
                            }
                            if(wind>0) push(actor,new Vector3d(0,6+2*wind,0));
                            if(bolt) ParticleUtil.spawnParticleEffect("Dust_Sparkles_Fine",pos,store);
                            if(scythe || radius>0 || pierce>0)
                                spread(world,actor,original,pos,direction,min,max,area,pierce,cause,amount,scythe);
                        });
                    }
                }
            }
        }
        var armor=chunk.getComponent(index,InventoryComponent.Armor.getComponentType());
        if(armor!=null) {
            String id=cause==null?"":cause.getId();
            boolean fire=id.contains("Fire") || id.contains("Burn") || id.contains("Lava");
            if(id.equals("Fall") && worn(armor,"No_Fall_Damage")>0 ||
               fire && worn(armor,"Fire_Resistance")>0 ||
               id.contains("Poison") && worn(armor,"Poison_Resistance")>0 ||
               id.contains("Wither") && worn(armor,"Wither_Resistance")>0) { hit.setCancelled(true); return; }
            int guard=worn(armor,"Protection");
            if(fire) guard+=2*worn(armor,"Fire_Protection");
            if(id.equals("Fall")) guard+=3*worn(armor,"Feather_Falling");
            if(id.contains("Explos") || id.contains("Blast")) guard+=2*worn(armor,"Blast_Protection");
            if(hit.getSource() instanceof Damage.ProjectileSource || id.contains("Projectile")) guard+=2*worn(armor,"Projectile_Protection");
            damage*=1-.04f*Math.min(20,guard);
            int thorns=worn(armor,"Thorns");
            if(thorns>0 && cause!=null && hit.getSource() instanceof Damage.EntitySource src && !(src instanceof Sweep)
                    && ThreadLocalRandom.current().nextDouble()<.15*thorns) {
                var enemy=src.getRef();
                var self=chunk.getReferenceTo(index);
                store.getExternalData().getWorld().execute(()->{
                    if(!hit.isCancelled() && self.isValid() && enemy!=null && enemy.isValid() && enemy.getStore()==store && !enemy.equals(self))
                        DamageSystems.executeDamage(enemy,store,new Damage(new Sweep(self),cause,ThreadLocalRandom.current().nextInt(1,5)));
                });
            }
            var shield=chunk.getComponent(index,Absorption.type);
            if(shield!=null) damage=shield.absorb(damage);
        }
        if(damage!=hit.getAmount()) hit.setAmount(damage);
    }
    static boolean push(Ref<EntityStore> ref,Vector3d v) {
        var velocity=ref.getStore().getComponent(ref,Velocity.getComponentType());
        if(velocity==null) return false;
        velocity.addInstruction(v,Volley.PUSH,ChangeVelocityType.Add);
        return true;
    }
    private static void spread(World world,Ref<EntityStore> actor,Ref<EntityStore> original,Vector3d pos,
                               Vector3d direction,Vector3d min,Vector3d max,int area,int pierce,DamageCause cause,float amount,boolean scythe) {
        var store=actor.getStore();
        record Target(Ref<EntityStore> ref,double distance) {}
        var targets=new ArrayList<Target>();
        for(var ref:Creatures.touching(world,min,max)) {
            if(!ref.isValid() || original.equals(ref) || actor.equals(ref)) continue;
            var player=store.getComponent(ref,Player.getComponentType());
            if(player!=null) {
                if(!scythe || !world.getWorldConfig().isPvpEnabled() || player.getGameMode()!=GameMode.Adventure ||
                        player.hasSpawnProtection()) continue;
            } else if(store.getComponent(ref,NPCComponent.getComponentType())==null) continue;
            var body=store.getComponent(ref,TransformComponent.getComponentType());
            if(body==null) continue;
            var offset=new Vector3d(body.getPosition()).sub(pos);
            double distance=offset.length();
            if(pierce>0 && (offset.dot(direction)<=0 || offset.cross(direction).lengthSquared()>1)) continue;
            targets.add(new Target(ref,distance));
        }
        targets.sort(Comparator.comparingDouble(Target::distance));
        int left=pierce>0?pierce:targets.size();
        for(var target:targets) {
            if(left==0) break;
            if(target.ref.isValid()) {
                var secondary=new Damage(new Sweep(actor),cause,amount);
                DamageSystems.executeDamage(target.ref,store,secondary);
                if(!secondary.isCancelled() && secondary.getAmount()>0 && target.ref.isValid()) {
                    if(scythe) {
                        var push=new Vector3d(direction.x,0,direction.z);
                        if(push.lengthSquared()>1e-6) push(target.ref,push.normalize(.4));
                    } else if(area>0) push(target.ref,new Vector3d(direction.x*4,1.5,direction.z*4));
                }
                left--;
            }
        }
    }
}
