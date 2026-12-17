package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Objects;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Remember supplier locations, never item counts. A sleeping supplier makes a gauge total unknown. */
final class StockDirectory implements Resource<ChunkStore> {
    private static ResourceType<ChunkStore, StockDirectory> type;
    private record Supply(long link, long press, long store, int network, @Nullable UUID owner, @Nullable UUID group) {
        private static String id(@Nullable UUID id) { return id == null ? "" : id.toString(); }
        @Nullable private static UUID uuid(String id) { return id.isEmpty() ? null : UUID.fromString(id); }
        String write() { return link + "/" + press + "/" + store + "/" + network + "/" + id(owner) + "/" + id(group); }
        static Supply parse(String[] row) {
            return new Supply(Long.parseLong(row[0]), Long.parseLong(row[1]), Long.parseLong(row[2]),
                Integer.parseInt(row[3]), uuid(row[4]), uuid(row[5]));
        }
    }

    private static final BuilderCodec<StockDirectory> CODEC = BuilderCodec.builder(StockDirectory.class, StockDirectory::new)
        .append(new KeyedCodec<>("Suppliers", Codec.STRING_ARRAY), StockDirectory::restore,
            d -> d.supplies.values().stream().map(Supply::write).toArray(String[]::new))
        .documentation("Link, press and storage positions followed by the active supply network.").add()
        .append(new KeyedCodec<>("MovedPanels", Codec.STRING_ARRAY), (d, rows) -> {
            for (var row : rows) {
                int split = row.indexOf('/');
                if (split != 36) continue;
                try {
                    d.moved.put(UUID.fromString(row.substring(0, split)), Long.parseLong(row.substring(split + 1)));
                } catch (IllegalArgumentException invalid) {
                    // An invalid reference is not permission to use a replacement panel.
                }
            }
        }, d -> d.moved.entrySet().stream().map(e -> e.getKey() + "/" + e.getValue()).toArray(String[]::new))
        .documentation("Last position of moved ingredient gauges, including connections to sleeping customers.").add()
        .build();
    private final java.util.Map<UUID, Long> moved = new java.util.HashMap<>();
    private final Long2ObjectOpenHashMap<Supply> supplies = new Long2ObjectOpenHashMap<>();

    private void restore(String[] rows) {
        for (String line : rows) {
            var fields = line.split("/", -1);
            if (fields.length != 6) continue;
            try {
                var supplier = Supply.parse(fields);
                supplies.put(supplier.link, supplier);
            } catch (IllegalArgumentException invalid) {
                // This index contains no stock. Live suppliers are rediscovered independently.
            }
        }
    }

    @Override public StockDirectory clone() {
        var copy = new StockDirectory();
        copy.supplies.putAll(supplies);
        copy.moved.putAll(moved);
        return copy;
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(StockDirectory.class, "KineticStockDirectory", CODEC);
    }

    private static StockDirectory of(World world) { return world.getChunkStore().getStore().getResource(type); }

    static long location(World world, UUID id, long fallback) {
        return of(world).moved.getOrDefault(id, fallback);
    }

    static void moved(World world, UUID id, long block) { of(world).moved.put(id, block); }

    static void removePanel(CommandBuffer<ChunkStore> buffer, UUID id) { buffer.getResource(type).moved.remove(id); }

    static void forget(CommandBuffer<ChunkStore> buffer, long pos) {
        buffer.getResource(type).supplies.remove(pos);
    }

    static void remember(World world, long pos, Freight link, long press, long store) {
        of(world).supplies.put(pos, new Supply(pos, press, store, link.network(), link.owner(), link.group));
    }

    static void observe(World world, long pos, Freight link) {
        var supplies = of(world).supplies;
        if (link.paused()) {
            supplies.remove(pos);
            return;
        }
        var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
        Direction side = Direction.of(Blocks.rotate(rotation, 0, -1, 0));
        if (side == null) return;
        long machine = BlockPos.offset(pos, side);
        if (!FreightSystem.loaded(world, machine)) return;
        var press = FreightSystem.at(world, machine);
        if (press == null || press.kind() != Freight.PACKAGER || press.locked() && !Objects.equals(press.owner(), link.owner())) {
            supplies.remove(pos);
            return;
        }
        var back = FreightSystem.front(world, machine).opposite();
        long storage = BlockPos.offset(machine, back);
        if (FreightSystem.loaded(world, storage)) {
            var port = FreightSystem.adjacent(world, machine, back, true);
            if (port == null) {
                supplies.remove(pos);
                return;
            }
            storage = port.storageBase(Blocks.base(world, x(storage), y(storage), z(storage)));
        }
        remember(world, pos, link, machine, storage);
    }

    static boolean incomplete(World world, long pos, StockMarket gauge) {
        var owner = gauge.locked ? gauge.owner : null;
        int range = owner == null ? KineticSettings.current().publicStockRange() : 0;
        for (var supply : of(world).supplies.values()) {
            if (supply.network != gauge.network || !Objects.equals(owner, supply.owner)
                    || !Objects.equals(gauge.group, supply.group)
                    || range > 0 && FreightSystem.distanceSquared(pos, supply.link) > (long) range * range) continue;
            if (!FreightSystem.loaded(world, supply.link) || !FreightSystem.loaded(world, supply.press)
                    || !FreightSystem.loaded(world, supply.store)) return true;
        }
        return false;
    }
}
