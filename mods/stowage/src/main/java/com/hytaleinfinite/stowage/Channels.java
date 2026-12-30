package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;

/**
 * Server-wide authoritative trays. Published snapshots are immutable. A transaction writes one
 * complete BSON file, even when a controller changes several channels. No world is force-loaded.
 */
@SuppressWarnings("deprecation")
final class Channels {
    private Channels() {}
    static final KeyedCodec<String> SEAT = new KeyedCodec<>("StowageSeat", Codec.STRING);
    static final KeyedCodec<String> CODE = new KeyedCodec<>("StowageChannel", Codec.STRING);
    private static final BsonDocumentCodec BSON = new BsonDocumentCodec();
    @FunctionalInterface
    interface Reporter { void log(System.Logger.Level level, String message, Throwable error); }
    private static Reporter report;
    private static Path file;
    private static ChannelSession session;
    private static ChannelFiles files;
    private static boolean writing, fault, unavailable;
    private static Map<UUID, BsonDocument> records;
    private static final Map<UUID, Balance> active = new HashMap<>();

    static void register(StowagePlugin plugin) {
        ItemMetadataValidation.registerCodec(SEAT);
        ItemMetadataValidation.registerCodec(CODE);
        open(plugin.getDataDirectory().resolve("Channels.bson"));
        com.hytaleinfinite.api.Registrations.undo(Channels::close);
    }

    // Defer decoding until item and block assets are available. Never replace damaged data with a new bank.
    static void open(Path path) {
        open(path,System.getLogger(Channels.class.getName())::log);
    }

    static synchronized void open(Path path, Reporter reporter) {
        open(path, reporter, path == null ? null : new ChannelFiles());
    }

    static synchronized void open(Path path, Reporter reporter, ChannelFiles storage) {
        if (writing) throw new IllegalStateException("A channel checkout is in progress");
        report = java.util.Objects.requireNonNull(reporter);
        files = storage;
        file = path;
        session = null;
        writing = fault = unavailable = false;
        records = null;
        active.clear();
    }
    static synchronized void close() {
        if (writing) throw new IllegalStateException("A channel checkout is in progress");
        try {
            if (session != null && !fault) session.finish();
        } catch (IOException | RuntimeException failure) {
            report.log(System.Logger.Level.ERROR, "Could not end Stowage channel session. Keep the matching backup.", failure);
        } finally {
            open(null);
        }
    }

    static synchronized boolean held(String token) {
        var ticket = Ticket.read(token);
        return ticket != null && ready() && session.held(ticket.id);
    }

    private static boolean ready() {
        if (fault || writing || file == null) return false;
        if (records != null) {
            try {
                session.check(false);
                if (unavailable) session.check(true);
                unavailable = false;
                return true;
            } catch (IOException | RuntimeException bad) {
                if (!unavailable) report.log(System.Logger.Level.ERROR,
                    "Stowage channel files unavailable or changed. Transfers suspended.", bad);
                unavailable = true;
                return false;
            }
        }
        try {
            session = new ChannelSession(file, files);
            var entries = new LinkedHashMap<UUID, BsonDocument>();
            byte[] bytes = session.ledger();
            if (bytes != null) {
                var data = new RawBsonDocument(bytes).decode(BSON);
                session.verify(data.getInt32("Version").getValue(), report);
                if (data.size() != 2 || !ByteBuffer.wrap(bytes).equals(new RawBsonDocument(data, BSON).getByteBuffer().asNIO()))
                    throw new IOException("Unsupported or duplicate channel ledger fields");
                for (var pair : data.getDocument("Channels").entrySet()) {
                    var id = UUID.fromString(pair.getKey());
                    if (!id.toString().equals(pair.getKey()) || entries.put(id, pair.getValue().asDocument()) != null)
                        throw new IOException("Invalid or duplicate channel");
                }
            }
            records = entries;
            return true;
        } catch (IOException | RuntimeException e) {
            fault = true;
            report.log(System.Logger.Level.ERROR, "Cannot load Stowage channels. Preserving the original file.", e);
            return false;
        }
    }

    record Ticket(UUID id, UUID seat) {
        String encode() { return id + "/" + seat; }
        static Ticket read(String value) {
            if (value == null || value.length() != 73 || value.charAt(36) != '/') return null;
            try {
                return new Ticket(UUID.fromString(value.substring(0, 36)), UUID.fromString(value.substring(37)));
            } catch (IllegalArgumentException e) { return null; }
        }
    }

    record Balance(UUID owner, String kind, List<UUID> seats, Cabinet tray) {
        UUID id() { return tray.id(); }
        int capacity() { return StoreKind.ECHO.equals(kind) ? 64 : 2; }
        boolean primary(Ticket ticket) { return ticket != null && seats.getFirst().equals(ticket.seat); }
        Balance change(Cabinet next) { return new Balance(owner, kind, seats, next); }
        Balance members(List<UUID> ids) {
            // Revoke pending transactions even when the visible item count is unchanged.
            var next = tray.clone();
            next.touch();
            return new Balance(owner, kind, List.copyOf(ids), next);
        }
        BsonDocument encode() {
            var list = new BsonArray();
            for (var id : seats) list.add(new BsonString(id.toString()));
            return new BsonDocument("Owner", new BsonString(owner.toString())).append("Kind", new BsonString(kind))
                .append("Seats", list).append("Tray", Cabinet.CODEC.encode(tray));
        }
        static Balance read(UUID id, BsonDocument raw) {
            var owner = UUID.fromString(raw.getString("Owner").getValue());
            var kind = raw.getString("Kind").getValue();
            var seats = raw.getArray("Seats").stream().map(v -> UUID.fromString(v.asString().getValue())).toList();
            var tray = Cabinet.CODEC.decode(raw.getDocument("Tray"));
            var balance = new Balance(owner, kind, seats, tray);
            if (!id.equals(tray.id()) || tray.channel() || !tray.intact() || tray.spec() != schema(kind) || tray.partner() != null
                    || seats.isEmpty() || seats.size() > balance.capacity() || new HashSet<>(seats).size() != seats.size()
                    || !balance.encode().equals(raw)) throw new IllegalArgumentException("Unrecognised channel or incomplete tray");
            // ParcelHandlers compares keys by reference. Preserve the live UUID object across
            // decoded snapshots after verifying its value against the persisted identity.
            tray.id = id;
            tray.shared = true;
            return balance;
        }
    }
    static StoreKind schema(String kind) {
        if (StoreKind.ECHO.equals(kind)) return StoreKind.of(Cabinet.DRAWER);
        var canvas = PackCanvas.SHELLS.get(kind);
        if (canvas != null) {
            if (canvas.grade() == StoreKind.TIERS.size()-1) return StoreKind.PACK_120;
            return StoreKind.of("Stowage_" + StoreKind.TIERS.get(canvas.grade()) + "_Chest");
        }
        var store = StoreKind.of(kind);
        if (store == null || store == StoreKind.PACK_120) return null;
        return switch (store.family()) {
            case CHEST, BARREL, DRAWER, LIMITED -> store;
            default -> null;
        };
    }
    static boolean compatible(Cabinet shell) {
        if (!shell.available() || shell.partner() != null || schema(shell.spec().id()) == null || shell.displaySlot() >= 0
                || shell.bulk() || shell.fitted() || !shell.fittings().vacant() || !shell.contents().isEmpty()) return false;
        if (shell.plan() != null) for (int i = 0; i < shell.slots(); i++) {
            if (shell.reserved(i) || shell.excluded(i) || shell.remembered(i) != null) return false;
        }
        for (int i = 0; i < shell.spec().compartments(); i++) if (shell.locked(i)) return false;
        return true;
    }
    static boolean bound(ItemStack item) {
        return !ItemStack.isEmpty(item) && item.getMetadata() != null && item.getMetadata().containsKey("StowageSeat");
    }
    static String token(ItemStack item) {
        try { return bound(item) ? item.getFromMetadataOrNull(SEAT) : null; }
        catch (RuntimeException e) { return null; }
    }
    static Pack emptyBag(ItemStack item) {
        if (!Pack.isPack(item)) return null;
        var bag = Pack.read(bound(item) ? item.withMetadata(SEAT, null) : item);
        if (bag == null || !Containers.stacks(bag.items()).isEmpty() || !Containers.stacks(bag.sockets()).isEmpty()
                || !Containers.stacks(bag.targets()).isEmpty() || bag.items().getCapacity() != schema(item.getItemId()).capacity()) return null;
        for (int i = 0; i < bag.items().getCapacity(); i++) if (bag.protectedSlot(i)) return null;
        return bag;
    }
    static boolean validBag(ItemStack item) {
        if (!bound(item)) return false;
        var ticket = Ticket.read(token(item));
        var bag = emptyBag(item);
        return ticket != null && bag != null && bag.id().equals(ticket.seat);
    }
    static synchronized Balance get(UUID id) {
        if (id == null || !ready() || session.held(id)) return null;
        var raw = records.get(id);
        if (raw == null) return null;
        try {
            return active.computeIfAbsent(id, key -> Balance.read(key, raw));
        } catch (RuntimeException bad) {
            fault = true;
            report.log(System.Logger.Level.ERROR, "Invalid Stowage channel " + id + ". Bank locked for recovery.", bad);
            return null;
        }
    }
    static Balance resolve(String kind, String token) {
        var ticket = Ticket.read(token);
        var balance = ticket == null ? null : get(ticket.id);
        return balance != null && kind.equals(balance.kind) && balance.seats.contains(ticket.seat) ? balance : null;
    }
    static Cabinet stock(Cabinet shell) {
        if (!shell.channel()) return shell;
        var balance = resolve(shell.spec().id(), shell.ticket());
        return balance == null ? null : balance.tray;
    }

    interface WriteSeat { boolean set(String token); }

    static synchronized String join(UUID actor, String kind, UUID seat, UUID marked, WriteSeat save) {
        if (!ready() || schema(kind) == null) return "Channel storage offline or incompatible.";
        Balance next;
        if (marked == null) {
            var tray = Cabinet.CODEC.decode(new BsonDocument("Kind", new BsonString(schema(kind).id())));
            tray.id = UUID.randomUUID();
            tray.shared = true;
            next = new Balance(actor, kind, List.of(seat), tray);
        } else {
            var existing = get(marked);
            if (existing == null || !actor.equals(existing.owner)) return "Unknown or private channel.";
            if (!existing.kind.equals(kind)) return "Choose the same model and tier.";
            if (existing.seats.size() >= existing.capacity()) return "This channel has no spare places.";
            if (existing.seats.contains(seat)) return "This endpoint is already present.";
            var seats = new ArrayList<>(existing.seats);
            seats.add(seat);
            next = existing.members(seats);
        }
        var ticket = new Ticket(next.id(), seat);
        return publish(Map.of(next.id(), next), () -> save.set(ticket.encode()))
            ? marked == null ? "Primary created. Copy its code with your tool." : "Joined the channel."
            : "Could not save. Nothing linked.";
    }

    static synchronized String leave(UUID actor, String kind, String token, boolean reset, WriteSeat save) {
        var seat = Ticket.read(token);
        var current = resolve(kind, token);
        if (current == null || !actor.equals(current.owner)) return "Only the channel owner can change this link.";
        if (!current.tray.contents().isEmpty()) return "Empty the channel before changing its members.";
        if (reset && !current.primary(seat)) return "Reset from the primary endpoint.";
        if (!reset && current.primary(seat) && current.seats.size() > 1) return "Remove the other views or reset from the primary.";
        var members = new ArrayList<>(current.seats);
        members.remove(seat.seat);
        var updates = new HashMap<UUID, Balance>();
        updates.put(current.id(), reset || members.isEmpty() ? null : current.members(members));
        return publish(updates, () -> save.set(null)) ? "Channel link cleared." : "Could not clear this link.";
    }

    static synchronized boolean replace(Cabinet before, Cabinet next) {
        return before.shared && commit(List.of(before), List.of(next), () -> true);
    }
    static synchronized boolean commit(List<Cabinet> before, List<Cabinet> after, BooleanSupplier pay) {
        if (writing || before.size() != after.size()) return false;
        boolean local = false;
        var seen = new HashSet<UUID>();
        var changes = new LinkedHashMap<UUID, Balance>();
        for (int i = 0; i < before.size(); i++) {
            var old = before.get(i);
            var next = after.get(i);
            if (!old.shared) {
                if (old.revision() != next.revision()) local = true;
                continue;
            }
            var now = get(old.id());
            if (now == null || now.tray != old || !seen.add(old.id())) return false;
            if (old.revision() == next.revision()) continue;
            if (!next.shared || !old.id().equals(next.id()) || !next.intact() || next.spec() != old.spec()) return false;
            changes.put(old.id(), now.change(next));
        }
        return changes.isEmpty() ? local && pay.getAsBoolean() : publish(changes, pay);
    }

    private static boolean publish(Map<UUID, Balance> changes, BooleanSupplier pay) {
        if (!ready()) return false;
        writing = true;
        boolean[] accepted = {false};
        try {
            var next = new LinkedHashMap<>(records);
            var checked = new HashMap<UUID, Balance>();
            for (var entry : changes.entrySet()) {
                if (entry.getValue() == null) next.remove(entry.getKey());
                else {
                    var raw = entry.getValue().encode();
                    if (unchanged(records.get(entry.getKey()), raw)) return false;
                    // Publish the validated snapshot. Never keep a caller-owned, mutable trial.
                    checked.put(entry.getKey(), Balance.read(entry.getKey(), raw));
                    next.put(entry.getKey(), raw);
                }
            }
            if (!session.save(encode(next), changes.keySet(), () -> accepted[0] = pay.getAsBoolean())) return false;
            records = next;
            changes.forEach((id, view) -> {
                if (view == null) active.remove(id);
                else active.put(id, checked.get(id));
            });
            return true;
        } catch (IOException | RuntimeException failed) {
            if (session.uncertain() || accepted[0]) fault = true;
            report.log(System.Logger.Level.ERROR, fault
                ? "Stowage channel settlement uncertain. Bank locked for recovery."
                : "Stowage channel transaction failed.", failed);
            // Never invite a retry when the inventory already confirmed its side of the exchange.
            return accepted[0];
        } finally {
            if (session.uncertain()) fault = true;
            writing = false;
        }
    }

    // A trial can move stock out and back, bumping just the local revision. That is not a payment.
    private static boolean unchanged(BsonDocument old, BsonDocument next) {
        if (old == null || !old.getArray("Seats").equals(next.getArray("Seats"))) return false;
        var a = old.getDocument("Tray");
        var b = next.getDocument("Tray");
        if (a.size() != b.size()) return false;
        for (var field : a.entrySet()) {
            if (!field.getKey().equals("Revision") && !field.getValue().equals(b.get(field.getKey()))) return false;
        }
        return true;
    }

    private static byte[] encode(Map<UUID, BsonDocument> entries) throws IOException {
        var all = new BsonDocument();
        entries.forEach((id, raw) -> all.append(id.toString(), raw));
        var root = new BsonDocument("Version", new BsonInt32(2)).append("Channels", all);
        var data = new RawBsonDocument(root, BSON).getByteBuffer().asNIO();
        if (data.remaining() > files.ledgerLimit()) throw new IOException("Channel ledger exceeds the server memory budget");
        byte[] bytes = new byte[data.remaining()];
        data.get(bytes);
        return bytes;
    }
    static synchronized boolean retired(String token) {
        var ticket = Ticket.read(token);
        if (ticket == null || !ready() || session.ledger() == null) return false;
        var current = get(ticket.id);
        return !fault && !unavailable && !session.held(ticket.id) && (current == null || !current.seats.contains(ticket.seat));
    }
}
