package com.hytaleinfinite.signals;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.ref.WeakReference;

/**
 * Receivers with no block entity to report them, such as the game's own doors. Only the sections
 * around wiring are searched, and only after a block in one of them has changed.
 */
final class PlainReceivers {
    /** Two spaces for power through a solid block and three more across the largest door. */
    static final int REACH = 5;

    private static final class Section {
        WeakReference<BlockSection> blocks = new WeakReference<>(null);
        short revision;
        // The kind of block and the way it faces, by position. Its state may change freely.
        Long2IntOpenHashMap found = new Long2IntOpenHashMap();
    }

    /** Every block type with a receiver and no block entity, with the type it is a state of. */
    private static volatile Int2IntOpenHashMap kinds;

    static void forgetKinds() { kinds = null; }

    private static Int2IntOpenHashMap kinds() {
        var known = kinds;
        if (known == null) {
            known = new Int2IntOpenHashMap();
            var types = BlockType.getAssetMap();
            for (var type : types.getAssetMap().values()) {
                if (type.getBlockEntity() == null && SignalInputs.receiver(type) != null) {
                    known.put(types.getIndex(type.getId()), types.getIndex(Blocks.withoutState(type).getId()));
                }
            }
            kinds = known;
        }
        return known;
    }

    private final Long2ObjectOpenHashMap<Section> sections = new Long2ObjectOpenHashMap<>();

    /** A receiver of this sort away from all wiring. Nobody would notice it leaving, so it isn't kept. */
    boolean ignores(BlockType type, long pos) {
        if (type.getBlockEntity() != null) return false;
        var section = sections.get(SignalBoundary.section(pos));
        return section == null || !section.found.containsKey(pos);
    }

    /** Adds each receiver that came, went or turned since the last step. */
    void refresh(World world, Long2IntOpenHashMap near, LongOpenHashSet edits) {
        if (sections.size() > near.size() || !near.keySet().containsAll(sections.keySet())) {
            var it = sections.long2ObjectEntrySet().fastIterator();
            while (it.hasNext()) {
                var entry = it.next();
                if (near.containsKey(entry.getLongKey())) continue;
                edits.addAll(entry.getValue().found.keySet());
                it.remove();
            }
        }
        for (var it = near.keySet().iterator(); it.hasNext();) {
            long key = it.nextLong();
            var section = sections.get(key);
            if (section == null) sections.put(key, section = new Section());
            var blocks = Blocks.section(world, BlockPos.x(key), BlockPos.y(key), BlockPos.z(key));
            if (blocks == section.blocks.get() && (blocks == null || blocks.getLocalChangeCounter() == section.revision)) continue;
            var found = blocks == null ? new Long2IntOpenHashMap() : search(blocks, key);
            for (var entry : found.long2IntEntrySet()) {
                long pos = entry.getLongKey();
                if (!section.found.containsKey(pos) || section.found.get(pos) != entry.getIntValue()) edits.add(pos);
            }
            for (long pos : section.found.keySet()) if (!found.containsKey(pos)) edits.add(pos);
            section.found = found;
            section.blocks = new WeakReference<>(blocks);
            section.revision = blocks == null ? 0 : blocks.getLocalChangeCounter();
        }
    }

    private static Long2IntOpenHashMap search(BlockSection blocks, long corner) {
        var found = new Long2IntOpenHashMap();
        var kinds = kinds();
        var types = new IntArrayList(kinds.keySet());
        if (!blocks.containsAny(types)) return found;
        var places = new IntArrayList();
        blocks.find(types, (int index) -> places.add(index));
        for (int i = 0; i < places.size(); i++) {
            int index = places.getInt(i);
            if (blocks.getFiller(index) != FillerBlockUtil.NO_FILLER) continue;
            long pos = BlockPos.offset(corner, ChunkUtil.xFromIndex(index), ChunkUtil.yFromIndex(index), ChunkUtil.zFromIndex(index));
            found.put(pos, kinds.get(blocks.get(index)) << 8 | blocks.getRotationIndex(index));
        }
        return found;
    }
}
