package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.ExplosionUtils;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3d;

/** Let configured dropped items react to a native blast that actually struck them. */
final class BlastReactions extends DamageEventSystem {
    @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getInspectDamageGroup(); }
    @Override public Query<EntityStore> getQuery() { return ItemComponent.getComponentType(); }

    @Override public void handle(int i,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                 CommandBuffer<EntityStore> commands,Damage event) {
        if (event.isCancelled() || !(event.getAmount()>0)) return;
        var stack=chunk.getComponent(i,ItemComponent.getComponentType()).getItemStack();
        if (ItemStack.isEmpty(stack) || !ExplosionRecipes.triggers(stack.getItemId()) || !externalBlast()) return;
        var body=chunk.getComponent(i,TransformComponent.getComponentType());
        if (body==null || !body.getPosition().isFinite()) return;
        var centre=new Vector3d(body.getPosition());
        var world=store.getExternalData().getWorld();
        var hit=chunk.getReferenceTo(i);
        world.execute(()->{
            if (hit.isValid() && !event.isCancelled()) PulseCharge.entangle(world,centre,hit);
        });
    }

    // This server reports ordinary environmental damage and explosions with the same
    // cause and no blast marker. Only accept synchronous native explosions, never
    // infer an explosion from the amount or a missing attacker. Pulse Charge has
    // its own explicit reaction, even in worlds with entity damage disabled.
    private static boolean externalBlast() {
        return StackWalker.getInstance().walk(frames->{
            boolean blast=false;
            var it=frames.iterator();
            while (it.hasNext()) {
                var frame=it.next();
                if (frame.getClassName().equals(PulseCharge.class.getName())) return false;
                if (frame.getClassName().equals(ExplosionUtils.class.getName())
                        && frame.getMethodName().equals("performExplosion")) blast=true;
            }
            return blast;
        });
    }
}
