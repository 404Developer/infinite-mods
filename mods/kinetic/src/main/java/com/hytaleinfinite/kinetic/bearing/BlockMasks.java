package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;

/**
 * Show the moving models in place of the stationary originals. Only the appearance sent to viewers
 * changes. The blocks, support, drops and bonds remain in the world until a turn commits.
 */
public final class BlockMasks {
    private final WorldCache<Long2ObjectOpenHashMap<Frame>> worlds = new WorldCache<>();

    /** Mask a moving group. Call once per active pivot, followed by keep even on empty ticks. */
    public void show(World world, long pivot, long[] cells) {
        var active = worlds.computeIfAbsent(world, w -> new Long2ObjectOpenHashMap<>());
        Frame current = active.get(pivot);
        if (current == null || !Arrays.equals(current.cells, cells)) {
            if (current != null) {
                current.restore(world);
            }
            current = new Frame(cells, true);
            active.put(pivot, current);
        }
        current.hide(world);
    }

    public void clear(World world, long pivot) {
        var active = worlds.get(world);
        Frame removed = active == null ? null : active.remove(pivot);
        if (removed != null) {
            removed.restore(world);
        }
    }

    boolean covers(World world, BlockMotion.LoadArea area) {
        var active = worlds.get(world);
        if (active == null) return false;
        for (Frame frame : active.values()) {
            for (long source : frame.cells) {
                if (area.test(source)) return true;
            }
        }
        return false;
    }

    boolean covers(World world, long cell) {
        var active = worlds.get(world);
        if (active != null) {
            for (Frame frame : active.values()) {
                for (long source : frame.cells) {
                    if (source == cell) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Also runs for an empty tracker, so a broken or unloaded bearing cannot leave a visual hole. */
    public void keep(World world, long[] pivots) {
        var active = worlds.get(world);
        if (active == null || active.isEmpty()) {
            return;
        }
        var keep = new LongOpenHashSet(pivots);
        var iter = active.long2ObjectEntrySet().fastIterator();
        while (iter.hasNext()) {
            var entry = iter.next();
            if (!keep.contains(entry.getLongKey())) {
                entry.getValue().restore(world);
                iter.remove();
            }
        }
    }

    // A parked model keeps the real block's collision and use target. A positive network
    // number lets each viewer wait for its own copy of the model before hiding that cell.
    record Cover(int block, byte rotation, int model, int original) {
        Cover(int block) { this(block, (byte) 0, 0, -1); }
    }

    /** For machines that manage their own per-step lifetime. Restore before replacing a frame. */
    public static final class Frame {
        private final long[] cells;
        private final Cover mask;
        private final Long2ObjectOpenHashMap<Cover> parked;

        Frame(Long2ObjectOpenHashMap<Cover> parked) {
            this.parked = parked.clone();
            cells = this.parked.keySet().toLongArray();
            mask = null;
        }

        public Frame(long[] cells) { this(cells, false); }

        public Frame(long[] cells, boolean movingSurface) {
            this.cells = cells.clone();
            parked = null;
            // A complete moving surface owns client collision until the real cells are restored.
            if (movingSurface) {
                mask = new Cover(BlockType.EMPTY_ID);
                return;
            }
            // The existing sliding adhesive is an invisible solid with a full unit collision box.
            var types = BlockType.getAssetMap();
            var base = types.getAsset("Kinetic_Adhesive_Block");
            var sliding = base == null ? null : base.getBlockForState("Sliding");
            mask = new Cover(sliding == null ? BlockType.EMPTY_ID : types.getIndex(sliding.getId()));
        }

        Cover at(long pos) { return parked == null ? null : parked.get(pos); }

        boolean matches(Long2ObjectOpenHashMap<Cover> other) { return other.equals(parked); }

        void collect(Long2ObjectOpenHashMap<Cover> projected) {
            for (long cell : cells) {
                // A full moving surface supplies its own collision, even over a parked mask.
                var next = parked == null ? mask : parked.get(cell);
                if (next.block == BlockType.EMPTY_ID) projected.put(cell, next);
                else projected.putIfAbsent(cell, next);
            }
        }

        public void hide(World world) {
            MaskUpdates.show(world, this);
        }

        public void restore(World world) {
            MaskUpdates.release(world, this);
        }
    }
}
