package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Follow the strip the player touched, even after the original face has been peeled away. */
public final class SurfacePlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    SurfacePlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, SignalPlacement.class));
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
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid() || at == null
                || item == null || !SurfaceWires.ITEM.equals(item.getBlockKey())) {
            return;
        }
        World world = store.getExternalData().getWorld();
        var player = chunk.getReferenceTo(index);
        Vector3i from = KineticPlacement.clicked(world, buffer, player, at);
        if (from != null && SurfaceWires.at(world, from.x, from.y, from.z) != null) {
            BlockHit hit = BlockHit.of(world, buffer, player, from);
            Direction support = hit == null ? null : extension(world, from, at, hit);
            if (support != null) {
                event.setRotation(RotationTuple.get(Blocks.rotationFacing(support.opposite())));
                return;
            }
        }
        var rotation = event.getRotation();
        if (rotation == null || !SurfaceWires.canFit(world, at, SurfaceWires.turn(rotation, Direction.DOWN))) {
            event.setCancelled(true);
            Blocks.resend(world, at.x, at.y, at.z);
            PlayerRef owner = chunk.getComponent(index, PlayerRef.getComponentType());
            if (owner != null) {
                owner.sendMessage(Message.translation("signals.surface.backing"));
            }
        }
    }

    /** Select the closest continuous plane with a real backing at the next block. */
    @Nullable
    public static Direction extension(World world, Vector3i from, Vector3i at, BlockHit hit) {
        Direction along = Direction.of(at.x - from.x, at.y - from.y, at.z - from.z);
        int installed = SurfaceWires.installed(world, from.x, from.y, from.z);
        return along == null ? null : WrenchInteraction.nearestEnd(hit, side -> side.axis() != along.axis()
            && (installed & SurfaceWires.bit(side)) != 0 && SurfaceWires.canFit(world, at, side));
    }
}
