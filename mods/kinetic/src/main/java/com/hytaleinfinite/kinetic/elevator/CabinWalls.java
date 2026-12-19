package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.bearing.BlockMasks;
import com.hytaleinfinite.kinetic.glue.MovingHull;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Everything above the cabin floor. The one-piece floor plates keep their own passenger anchors. */
final class CabinWalls {
    private static final Map<World, Map<Long, Frame>> FRAMES = Collections.synchronizedMap(new WeakHashMap<>());

    private static final class Frame {
        final MovingHull hull = new MovingHull();
        long[] cells;
        BlockMasks.Frame mask;
        long refreshAt;

        void remove(World world) {
            if (mask != null) mask.restore(world);
            hull.remove(world);
        }
    }

    private final LongArrayList cells = new LongArrayList();
    private final List<String> ids = new ArrayList<>();
    private final IntArrayList turns = new IntArrayList();

    private final IntArrayList slots = new IntArrayList();

    void add(long pos, String id, int rotation, int slot) {
        slots.add(slot);
        cells.add(pos);
        ids.add(id);
        turns.add(rotation);
    }

    void show(ElevatorDeck deck, double feet, LongOpenHashSet active) {
        if (cells.isEmpty()) return;
        var world = deck.world();
        var cabins = FRAMES.computeIfAbsent(world, ignored -> new HashMap<>());
        var frame = cabins.computeIfAbsent(deck.pulley(), ignored -> new Frame());
        long center = deck.center();
        var origin = new Vector3d(BlockPos.x(center) + .5, feet - .5, BlockPos.z(center) + .5);
        var sources = cells.toLongArray();
        if (!frame.hull.show(world, center, sources, ids.toArray(String[]::new), turns.toIntArray(), origin,
                new Quaterniond(), Map.of(), i -> CabinFrames.custom(world, deck.pulley(), slots.getInt(i)))) return;
        if (!Arrays.equals(sources, frame.cells)) {
            if (frame.mask != null) frame.mask.restore(world);
            frame.cells = sources;
            frame.mask = new BlockMasks.Frame(sources, true);
            frame.refreshAt = world.getTick() + 1;
        }
        frame.mask.hide(world, world.getTick() == frame.refreshAt);
        active.add(deck.pulley());
    }

    static List<Ref<EntityStore>> contacts(World world, long pulley) {
        var cabins = FRAMES.get(world);
        var frame = cabins == null ? null : cabins.get(pulley);
        return frame == null ? List.of() : frame.hull.entities(world);
    }

    static void finish(World world, LongOpenHashSet active) {
        var cabins = FRAMES.get(world);
        if (cabins == null) return;
        cabins.entrySet().removeIf(entry -> {
            if (active.contains(entry.getKey().longValue())) return false;
            entry.getValue().remove(world);
            return true;
        });
        if (cabins.isEmpty()) FRAMES.remove(world);
    }
}
