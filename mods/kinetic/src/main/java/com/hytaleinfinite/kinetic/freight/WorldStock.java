package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.kinetic.freight.Freight.Demand;
import com.hytaleinfinite.kinetic.freight.Freight.Offer;
import com.hytaleinfinite.kinetic.freight.StockNetwork.Dispatch;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;

/** Share read-only listings. Inventory ports, components and reservations never cross world threads. */
final class WorldStock {
    private WorldStock() {}

    private record Channel(UUID owner, @Nullable UUID group, int network) {}
    record Listing(UUID world, long anchor, List<Offer> offers) {}
    private record Book(long published, Map<Channel, Listing> listings) {}
    private static final WorldCache<Book> BOOKS = new WorldCache<>();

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

    /** A listing is only a hint. The chosen world must be able to fill a complete order on its own.
     * Never retry an uncertain withdrawal in a second world. Parcels leave the real supplying presses. */
    static CompletableFuture<Dispatch> fallback(World here, long pos, Freight source, String address,
                                                 List<ItemStack> lines, boolean partial, Dispatch local) {
        return fallback(here, pos, source, address, lines, partial, local, null);
    }

    static CompletableFuture<Dispatch> fallback(World here, long pos, Freight source, String address,
                                                 List<ItemStack> lines, boolean partial, Dispatch local, CraftOrder craft) {
        Channel key = channel(source);
        if (key == null || local.items() != 0 || !StockNetwork.SHORTAGE.equals(local.problem())
                || source.reserving || !ShoppingListUse.validShipment(lines)) return CompletableFuture.completedFuture(local);
        for (var listing : others(here, source)) {
            if (craft != null && craft.available(listing.offers) < (partial ? 1 : craft.count())) continue;
            int available = 0;
            for (var line : lines) {
                if (listing.offers.stream().anyMatch(o -> StockNetwork.matches(line, o.sample())
                    && (partial || o.count() >= line.getQuantity()))) available++;
            }
            if (available == 0 || !partial && available != lines.size()) continue;
            World remote = Universe.get().getWorld(listing.world);
            if (remote == null || remote == here) continue;
            var demand = source.kind() == Freight.REQUESTER ? Demand.REQUESTER : Demand.PLAYER;
            var result = new CompletableFuture<Dispatch>();
            var claimed = new AtomicBoolean();
            source.reserving = true;
            List<ItemStack> order = List.copyOf(lines);
            try {
                remote.execute(() -> {
                    if (!claimed.compareAndSet(false, true)) return;
                    try {
                        var link = FreightSystem.at(remote, listing.anchor);
                        if (Universe.get().getWorld(listing.world) != remote || link == null
                                || link.kind() != Freight.LINK || link.paused() || !key.equals(channel(link))) {
                            result.complete(new Dispatch("Supply link changed"));
                            return;
                        }
                        var sent = craft == null
                            ? StockNetwork.fulfil(remote, listing.anchor, key.network, address, order, null, "", partial, null, demand)
                            : StockNetwork.crafts(remote, listing.anchor, key.network, address, craft, demand, partial);
                        result.complete(sent);
                    } catch (RuntimeException failure) {
                        result.completeExceptionally(failure);
                    }
                });
            } catch (RuntimeException unavailable) {
                if (claimed.compareAndSet(false, true)) result.complete(new Dispatch("Supply world unavailable"));
            }
            // A world may stop after accepting the task. Expire only work that has not started.
            CompletableFuture.delayedExecutor(5, TimeUnit.SECONDS).execute(() -> {
                if (claimed.compareAndSet(false, true)) result.complete(new Dispatch("Supply world unavailable"));
            });
            return result.handleAsync((sent, error) -> {
                source.reserving = false;
                if (error != null) return new Dispatch("Check the supplying press");
                if (sent.items() > 0 && source.kind() == Freight.LINK && FreightSystem.at(here, pos) == source) {
                    source.start();
                    FreightSystem.changed(here, pos);
                }
                return sent;
            }, here);
        }
        return CompletableFuture.completedFuture(local);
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
