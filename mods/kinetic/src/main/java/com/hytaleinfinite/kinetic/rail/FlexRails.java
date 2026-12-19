package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemDisplays.Shown;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A world owns its loaded track index and only the props currently in viewing distance. */
public final class FlexRails implements Resource<EntityStore> {
    private static final int RANGE = 64;
    private static final int BUCKET_SHIFT = 5;
    private static final int REFRESH = 5;
    private static ResourceType<EntityStore, FlexRails> type;

    private final ItemDisplays displays = new ItemDisplays();
    private final LongOpenHashSet edits = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<LongOpenHashSet> buckets = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Track> visible = new Long2ObjectOpenHashMap<>();
    private long next;

    private record Track(FlexSpan span, int gauge, Shown[] pieces) {}

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(FlexRails.class, FlexRails::new);
    }

    @Override public FlexRails clone() { return new FlexRails(); }

    private static FlexRails of(World world) {
        return world.getEntityStore().getStore().getResource(type);
    }

    /** Called on the world thread by the bend resolver, including unload and replacement. */
    static void changed(World world, long owner) {
        of(world).edits.add(owner);
    }

    /** Flush after the track state pass, outside of entity command buffers. */
    static void tick(World world) {
        of(world).update(world);
    }

    /** Geometry in world space. The rail profiles follow opposite sides of the same bed. */
    public static List<Shown> layout(FlexSpan span, int gauge) {
        return FlexRailMesh.layout(span, gauge);
    }

    /** Snapshot of the real, live props at one rail. Do not expose cached mutable positions. */
    public static List<Shown> parts(World world, long owner) {
        if (!world.isInThread()) return List.of();
        var yard = of(world);
        var track = yard.visible.get(owner);
        if (track == null) return List.of();
        var live = yard.displays.shown(world, x(owner), y(owner), z(owner));
        var result = new ArrayList<Shown>(live.size());
        for (int i = 0; i < live.size() && i < track.pieces.length; i++) {
            if (live.get(i) == null) continue;
            var piece = track.pieces[i];
            result.add(new Shown(piece.item(), new Vector3d(piece.at()), piece.yaw(), piece.pitch(), piece.scale()));
        }
        return List.copyOf(result);
    }

    private boolean reindex(World world) {
        boolean changed = false;
        for (var it = edits.iterator(); it.hasNext();) {
            long pos = it.nextLong();
            long key = pack(x(pos) >> BUCKET_SHIFT, 0, z(pos) >> BUCKET_SHIFT);
            if (RailBends.flex(world, pos) != null) {
                buckets.computeIfAbsent(key, ignored -> new LongOpenHashSet()).add(pos);
                changed = true;
            } else {
                var bucket = buckets.get(key);
                if (bucket != null && bucket.remove(pos)) {
                    if (bucket.isEmpty()) buckets.remove(key);
                    changed = true;
                }
            }
        }
        edits.clear();
        return changed;
    }

    private void update(World world) {
        boolean changed = !edits.isEmpty() && reindex(world);
        if (buckets.isEmpty() && visible.isEmpty()) return;
        long tick = world.getTick();
        if (!changed && tick < next) return;
        next = tick + REFRESH;
        var wanted = new LongOpenHashSet();
        var store = world.getEntityStore().getStore();
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != store) continue;
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform != null) nearby(transform.getPosition(), wanted);
        }
        var sections = new Long2ByteOpenHashMap();
        for (var it = wanted.iterator(); it.hasNext();) {
            if (!draw(world, it.nextLong(), sections)) it.remove();
        }
        // Each owner has one array of stable slots, even with several nearby viewers.
        if (visible.keySet().retainAll(wanted)) displays.keep(world, wanted.toLongArray());
    }

    private void nearby(Vector3d p, LongOpenHashSet wanted) {
        if (!p.isFinite()) return;
        int x = (int) Math.floor(p.x), z = (int) Math.floor(p.z);
        int x1 = (x + RANGE) >> BUCKET_SHIFT, z1 = (z + RANGE) >> BUCKET_SHIFT;
        for (int bx = (x - RANGE) >> BUCKET_SHIFT; bx <= x1; bx++) {
            for (int bz = (z - RANGE) >> BUCKET_SHIFT; bz <= z1; bz++) {
                var bucket = buckets.get(pack(bx, 0, bz));
                if (bucket == null) continue;
                for (var it = bucket.iterator(); it.hasNext();) {
                    long pos = it.nextLong();
                    if (p.distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5) <= RANGE * RANGE) {
                        wanted.add(pos);
                    }
                }
            }
        }
    }

    private boolean draw(World world, long owner, Long2ByteOpenHashMap sections) {
        var span = RailBends.flex(world, owner);
        if (span == null) {
            edits.add(owner);
            return false;
        }
        // A section can stop answering before its unload reaches the bend resolver.
        // Hide immediately and let the ordinary refresh retry until the edit arrives.
        var rail = Railways.at(world, owner);
        if (rail == null) return false;
        var track = visible.get(owner);
        if (track == null || track.gauge != rail.bedGauge() || !span.equals(track.span)) {
            track = new Track(span, rail.bedGauge(), layout(span, rail.bedGauge()).toArray(Shown[]::new));
        }
        // An outside rail on a wide curve can be in a different section from its owner.
        for (var piece : track.pieces) {
            if (!WagonDisplays.loaded(world, piece.at(), sections)) return false;
        }
        displays.show(world, owner, track.pieces);
        visible.put(owner, track);
        return true;
    }
}
