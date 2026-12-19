package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fan.Fans;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/** Air currents cushion a landing. A horizontal canvas can also return the rider to the air. */
public final class CanvasLanding extends DamageEventSystem {
    private static final double TOP = 19.0 / 32;

    @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getFilterDamageGroup(); }

    @Override @Nonnull public Query<EntityStore> getQuery() { return TransformComponent.getComponentType(); }

    @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Damage hit) {
        if (hit.isCancelled() || hit.getAmount() <= 0) return;
        var causes = DamageCause.getAssetMap();
        var cause = causes.getAsset(hit.getDamageCauseIndex());
        var fall = causes.getAsset("Fall");
        if (cause == null || fall == null || !cause.isOrInherits(fall)) return;
        var pose = chunk.getComponent(index, TransformComponent.getComponentType());
        if (pose == null) return;
        var world = store.getExternalData().getWorld();
        if (Fans.caught(world, chunk.getReferenceTo(index))) {
            hit.setCancelled(true);
            return;
        }
        var feet = pose.getPosition();
        int x = (int) Math.floor(feet.x), y = (int) Math.floor(feet.y - TOP + .5), z = (int) Math.floor(feet.z);
        if (Math.abs(feet.y - y - TOP) > .22) return;
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block == null || !"Kinetic_Sail".equals(block.getId())) return;
        var turn = Blocks.rotation(world, x, y, z);
        if (turn == null || Direction.of(Blocks.rotate(turn, 0, 1, 0)).dy == 0) return;
        var net = KineticNetworks.of(world);
        if (net.isCarried(x, y, z) || net.isSwept(x, y, z)) return;
        hit.setCancelled(true);
        var movement = chunk.getComponent(index, MovementStatesComponent.getComponentType());
        if (movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching) return;
        double lift = Math.clamp(5 + Math.sqrt(hit.getAmount()), 6, 10);
        Pushing.push(world, chunk.getReferenceTo(index), new Vector3d(0, lift, 0), false);
    }
}
