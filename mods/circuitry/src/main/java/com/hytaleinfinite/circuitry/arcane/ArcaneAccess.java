package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** The placer owns a station even before its first page opens. Only a fresh placement can offer a block. */
final class ArcaneAccess extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private ArcaneAccess() { super(PlaceBlockEvent.class); }

    static void setup(JavaPlugin plugin) {
        var registry = plugin.getEntityStoreRegistry();
        registry.registerSystem(new ArcaneAccess());
        registry.registerSystem(new Breaking());
        registry.registerSystem(new Damaging());
    }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        var held = event.getItemInHand();
        var target = event.getTargetBlock();
        if (event.isCancelled() || target == null || !event.getChunkGrid().isMainChunkGrid() || ItemStack.isEmpty(held)) return;
        String id = held.getItemId();
        boolean stone = ArcaneMachines.STONES.contains(id);
        if (!stone && !ArcaneMachines.BLOCKS.contains(id)) return;
        var user = chunk.getComponent(index, PlayerRef.getComponentType());
        if (user == null) return;
        var world = store.getExternalData().getWorld();
        int x = target.x, y = target.y, z = target.z;
        if (stone && ArcaneMachines.at(world, x, y - 1, z) == null) return;
        UUID uuid = user.getUuid();
        world.execute(() -> {
            var placed = event.getTargetBlock();
            if (event.isCancelled() || placed == null || !placed.equals(x, y, z)) return;
            var block = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (block == null || !id.equals(block.getId())) return;
            if (stone) {
                ArcaneMachines.offer(world, x, y - 1, z, uuid);
            } else {
                var machine = ArcaneMachines.at(world, x, y, z);
                if (machine != null && machine.claim(uuid)) BlockEntities.markChanged(world, x, y, z);
            }
        });
    }

    private static boolean protectedBlock(World world, Vector3i target, PlayerRef player) {
        if (target == null || player == null) return false;
        long pos = Blocks.base(world, target.x, target.y, target.z);
        var machine = ArcaneMachines.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return machine != null && machine.owned() && !machine.owner(player.getUuid());
    }

    private static final class Breaking extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        Breaking() { super(BreakBlockEvent.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            if (!event.getChunkGrid().isMainChunkGrid() || event.isCancelled()) return;
            var world = store.getExternalData().getWorld();
            var target = event.getTargetBlock();
            if (protectedBlock(world, target, chunk.getComponent(index, PlayerRef.getComponentType()))) {
                event.setCancelled(true);
                Blocks.resend(world, target.x, target.y, target.z);
            } else if (target != null && event.getBlockType() != null
                    && ArcaneMachines.STONES.contains(event.getBlockType().getId())) {
                var below = ArcaneMachines.at(world, target.x, target.y - 1, target.z);
                if (below != null) below.offer = "";
            }
        }
    }

    private static final class Damaging extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        Damaging() { super(DamageBlockEvent.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DamageBlockEvent event) {
            if (event.getChunkGrid().isMainChunkGrid() && !event.isCancelled()
                    && protectedBlock(store.getExternalData().getWorld(), event.getTargetBlock(),
                        chunk.getComponent(index, PlayerRef.getComponentType()))) {
                event.setCancelled(true);
            }
        }
    }
}
