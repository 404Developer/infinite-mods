package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Set;
import javax.annotation.Nonnull;

/** The base shaft faces the mounting surface. The front of the arm faces the builder. */
public final class ArmPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private final ArmRoutes routes;

    ArmPlacement(ArmRoutes routes) {
        super(PlaceBlockEvent.class);
        this.routes = routes;
    }

    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, KineticPlacement.class));
    }

    @Override
    public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        var item = event.getItemInHand();
        if (event.isCancelled() || com.hytaleinfinite.api.kinetic.KineticPlacement.planned(event)
                || !event.getChunkGrid().isMainChunkGrid() || item == null
            || !Handling.ARM.equals(item.getBlockKey())) {
            return;
        }
        var head = chunk.getComponent(index, HeadRotation.getComponentType());
        var look = head == null ? null : head.getDirection();
        if (look == null || event.getTargetBlock() == null) return;
        var world = store.getExternalData().getWorld();
        var target = event.getTargetBlock();
        var anchor = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), target);
        event.setRotation(facing(look.x(), look.z(), anchor != null && anchor.y == target.y + 1));
        var player = chunk.getComponent(index, PlayerRef.getComponentType());
        if (player != null) routes.place(world, player, buffer, chunk.getReferenceTo(index), event, anchor);
    }

    /** Face the player so pickup starts at their left, even with a shaft beside the base. */
    public static RotationTuple facing(double lookX, double lookZ) {
        return facing(lookX, lookZ, false);
    }

    public static RotationTuple facing(double lookX, double lookZ, boolean hanging) {
        boolean alongX = Math.abs(lookX) > Math.abs(lookZ);
        int dx = alongX ? (lookX > 0 ? -1 : 1) : 0;
        int dz = alongX ? 0 : (lookZ > 0 ? -1 : 1);
        for (var turn : RotationTuple.VALUES) {
            if (Blocks.rotate(turn, 0, 1, 0).equals(0, hanging ? -1 : 1, 0)
                && Blocks.rotate(turn, 0, 0, 1).equals(dx, 0, dz)) {
                return turn;
            }
        }
        return RotationTuple.NONE;
    }
}
