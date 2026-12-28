package com.hytaleinfinite.glyph;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.vehicle.BoatComponent;
import com.hypixel.hytale.builtin.mounts.vehicle.MinecartComponent;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.ArrayList;
import java.util.function.Predicate;
import org.joml.Vector3d;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.result;

/** Keep a single real Field Case with the vehicle. No references to a Rover or a cached track position. */
final class VehicleCargo implements Component<EntityStore>,ItemPort {
    static ComponentType<EntityStore,VehicleCargo> type;
    static final BuilderCodec<VehicleCargo> CODEC=BuilderCodec.builder(VehicleCargo.class,VehicleCargo::new)
        .append(new KeyedCodec<>("Case",ItemStack.CODEC),VehicleCargo::set,VehicleCargo::item).add()
        .append(new KeyedCodec<>("Tag",Codec.BOOLEAN),(c,v)->c.tag=v,c->c.tag).add()
        .build();
    private static final String TITLE="Field Case";
    private final SimpleItemContainer holder=new SimpleItemContainer((short)1);
    private boolean tag;

    private void set(ItemStack item) { holder.setItemStackForSlot((short)0,item,false); }
    private ItemStack item() { return holder.getItemStack((short)0); }
    @Override public VehicleCargo clone() {
        var copy=new VehicleCargo();
        copy.set(item());
        copy.tag=tag;
        return copy;
    }

    private ItemPort slots() {
        var item=item();
        if (ItemStack.isEmpty(item) || !FieldCase.ID.equals(item.getItemId())) throw new IllegalArgumentException("Case removed");
        return ContainerPort.of(ItemStackItemContainer.ensureConfiguredContainer(holder,(short)0,item.getItem().getItemStackContainerConfig()));
    }

    @Override public int insert(ItemStack stack,boolean simulate) {
        return FieldCase.accepts(stack)?slots().insert(stack,simulate):0;
    }
    @Override public ItemStack extract(int amount,Predicate<ItemStack> filter,boolean simulate) {
        return slots().extract(amount,filter,simulate);
    }

    private static Ref<EntityStore> find(Store<EntityStore> store,long p,boolean fitting) {
        if (MountPlugin.getInstance()==null || store.isProcessing()) return null;
        var found=new ArrayList<Ref<EntityStore>>(1);
        Query<EntityStore> query=fitting?Query.or(MinecartComponent.getComponentType(),BoatComponent.getComponentType()):type;
        store.forEachChunk(query,(chunk,buffer)->{
            for (int i=0;i<chunk.size();i++) {
                var transform=chunk.getComponent(i,TransformComponent.getComponentType());
                if (transform==null) continue;
                var at=transform.getPosition();
                if (Math.floor(at.x)==x(p) && Math.floor(at.z)==z(p) && Math.floor(at.y)==y(p))
                    found.add(chunk.getReferenceTo(i));
            }
        });
        if (found.size()>1) throw new IllegalArgumentException("Several vehicles in reach");
        return found.isEmpty()?null:found.getFirst();
    }

    static ItemPort at(World world,long p) {
        var store=world.getEntityStore().getStore();
        var ref=find(store,p,false);
        return ref==null?null:store.getComponent(ref,type);
    }

    static String[] use(World world,GlyphNode rover,long p,ItemStack held) {
        boolean fitting=!ItemStack.isEmpty(held);
        if (fitting && !FieldCase.ID.equals(held.getItemId())) return null;
        var store=world.getEntityStore().getStore();
        var ref=find(store,p,fitting);
        if (ref==null) return null;
        var cargo=store.getComponent(ref,type);
        var slot=(short)rover.selected;
        var bag=rover.inventory();
        var name=Nameplate.getComponentType();
        if (fitting) {
            if (cargo!=null) return result(false,"Field Case already fitted");
            if (held.getQuantity()!=1 || !bag.removeItemStackFromSlot(slot,held,1).succeeded())
                return result(false,"Case moved");
            cargo=new VehicleCargo();
            cargo.set(held);
            try { store.addComponent(ref,type,cargo); }
            catch (RuntimeException e) {
                if (!ref.isValid() || store.getComponent(ref,type)!=cargo) bag.setItemStackForSlot(slot,held,false);
                throw e;
            }
            if (store.getComponent(ref,name)==null) {
                store.addComponent(ref,name,new Nameplate(TITLE));
                cargo.tag=true;
            }
        } else {
            if (cargo==null || ItemStack.isEmpty(cargo.item())) return null;
            if (!bag.addItemStackToSlot(slot,cargo.item(),false,true).succeeded()) return result(false,"No room for case");
            var label=store.getComponent(ref,name);
            cargo.set(null);
            store.removeComponent(ref,type);
            if (cargo.tag && label!=null && TITLE.equals(label.getText())) store.removeComponent(ref,name);
        }
        rover.changed(world);
        return result(true);
    }

    static final class Spill extends RefSystem<EntityStore> {
        @Override public Query<EntityStore> getQuery() { return type; }
        @Override public void onEntityAdded(Ref<EntityStore> ref,AddReason reason,Store<EntityStore> store,
                                             CommandBuffer<EntityStore> commands) {}
        @Override public void onEntityRemove(Ref<EntityStore> ref,RemoveReason reason,Store<EntityStore> store,
                                              CommandBuffer<EntityStore> commands) {
            if (reason!=RemoveReason.REMOVE) return;
            var cargo=store.getComponent(ref,type);
            var transform=store.getComponent(ref,TransformComponent.getComponentType());
            if (cargo==null || transform==null || ItemStack.isEmpty(cargo.item())) return;
            var at=new Vector3d(transform.getPosition());
            var stack=cargo.item();
            cargo.set(null);
            commands.run(s->DroppedItems.drop(s.getExternalData().getWorld(),at.x,at.y+.4,at.z,stack));
        }
    }
}
