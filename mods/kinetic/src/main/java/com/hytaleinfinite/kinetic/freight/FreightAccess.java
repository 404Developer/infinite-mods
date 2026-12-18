package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javax.annotation.Nullable;

/**
 * World-thread freight controls for server plugins. Supply the authenticated player's UUID.
 * An endpoint belongs to the original station only. Reconnect after replacement, unload or loss of access.
 * No call loads a chunk. Do not cache across a world restart.
 */
public final class FreightAccess {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static ResourceType<EntityStore, Observers> observers;
    private final World world;
    private final int x, y, z;
    private final UUID user;
    private final Freight station;

    /** Addresses are empty for loose goods. No live inventory or writable item metadata leaves the station. */
    public record Entry(String item, int count, String destination) {}
    public record Snapshot(int kind, String address, int channel, boolean locked, boolean powered, String status,
                           boolean lastSuccess, List<Entry> contents, List<Freight.Stock> stock) {
        public Snapshot {
            contents = List.copyOf(contents);
            stock = List.copyOf(stock);
        }
    }

    /** A null previous value means initial delivery. A null current value closes the subscription. */
    public record Change(@Nullable Snapshot previous, @Nullable Snapshot current) {}

    public interface Subscription extends AutoCloseable {
        @Override void close();
    }

    private FreightAccess(World world, int x, int y, int z, UUID user, Freight station) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.user = user;
        this.station = station;
    }

    @Nullable public static FreightAccess connect(World world, int x, int y, int z, UUID user) {
        if (world == null || user == null || !world.isInThread()) return null;
        long pos = BlockPos.pack(x, y, z);
        if (x != BlockPos.x(pos) || y < 0 || y != BlockPos.y(pos) || z != BlockPos.z(pos)
            || !FreightSystem.loaded(world, pos)) return null;
        var machine = Freight.at(world, x, y, z);
        return machine == null || !machine.accessible(user) ? null : new FreightAccess(world, x, y, z, user, machine);
    }

    private boolean current() {
        return world.isInThread() && FreightSystem.loaded(world, BlockPos.pack(x, y, z))
            && Freight.at(world, x, y, z) == station && station.accessible(user);
    }

    /** Read state and stock counts, including queued parcels in their actual order. */
    @Nullable public Snapshot read() {
        return current() ? snapshot(null) : null;
    }

    private Snapshot snapshot(@Nullable List<Freight.Stock> previous) {
        var contents = new ArrayList<Entry>();
        for (var item : station.contents()) {
            contents.add(new Entry(item.getItemId(), item.getQuantity(), Parcel.box(item) ? Parcel.destination(item) : ""));
        }
        var stock = previous == null ? station.ledger(world, x, y, z) : previous;
        return new Snapshot(station.kind(), station.destination(), station.network(), station.locked(), station.powered(),
            station.status(), station.lastSuccess(), contents, stock);
    }

    /** Trigger a configured requester or an independent packager through its usual latch. */
    public boolean trigger() {
        return current() && FreightSystem.trigger(world, x, y, z);
    }

    /** Submit real orders to a stock link. The normal stock, queue, address and quantity rules apply. */
    public Freight.Shipment order(String destination, List<ItemStack> lines, boolean partial) {
        if (!current() || station.kind() != Freight.LINK) return new Freight.Shipment(0, "Link unavailable");
        if (destination == null || lines == null || lines.isEmpty() || !ShoppingListUse.validShipment(lines))
            return new Freight.Shipment(0, "Check the list");
        return station.dispatch(world, x, y, z, user, destination, List.copyOf(lines), partial);
    }

    /** Include other loaded worlds for private stock. The returned count reports confirmed packing. */
    public CompletableFuture<Freight.Shipment> orderAsync(String destination, List<ItemStack> lines, boolean partial) {
        if (!current() || station.kind() != Freight.LINK)
            return CompletableFuture.completedFuture(new Freight.Shipment(0, "Link unavailable"));
        if (destination == null || lines == null || lines.isEmpty() || !ShoppingListUse.validShipment(lines))
            return CompletableFuture.completedFuture(new Freight.Shipment(0, "Check the list"));
        return station.dispatchAsync(world, x, y, z, user, destination, List.copyOf(lines), partial);
    }

    /** Move a single sealed parcel out of an actual slot through a chosen side. */
    public boolean send(Direction side, ItemContainer source, short slot) {
        if (side == null || source == null || slot < 0 || slot >= source.getCapacity() || !current()) return false;
        var port = FreightPort.find(world, x, y, z, side);
        return port != null && port.canInsert() && Containers.move(source, slot, port, 1) == 1;
    }

    /** Subscribe on this world. Changes are coalesced at the end of a freight tick.
     * Stock counts refresh twice per second. Close the subscription when your plugin stops. */
    public Subscription watch(Consumer<Change> listener) {
        Objects.requireNonNull(listener);
        if (!current()) throw new IllegalStateException("Freight station unavailable");
        var watch = new Watch(this, listener);
        of(world).active.add(watch);
        return watch;
    }

    public static final class Observers implements Resource<EntityStore> {
        private final List<Watch> active = new ArrayList<>();
        @Override public Observers clone() { return new Observers(); }
    }

    private static final class Watch implements Subscription {
        final FreightAccess endpoint;
        final Consumer<Change> listener;
        Snapshot last;
        volatile boolean closed;

        Watch(FreightAccess endpoint, Consumer<Change> listener) {
            this.endpoint = endpoint;
            this.listener = listener;
        }

        @Override public void close() { closed = true; }

        void update(boolean count, IdentityHashMap<Freight, Snapshot> readings) {
            if (closed) return;
            if (!endpoint.current()) {
                closed = true;
                listener.accept(new Change(last, null));
                return;
            }
            var station = endpoint.station;
            boolean refresh = count || last == null || last.channel != station.network() || last.locked != station.locked();
            var next = readings.get(station);
            if (next == null || next.channel != station.network() || next.locked != station.locked() || last == null && !count) {
                next = endpoint.snapshot(refresh ? null : last.stock);
                readings.put(station, next);
            }
            if (!next.equals(last)) {
                var event = new Change(last, next);
                last = next;
                listener.accept(event);
            }
        }
    }

    static void setup(JavaPlugin plugin) {
        observers = plugin.getEntityStoreRegistry().registerResource(Observers.class, Observers::new);
    }

    private static Observers of(World world) {
        return world.getEntityStore().getStore().getResource(observers);
    }

    static void publish(World world) {
        var watches = of(world).active;
        if (watches.isEmpty()) return;
        var readings = new IdentityHashMap<Freight, Snapshot>();
        boolean count = world.getTick() % Math.max(1, world.getTps() / 2) == 0;
        // A callback can subscribe, close, or submit an order. Never call it midway through a transfer.
        for (var watch : List.copyOf(watches)) {
            try {
                watch.update(count, readings);
            } catch (RuntimeException | LinkageError failure) {
                watch.close();
                LOG.atWarning().withCause(failure).log("Closed a failing freight subscription");
            }
        }
        watches.removeIf(watch -> watch.closed);
    }
}
