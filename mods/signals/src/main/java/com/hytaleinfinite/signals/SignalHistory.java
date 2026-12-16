package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import javax.annotation.Nullable;

/**
 * A receiver in another mod has no Signals component of its own. Retain only live inputs
 * and known section crossings for those devices, without changing their save format.
 */
public final class SignalHistory implements Resource<ChunkStore> {
    private static ResourceType<ChunkStore, SignalHistory> type;
    public static final BuilderCodec<SignalHistory> CODEC = BuilderCodec.builder(SignalHistory.class, SignalHistory::new)
        .documentation("Published inputs and circuit connections on external devices in this world.")
        .append(new KeyedCodec<>("Contacts", Codec.STRING_ARRAY), SignalHistory::load, SignalHistory::save)
        .documentation("Packed position, rotation, section links, six input faces and base block name.").add().build();

    record Entry(String block, int rotation, int links, int faces) {}

    private final Long2ObjectOpenHashMap<Entry> entries = new Long2ObjectOpenHashMap<>();

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(SignalHistory.class, "InfiniteSignalContinuity", CODEC);
    }

    static SignalHistory of(World world) {
        return world.getChunkStore().getStore().getResource(type);
    }

    void forget(long pos) {
        entries.remove(pos);
    }

    @Nullable
    Entry restore(World world, long pos, BlockType current) {
        var value = entries.get(pos);
        if (value == null) return null;
        if (value.block.equals(Blocks.withoutState(current).getId()) && value.rotation == rotation(world, pos)) {
            return value;
        }
        forget(pos);
        return null;
    }

    void remember(World world, long pos, int links, int faces) {
        if (links == 0 && faces == 0) {
            forget(pos);
            return;
        }
        var base = Blocks.withoutState(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        if (base != null && !Blocks.isClear(base)) {
            entries.put(pos, new Entry(base.getId(), rotation(world, pos), links, faces));
        }
    }

    private static int rotation(World world, long pos) {
        return Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).index();
    }

    private String[] save() {
        long[] positions = entries.keySet().toLongArray();
        Arrays.sort(positions);
        String[] rows = new String[positions.length];
        for (int i = 0; i < positions.length; i++) {
            long pos = positions[i];
            Entry e = entries.get(pos);
            rows[i] = pos + "," + e.rotation + "," + e.links + "," + e.faces + "," + e.block;
        }
        return rows;
    }

    private void load(String[] rows) {
        entries.clear();
        var seen = new LongOpenHashSet();
        for (String row : rows) {
            if (row == null) continue;
            String[] parts = row.split(",", 5);
            if (parts.length != 5 || parts[4].isBlank()) continue;
            try {
                long pos = Long.parseLong(parts[0]);
                int rotation = Integer.parseInt(parts[1]);
                int links = Integer.parseInt(parts[2]);
                int faces = Integer.parseInt(parts[3]);
                if (!seen.add(pos)) {
                    forget(pos);
                    continue;
                }
                if (BlockPos.y(pos) >= 0 && rotation >= 0 && rotation < 256 && (links & ~0xffffff) == 0
                        && (links | faces) != 0 && SignalTimer.validFaces(faces)) {
                    entries.put(pos, new Entry(parts[4], rotation, links, faces));
                }
            } catch (NumberFormatException ignored) {
                // The affected device will initialise from its next complete circuit.
            }
        }
    }

    @Override
    public SignalHistory clone() {
        var copy = new SignalHistory();
        copy.entries.putAll(entries);
        return copy;
    }
}
