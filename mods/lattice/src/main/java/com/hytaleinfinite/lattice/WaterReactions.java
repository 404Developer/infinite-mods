package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;

/** Index catalysts, not every water block. React after physics and outside the ECS iterator. */
public final class WaterReactions extends RefSystem<EntityStore> {
    private static final WorldCache<Set<Ref<EntityStore>>> ACTIVE = new WorldCache<>();

    @Override public Query<EntityStore> getQuery() { return ItemComponent.getComponentType(); }

    @Override public void onEntityAdded(Ref<EntityStore> ref, AddReason reason, Store<EntityStore> store,
                                        CommandBuffer<EntityStore> buffer) {
        var drop=buffer.getComponent(ref,ItemComponent.getComponentType());
        if (drop!=null && !ItemStack.isEmpty(drop.getItemStack()) && !FluidReactions.recipes(drop.getItemStack().getItemId()).isEmpty())
            ACTIVE.computeIfAbsent(store.getExternalData().getWorld(),w->new LinkedHashSet<>()).add(ref);
    }

    @Override public void onEntityRemove(Ref<EntityStore> ref, RemoveReason reason, Store<EntityStore> store,
                                         CommandBuffer<EntityStore> buffer) {
        var set=ACTIVE.get(store.getExternalData().getWorld());
        if (set!=null) set.remove(ref);
    }

    static void tick(World world) {
        if (WorldTicks.steps(world.getTick(),world.getTps(),4)==0) return;
        var set=ACTIVE.get(world);
        if (set==null || set.isEmpty()) return;
        for (var ref: List.copyOf(set)) {
            if (!ref.isValid()) { set.remove(ref); continue; }
            react(world,ref,null);
        }
    }

    private static Vector3d position(World w, Ref<EntityStore> ref) {
        var store=w.getEntityStore().getStore();
        if (!ref.isValid() || ref.getStore()!=store || store.getComponent(ref,PreventPickup.getComponentType())!=null
                || store.getComponent(ref,PickupItemComponent.getComponentType())!=null) return null;
        var body=store.getComponent(ref,TransformComponent.getComponentType());
        if (body==null || !body.getPosition().isFinite()) return null;
        return body.getPosition();
    }

    record Drop(Ref<EntityStore> ref, ItemComponent item, ItemStack stack) {
        static Drop read(Ref<EntityStore> ref) {
            var item=ref.getStore().getComponent(ref,ItemComponent.getComponentType());
            if (item==null || ItemStack.isEmpty(item.getItemStack())) return null;
            var stack=item.getItemStack();
            return stack.isStackableWith(new ItemStack(stack.getItemId())) ? new Drop(ref,item,stack) : null;
        }
        void spend(int n) {
            if (n==stack.getQuantity()) ref.getStore().removeEntity(ref,RemoveReason.REMOVE);
            else item.setItemStack(stack.withQuantity(stack.getQuantity()-n));
        }
    }

    public static int react(World w, Ref<EntityStore> ref, List<Ref<EntityStore>> nearby) {
        var p=position(w,ref);
        if (p==null) return 0;
        var catalyst=Drop.read(ref);
        if (catalyst==null) return 0;
        var fluid=Fluids.fluid(w,(int)Math.floor(p.x),(int)Math.floor(p.y),(int)Math.floor(p.z));
        if (fluid==null) return 0;
        var recipes=FluidReactions.recipes(catalyst.stack.getItemId());
        if (recipes.stream().noneMatch(r->r.accepts(fluid))) return 0;
        if (nearby==null) nearby=DroppedItems.within(w,new Vector3d(p).sub(1,1,1),new Vector3d(p).add(1,1,1));
        var seen=new HashSet<Ref<EntityStore>>();
        var drops=new ArrayList<Drop>();
        seen.add(ref);
        drops.add(catalyst);
        for (var other:nearby) {
            if (!seen.add(other)) continue;
            var q=position(w,other);
            // Only the trigger needs to be wet. A corner of the same
            // one-block search box is as valid as a point on its axis.
            if (q==null || Math.abs(p.x-q.x)>1 || Math.abs(p.y-q.y)>1 || Math.abs(p.z-q.z)>1) continue;
            var drop=Drop.read(other);
            if (drop!=null) drops.add(drop);
        }
        var totals=new HashMap<String,Long>();
        for (var drop:drops) totals.merge(drop.stack.getItemId(),(long)drop.stack.getQuantity(),Long::sum);
        for (var recipe:recipes) {
            if (!recipe.accepts(fluid)) continue;
            long available=Long.MAX_VALUE;
            for (var need:recipe.costs().entrySet())
                available=Math.min(available,totals.getOrDefault(need.getKey(),0L)/need.getValue());
            if (available==0) continue;
            var out=new ItemStack(recipe.output());
            if (!out.isValid()) continue;
            int batches=(int)Math.min(available,out.getItem().getMaxStack()/recipe.quantity());
            if (batches<1) continue;
            var left=new HashMap<String,Long>();
            for (var need:recipe.costs().entrySet()) left.put(need.getKey(),(long)need.getValue()*batches);
            int amount=batches*recipe.quantity();
            var site=new Vector3d(p);
            var made=DroppedItems.spawn(w,site,new Vector3d(),out.withQuantity(amount));
            if (made==null) return 0;
            for (var drop:drops) {
                String id=drop.stack.getItemId();
                long remaining=left.getOrDefault(id,0L);
                if (remaining<=0) continue;
                int n=(int)Math.min(remaining,drop.stack.getQuantity());
                drop.spend(n);
                left.put(id,remaining-n);
            }
            if (!w.getPlayerRefs().isEmpty())
                ParticleUtil.spawnParticleEffect("Block_Gem_Sparks",site,w.getEntityStore().getStore());
            return amount;
        }
        return 0;
    }
}
