package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EcsEvent;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.ICancellableEcsEvent;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.chunkgrid.ChunkGridAttachment;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGridBounds;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EmptyCubicChunkLoader;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.VoidWorldGenProvider;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * An optional, transient native body for a wagon's non-interactive building blocks.
 * The wagon manifest stays authoritative. No inventory or block entity is recreated in the grid.
 */
final class CarriageGrid {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final Map<ChunkGrid, Boolean> OWNED = Collections.synchronizedMap(new WeakHashMap<>());
    private static final int LOAD = GetChunkFlags.SET_TICKING | GetChunkFlags.HIGH_PRIORITY;
    private static final int FLAGS = SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES
        | SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK;
    private static boolean available;

    private abstract static class Protect<E extends EcsEvent & ICancellableEcsEvent> extends EntityEventSystem<EntityStore, E> {
        private final Function<E, ChunkGrid> target;

        Protect(Class<E> type, Function<E, ChunkGrid> target) {
            super(type);
            this.target = target;
        }

        @Override public Query<EntityStore> getQuery() { return Query.any(); }

        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull E event) {
            var grid = target.apply(event);
            if (grid != null && !grid.isMainChunkGrid() && OWNED.containsKey(grid)) event.setCancelled(true);
        }
    }

    static void start(JavaPlugin plugin) {
        available = false;
        if (!KineticSettings.current().nativeTrainGrids()) return;
        var entities = plugin.getEntityStoreRegistry();
        entities.registerSystem(new Protect<>(BreakBlockEvent.class, BreakBlockEvent::getChunkGrid) {});
        entities.registerSystem(new Protect<>(DamageBlockEvent.class, DamageBlockEvent::getChunkGrid) {});
        entities.registerSystem(new Protect<>(PlaceBlockEvent.class, PlaceBlockEvent::getChunkGrid) {});
        entities.registerSystem(new Protect<>(UseBlockEvent.Pre.class, UseBlockEvent.Pre::getChunkGrid) {});
        available = true;
    }

    private record Tile(int index, int x, int y, int z, int id, BlockType type, int rotation) {
        int section() { return x >> 5 | (y >> 5) << 2 | (z >> 5) << 4; }
    }

    /** Column and section registration are asynchronous. Only request occupied sections. */
    private static final class Region {
        final int x, y, z;
        final CompletableFuture<Ref<ChunkStore>> column;
        CompletableFuture<Ref<ChunkStore>> section;

        Region(ChunkGrid grid, Tile tile, Map<Long, CompletableFuture<Ref<ChunkStore>>> columns) {
            x = tile.x >> 5;
            y = tile.y >> 5;
            z = tile.z >> 5;
            column = columns.computeIfAbsent(ChunkUtil.indexChunk(x, z), key -> grid.getChunkReferenceAsync(key, LOAD));
        }

        boolean ready(ChunkGrid grid) {
            if (!column.isDone()) return false;
            var ref = column.getNow(null);
            if (ref == null || !ref.isValid()) throw new IllegalStateException("Missing carriage column");
            if (section == null) section = grid.getChunkSectionReferenceAsync(x, y, z, LOAD);
            if (!section.isDone()) return false;
            var part = section.getNow(null);
            if (part == null || !part.isValid()) throw new IllegalStateException("Missing carriage section");
            return true;
        }
    }

    private final List<Tile> tiles = new ArrayList<>();
    private final Map<Integer, Region> regions = new HashMap<>();
    private final boolean[] drawn;
    private ChunkGrid grid;
    private Ref<ChunkStore> reference;
    private Ref<EntityStore> carrier;
    private long expires;
    private int cursor;

    private CarriageGrid(int count) {
        drawn = new boolean[count];
    }

    @Nullable static CarriageGrid begin(World world, WagonBody body, WagonPose pose) {
        if (!available || !KineticSettings.current().nativeTrainGrids()) return null;
        var result = new CarriageGrid(body.parts().size());
        try {
            if (result.assemble(world, body, pose)) return result;
        } catch (RuntimeException | LinkageError failure) {
            result.fail(failure);
        }
        return null;
    }

    private static boolean solid(WagonBody.Part part, BlockType type) {
        if (type == null || type.isUnknown() || type.isState() || !part.id().equals(type.getId())
            || type.getBlockEntity() != null || type.getBench() != null || type.getFarming() != null
            || type.getSeats() != null || type.getBeds() != null || type.isTrigger()
            || type.getTickProcedure() != null || type.getRandomTickProcedure() != null
            || type.getFallingBlockSettings() != null || type.getExplosionConfig() != null || type.hasSupport()
            || type.getInteractions() != null && !type.getInteractions().isEmpty()) return false;
        return !RailRiders.isSeat(part.id()) && !RailSeat.CAB.equals(part.id()) && !TrainDoors.panel(part.id())
            && !RailWorkshopCargo.attachment(part.id());
    }

    @SuppressWarnings("removal") // The attachment is experimental. Default off, with a per-wagon fallback.
    private boolean assemble(World world, WagonBody body, WagonPose pose) {
        int x0 = 0, z0 = 0;
        var parts = body.parts();
        for (var part : parts) {
            x0 = Math.min(x0, part.dx());
            z0 = Math.min(z0, part.dz());
        }
        int maxX = 0, maxY = 0, maxZ = 0;
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            var type = BlockType.getAssetMap().getAsset(part.id());
            if (!solid(part, type)) continue;
            int id = BlockType.getAssetMap().getIndex(part.id());
            int x = part.dx() - x0, y = part.dy() - 1, z = part.dz() - z0;
            if (id <= 0 || x < 0 || y < 0 || z < 0 || x >= 128 || y >= 128 || z >= 128) return false;
            tiles.add(new Tile(i, x, y, z, id, type, part.rotation()));
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
        if (tiles.isEmpty()) return false;
        var bounds = new ChunkGridBounds(1 + (maxX >> 5), 1 + (maxY >> 5), 1 + (maxZ >> 5));
        grid = new ChunkGrid(world, bounds);
        grid.setLoader(EmptyCubicChunkLoader.INSTANCE);
        grid.setGenerator(new VoidWorldGenProvider.VoidWorldGen());
        var holder = ChunkStore.REGISTRY.newHolder();
        holder.addComponent(ChunkGrid.getComponentType(), grid);
        holder.addComponent(ChunkStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        reference = world.getChunkStore().getStore().addEntity(holder, AddReason.SPAWN);
        if (reference == null || !reference.isValid()) throw new IllegalStateException("Missing carriage grid");
        OWNED.put(grid, true);
        var entity = EntityStore.REGISTRY.newHolder();
        entity.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        entity.addComponent(NetworkId.getComponentType(), new NetworkId(world.getEntityStore().takeNextNetworkId()));
        entity.addComponent(PropComponent.getComponentType(), PropComponent.get());
        entity.addComponent(TransformComponent.getComponentType(),
            new TransformComponent(new Vector3d(pose.x(), pose.y(), pose.z()), pose.rotation(body.forward())));
        entity.addComponent(ChunkGridAttachment.getComponentType(), ChunkGridAttachment.dev_createChunkGridAttachment(
            reference, new Vector3d(.5 - x0, -.5, .5 - z0)));
        entity.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        carrier = world.getEntityStore().getStore().addEntity(entity, AddReason.SPAWN);
        var columns = new HashMap<Long, CompletableFuture<Ref<ChunkStore>>>();
        for (var tile : tiles) regions.computeIfAbsent(tile.section(), key -> new Region(grid, tile, columns));
        expires = world.getTick() + 12L * world.getTps();
        return true;
    }

    boolean update(World world, WagonBody body, WagonPose at) {
        try {
            if (carrier == null || !carrier.isValid() || !reference.isValid() || grid.isDisposed()
                    || !carrier.equals(grid.getAttachedEntityReference())) {
                remove();
                return false;
            }
            var transform = carrier.getStore().getComponent(carrier, TransformComponent.getComponentType());
            var p = new Vector3d(at.x(), at.y(), at.z());
            var r = at.rotation(body.forward());
            if (!p.equals(transform.getPosition())) transform.setPosition(p);
            if (!r.equals(transform.getRotation())) transform.setRotation(r);
            if (cursor == tiles.size()) return true;
            if (world.getTick() >= expires) throw new IllegalStateException("Timed out loading the carriage grid");
            boolean ready = true;
            for (var region : regions.values()) ready &= region.ready(grid);
            if (!ready) return true;

            // Hand each ordinary prop over to the grid once its tile is present.
            int end = Math.min(tiles.size(), cursor + 128);
            while (cursor < end) {
                var tile = tiles.get(cursor);
                var section = regions.get(tile.section()).section.getNow(null);
                if (!BlockOperations.setBlock(grid, section, tile.x, tile.y, tile.z, tile.id, tile.type, tile.rotation,
                        FillerBlockUtil.NO_FILLER, FLAGS)) throw new IllegalStateException("Carriage tile rejected");
                drawn[tile.index] = true;
                cursor++;
            }
            return true;
        } catch (RuntimeException | LinkageError failure) {
            fail(failure);
            return false;
        }
    }

    @Nullable Ref<EntityStore> part(int index) {
        return drawn[index] && carrier != null && carrier.isValid() ? carrier : null;
    }

    private void fail(Throwable error) {
        if (error instanceof LinkageError) available = false;
        LOG.atWarning().withCause(error).log("Using individual models on this carriage");
        remove();
    }

    void remove() {
        try {
            if (carrier != null && carrier.isValid()) carrier.getStore().removeEntity(carrier, RemoveReason.REMOVE);
        } finally {
            carrier = null;
            if (reference != null && reference.isValid()) reference.getStore().removeEntity(reference, RemoveReason.REMOVE);
            if (grid != null && grid.isDisposed()) OWNED.remove(grid);
        }
    }
}
