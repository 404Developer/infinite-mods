package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.modules.projectile.ProjectileModule;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import org.joml.Vector3d;

/** Physical glass projectiles release collectible XP on impact. No reward is tied to the thrower. */
public final class ExperienceBottle extends SimpleInstantInteraction {
    static final BuilderCodec<ExperienceBottle> CODEC=BuilderCodec.builder(ExperienceBottle.class,ExperienceBottle::new,
        SimpleInstantInteraction.CODEC).build();
    static final class Shot implements Component<EntityStore> {
        static ComponentType<EntityStore,Shot> type;
        boolean spent;
        @Override public Shot clone() { var s=new Shot(); s.spent=spent; return s; }
    }
    private record Mote(Vector3d position,int value,long expires) {}
    private static final WorldCache<ArrayList<Mote>> MOTES=new WorldCache<>();
    public static boolean launch(Ref<EntityStore> actor,CommandBuffer<EntityStore> buffer,Vector3d eye,Vector3d direction) {
        var config=ProjectileConfig.getAssetMap().getAsset("Rootstock_XP_Bottle");
        if(config==null || !eye.isFinite() || !direction.isFinite() || direction.lengthSquared()<.00001) return false;
        var projectile=ProjectileModule.get().spawnProjectile(actor,buffer,config,eye,direction.normalize());
        if(projectile==null) return false;
        buffer.addComponent(projectile,Shot.type,new Shot());
        return true;
    }
    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }
    @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
        ctx.getState().state=InteractionState.Failed;
        var actor=ctx.getEntity();
        var buffer=ctx.getCommandBuffer();
        var hand=ctx.getHeldItemContainer();
        var item=ctx.getHeldItem();
        short slot=ctx.getHeldItemSlot();
        if(actor==null || buffer==null || hand==null || slot<0 || ItemStack.isEmpty(item) ||
            !item.getItemId().equals("Rootstock_Experience_Bottle") || !item.equals(hand.getItemStack(slot))) return;
        var player=buffer.getComponent(actor,Player.getComponentType());
        if(player==null) return;
        var look=TargetUtil.getLook(actor,buffer);
        boolean pay=player.getGameMode()!=GameMode.Creative;
        if(pay && !hand.removeItemStackFromSlot(slot,1).succeeded()) return;
        if(!launch(actor,buffer,new Vector3d(look.getPosition()),new Vector3d(look.getDirection()))) {
            if(pay) hand.setItemStackForSlot(slot,item,false);
            return;
        }
        ctx.getState().state=InteractionState.Finished;
    }
    public static final class Splash extends SimpleInstantInteraction {
        static final BuilderCodec<Splash> CODEC=BuilderCodec.builder(Splash.class,Splash::new,SimpleInstantInteraction.CODEC).build();
        @Override public WaitForDataFrom getWaitForDataFrom(){ return WaitForDataFrom.Server; }
        @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
            var buffer=ctx.getCommandBuffer();
            var ref=ctx.getEntity();
            if(buffer==null || ref==null || !ref.isValid()) return;
            var shot=buffer.getComponent(ref,Shot.type);
            var body=buffer.getComponent(ref,TransformComponent.getComponentType());
            if(shot==null || shot.spent || body==null) return;
            shot.spent=true;
            var w=buffer.getExternalData().getWorld();
            var pos=new Vector3d(body.getPosition());
            var rng=ThreadLocalRandom.current();
            int amount=3+rng.nextInt(5)+rng.nextInt(5);
            MOTES.computeIfAbsent(w,k->new ArrayList<>()).add(new Mote(pos,amount,w.getTick()+300L*w.getTps()));
            ParticleUtil.spawnParticleEffect("Water_Can_Splash",pos,buffer);
        }
    }
    static void tick(World w) {
        if(w.getTick()%Math.max(1,w.getTps()/5)!=0) return;
        var motes=MOTES.get(w);
        if(motes==null || motes.isEmpty()) return;
        var store=w.getEntityStore().getStore();
        for(var it=motes.iterator();it.hasNext();) {
            var mote=it.next();
            if(w.getTick()>=mote.expires()) { it.remove(); continue; }
            PlayerRef closest=null;
            double best=64;
            var p=mote.position();
            for(var player:w.getPlayerRefs()) {
                var ref=player.getReference();
                if(ref==null || !ref.isValid() || ref.getStore()!=store || store.getComponent(ref,DeathComponent.getComponentType())!=null) continue;
                var body=store.getComponent(ref,TransformComponent.getComponentType());
                if(body==null) continue;
                var at=body.getPosition();
                double distance=p.distanceSquared(at.x,at.y+.8,at.z);
                if(distance<best) { closest=player; best=distance; }
            }
            if(closest!=null) {
                var actor=closest.getReference();
                if(best<=1.5) {
                    it.remove();
                    var bag=InventoryComponent.getCombined(store,actor,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
                    EssenceUse.award(actor,bag,mote.value(),closest);
                } else {
                    var target=new Vector3d(store.getComponent(actor,TransformComponent.getComponentType()).getPosition()).add(0,.8,0);
                    p.lerp(target,.35);
                }
            }
            if(closest!=null || w.getTick()%Math.max(1,w.getTps())==0)
                ParticleUtil.spawnParticleEffect("Dust_Sparkles_Fine",p,store);
        }
    }
}
