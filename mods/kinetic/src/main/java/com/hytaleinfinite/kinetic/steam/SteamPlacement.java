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

/** A clicked tank takes precedence over an adjacent drive. Crouching keeps manual facing. */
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
        if (!SteamPower.ENGINE.equals(key) && !SteamPower.WHISTLE.equals(key) && !SteamPower.GAUGE.equals(key)
                && !SteamPower.EXTENSION.equals(key)) {
            return;
        }
        var movement = chunk.getComponent(index, MovementStatesComponent.getComponentType());
        var states = movement == null ? null : movement.getMovementStates();
        if (states == null || !states.crouching) {
            var world = store.getExternalData().getWorld();
            var hit = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), at);
            Direction outward = hit == null ? null : Direction.of(at.x - hit.x, at.y - hit.y, at.z - hit.z);
            RotationTuple face = SteamPower.EXTENSION.equals(key) ? WhistlePipes.align(world, at, outward)
                : outward == null || !allowed(key, outward)
                || KineticTank.at(world, hit.x, hit.y, hit.z) == null ? align(world, at, key) : turn(outward);
            if (face != null) {
                event.setRotation(face);
            }
        }
    }

    @Nullable
    public static RotationTuple align(World world, Vector3i at) {
        return align(world, at, SteamPower.ENGINE);
    }

    static boolean allowed(String key, Direction direction) {
        return direction.dy == 0 || SteamPower.ENGINE.equals(key)
            || SteamPower.WHISTLE.equals(key) && direction == Direction.UP;
    }

    @Nullable
    public static RotationTuple align(World world, Vector3i at, String key) {
        if (SteamPower.EXTENSION.equals(key)) return WhistlePipes.align(world, at, null);
        Direction chosen = null;
        for (Direction face : Direction.ALL) {
            if (!allowed(key, face) || KineticTank.at(world, at.x - face.dx, at.y - face.dy, at.z - face.dz) == null) continue;
            if (chosen != null) return null;
            chosen = face;
        }
        return chosen == null ? null : turn(chosen);
    }

    @Nullable
    private static RotationTuple turn(Direction face) {
        for (RotationTuple turn : RotationTuple.VALUES) {
            if (Direction.of(Blocks.rotate(turn, 0, 0, 1)) != face) continue;
            // Keep side-mounted mechanisms upright and use one consistent roll for both vertical ports.
            if (face.dy == 0 ? Blocks.rotate(turn, 0, 1, 0).y == 1 : Blocks.rotate(turn, 1, 0, 0).x == 1) return turn;
        }
        return null;
    }
}
