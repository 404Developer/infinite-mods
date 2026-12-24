package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemGroupDependency;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.world.ServerSetBlock;
import com.hypixel.hytale.protocol.packets.world.ServerSetBlocks;
import com.hypixel.hytale.protocol.packets.world.SetBlockCmd;
import com.hypixel.hytale.protocol.packets.world.SetChunk;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketFilter;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems.EntityViewer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.kinetic.bearing.BlockMasks.Cover;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;

/**
 * A motion tick runs after entity tracking. Its first model, final position or removal reaches
 * viewers on the next tracking pass. Change the terrain on that same pass. One projection per
 * viewer also lets a carriage exchange cells without uncovering the overlap between two frames.
 */
public final class MaskUpdates extends TickingSystem<EntityStore> {
    private static final WorldCache<Scene> SCENES = new WorldCache<>();
    private static final Map<PlayerRef, View> VIEWS = Collections.synchronizedMap(new WeakHashMap<>());
    private static PacketFilter filter;

    public static void start() {
        if (filter == null) filter = PacketAdapters.registerOutbound((PlayerPacketFilter) MaskUpdates::terrain);
    }

    public static void shutdown() {
        if (filter != null) PacketAdapters.deregisterOutbound(filter);
        filter = null;
        VIEWS.clear();
    }

    static void show(World world, BlockMasks.Frame frame) {
        var scene = SCENES.computeIfAbsent(world, ignored -> new Scene());
        if (scene.frames.add(frame)) scene.changed = true;
    }

    static void release(World world, BlockMasks.Frame frame) {
        var scene = SCENES.get(world);
        if (scene != null && scene.frames.remove(frame)) scene.changed = true;
    }

    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemGroupDependency<>(Order.AFTER, EntityStore.SEND_PACKET_GROUP));
    }

    @Override
    public void tick(float dt, int index, @Nonnull Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        var scene = SCENES.get(world);
        if (scene == null) return;
        if (scene.changed) {
            scene.desired.clear();
            for (var frame : scene.frames) frame.collect(scene.desired);
            scene.changed = false;
        }
        var players = world.getPlayerRefs();
        scene.viewers.removeIf(player -> {
            if (players.contains(player)) return false;
            View view = VIEWS.get(player);
            if (view != null && view.world.equals(world.getWorldConfig().getUuid())) VIEWS.remove(player, view);
            return true;
        });
        for (var player : players) {
            scene.viewers.add(player);
            sync(world, player, scene.desired);
        }
        if (scene.frames.isEmpty()) SCENES.remove(world);
    }

    private static Long2ObjectOpenHashMap<Cover> cells() {
        return new Long2ObjectOpenHashMap<>();
    }

    private static final class Scene {
        final Set<BlockMasks.Frame> frames = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<PlayerRef> viewers = Collections.newSetFromMap(new WeakHashMap<>());
        final Long2ObjectOpenHashMap<Cover> desired = cells();
        boolean changed;
    }

    // Published maps are immutable. Terrain replication may run on a worker and share a
    // packet between players. Never mutate a shared packet or read the world on that thread.
    private static final class View {
        final UUID world;
        final int grid;
        final Long2ObjectOpenHashMap<Cover> sent;
        final LongOpenHashSet sections = new LongOpenHashSet();
        volatile boolean refresh;

        View(UUID world, int grid, Long2ObjectOpenHashMap<Cover> sent) {
            this.world = world;
            this.grid = grid;
            this.sent = sent;
            var it = sent.keySet().iterator();
            while (it.hasNext()) {
                long p = it.nextLong();
                sections.add(BlockPos.pack(ChunkUtil.chunkCoordinate(BlockPos.x(p)),
                    ChunkUtil.chunkCoordinate(BlockPos.y(p)), ChunkUtil.chunkCoordinate(BlockPos.z(p))));
            }
        }
    }

    private static boolean loaded(PlayerRef player, World world, long cell) {
        return player.getChunkTracker().isLoaded(world.getChunkStore(), ChunkUtil.chunkCoordinate(BlockPos.x(cell)),
            ChunkUtil.chunkCoordinate(BlockPos.y(cell)), ChunkUtil.chunkCoordinate(BlockPos.z(cell)));
    }

    private static boolean ready(PlayerRef player, World world, long cell, Cover cover, EntityViewer viewer) {
        if (!loaded(player, world, cell)) return false;
        if (cover.model() == 0) return true;
        var ref = world.getEntityStore().getRefFromNetworkId(cover.model());
        return ref != null && ref.isValid() && viewer != null && viewer.sent.containsKey(ref);
    }

    private static void sync(World world, PlayerRef player, Long2ObjectOpenHashMap<Cover> desired) {
        var ref = player.getReference();
        var viewer = ref == null || !ref.isValid() ? null : ref.getStore().getComponent(ref, EntityViewer.getComponentType());
        UUID id = world.getWorldConfig().getUuid();
        int grid = world.getChunkStore().getNetworkId();
        View old = VIEWS.get(player);
        if (old != null && (!old.world.equals(id) || old.grid != grid)) old = null;
        var it = desired.long2ObjectEntrySet().fastIterator();
        boolean same = old == null || !old.refresh;
        int visible = 0;
        while (it.hasNext() && same) {
            var e = it.next();
            if (!ready(player, world, e.getLongKey(), e.getValue(), viewer)) continue;
            visible++;
            same = old != null && e.getValue().equals(old.sent.get(e.getLongKey()));
        }
        if (same && visible == (old == null ? 0 : old.sent.size())) return;
        var next = cells();
        it = desired.long2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            var e = it.next();
            if (ready(player, world, e.getLongKey(), e.getValue(), viewer)) next.put(e.getLongKey(), e.getValue());
        }
        if (next.isEmpty()) VIEWS.remove(player);
        else VIEWS.put(player, new View(id, grid, next));
        var handler = player.getPacketHandler();
        it = next.long2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            var e = it.next();
            long p = e.getLongKey();
            if (old == null || old.refresh || !Objects.equals(old.sent.get(p), e.getValue())) {
                handler.writeNoCache(new ServerSetBlock(grid, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p),
                    e.getValue().block(), (short) 0, e.getValue().rotation()));
            }
        }
        if (old == null) return;
        var prior = old.sent.keySet().iterator();
        while (prior.hasNext()) {
            long p = prior.nextLong();
            if (next.containsKey(p) || !loaded(player, world, p)) continue;
            int x = BlockPos.x(p), y = BlockPos.y(p), z = BlockPos.z(p);
            var section = Blocks.section(world, x, y, z);
            if (section != null) handler.writeNoCache(new ServerSetBlock(grid, x, y, z, section.get(x, y, z),
                (short) section.getFiller(x, y, z), (byte) section.getRotationIndex(x, y, z)));
        }
    }

    private static boolean terrain(PlayerRef player, Packet packet) {
        if (!(packet instanceof ServerSetBlocks || packet instanceof ServerSetBlock || packet instanceof SetChunk)) return false;
        View view = VIEWS.get(player);
        if (view == null || !view.world.equals(player.getWorldUuid())) return false;
        if (packet instanceof ServerSetBlock single && single.chunkGridNetworkId == view.grid) {
            var mask = view.sent.get(BlockPos.pack(single.x, single.y, single.z));
            return mask != null && (mask.block() != single.blockId || single.filler != 0 || single.rotation != mask.rotation());
        }
        if (packet instanceof SetChunk section && section.chunkGridNetworkId == view.grid) {
            // Full section replacements bypass the per-cell deltas. Reapply the cover after loading.
            if (view.sections.contains(BlockPos.pack(section.x, section.y, section.z))) view.refresh = true;
        }
        if (!(packet instanceof ServerSetBlocks batch) || batch.chunkGridNetworkId != view.grid || batch.cmds == null
                || !view.sections.contains(BlockPos.pack(batch.x, batch.y, batch.z))) return false;
        int x = ChunkUtil.minBlock(batch.x), y = ChunkUtil.minBlock(batch.y), z = ChunkUtil.minBlock(batch.z);
        SetBlockCmd[] kept = null;
        int n = 0;
        for (var command : batch.cmds) {
            int i = command.index;
            long pos = BlockPos.pack(x + ChunkUtil.xFromIndex(i), y + ChunkUtil.yFromIndex(i), z + ChunkUtil.zFromIndex(i));
            if (view.sent.containsKey(pos)) {
                if (kept == null) kept = Arrays.copyOf(batch.cmds, batch.cmds.length);
            } else {
                if (kept != null) kept[n] = command;
                n++;
            }
        }
        if (kept == null) return false;
        if (n > 0) player.getPacketHandler().writeNoCache(new ServerSetBlocks(view.grid, batch.x, batch.y, batch.z,
            Arrays.copyOf(kept, n)));
        return true;
    }
}
