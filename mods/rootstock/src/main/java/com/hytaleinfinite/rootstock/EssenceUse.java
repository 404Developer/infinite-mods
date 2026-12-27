package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.concurrent.ThreadLocalRandom;
import static com.hytaleinfinite.rootstock.Catalog.*;

public final class EssenceUse extends SimpleInstantInteraction {
    static final BuilderCodec<EssenceUse> CODEC=BuilderCodec.builder(EssenceUse.class,EssenceUse::new,SimpleInstantInteraction.CODEC).build();
    static final int CAPACITY=1200;
    static final String EMPTY="Rootstock_Experience_Capsule", FULL="Rootstock_Full_Experience_Capsule";

    /** Saved with the player so a transfer cannot be lost on world change or disconnect. */
    public static final class Reserve implements Component<EntityStore> {
        static ComponentType<EntityStore,Reserve> type;
        static final BuilderCodec<Reserve> CODEC=BuilderCodec.builder(Reserve.class,Reserve::new)
            .append(new KeyedCodec<>("Points",Codec.INTEGER),(s,v)->s.points=Math.max(0,v),s->s.points).add().build();
        private int points;
        private long nextPreview;
        @Override public Reserve clone(){ var copy=new Reserve(); copy.points=points; return copy; }
    }
    private static Reserve reserve(Ref<EntityStore> actor) {
        var store=actor.getStore();
        var result=store.getComponent(actor,Reserve.type);
        if(result==null) {
            result=new Reserve();
            store.putComponent(actor,Reserve.type,result);
        }
        return result;
    }
    private static long total(long level) {
        if(level<=16) return level*(level+6);
        if(level<=31) return (5*level*level-81*level+720)/2;
        return (9*level*level-325*level+4440)/2;
    }
    public static int transfer(int points,int charge,boolean withdraw) {
        int lo=0,hi=25000;
        while(lo+1<hi) {
            int mid=(lo+hi)/2;
            if(total(mid)<=points) lo=mid; else hi=mid;
        }
        if(withdraw) return -(int)Math.min(charge,Math.min(Integer.MAX_VALUE-points,total(hi)-points));
        long floor=total(lo);
        if(floor==points && lo>0) floor=total(lo-1);
        return (int)Math.min(CAPACITY-charge,points-floor);
    }
    private static int mend(ItemContainer inventory,short slot,int points) {
        var item=inventory.getItemStack(slot);
        if(points==0 || ItemStack.isEmpty(item) || Grafts.rank(item,"Mending")==0) return points;
        double amount=Math.min(points*2.0,item.getMaxDurability()-item.getDurability());
        if(amount<=0 || !inventory.setItemStackForSlot(slot,item.withRestoredDurability(amount),false).succeeded()) return points;
        return points-(int)Math.ceil(amount*.5);
    }
    public static int capsule(ItemStack item) {
        if(ItemStack.isEmpty(item)) return 0;
        if(FULL.equals(item.getItemId())) return CAPACITY;
        return EMPTY.equals(item.getItemId())?Souls.read(item,"Experience"):0;
    }
    public static int collect(ItemContainer utility,short active,ItemContainer inventory,int points,PlayerRef player) {
        if(points<=0) return 0;
        if(utility!=null && active>=0 && active<utility.getCapacity()) {
            var stack=utility.getItemStack(active);
            if(!ItemStack.isEmpty(stack) && EMPTY.equals(stack.getItemId()) && stack.getQuantity()==1) {
                int held=Souls.read(stack,"Experience");
                if(held>=0 && held<CAPACITY) {
                    int next=held+Math.min(points,CAPACITY-held);
                    var filled=next==CAPACITY?new ItemStack(FULL):stack.withMetadata(Grafts.CHARGE,"Experience="+next);
                    if(utility.setItemStackForSlot(active,filled,false).succeeded()) points-=next-held;
                }
            }
        }
        return points-Souls.store(inventory,EMPTY,"Experience",FULL,CAPACITY,points,player);
    }
    static void award(Ref<EntityStore> player,ItemContainer inventory,int points,PlayerRef ref) {
        var off=player.getStore().getComponent(player,InventoryComponent.Utility.getComponentType());
        points=collect(off==null?null:off.getInventory(),off==null?(short)-1:off.getActiveSlot(),inventory,points,ref);
        if(points<=0) return;
        var bar=player.getStore().getComponent(player,InventoryComponent.Hotbar.getComponentType());
        if(bar!=null && bar.getActiveSlot()>=0) points=mend(bar.getInventory(),bar.getActiveSlot(),points);
        var armor=player.getStore().getComponent(player,InventoryComponent.Armor.getComponentType());
        if(armor!=null) for(short i=0;i<armor.getInventory().getCapacity() && points>0;i++)
            points=mend(armor.getInventory(),i,points);
        if(points<=0) return;
        var personal=reserve(player);
        personal.points=(int)Math.min(Integer.MAX_VALUE,(long)personal.points+points);
    }
    @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cooldown) {
        var actor=ctx.getEntity();
        var buffer=ctx.getCommandBuffer();
        var hand=ctx.getHeldItemContainer();
        var item=ctx.getHeldItem();
        short slot=ctx.getHeldItemSlot();
        ctx.getState().state=InteractionState.Failed;
        if(actor==null || buffer==null || hand==null || slot<0 || ItemStack.isEmpty(item) || !item.equals(hand.getItemStack(slot))) return;
        var ref=buffer.getComponent(actor,PlayerRef.getComponentType());
        if(ref==null) return;
        var motion=buffer.getComponent(actor,MovementStatesComponent.getComponentType());
        boolean crouch=motion!=null && motion.getMovementStates()!=null && motion.getMovementStates().crouching;
        var store=actor.getStore();
        var world=store.getExternalData().getWorld();
        world.execute(()->{
            if(!actor.isValid() || actor.getStore()!=store || !actor.equals(ref.getReference()) || !item.equals(hand.getItemStack(slot))) return;
            String id=item.getItemId();
            if(CALLS.containsKey(id)) {
                var body=store.getComponent(actor,TransformComponent.getComponentType());
                int sound=SoundEvent.getAssetMap().getIndexOrDefault(CALLS.get(id),-1);
                long now=System.currentTimeMillis();
                var listener=reserve(actor);
                if(body!=null && sound>=0 && now>=listener.nextPreview) {
                    listener.nextPreview=now+RecordPlayer.DURATION;
                    var p=body.getPosition();
                    SoundUtil.playSoundEvent3d(sound,SoundCategory.Music,p.x,p.y+1,p.z,.8f,1f,store);
                }
            } else if(id.endsWith("_Soul_Jar")) {
                var crop=Souls.byJar(id);
                var charge=item.getFromMetadataOrNull(Grafts.CHARGE);
                if(crop!=null) ref.sendMessage(Message.raw(crop.displayName(ref.getLanguage())+"   "+crop.souls()+" / "+crop.souls()));
                else if(charge!=null) {
                    for(var c:CROPS.values()) {
                        int n=Souls.read(item,c.name());
                        if(n>0) { ref.sendMessage(Message.raw(c.displayName(ref.getLanguage())+"   "+n/20.0+" / "+c.souls())); break; }
                    }
                }
            } else if(id.equals(EMPTY) || id.equals(FULL)) {
                int held=capsule(item);
                if(held<0 || held>CAPACITY) return;
                var xp=reserve(actor);
                int delta=transfer(xp.points,held,crouch);
                int n=held+delta;
                var next=new ItemStack(n==CAPACITY?FULL:EMPTY);
                if(n>0 && n<CAPACITY) next=next.withMetadata(Grafts.CHARGE,"Experience="+n);
                if(delta!=0 && hand.setItemStackForSlot(slot,next,false).succeeded()) xp.points-=delta;
                ref.sendMessage(Message.raw("Capsule   "+n+" / "+CAPACITY+"    Personal XP   "+xp.points));
            } else if(id.equals("Rootstock_Experience_Droplet")) {
                int n=crouch?item.getQuantity():1;
                var owner=store.getComponent(actor,com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
                if(owner==null || owner.getGameMode()!=com.hypixel.hytale.protocol.GameMode.Creative &&
                        !hand.removeItemStackFromSlot(slot,n).succeeded()) return;
                int value=0;
                for(int i=0;i<n;i++) value+=ThreadLocalRandom.current().nextInt(8,13);
                var bag=InventoryComponent.getCombined(store,actor,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
                award(actor,bag,value,ref);
                ref.sendMessage(Message.raw("+"+value+" XP    Personal XP   "+reserve(actor).points));
            }
        });
        ctx.getState().state=InteractionState.Finished;
    }
}
