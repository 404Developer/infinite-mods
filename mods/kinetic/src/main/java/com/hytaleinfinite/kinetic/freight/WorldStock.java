package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.freight.Freight.Offer;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

/** Share read-only listings. Inventory ports, components and reservations never cross world threads. */
final class WorldStock {
    private WorldStock() {}

    private record Channel(UUID owner, @Nullable UUID group, int network) {}
    record Listing(UUID world, long anchor, List<Offer> offers) {}
    private record Book(long published, Map<Channel, Listing> listings) {}
    private static final Map<World, Book> BOOKS = new WeakHashMap<>();

    @Nullable private static Channel channel(Freight station) {
        return station.locked() ? new Channel(station.owner(), station.stockGroup(), station.network()) : null;
    }

    /** Read each live link once, grouping by the same identity used for local withdrawals. */
    static void publish(World world, long[] positions) {
        if (world.getTick() % Math.max(1, world.getTps() / 2) != 0) return;
        if (Universe.get().getWorlds().size() < 2 || positions.length == 0) {
            synchronized (BOOKS) { BOOKS.remove(world); }
            return;
        }
        var channels = new HashMap<Channel, LongArrayList>();
        for (long pos : positions) {
            var link = FreightSystem.at(world, pos);
            if (link == null || link.kind() != Freight.LINK || !link.locked() || link.paused()) continue;
            channels.computeIfAbsent(channel(link), ignored -> new LongArrayList()).add(pos);
        }
        var listings = new HashMap<Channel, Listing>();
        var id = world.getWorldConfig().getUuid();
        channels.forEach((key, links) -> {
            long anchor = links.getLong(0);
            var items = StockNetwork.local(world, anchor, key.network, links.toLongArray());
            if (!items.isEmpty()) listings.put(key, new Listing(id, anchor, items));
        });
        synchronized (BOOKS) {
            if (listings.isEmpty()) BOOKS.remove(world);
            else BOOKS.put(world, new Book(System.nanoTime(), Map.copyOf(listings)));
        }
    }

    static List<Listing> others(World here, Freight source) {
        Channel key = channel(source);
        if (key == null) return List.of();
        var peers = new ArrayList<Listing>();
        long now = System.nanoTime();
        synchronized (BOOKS) {
            BOOKS.forEach((world, book) -> {
                if (world == here || now - book.published > 5_000_000_000L) return;
                var peer = book.listings.get(key);
                if (peer != null && Universe.get().getWorld(peer.world) == world) peers.add(peer);
            });
        }
        peers.sort(Comparator.comparing(Listing::world));
        return peers;
    }
}
