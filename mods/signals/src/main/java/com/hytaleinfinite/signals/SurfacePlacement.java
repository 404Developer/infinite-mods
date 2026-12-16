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
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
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
        return Set.of(new SystemDependency<>(Order.AFTER, SignalPlacement.class),
            new SystemDependency<>(Order.BEFORE, SensorBuilding.Place.class));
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
        String key = item == null ? null : item.getBlockKey();
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid() || at == null || key == null) {
            return;
        }
        var type = BlockType.getAssetMap().getAsset(key);
        boolean floor = Blocks.template(type, SignalSensor.type) != null;
        if (!floor && SignalPart.of(type) == null && !SignalMounts.mounted(Blocks.template(type, SignalLogic.type))) {
            return;
        }
        World world = store.getExternalData().getWorld();
        var rotation = event.getRotation();
        Direction side = floor || rotation == null ? Direction.DOWN : SurfaceWires.turn(rotation, Direction.DOWN);
        if (!SurfaceWires.canFit(world, at, side)) {
            event.setCancelled(true);
            Blocks.resend(world, at.x, at.y, at.z);
            PlayerRef owner = chunk.getComponent(index, PlayerRef.getComponentType());
            if (owner != null) {
                owner.sendMessage(Message.translation("signals.mount.backing"));
            }
        } else if (!SurfaceWires.ITEM.equals(key)) {
            SignalNetwork.of(world).fittings.placed(BlockPos.pack(at.x, at.y, at.z), key);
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
