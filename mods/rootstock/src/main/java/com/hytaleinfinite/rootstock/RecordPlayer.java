package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.*;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.*;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import java.util.HashMap;
import java.util.List;
import org.joml.Vector3d;
import java.util.function.Predicate;
import org.joml.Vector3i;

/** The sound and model belong to the playing state. A stopped record remains in its slot. */
public final class RecordPlayer implements Component<ChunkStore>, ItemPorts {
    static final String BLOCK="Rootstock_Record_Player";
    static final long DURATION=22_000;
    private static final List<String> ALBUM=List.copyOf(Catalog.CALLS.keySet());
    static ComponentType<ChunkStore,RecordPlayer> type;
    static final BuilderCodec<RecordPlayer> CODEC=BuilderCodec.builder(RecordPlayer.class,RecordPlayer::new)
        .append(new KeyedCodec<>("Slot",SimpleItemContainer.CODEC),(s,v)->s.slot=v,s->s.slot).add()
        .append(new KeyedCodec<>("End",Codec.LONG),(s,v)->s.end=v,s->s.end).add().build();
    private SimpleItemContainer slot=new SimpleItemContainer((short)1);
    private long end;
    private int index() {
        var item=slot.getItemStack((short)0);
        return ItemStack.isEmpty(item)?0:1+ALBUM.indexOf(item.getItemId());
    }
    private boolean playing(long now) { return end>now && end<=now+DURATION && index()!=0; }
    static SignalOutputs.Output sample(World w,int x,int y,int z) {
        var unit=BlockEntities.get(type,w,x,y,z);
        int i=unit==null?0:unit.index();
        return new SignalOutputs.Output(i!=0 && unit.playing(System.currentTimeMillis())?15:0,null,0,null,
            i==0?0:1+(i-1)%15);
    }
    @Override public ItemPort port(Direction side) {
        return new ItemPort() {
            public int insert(ItemStack s,boolean simulate) {
                if(ItemStack.isEmpty(s) || !Catalog.CALLS.containsKey(s.getItemId()) || !ItemStack.isEmpty(slot.getItemStack((short)0)))
                    return 0;
                if(!simulate) {
                    if(!slot.setItemStackForSlot((short)0,s.withQuantity(1),false).succeeded()) return 0;
                    end=System.currentTimeMillis()+DURATION;
                }
                return 1;
            }
            public ItemStack extract(int n,Predicate<ItemStack> filter,boolean simulate) {
                if(playing(System.currentTimeMillis())) return null;
                var item=ContainerPort.of(slot).extract(n,filter,simulate);
                if(!simulate && !ItemStack.isEmpty(item)) end=0;
                return item;
            }
        };
    }
    List<ItemStack> drops() { return Containers.stacks(slot); }
    @Override public RecordPlayer clone() {
        var copy=new RecordPlayer();
        copy.slot=Grafts.copy(slot);
        copy.end=end;
        return copy;
    }
    private void sync(World w,int x,int y,int z,long now) {
        boolean play=playing(now);
        if(!play && end!=0) {
            end=0;
            BlockEntities.markChanged(w,x,y,z);
        }
        Blocks.setState(w,x,y,z,play?"Playing"+index():Blocks.DEFAULT_STATE);
    }
    // An emitter has a lifetime independent of the block model. A state change
    // alone need not start a fresh ambient channel on clients already nearby.
    private record Playback(int disc,long end,WorldProp emitter) {}
    private static final WorldCache<HashMap<Long,Playback>> AUDIO=new WorldCache<>();
    static final class Driver extends BlockTracker {
        Driver() { super(type); }
        void tick(World w) {
            if(w.getTick()%Math.max(1,w.getTps()/10)!=0) return;
            long now=System.currentTimeMillis();
            var active=AUDIO.computeIfAbsent(w,key->new HashMap<>());
            active.entrySet().removeIf(entry->{
                long pos=entry.getKey();
                var play=entry.getValue();
                var unit=BlockEntities.get(type,w,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
                if(unit!=null && unit.playing(now) && play.end==unit.end && play.disc==unit.index()
                        && play.emitter.ref().isValid()) return false;
                play.emitter.remove();
                return true;
            });
            for(long pos:positions(w)) {
                int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
                var unit=BlockEntities.get(type,w,x,y,z);
                if(unit==null) continue;
                unit.sync(w,x,y,z,now);
                if(unit.playing(now) && !active.containsKey(pos)) {
                    int disc=unit.index();
                    String event=Catalog.CALLS.get(ALBUM.get(disc-1))+"_Player";
                    int sound=SoundEvent.getAssetMap().getIndexOrDefault(event,-1);
                    var emitter=WorldProp.play(w,new Vector3d(x+.5,y+.88,z+.5),sound);
                    if(emitter!=null) active.put(pos,new Playback(disc,unit.end,emitter));
                }
            }
        }
    }
    public static final class Use extends BlockInteraction {
        static final BuilderCodec<Use> CODEC=BuilderCodec.builder(Use.class,Use::new,SimpleBlockInteraction.CODEC).build();
        @Override protected boolean interact(World w,CommandBuffer<EntityStore> buffer,InteractionContext ctx,ItemStack held,Vector3i pos) {
            var actor=ctx.getEntity();
            var player=buffer.getComponent(actor,PlayerRef.getComponentType());
            if(player==null) return false;
            int x=pos.x,y=pos.y,z=pos.z;
            var hand=ctx.getHeldItemContainer();
            short slot=ctx.getHeldItemSlot();
            var unit=BlockEntities.get(type,w,x,y,z);
            if(unit==null) return false;
            var original=unit.slot.getItemStack((short)0);
            boolean insert=ItemStack.isEmpty(original);
            if(insert && (ItemStack.isEmpty(held) || !Catalog.CALLS.containsKey(held.getItemId()) || hand==null || slot<0)) return false;
            w.execute(()->{
                if(!actor.isValid() || !actor.equals(player.getReference()) || actor.getStore()!=w.getEntityStore().getStore() ||
                    BlockEntities.get(type,w,x,y,z)!=unit || original!=unit.slot.getItemStack((short)0)) return;
                var body=actor.getStore().getComponent(actor,TransformComponent.getComponentType());
                if(body==null || body.getPosition().distanceSquared(x+.5,y+.5,z+.5)>64) return;
                var block=Blocks.type(w,x,y,z);
                if(block==null || MachinePermissions.registered() && MachinePermissions.check(new MachinePermissions.Contact(
                    w,player.getUuid(),x,y,z,Direction.DOWN,MachinePermissions.Kind.USE,BLOCK,block,
                    ItemStack.isEmpty(held)?ItemStack.EMPTY:held,""))==MachinePermissions.Decision.DENY) return;
                var items=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
                if(insert) {
                    if(!held.equals(hand.getItemStack(slot)) || !hand.removeItemStackFromSlot(slot,1).succeeded()) return;
                    if(unit.port(null).insert(held,false)==0 && ContainerPort.of(items).insert(held.withQuantity(1),false)==0)
                        DroppedItems.drop(w,x+.5,y+1,z+.5,held.withQuantity(1));
                } else {
                    var disc=ContainerPort.of(unit.slot).extract(1,s->true,false);
                    if(ItemStack.isEmpty(disc)) return;
                    unit.end=0;
                    if(ContainerPort.of(items).insert(disc,false)==0) DroppedItems.drop(w,x+.5,y+1,z+.5,disc);
                }
                BlockEntities.markChanged(w,x,y,z);
                unit.sync(w,x,y,z,System.currentTimeMillis());
            });
            return true;
        }
    }
}
