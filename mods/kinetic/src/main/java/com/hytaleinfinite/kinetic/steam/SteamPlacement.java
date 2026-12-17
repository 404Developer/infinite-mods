package com.hytaleinfinite.kinetic.steam;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A single tank wall takes precedence over an adjacent drive. Crouching keeps manual facing. */
public final class SteamPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    SteamPlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, KineticPlacement.class));
    }

    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        var item = event.getItemInHand();
        Vector3i at = event.getTargetBlock();
        if (event.isCancelled() || com.hytaleinfinite.api.kinetic.KineticPlacement.planned(event)
                || !event.getChunkGrid().isMainChunkGrid() || item == null || at == null) {
            return;
        }
        String key = item.getBlockKey();
        if (!SteamPower.ENGINE.equals(key) && !SteamPower.WHISTLE.equals(key) && !SteamPower.GAUGE.equals(key)) {
            return;
        }
        var movement = chunk.getComponent(index, MovementStatesComponent.getComponentType());
        var states = movement == null ? null : movement.getMovementStates();
        if (states == null || !states.crouching) {
            RotationTuple face = align(store.getExternalData().getWorld(), at);
            if (face != null) {
                event.setRotation(face);
            }
        }
    }

    @Nullable
    public static RotationTuple align(World world, Vector3i at) {
        RotationTuple chosen = null;
        for (RotationTuple turn : RotationTuple.VALUES) {
            if (turn.pitch() != RotationTuple.NONE.pitch() || turn.roll() != RotationTuple.NONE.roll()) {
                continue;
            }
            Direction face = Direction.of(Blocks.rotate(turn, 0, 0, 1));
            if (KineticTank.at(world, at.x - face.dx, at.y, at.z - face.dz) != null) {
                if (chosen != null) {
                    return null;
                }
                chosen = turn;
            }
        }
        return chosen;
    }
}
