package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.HashMap;
import java.util.concurrent.ThreadLocalRandom;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** One cast per angler. Only a strike during the visible dip hooks a catch. */
public final class Fishing extends SimpleInstantInteraction {
    static final BuilderCodec<Fishing> CODEC=BuilderCodec.builder(Fishing.class,Fishing::new,SimpleInstantInteraction.CODEC).build();
    private static final WorldCache<HashMap<Ref<EntityStore>,Cast>> LINES=new WorldCache<>();
    private static final String[] RIVER={"Fish_Trout_Rainbow_Item","Fish_Bluegill_Item","Fish_Catfish_Item","Fish_Frostgill_Item",
        "Fish_Pike_Item","Fish_Minnow_Item","Fish_Salmon_Item"};
    private static final String[] JUNK={"Ingredient_Stick","Ingredient_Leather_Light","Ingredient_Fibre"};
    private static final String[] TREASURE={"Rootstock_Prosperity_Shard","Rootstock_Experience_Bottle","Food_Fish_Raw_Rare"};
    // Weak keys keep a heading across casts without retaining disconnected players.
    private static final WorldCache<java.util.WeakHashMap<PlayerRef,Vector3d>> HEADINGS=new WorldCache<>();
    enum Phase { FLIGHT, GROUNDED, HOOKED, FLOATING, APPROACH, BITE, REEL }

    static final class HookImpact extends Damage.EntitySource {
        HookImpact(Ref<EntityStore> actor) { super(actor); }
    }

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }
    @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
        ctx.getState().state=InteractionState.Failed;
        var actor=ctx.getEntity();
        var buffer=ctx.getCommandBuffer();
        var rod=ctx.getHeldItem();
        short slot=ctx.getHeldItemSlot();
        if(actor==null || buffer==null || slot<0 || !rod(rod)) return;
        var player=buffer.getComponent(actor,PlayerRef.getComponentType());
        if(player==null) return;
        var look=TargetUtil.getLook(actor,buffer);
        var from=new Vector3d(look.getPosition());
        var dir=new Vector3d(look.getDirection());
        var world=buffer.getExternalData().getWorld();
        world.execute(()->use(world,actor,player,rod,slot,from,dir));
        ctx.getState().state=InteractionState.Finished;
    }
    private static boolean rod(ItemStack item) {
        return !ItemStack.isEmpty(item) && !item.isBroken() && (item.getItemId().equals("Rootstock_Fishing_Rod") ||
            Catalog.level(item.getItemId(),"Fishing_Rod")>0);
    }
    private static boolean holding(World w,Ref<EntityStore> actor,PlayerRef player,ItemStack rod,short slot) {
        if(!actor.isValid() || actor.getStore()!=w.getEntityStore().getStore() || !actor.equals(player.getReference()) ||
                actor.getStore().getComponent(actor,DeathComponent.getComponentType())!=null) return false;
        var bar=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        return bar!=null && bar.getActiveSlot()==slot && rod.equals(bar.getInventory().getItemStack(slot));
    }
    static void use(World world,Ref<EntityStore> actor,PlayerRef player,ItemStack rod,short slot,Vector3d eye,Vector3d dir) {
        if(!rod(rod) || !holding(world,actor,player,rod,slot) || !eye.isFinite() || !dir.isFinite() || dir.lengthSquared()<.001) return;
        var lines=LINES.computeIfAbsent(world,k->new HashMap<>());
        var cast=lines.get(actor);
        if(cast!=null) {
            if(cast.phase==Phase.REEL) return;
            if(cast.slot==slot && cast.rod.equals(rod)) {
                cast.reel(world,actor,eye);
                return;
            }
            lines.remove(actor);
            cast.tackle.remove();
        }
        lines.put(actor,new Cast(player,rod,slot,eye,new Vector3d(dir).normalize()));
        sound(world,eye,"SFX_Tool_T1_Swing",.4f,1.35f);
    }
    static void tick(World world) {
        var lines=LINES.get(world);
        if(lines==null || lines.isEmpty()) return;
        for(var it=lines.entrySet().iterator();it.hasNext();) {
            var entry=it.next();
            var cast=entry.getValue();
            boolean live=false;
            try {
                live=cast.advance(world,entry.getKey(),1.0/Math.max(1,world.getTps()));
            } finally {
                if(!live) {
                    it.remove();
                    cast.tackle.remove();
                }
            }
        }
    }
    static void sound(World w,Vector3d p,String event,float volume,float pitch) {
        int id=SoundEvent.getAssetMap().getIndexOrDefault(event,-1);
        if(id>=0) SoundUtil.playSoundEvent3d(id,SoundCategory.SFX,p.x,p.y,p.z,volume,pitch,w.getEntityStore().getStore());
    }
    private static void splash(World w,Vector3d p,boolean bite) {
        ParticleUtil.spawnParticleEffect(bite?"Rootstock_Strike":"Water_Can_Splash",p,w.getEntityStore().getStore());
        sound(w,p,"SFX_Water_MoveIn",bite?1:.55f,bite?1.35f:1);
    }
    private static boolean water(World w,int x,int y,int z) {
        return Fluids.isWater(Fluids.fluid(w,x,y,z)) && Blocks.isClear(Blocks.type(w,x,y,z));
    }
    static boolean openWater(World w,Vector3i pool) {
        for(int x=pool.x-2;x<=pool.x+2;x++) for(int z=pool.z-2;z<=pool.z+2;z++) {
            for(int y=pool.y-1;y<=pool.y;y++)
                if(!water(w,x,y,z) || !Fluids.isSource(Fluids.fluid(w,x,y,z))) return false;
            for(int y=pool.y+1;y<=pool.y+2;y++)
                if(!Blocks.isClear(Blocks.type(w,x,y,z)) || Fluids.fluid(w,x,y,z)!=null) return false;
        }
        return true;
    }
    static double waitSeconds(double roll,int grade,int lure,boolean rain) {
        double seconds=(5+25*roll)*Math.pow(.83,grade);
        return Math.max(1.25+.75*roll,seconds-5*lure)*(rain?.8:1);
    }
    static String catchId(double roll,boolean open,int luck,int grade) {
        var rng=ThreadLocalRandom.current();
        double treasure=open?.05+.02*luck:0;
        double junk=Math.max(.01,.10-.02*luck);
        String[] pool=roll<treasure?TREASURE:roll<treasure+junk?JUNK:RIVER;
        if(pool==RIVER && rng.nextInt(10)>=3+grade+luck) return "Food_Fish_Raw";
        var id=pool[rng.nextInt(pool.length)];
        return Catalog.exists(id)?id:"Food_Fish_Raw";
    }
    private static int floor(double n) { return (int)Math.floor(n); }

    static final class Cast {
        final FishingTackle tackle=new FishingTackle();
        final PlayerRef player;
        final ItemStack rod;
        final short slot;
        final int grade;
        final Vector3d point,speed;
        final Vector3d from=new Vector3d(),run=new Vector3d();
        Phase phase=Phase.FLIGHT;
        Vector3i pool;
        Ref<EntityStore> snag;
        final Vector3d contact=new Vector3d();
        double age,elapsed,duration,surface;
        String catchId;
        boolean delivered;

        Cast(PlayerRef player,ItemStack rod,short slot,Vector3d eye,Vector3d dir) {
            this.player=player;
            this.rod=rod;
            this.slot=slot;
            grade=Catalog.level(rod.getItemId(),"Fishing_Rod");
            point=new Vector3d(eye);
            speed=new Vector3d(dir).mul(11.5).add(0,3.35,0);
        }
        void enter(Phase next,double seconds) {
            phase=next;
            duration=seconds;
            elapsed=0;
        }
        boolean wet(World w) {
            return pool!=null && water(w,pool.x,pool.y,pool.z) && Blocks.isClear(Blocks.type(w,pool.x,pool.y+1,pool.z))
                && Fluids.fluid(w,pool.x,pool.y+1,pool.z)==null;
        }
        void drift(World w) {
            tackle.clearFish();
            point.y=surface;
            enter(Phase.FLOATING,waitSeconds(ThreadLocalRandom.current().nextDouble(),grade,Grafts.rank(rod,"Lure"),
                    GrowingConditions.raining(w,pool.x,pool.y+1,pool.z)));
        }
        private boolean creature(Ref<EntityStore> actor,Ref<EntityStore> target) {
            var store=actor.getStore();
            return target!=null && target.isValid() && target.getStore()==store && !target.equals(actor)
                && store.getComponent(target,NPCComponent.getComponentType())!=null
                && store.getComponent(target,Player.getComponentType())==null
                && store.getComponent(target,Invulnerable.getComponentType())==null
                && store.getComponent(target,DeathComponent.getComponentType())==null;
        }
        private boolean allowed(World w,Ref<EntityStore> actor,Vector3d pos) {
            return ToolUse.permitted(w,actor,player,new Vector3i(floor(pos.x),floor(pos.y),floor(pos.z)),rod,false);
        }
        private void hook(World w,Ref<EntityStore> actor,Ref<EntityStore> target) {
            // Stop at the first contact even if a protection system cancels damage.
            enter(Phase.GROUNDED,60);
            var store=actor.getStore();
            var body=store.getComponent(target,TransformComponent.getComponentType());
            if(body==null || !allowed(w,actor,body.getPosition())) return;
            contact.set(point).sub(body.getPosition()).rotateY(-body.getRotation().yaw());
            var impact=new Damage(new HookImpact(actor),DamageCause.getAssetMap().getAsset("Projectile"),2f);
            DamageSystems.executeDamage(target,store,impact);
            if(impact.isCancelled() || !(impact.getAmount()>0) || !creature(actor,target)) return;
            snag=target;
            enter(Phase.HOOKED,60);
        }
        private boolean follow(Ref<EntityStore> actor,Vector3d eye) {
            if(!creature(actor,snag)) return false;
            var body=actor.getStore().getComponent(snag,TransformComponent.getComponentType());
            if(body==null) return false;
            point.set(contact).rotateY(body.getRotation().yaw()).add(body.getPosition());
            return point.isFinite() && point.distanceSquared(eye)<=32*32;
        }
        private boolean tug(World w,Ref<EntityStore> actor,Vector3d eye) {
            if(!follow(actor,eye)) return false;
            var at=actor.getStore().getComponent(snag,TransformComponent.getComponentType()).getPosition();
            if(!allowed(w,actor,at)) return false;
            // Release, rather than pull an animal through a wall.
            var delta=new Vector3d(eye).sub(point);
            int count=Math.max(1,(int)Math.ceil(delta.length()/.12));
            var sample=new Vector3d(point);
            delta.div(count);
            for(int i=1;i<count;i++) if(WorldProp.solid(w,sample.add(delta))) return false;
            var impulse=new Vector3d(eye.x-at.x,0,eye.z-at.z);
            // Scale gently at arm's length and cap the pull for long casts.
            if(impulse.lengthSquared()>1e-6) impulse.normalize(Math.min(12.5,impulse.length()*3.2));
            impulse.y=2.3;
            return Combat.push(snag,impulse);
        }
        void fly(World w,Ref<EntityStore> actor,double dt) {
            // Sweep the parabola in short steps so a fast hook cannot pass through a bank.
            int count=Math.max(1,(int)Math.ceil(speed.length()*dt/.1));
            double step=dt/count;
            double radius=speed.length()*dt+16*dt*dt+.1;
            var near=Creatures.touching(w,new Vector3d(point).sub(radius,radius,radius),
                                          new Vector3d(point).add(radius,radius,radius));
            for(int i=0;i<count;i++) {
                speed.y-=16*step;
                var next=new Vector3d(point).fma(step,speed);
                int x=floor(next.x), y=floor(next.y), z=floor(next.z);
                if(y<0 || y>=320 || !Blocks.isClear(Blocks.type(w,x,y,z))) {
                    enter(Phase.GROUNDED,60);
                    return;
                }
                point.set(next);
                for(var target:near) {
                    if(!creature(actor,target) || !Creatures.isIn(actor.getStore(),target,
                            new Vector3d(point).sub(.1,.1,.1),new Vector3d(point).add(.1,.1,.1))) continue;
                    hook(w,actor,target);
                    return;
                }
                if(!Fluids.isWater(Fluids.fluid(w,x,y,z))) continue;
                while(y<319 && water(w,x,y+1,z)) y++;
                pool=new Vector3i(x,y,z);
                if(!wet(w) || !ToolUse.permitted(w,actor,player,pool,rod,false)) {
                    enter(Phase.GROUNDED,60);
                    return;
                }
                surface=y+(Fluids.isSource(Fluids.fluid(w,x,y,z))?.94:Math.max(.1,Fluids.level(w,x,y,z)/8.0));
                drift(w);
                splash(w,point,false);
                return;
            }
        }
        void approach(World w) {
            var rng=ThreadLocalRandom.current();
            var history=HEADINGS.computeIfAbsent(w,k->new java.util.WeakHashMap<>());
            var last=history.get(player);
            // Pick uniformly from clear bearings, including the shorter runs near
            // shore. Only fall back to the longest route in a very small pond.
            double angle=rng.nextDouble(2*Math.PI);
            var best=new Vector3d();
            int choices=0;
            for(int i=0;i<16;i++,angle+=Math.PI/8) {
                double x=Math.sin(angle),z=Math.cos(angle),length=0;
                for(int step=1;step<=20;step++) {
                    double d=step*.16;
                    int a=floor(point.x+x*d),b=floor(point.z+z*d);
                    if(!water(w,a,pool.y,b) || !Blocks.isClear(Blocks.type(w,a,pool.y+1,b))) break;
                    length=d;
                }
                if(length*length>best.lengthSquared()) best.set(x*length,0,z*length);
                if(length<.8 || last!=null && last.x*x+last.z*z>.5) continue;
                if(rng.nextInt(++choices)==0) run.set(x,0,z).mul(length*rng.nextDouble(.78,1));
            }
            if(choices==0) run.set(best);
            if(run.lengthSquared()>.001) history.put(player,new Vector3d(run).normalize());
            enter(Phase.APPROACH,rng.nextDouble(1.1,2.25));
        }
        void reel(World w,Ref<EntityStore> actor,Vector3d eye) {
            boolean pulled=phase==Phase.HOOKED && tug(w,actor,eye);
            snag=null;
            boolean hooked=phase==Phase.BITE && wet(w) && point.distanceSquared(eye)<=32*32 &&
                ToolUse.permitted(w,actor,player,pool,rod,false);
            if(hooked) {
                var store=actor.getStore();
                int luck=Grafts.rank(rod,"Luck_Of_The_Sea")+Combat.luck(rod,store.getComponent(actor,InventoryComponent.Armor.getComponentType()));
                catchId=Fishing.catchId(ThreadLocalRandom.current().nextDouble(),openWater(w,pool),luck,grade);
                point.y=surface;
                splash(w,point,false);
                EssenceUse.award(actor,InventoryComponent.getCombined(store,actor,InventoryComponent.HOTBAR_STORAGE_BACKPACK),
                    ThreadLocalRandom.current().nextInt(1,7),player);
            }
            var body=actor.getStore().getComponent(actor,Player.getComponentType());
            if((pulled || hooked || phase==Phase.GROUNDED) && body!=null && body.getGameMode()!=GameMode.Creative) {
                var bar=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType()).getInventory();
                ToolUse.wear(bar,slot,bar.getItemStack(slot),pulled?5:hooked?1:2);
            }
            tackle.clearFish();
            from.set(point);
            sound(w,point,"SFX_Water_MoveOut",.5f,1.3f);
            enter(Phase.REEL,Math.min(.85,.18+eye.distance(point)/24));
        }
        void deliver(World w) {
            if(catchId==null || delivered) return;
            delivered=true;
            DroppedItems.drop(w,point.x,point.y,point.z,new ItemStack(catchId));
        }
        boolean advance(World w,Ref<EntityStore> actor,double dt) {
            if(!actor.isValid() || actor.getStore()!=w.getEntityStore().getStore() || !actor.equals(player.getReference()) ||
                    (phase!=Phase.REEL && !holding(w,actor,player,rod,slot))) {
                deliver(w);
                return false;
            }
            var look=TargetUtil.getLook(actor,actor.getStore());
            var eye=new Vector3d(look.getPosition());
            if(!eye.isFinite() || !point.isFinite() || point.distanceSquared(eye)>32*32) {
                deliver(w);
                return false;
            }
            age+=dt;
            elapsed+=dt;
            if(pool!=null && phase!=Phase.GROUNDED && phase!=Phase.REEL && !wet(w)) return false;
            double tilt=.07*Math.sin(age*5);
            switch(phase) {
                case FLIGHT -> fly(w,actor,dt);
                case GROUNDED -> { if(elapsed>duration) return false; tilt=1.3; }
                case HOOKED -> {
                    if(elapsed>duration || !follow(actor,eye)) return false;
                    tilt=.75;
                }
                case FLOATING -> {
                    point.y=surface+.033*Math.sin(age*5);
                    if(elapsed>=duration) approach(w);
                }
                case APPROACH -> {
                    double t=Math.min(1,elapsed/duration);
                    double wiggle=.042*Math.sin(t*17)*Math.sin(t*Math.PI);
                    var p=new Vector3d(point).fma(1-t*t,run).add(run.z*wiggle,-.09+.035*Math.sin(22*t),-run.x*wiggle);
                    if(!water(w,floor(p.x),pool.y,floor(p.z))) { drift(w); break; }
                    double heading=Math.atan2(-run.x,-run.z)+.18*Math.sin(17*t);
                    if(!tackle.fish(w,p,heading,(float)Math.min(1,.2+4*t))) return false;
                    if((int)(elapsed*5)!=(int)((elapsed-dt)*5))
                        ParticleUtil.spawnParticleEffect("Rootstock_Wake",new Vector3d(p.x,surface,p.z),actor.getStore());
                    if(t>=1) {
                        enter(Phase.BITE,ThreadLocalRandom.current().nextDouble(1,1.85));
                        splash(w,point,true);
                        point.y=surface-.32;
                    }
                }
                case BITE -> {
                    tilt=.6+.22*Math.sin(age*26);
                    point.y=surface-.32+.045*Math.cos(age*27);
                    if(elapsed>.16) tackle.clearFish();
                    if(elapsed>=duration) drift(w);
                }
                case REEL -> {
                    double t=Math.min(1,elapsed/duration);
                    point.set(from).lerp(new Vector3d(eye).add(0,-.6,0),t).add(0,4*t*(1-t),0);
                    if(t>=1) { deliver(w); return false; }
                    if(catchId!=null && (catchId.startsWith("Fish_") || catchId.startsWith("Food_Fish")))
                        tackle.fish(w,new Vector3d(point).add(0,-.23,0),Math.atan2(eye.x-point.x,eye.z-point.z)+t*5,1);
                }
            }
            boolean valid=tackle.show(w,actor,eye,point,tilt);
            if(!valid) deliver(w);
            return valid;
        }
    }
}
