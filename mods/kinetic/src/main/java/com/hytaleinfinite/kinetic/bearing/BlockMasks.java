package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.packets.world.ServerSetBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Show the moving models in place of the stationary originals. Only the appearance sent to viewers
 * changes. The blocks, support, drops and bonds remain in the world until a turn commits.
 */
public final class BlockMasks {
    private final Map<World, Long2ObjectOpenHashMap<Frame>> worlds =
        Collections.synchronizedMap(new WeakHashMap<>());

    /** Mask a moving group. Call once per active pivot, followed by keep even on empty ticks. */
    public void show(World world, long pivot, long[] cells) {
        var active = worlds.computeIfAbsent(world, w -> new Long2ObjectOpenHashMap<>());
        Frame current = active.get(pivot);
        if (current == null || !Arrays.equals(current.cells, cells)) {
            if (current != null) {
                current.restore(world);
            }
            current = new Frame(cells, true);
            current.refreshAt = world.getTick() + 1;
            active.put(pivot, current);
        }
        current.hide(world, current.refreshAt == world.getTick());
    }

    public void clear(World world, long pivot) {
        var active = worlds.get(world);
        Frame removed = active == null ? null : active.remove(pivot);
        if (removed != null) {
            removed.restore(world);
        }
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

    /** For machines that manage their own per-step lifetime. Restore before replacing a frame. */
    public static final class Frame {
        private final long[] cells;
        private long refreshAt;
        private final int mask;
        private final Map<PlayerRef, BitSet> viewers = new WeakHashMap<>();

        public Frame(long[] cells) { this(cells, false); }

        public Frame(long[] cells, boolean movingSurface) {
            this.cells = cells.clone();
            // A complete moving surface owns client collision until the real cells are restored.
            if (movingSurface) {
                mask = BlockType.EMPTY_ID;
                return;
            }
            // The existing sliding adhesive is an invisible solid with a full unit collision box.
            var types = BlockType.getAssetMap();
            var base = types.getAsset("Kinetic_Adhesive_Block");
            var sliding = base == null ? null : base.getBlockForState("Sliding");
            mask = sliding == null ? BlockType.EMPTY_ID : types.getIndex(sliding.getId());
        }

        public void hide(World world) {
            hide(world, false);
        }

        /** Refresh once following a cell move if a queued server update superseded the first mask. */
        public void hide(World world, boolean refresh) {
            for (PlayerRef viewer : world.getPlayerRefs()) {
                hide(world, viewer, refresh);
            }
        }

        private static boolean loaded(PlayerRef viewer, World world, int x, int y, int z) {
            return viewer.getChunkTracker().isLoaded(world.getChunkStore(), ChunkUtil.chunkCoordinate(x),
                ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z));
        }

        /** Send once per visible cell. A player can join or cross a section boundary during a long swing. */
        private void hide(World world, PlayerRef viewer, boolean refresh) {
            BitSet hidden = viewers.computeIfAbsent(viewer, p -> new BitSet(cells.length));
            for (int i = 0; i < cells.length; i++) {
                int x = BlockPos.x(cells[i]), y = BlockPos.y(cells[i]), z = BlockPos.z(cells[i]);
                if (!loaded(viewer, world, x, y, z)) {
                    hidden.clear(i);
                } else if (refresh || !hidden.get(i)) {
                    viewer.getPacketHandler().writeNoCache(new ServerSetBlock(world.getChunkStore().getNetworkId(),
                        x, y, z, mask, (short) 0, (byte) 0));
                    hidden.set(i);
                }
            }
        }

        /** Use live cells, including unchanged pivots and any edits that interrupted this turn. */
        public void restore(World world) {
            for (PlayerRef viewer : world.getPlayerRefs()) {
                BitSet hidden = viewers.get(viewer);
                if (hidden == null) {
                    continue;
                }
                for (int i = hidden.nextSetBit(0); i >= 0; i = hidden.nextSetBit(i + 1)) {
                    int x = BlockPos.x(cells[i]), y = BlockPos.y(cells[i]), z = BlockPos.z(cells[i]);
                    var section = Blocks.section(world, x, y, z);
                    if (section != null && loaded(viewer, world, x, y, z)) {
                        viewer.getPacketHandler().writeNoCache(new ServerSetBlock(world.getChunkStore().getNetworkId(),
                            x, y, z, section.get(x, y, z), (short) section.getFiller(x, y, z),
                            (byte) section.getRotationIndex(x, y, z)));
                    }
                }
            }
            viewers.clear();
        }
    }
}
