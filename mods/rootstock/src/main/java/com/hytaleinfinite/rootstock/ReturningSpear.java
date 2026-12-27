package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.HashMap;
import org.joml.Vector3d;

/** The player owns the saved item while the non-pickable flight is in the world. */
public final class ReturningSpear extends SimpleInstantInteraction {
    static final BuilderCodec<ReturningSpear> CODEC=BuilderCodec.builder(ReturningSpear.class,
        ReturningSpear::new,SimpleInstantInteraction.CODEC).build();
    private static final WorldCache<HashMap<Ref<EntityStore>,Flight>> FLIGHTS=new WorldCache<>();

    /** Store the exact stack alongside the player's inventory. The visual can
     * disappear on unload without losing the spear or leaving a pickup behind. */
    public static final class Pending implements Component<EntityStore> {
        static ComponentType<EntityStore,Pending> type;
        static final BuilderCodec<Pending> CODEC=BuilderCodec.builder(Pending.class,Pending::new)
            .append(new KeyedCodec<>("Spear",ItemStack.CODEC),(p,v)->p.stack=v,p->p.stack).add()
            .append(new KeyedCodec<>("HotbarSlot",Codec.INTEGER),(p,v)->p.slot=v,p->p.slot).add().build();
        ItemStack stack;
        int slot;
        @Override public Pending clone() {
            var copy=new Pending();
            copy.stack=stack;
            copy.slot=slot;
            return copy;
        }
    }

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }
    @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
        ctx.getState().state=InteractionState.Failed;
        var actor=ctx.getEntity();
        var buffer=ctx.getCommandBuffer();
        var weapon=ctx.getHeldItem();
        short slot=ctx.getHeldItemSlot();
        if(actor==null || buffer==null || slot<0 || ItemStack.isEmpty(weapon) || weapon.isBroken()) return;
        var owner=buffer.getComponent(actor,PlayerRef.getComponentType());
        int tier=Catalog.level(weapon.getItemId(),"Spear");
        if(owner==null || tier<1) return;
        var look=TargetUtil.getLook(actor,buffer);
        var eye=new Vector3d(look.getPosition());
        var dir=new Vector3d(look.getDirection()).normalize();
        var world=buffer.getExternalData().getWorld();
        if(!eye.isFinite() || !dir.isFinite()) return;
        world.execute(()->{
            if(!actor.isValid() || !actor.equals(owner.getReference()) ||
                    actor.getStore()!=world.getEntityStore().getStore()) return;
            var bar=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
            if(bar==null || bar.getActiveSlot()!=slot || !weapon.equals(bar.getInventory().getItemStack(slot))) return;
            var active=FLIGHTS.computeIfAbsent(world,k->new HashMap<>());
            var store=actor.getStore();
            var player=store.getComponent(actor,Player.getComponentType());
            if(active.containsKey(actor) || player==null || weapon.getQuantity()!=1 ||
                    store.getComponent(actor,Pending.type)!=null ||
                    store.getComponent(actor,DeathComponent.getComponentType())!=null) return;
            var model=WorldProp.spawn(world,"Spear_"+tier,eye);
            if(model==null) return;
            var pending=new Pending();
            pending.slot=slot;
            pending.stack=player.getGameMode()==GameMode.Creative || weapon.getMaxDurability()<=0
                    ?weapon:weapon.withDurability(Math.max(0,weapon.getDurability()-1));
            store.putComponent(actor,Pending.type,pending);
            if(!bar.getInventory().removeItemStackFromSlot(slot,weapon,1).succeeded()) {
                store.removeComponent(actor,Pending.type);
                model.remove();
                return;
            }
            var flight=new Flight(weapon,model,eye,dir);
            active.put(actor,flight);
            flight.pose();
        });
        ctx.getState().state=InteractionState.Finished;
    }

    private static void restore(World w,Ref<EntityStore> actor) {
        if(actor==null || !actor.isValid() || actor.getStore()!=w.getEntityStore().getStore()) return;
        var store=actor.getStore();
        var pending=store.getComponent(actor,Pending.type);
        if(pending==null || ItemStack.isEmpty(pending.stack) || store.getComponent(actor,DeathComponent.getComponentType())!=null)
            return;
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if(bar==null) return;
        var hand=bar.getInventory();
        short slot=(short)pending.slot;
        boolean returned=slot>=0 && slot<hand.getCapacity() && ItemStack.isEmpty(hand.getItemStack(slot))
            && hand.addItemStackToSlot(slot,pending.stack).succeeded();
        if(!returned) {
            var inventory=InventoryComponent.getCombined(store,actor,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            returned=inventory!=null && ContainerPort.of(inventory).insert(pending.stack,false)==1;
        }
        if(returned) store.removeComponent(actor,Pending.type);
    }

    static void tick(World w) {
        var flights=FLIGHTS.get(w);
        // Rejoin, respawn, world transfer or no free slot on arrival.
        if(w.getTick()%Math.max(1,w.getTps()/2)==0) {
            for(var player:w.getPlayerRefs()) {
                var actor=player.getReference();
                if(flights==null || !flights.containsKey(actor)) restore(w,actor);
            }
        }
        if(flights==null || flights.isEmpty()) return;
        for(var it=flights.entrySet().iterator();it.hasNext();) {
            var entry=it.next();
            var actor=entry.getKey();
            var flight=entry.getValue();
            boolean live=false;
            try {
                live=flight.advance(w,actor,1.0/Math.max(1,w.getTps()));
            } finally {
                if(!live) {
                    it.remove();
                    flight.model.remove();
                    restore(w,actor);
                }
            }
        }
    }

    static final class Impact extends Damage.ProjectileSource {
        final ItemStack weapon;
        Impact(Ref<EntityStore> actor,WorldProp model,ItemStack weapon) {
            super(actor,model.ref());
            this.weapon=weapon;
        }
    }

    private static final class Flight {
        final ItemStack weapon;
        final WorldProp model;
        final Vector3d point,velocity;
        double age,recall,travel;
        boolean returning;
        Flight(ItemStack weapon,WorldProp model,Vector3d eye,Vector3d direction) {
            this.weapon=weapon;
            this.model=model;
            point=eye;
            velocity=direction.mul(25);
        }
        boolean advance(World world,Ref<EntityStore> actor,double dt) {
            if(!actor.isValid() || !model.ref().isValid() || actor.getStore()!=world.getEntityStore().getStore()
                    || (age+=dt)>5) return false;
            var store=actor.getStore();
            if(store.getComponent(actor,DeathComponent.getComponentType())!=null) return false;
            var look=TargetUtil.getLook(actor,store);
            var grip=new Vector3d(look.getPosition()).add(0,-.28,0);
            if(!grip.isFinite() || point.distanceSquared(grip)>64*64) return false;
            if(!returning) {
                velocity.y-=7*dt;
                var step=new Vector3d(velocity).mul(dt);
                var to=new Vector3d(point).add(step);
                var near=Creatures.touching(world,new Vector3d(point).min(to).sub(.14,.14,.14),
                    new Vector3d(point).max(to).add(.14,.14,.14));
                int steps=Math.max(1,(int)Math.ceil(step.length()/.07));
                step.div(steps);
                for(int i=0;i<steps;i++) {
                    point.add(step);
                    travel+=step.length();
                    if(travel>=24 || WorldProp.solid(world,point)) {
                        Fishing.sound(world,point,"SFX_Spear_Miss",.65f,1);
                        returning=true;
                        break;
                    }
                    for(var other:near) {
                        if(!other.isValid() || actor.equals(other) || !Creatures.isIn(store,other,
                            new Vector3d(point).sub(.14,.14,.14),new Vector3d(point).add(.14,.14,.14))) continue;
                        var player=store.getComponent(other,Player.getComponentType());
                        if(player!=null && (!world.getWorldConfig().isPvpEnabled() ||
                                player.getGameMode()!=GameMode.Adventure || player.hasSpawnProtection())) continue;
                        var damage=new Damage(new Impact(actor,model,weapon),DamageCause.getAssetMap().getAsset("Projectile"),15*Grafts.meleeMultiplier(weapon));
                        DamageSystems.executeDamage(other,store,damage);
                        Fishing.sound(world,point,"SFX_Spear_Projectile_Impact",.85f,1);
                        returning=true;
                        break;
                    }
                    if(returning) break;
                }
            } else {
                // Return butt first along a slight arc. Track the current hand, not
                // the point from which the player originally launched the spear.
                var to=new Vector3d(grip).sub(point);
                double step=(19+6*Grafts.rank(weapon,"Loyalty"))*dt;
                if(to.length()<=step+.48) return false;
                recall+=dt;
                to.y+=Math.min(1.6,to.length()*.22)*Math.exp(-3*recall);
                velocity.set(to).negate().normalize();
                point.fma(-step,velocity);
            }
            return pose();
        }
        boolean pose() {
            var rotation=new Rotation3f((float)-Math.atan2(velocity.y,Math.hypot(velocity.x,velocity.z)),
                                        (float)Math.atan2(velocity.x,velocity.z),0);
            return model.move(new Vector3d(point).sub(new Vector3d(velocity).normalize(.91)),rotation,.59f);
        }
    }
}
