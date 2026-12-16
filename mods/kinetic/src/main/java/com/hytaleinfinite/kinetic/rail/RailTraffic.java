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
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;

/** Index only the cars and pieces needing a new lamp or switch state. Empty track costs no ticks. */
final class RailTraffic extends RefSystem<ChunkStore> {
    private final Query<ChunkStore> query = Query.and(BlockModule.BlockStateInfo.getComponentType(), Rail.type);
    private final Map<World, Yard> yards = Collections.synchronizedMap(new WeakHashMap<>());

    private static final class Yard {
        final LongOpenHashSet cars = new LongOpenHashSet();
        final LongOpenHashSet bodies = new LongOpenHashSet();
        final LongOpenHashSet dirty = new LongOpenHashSet();
        boolean showing;
    }

    private Yard yard(World world) {
        return yards.computeIfAbsent(world, ignored -> new Yard());
    }

    @Override
    public Query<ChunkStore> getQuery() { return query; }

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
                              @Nonnull CommandBuffer<ChunkStore> buffer) {
        Rail rail = buffer.getComponent(ref, Rail.type);
        var pos = BlockEntities.position(ref, buffer);
        if (rail != null && pos != null && (rail.occupied() || rail.kind() >= Rail.SWITCH)) {
            changed(buffer.getExternalData().getWorld(), BlockPos.pack(pos.x, pos.y, pos.z), rail);
        }
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
                               @Nonnull CommandBuffer<ChunkStore> buffer) {
        var pos = BlockEntities.position(ref, buffer);
        if (pos != null) {
            Yard yard = yard(buffer.getExternalData().getWorld());
            long key = BlockPos.pack(pos.x, pos.y, pos.z);
            RailSections.remove(buffer.getExternalData().getWorld(), key);
            yard.cars.remove(key);
            yard.bodies.remove(key);
            yard.dirty.remove(key);
        }
    }

    void changed(World world, long pos, Rail rail) {
        Yard yard = yard(world);
        RailSections.index(world, pos, rail);
        if (rail.occupied()) yard.cars.add(pos);
        else yard.cars.remove(pos);
        if (rail.body() != null || rail.fitting() != null) yard.bodies.add(pos);
        else yard.bodies.remove(pos);
        if (rail.kind() >= Rail.SWITCH) yard.dirty.add(pos);
    }

    /** Props have no physical collision. Reserve the volume of other custom cars explicitly. */
    boolean intersects(World world, long lead, long mate, LongSet cells) {
        var yard = yards.get(world);
        if (yard == null) return false;
        for (long pos : yard.bodies) {
            if (pos == lead || pos == mate || Math.abs(BlockPos.x(pos) - BlockPos.x(lead)) > 10
                    || Math.abs(BlockPos.z(pos) - BlockPos.z(lead)) > 10
                    || Math.abs(BlockPos.y(pos) - BlockPos.y(lead)) > 4) continue;
            Rail other = Railways.at(world, pos);
            if (other == null || other.body() == null && other.fitting() == null) continue;
            if (RailRiders.intersects(world, pos, other.car, cells)) return true;
        }
        return false;
    }

    void tick(World world) {
        Yard yard = yards.get(world);
        if (yard == null) return;
        if (!yard.cars.isEmpty()) {
            long[] cars = yard.cars.toLongArray();
            Arrays.sort(cars);
            for (long pos : cars) {
                Rail rail = Railways.at(world, pos);
                if (rail == null || rail.car == null) {
                    yard.cars.remove(pos);
                    yard.bodies.remove(pos);
                } else if (rail.car.lastTick != world.getTick()) {
                    Train.tick(world, pos, rail);
                }
            }
        }
        RailSections.refresh(world, yard.dirty);
        if (!yard.dirty.isEmpty()) {
            long[] refresh = yard.dirty.toLongArray();
            yard.dirty.clear();
            for (long pos : refresh) Railways.refresh(world, pos);
        }
        if (!yard.cars.isEmpty() || yard.showing) {
            long[] visible = yard.cars.toLongArray();
            for (long pos : visible) {
                Rail rail = Railways.at(world, pos);
                if (rail != null && rail.car != null) RailRiders.observe(world, pos, rail.car);
            }
            WagonDisplays.show(world, visible);
            yard.showing = !yard.cars.isEmpty();
        }
    }
}
