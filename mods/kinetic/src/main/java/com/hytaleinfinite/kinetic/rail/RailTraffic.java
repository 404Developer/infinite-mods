package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import it.unimi.dsi.fastutil.longs.Long2IntMaps;
import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;

/** Track is indexed on load. Only the cars and active controls need individual ticks. */
final class RailTraffic extends RefSystem<ChunkStore> {
    private final Query<ChunkStore> query = Query.and(BlockModule.BlockStateInfo.getComponentType(), Rail.type);
    private final Map<ChunkStore, Yard> yards = Collections.synchronizedMap(new WeakHashMap<>());

    private static final class Yard {
        // Gaps are real reservations and participate in broken-link recovery, but have no display.
        final TrackIndex tracks = new TrackIndex();
        final Long2LongLinkedOpenHashMap gaps = new Long2LongLinkedOpenHashMap();
        final RailMap map = new RailMap();
        final RailMail.Platforms platforms = new RailMail.Platforms();
        final LongOpenHashSet cars = new LongOpenHashSet();
        final Long2IntOpenHashMap frames = new Long2IntOpenHashMap();
        final LongOpenHashSet controllers = new LongOpenHashSet();
        final LongOpenHashSet clamps = new LongOpenHashSet();
        final LongOpenHashSet dirty = new LongOpenHashSet();
        final Map<WagonBody, Integer> reach = new WeakHashMap<>();
        boolean showing;

        void update(long pos, Rail rail) {
            if (!rail.occupied()) {
                detach(pos);
                return;
            }
            cars.add(pos);
            if (rail.spacer()) {
                frames.remove(pos);
                return;
            }
            // Allow for chassis, rider headroom, a moving joint and a paired pivot's displacement.
            int radius = 5;
            if (rail.body() != null) {
                radius += reach.computeIfAbsent(rail.body(), RailTraffic::reach) + 2 * Math.abs(rail.buddy());
            }
            frames.put(pos, radius);
        }

        void detach(long pos) {
            cars.remove(pos);
            frames.remove(pos);
        }
    }

    /** Snapshot for wrench clicks. The active index is confined to this world's tick thread. */
    long[] cars(World world) {
        Yard yard = yards.get(world.getChunkStore());
        return yard == null ? new long[0] : yard.cars.toLongArray();
    }

    long mailStop(World world, long box) {
        var yard = yards.get(world.getChunkStore());
        return yard == null ? box : yard.platforms.nearest(world, box);
    }

    long[] stations(World world) {
        Yard yard = yards.get(world.getChunkStore());
        return yard == null ? new long[0] : yard.map.stations();
    }

    private Yard yard(World world) {
        return yards.computeIfAbsent(world.getChunkStore(), ignored -> new Yard());
    }

    @Override
    public Query<ChunkStore> getQuery() { return query; }

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
                              @Nonnull CommandBuffer<ChunkStore> buffer) {
        Rail rail = buffer.getComponent(ref, Rail.type);
        var pos = BlockEntities.position(ref, buffer);
        if (rail == null || pos == null) return;
        World world = buffer.getExternalData().getWorld();
        long key = BlockPos.pack(pos.x, pos.y, pos.z);
        // Never route by a transplanted diagonal joint that the renderer refuses to draw here.
        if (rail.flex != null && !rail.flex.near(key)) rail.flex = null;
        RailBends.changed(world, key);
        var yard = yard(world);
        yard.gaps.remove(key);
        yard.tracks.add(key);
        if (rail.kind() == Rail.ASSEMBLER && rail.gauge() == Rail.COMPACT) yard.clamps.add(key);
        yard.map.add(key, rail);
        if (rail.kind() == Rail.STOP) yard.platforms.update(key, rail);
        long link = rail.post;
        if (link != 0) world.execute(() -> RailPost.validateTrack(world, key, link));
        if (rail.occupied() || hasState(rail)) changed(world, key, rail);
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
                               @Nonnull CommandBuffer<ChunkStore> buffer) {
        var pos = BlockEntities.position(ref, buffer);
        if (pos != null) {
            World world = buffer.getExternalData().getWorld();
            long key = BlockPos.pack(pos.x, pos.y, pos.z);
            RailBends.changed(world, key);
            Yard yard = yards.get(world.getChunkStore());
            if (yard == null) return;
            yard.tracks.remove(key);
            yard.clamps.remove(key);
            yard.map.remove(key);
            yard.platforms.remove(key);
            if (reason == RemoveReason.REMOVE) RailGates.remove(world, key);
            RailSections.remove(world, key);
            var removed = buffer.getComponent(ref, Rail.type);
            if (removed != null && removed.post != 0 && reason == RemoveReason.REMOVE) {
                long link = removed.post;
                world.execute(() -> RailPost.validatePost(world, RailPost.post(key, link), link));
            }
            if (removed != null && removed.controller()) yard.controllers.add(key);
            if (removed != null && !removed.wreck() && reason == RemoveReason.REMOVE) {
                while (yard.gaps.size() >= 4096) yard.gaps.removeFirstLong();
                yard.gaps.putAndMoveToLast(key, world.getTick() + 10L * world.getTps());
            }
            yard.detach(key);
            yard.dirty.remove(key);
        }
    }

    private static boolean hasState(Rail rail) {
        return rail.kind() == Rail.CONTROLLER || rail.kind() == Rail.CROSSING
            || rail.kind() >= Rail.SWITCH && rail.kind() <= Rail.ASSEMBLER;
    }

    void reindex(World world, long pos, Rail rail) {
        var yard = yard(world);
        yard.platforms.update(pos, rail);
        var map = yard.map;
        map.remove(pos);
        RailSections.remove(world, pos);
        map.add(pos, rail);
    }

    void changed(World world, long pos, Rail rail) {
        Yard yard = yard(world);
        RailSections.index(world, pos, rail);
        if (rail.kind() == Rail.STOP) yard.map.station(pos, rail);
        if (rail.kind() == Rail.STOP || rail.gateOwner != null) RailGates.index(world, pos, rail);
        yard.update(pos, rail);
        if (hasState(rail)) yard.dirty.add(pos);
        if (rail.kind() == Rail.CONTROLLER || rail.kind() == Rail.ASSEMBLER) yard.controllers.add(pos);
    }

    /** The sum of the offsets bounds the distance along any axis after turning or pitching. */
    private static int reach(WagonBody body) {
        int reach = 0;
        for (var part : body.parts()) {
            reach = Math.max(reach, Math.abs(part.dx()) + Math.abs(part.dy()) + Math.abs(part.dz()));
        }
        return reach;
    }

    /** Bound the entire sweep before looking up other trains in the world. */
    boolean intersects(World world, LongSet own, LongSet cells) {
        var yard = yards.get(world.getChunkStore());
        if (yard == null || cells.isEmpty()) return false;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        var frames = Long2IntMaps.fastIterator(yard.frames);
        while (frames.hasNext()) {
            var frame = frames.next();
            long pos = frame.getLongKey();
            if (own.contains(pos)) continue;
            if (minX == Integer.MAX_VALUE) {
                for (long cell : cells) {
                    minX = Math.min(minX, BlockPos.x(cell));
                    minY = Math.min(minY, BlockPos.y(cell));
                    minZ = Math.min(minZ, BlockPos.z(cell));
                    maxX = Math.max(maxX, BlockPos.x(cell));
                    maxY = Math.max(maxY, BlockPos.y(cell));
                    maxZ = Math.max(maxZ, BlockPos.z(cell));
                }
            }
            int radius = frame.getIntValue();
            if (BlockPos.x(pos) < minX - radius || BlockPos.x(pos) > maxX + radius
                || BlockPos.y(pos) < minY - radius || BlockPos.y(pos) > maxY + radius
                || BlockPos.z(pos) < minZ - radius || BlockPos.z(pos) > maxZ + radius) continue;
            Rail other = Railways.at(world, pos);
            if (other != null && other.occupied() && !other.spacer()
                && RailRiders.intersects(world, pos, other.car, cells)) return true;
        }
        return false;
    }

    boolean broken(World world, long pos) {
        var yard = yards.get(world.getChunkStore());
        return yard != null && yard.gaps.getOrDefault(pos, Long.MIN_VALUE) > world.getTick();
    }

    void tick(World world) {
        RailBends.refresh(world);
        CouplerTakeup.tick(world);
        Yard yard = yard(world);
        while (!yard.gaps.isEmpty() && yard.gaps.get(yard.gaps.firstLongKey()) <= world.getTick()) {
            yard.gaps.removeFirstLong();
        }
        yard.tracks.showSections(world, yard.map);
        RailSections.rebuild(world, yard.cars);
        if (!yard.clamps.isEmpty()) NativeRail.arrivals(world, yard.clamps);
        if (!yard.cars.isEmpty()) {
            long[] cars = yard.cars.toLongArray();
            Arrays.sort(cars);
            for (long pos : cars) {
                Rail rail = Railways.at(world, pos);
                if (rail == null || rail.car == null) {
                    yard.detach(pos);
                } else {
                    // Freight can change on a different car while this detector remains occupied.
                    if (rail.kind() == Rail.DETECTOR && rail.detector != null) yard.dirty.add(pos);
                    if (rail.car.lastTick != world.getTick()) Train.tick(world, pos, rail);
                }
            }
        }
        yard.map.refresh(world, yard.cars);
        RailTickets.tick(world, yard.cars);
        RailSections.refresh(world, yard.dirty);
        ControllerRail.refresh(world, yard.controllers, yard.dirty);
        if (!yard.dirty.isEmpty()) {
            long[] refresh = yard.dirty.toLongArray();
            yard.dirty.clear();
            for (long pos : refresh) Railways.refresh(world, pos);
        }
        var gates = GateTransit.views(world);
        gates.refresh(world);
        if (!yard.frames.isEmpty() || yard.showing || gates.active()) {
            long[] visible = yard.frames.keySet().toLongArray();
            for (long pos : visible) {
                Rail rail = Railways.at(world, pos);
                if (rail != null && rail.car != null && !rail.spacer()) RailRiders.observe(world, pos, rail.car);
            }
            WagonDisplays.show(world, visible, gates);
            RailCouplers.show(world, visible);
            yard.showing = !yard.frames.isEmpty() || gates.active();
        }
    }
}
