package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.freight.Freight.MAIL_SLOTS;
import static com.hytaleinfinite.kinetic.freight.Freight.POSTBOX;

/** Per-world mail for known unloaded Postboxes. No chunk tickets or inventory proxies. */
public final class PostOffice implements Resource<ChunkStore> {
    private static ResourceType<ChunkStore, PostOffice> type;

    private static final class Tray {
        static final BuilderCodec<Tray> CODEC = BuilderCodec.builder(Tray.class, Tray::new)
            .append(new KeyedCodec<>("Position", Codec.LONG), (t, v) -> t.pos = v, t -> t.pos)
            .documentation("Exact location of this Postbox.").add()
            .append(new KeyedCodec<>("Destination", Codec.STRING), (t, v) -> t.address = Parcel.clean(v), t -> t.address)
            .documentation("Last known address or address pattern.").add()
            .append(new KeyedCodec<>("Paused", Codec.BOOLEAN), (t, v) -> t.paused = v, t -> t.paused)
            .documentation("Whether this Postbox last had a signal.").add()
            .append(new KeyedCodec<>("OutgoingAddresses", Codec.STRING_ARRAY), (t, values) -> {
                if (values.length > MAIL_SLOTS) throw new IllegalArgumentException("Mail tray too large");
                for (var value : values) if (!Parcel.clean(value).isEmpty()) t.addresses.add(value);
            }, t -> t.addresses.isEmpty() ? null : t.addresses.toArray(String[]::new))
            .documentation("Address hints for train routing. The actual outgoing parcels stay in the Postbox.").add()
            .append(new KeyedCodec<>("Pending", new ArrayCodec<>(ItemStack.CODEC, n -> {
                if (n > MAIL_SLOTS) throw new IllegalArgumentException("Mail tray too large");
                return new ItemStack[n];
            })), (t, boxes) -> {
                for (var box : boxes) if (!ItemStack.isEmpty(box)) t.pending.add(box);
            }, t -> t.pending.isEmpty() ? null : t.pending.toArray(ItemStack[]::new))
            .documentation("Mail received while the section was away.").add()
            .build();

        long pos;
        String address = "";
        boolean paused;
        final List<ItemStack> pending = new ArrayList<>();
        final List<String> addresses = new ArrayList<>();
    }

    public static final BuilderCodec<PostOffice> CODEC = BuilderCodec.builder(PostOffice.class, PostOffice::new)
        .append(new KeyedCodec<>("Postboxes", new ArrayCodec<>(Tray.CODEC, Tray[]::new)), (p, v) -> {
            for (var tray : v) p.trays.put(tray.pos, tray);
        }, p -> p.trays.values().toArray(Tray[]::new))
        .documentation("Postbox directory and delivery buffers for this world.").add()
        .append(new KeyedCodec<>("Flights", Codec.LONG_ARRAY), (p, pairs) -> {
            for (int i = 1; i < pairs.length; i += 2) p.flights.put(pairs[i - 1], pairs[i]);
        }, PostOffice::routes).documentation("Delivery ports and their target postboxes, including sleeping senders.").add()
        .build();

    private final Long2ObjectOpenHashMap<Tray> trays = new Long2ObjectOpenHashMap<>();
    private final Long2LongOpenHashMap flights = new Long2LongOpenHashMap();

    private long[] routes() {
        var pairs = new long[flights.size() * 2];
        int n = 0;
        for (var route : flights.long2LongEntrySet()) {
            pairs[n++] = route.getLongKey();
            pairs[n++] = route.getLongValue();
        }
        return pairs;
    }

    void route(long origin, Freight port) {
        if (port.flight > 0) flights.put(origin, port.target);
        else flights.remove(origin);
    }

    /** A flight retains its parcel at the sender. Do not detach the destination during a trip. */
    boolean availableSite(World world, long pos) {
        if (waiting(pos) != 0) return false;
        for (var entry : flights.long2LongEntrySet()) {
            if (entry.getLongValue() != pos) continue;
            long origin = entry.getLongKey();
            if (!FreightSystem.loaded(world, origin)) return false;
            var port = FreightSystem.at(world, origin);
            if (port != null && port.flight > 0 && port.target == pos) return false;
        }
        return true;
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(PostOffice.class, "KineticPostOffice", CODEC);
    }

    public static PostOffice of(World world) { return world.getChunkStore().getStore().getResource(type); }

    @Override public PostOffice clone() {
        var copy = new PostOffice();
        copy.flights.putAll(flights);
        for (var tray : trays.values()) {
            var next = new Tray();
            next.pos = tray.pos;
            next.address = tray.address;
            next.paused = tray.paused;
            next.pending.addAll(tray.pending);
            next.addresses.addAll(tray.addresses);
            copy.trays.put(next.pos, next);
        }
        return copy;
    }

    public boolean hasPostboxes() { return !trays.isEmpty(); }
    public boolean known(long pos) { return trays.containsKey(pos); }

    public int waiting(long pos) {
        var tray = trays.get(pos);
        return tray == null ? 0 : tray.pending.size();
    }

    private Tray record(long pos, Freight box) {
        var tray = trays.computeIfAbsent(pos, (long key) -> new Tray());
        tray.pos = pos;
        tray.address = box.destination();
        tray.paused = box.powered();
        tray.addresses.clear();
        return tray;
    }

    void update(World world, long pos, Freight box) {
        var tray = record(pos, box);
        if (tray.paused || tray.pending.isEmpty()) return;
        // Accepted while offline. Retuning an inbox cannot erase already delivered packages.
        var receiver = new FreightPort(world, pos, box, null);
        while (!tray.pending.isEmpty() && box.cargo.size() < MAIL_SLOTS) {
            receiver.receive(tray.pending.removeFirst());
        }
    }

    /** Prefer a loaded match of equal specificity. Tie-break unloaded matches by distance and position. */
    @Nullable Long remote(World world, long origin, String address, int best) {
        long range = FreightSystem.deliveryRange();
        long distance = range * range;
        Long found = null;
        for (var tray : trays.values()) {
            long d = FreightSystem.distanceSquared(tray.pos, origin);
            if (d > range * range || tray.paused || tray.pending.size() == MAIL_SLOTS
                    || FreightSystem.loaded(world, tray.pos)) continue;
            int rank = Parcel.rank(tray.address, address);
            if (rank < 0 || rank > best || rank == best && (found == null || d > distance || d == distance && tray.pos >= found))
                continue;
            best = rank;
            distance = d;
            found = tray.pos;
        }
        return found;
    }

    public boolean outgoing(long pos, String filter) {
        var tray = trays.get(pos);
        if (tray == null || tray.paused) return false;
        for (var address : tray.addresses) if (Parcel.matches(filter, address)) return true;
        return false;
    }

    @Nullable public static String offlineAddress(World world, long pos) {
        if (FreightSystem.loaded(world, pos)) return null;
        var tray = of(world).trays.get(pos);
        return tray == null || tray.paused || tray.address.isEmpty() ? null : tray.address;
    }

    /** A route probe carries only an address. Recheck the real sealed parcel on arrival. */
    public static boolean canReceive(World world, long pos, String address) {
        if (!FreightSystem.loaded(world, pos)) return available(of(world).trays.get(pos), address);
        var box = FreightSystem.at(world, pos);
        if (box == null || box.kind() != POSTBOX) return false;
        var port = new FreightPort(world, pos, box, null);
        return port.canInsert() && port.acceptsMail(address);
    }

    private static boolean available(@Nullable Tray tray, String address) {
        return tray != null && !tray.paused && tray.pending.size() < MAIL_SLOTS && Parcel.matches(tray.address, address);
    }

    /** Return true only for a single complete transfer, or a simulation of that transfer. */
    public static boolean receive(World world, long pos, ItemStack item, boolean simulate) {
        if (FreightSystem.loaded(world, pos)) {
            var box = FreightSystem.at(world, pos);
            return box != null && box.kind() == POSTBOX && new FreightPort(world, pos, box, null).insert(item, simulate) == 1;
        }
        var tray = of(world).trays.get(pos);
        if (!available(tray, Parcel.destination(item)) || Parcel.contents(item).isEmpty()) return false;
        if (!simulate) tray.pending.add(item);
        return true;
    }

    static final class Tracker extends BlockTracker {
        Tracker() { super(Freight.type); }
        @Override
        public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                                  @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            super.onEntityAdded(ref, reason, store, buffer);
            var station = buffer.getComponent(ref, Freight.type);
            if (station == null) return;
            station.initializeGroup();
            if (station.kind() == Freight.PORT) {
                var at = BlockEntities.position(ref, buffer);
                if (at != null) buffer.getResource(PostOffice.type).route(pack(at.x, at.y, at.z), station);
            }
            if (station.kind() == POSTBOX) {
                var at = BlockEntities.position(ref, buffer);
                if (at != null) buffer.getResource(PostOffice.type).record(pack(at.x, at.y, at.z), station);
            }
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                  @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            super.onEntityRemove(ref, reason, store, buffer);
            var f = buffer.getComponent(ref, Freight.type);
            if (f != null && f.kind() == Freight.PORT) {
                var at = BlockEntities.position(ref, buffer);
                if (at == null) return;
                long origin = pack(at.x, at.y, at.z);
                var office = buffer.getResource(PostOffice.type);
                if (reason == RemoveReason.REMOVE) office.flights.remove(origin);
                else office.route(origin, f);
                return;
            }
            if (f == null || f.kind() != POSTBOX && f.kind() != Freight.LINK) return;
            var at = BlockEntities.position(ref, buffer);
            if (at == null) return;
            long pos = pack(at.x, at.y, at.z);
            if (f.kind() == Freight.LINK) {
                if (reason == RemoveReason.REMOVE) StockDirectory.forget(buffer, pos);
                return;
            }
            var office = buffer.getResource(PostOffice.type);
            if (reason != RemoveReason.REMOVE) {
                var tray = office.record(pos, f);
                if (f.acceptsPickup(true)) {
                    for (var item : f.outgoing) tray.addresses.add(Parcel.destination(item));
                }
                return;
            }
            var tray = office.trays.remove(pos);
            if (tray == null || tray.pending.isEmpty()) return;
            var world = buffer.getExternalData().getWorld();
            world.execute(() -> DroppedItems.scatter(world, x(pos), y(pos), z(pos), tray.pending));
        }
    }
}
