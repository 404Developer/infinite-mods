package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.modules.interaction.event.InteractionChainStartEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import javax.annotation.Nonnull;

/** A tripwire isn't a block, so a swing with shears looks for one in front of whatever it would hit. */
final class TripwireShears extends EntityEventSystem<EntityStore, InteractionChainStartEvent> {
    TripwireShears() { super(InteractionChainStartEvent.class); }

    @Override
    public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull InteractionChainStartEvent event) {
        if (event.isCancelled() || event.getType() != InteractionType.Primary && event.getType() != InteractionType.Secondary) return;
        var actor = chunk.getReferenceTo(index);
        var context = event.getContext();
        var world = store.getExternalData().getWorld();
        if (context == null || !actor.equals(context.getEntity()) || !SensorInteraction.shears(context.getHeldItem())) return;
        var look = TargetUtil.getLook(actor, store);
        var eye = look.getPosition();
        var way = look.getDirection();
        if (!eye.isFinite() || !way.isFinite() || way.lengthSquared() < 1e-8) return;
        var run = Sensors.of(world).line(world, eye, way);
        if (run == null || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(Pistons.block(world, run.from()))) return;
        // The swing ends at the line and never reaches the block behind it.
        event.setCancelled(true);
        world.execute(() -> SensorInteraction.snip(world, eye, way));
    }
}
