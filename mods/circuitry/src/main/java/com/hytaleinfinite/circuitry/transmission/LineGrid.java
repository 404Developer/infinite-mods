package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import javax.annotation.Nullable;

/** Last confirmed conductive sockets. Charge and inventory always belong to the actual loaded blocks. */
public final class LineGrid implements Resource<ChunkStore> {
    private static ResourceType<ChunkStore, LineGrid> type;
    public static final BuilderCodec<LineGrid> CODEC = BuilderCodec.builder(LineGrid.class, LineGrid::new)
        .append(new KeyedCodec<>("Spans", Codec.LONG_ARRAY), LineGrid::read, LineGrid::write)
        .documentation("Relay coordinates and the remote position and identity of each outgoing span.").add().build();

    private final Long2ObjectOpenHashMap<Links> relays = new Long2ObjectOpenHashMap<>();

    @SuppressWarnings("deprecation") // Never fetch the resource from within a chunk-store callback.
    static void register(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(LineGrid.class, "CircuitryPowerLines", CODEC);
        Blocks.onReplaced((world, pos) -> {
            var store = world.getChunkStore().getStore();
            if (store != null && !store.isShutdown() && !store.isProcessing()) store.getResource(type).relays.remove(pos);
        });
    }

    static LineGrid of(World world) {
        return world.getChunkStore().getStore().getResource(type);
    }

    void remember(long pos, @Nullable Links spans) {
        if (spans == null || spans.count() == 0) {
            relays.remove(pos);
        } else if (!spans.matches(relays.get(pos))) {
            relays.put(pos, spans.copy());
        }
    }

    @Nullable Links outgoing(long pos) { return relays.get(pos); }

    boolean reciprocal(long from, long to, long key) {
        var far = relays.get(to);
        return far != null && from != to && key != 0 && far.keyTo(from) == key
            && Transmission.distance(from, to) <= Transmission.RANGE;
    }

    private long[] write() {
        var data = new LongArrayList();
        relays.long2ObjectEntrySet().forEach(e -> {
            data.add(e.getLongKey());
            data.add(e.getValue().count());
            data.addElements(data.size(), e.getValue().save());
        });
        return data.toLongArray();
    }

    private void read(long[] data) {
        relays.clear();
        for (int i = 0; i + 1 < data.length;) {
            long pos = data[i++];
            long count = data[i++];
            if (count < 0 || count > (data.length - i) / 2) return;
            int end = i + (int) count * 2;
            var links = new Links();
            links.restore(java.util.Arrays.copyOfRange(data, i, end));
            relays.put(pos, links);
            i = end;
        }
    }

    @Override public LineGrid clone() {
        var grid = new LineGrid();
        // Snapshots are immutable to readers. Only a changed socket gets a new copy.
        grid.relays.putAll(relays);
        return grid;
    }
}
