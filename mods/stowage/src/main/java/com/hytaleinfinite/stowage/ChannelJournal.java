package com.hytaleinfinite.stowage;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;

/**
 * Bounded redo evidence for an already receipted, dirty channel. The session
 * marker always reaches disk first. The journal is never an instruction to pay
 * an external endpoint after a restart. An inventory or machine may have saved
 * either side of the operation independently of our SYNC write.
 */
final class ChannelJournal {
    private static final int MAGIC = 0x53434a31; // SCJ1
    private static final int HASH = 32;
    private static final int HEADER = 4 + 4 + 8 + 16 + 16 + 8 + 8 + 1 + HASH + 4 + 4;
    private static final BsonDocumentCodec BSON = new BsonDocumentCodec();

    record Entry(UUID operation, UUID channel, long from, long to, boolean port) {
        String describe() {
            return operation + " / " + (port ? "port" : "inventory")
                + " / revision " + from + " to " + to;
        }
    }
    record Change(Entry entry, byte[] row, byte[] hash, int growth, ByteBuffer result) {}

    private final ChannelFiles.Part part;
    private final int limit;
    private long sequence;
    private byte[] tail;
    private boolean inherited, incomplete;
    private final Map<UUID, Entry> last = new HashMap<>();
    private final Map<UUID, ByteBuffer> proposed = new HashMap<>();

    ChannelJournal(ChannelFiles.Part part, int limit) {
        this.part = part;
        this.limit = limit;
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    private static void put(ByteBuffer out, UUID id) {
        out.putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
    }

    private static UUID id(ByteBuffer in) { return new UUID(in.getLong(), in.getLong()); }

    private static long revision(BsonDocument record) {
        return record.getDocument("Tray").getInt64("Revision").getValue();
    }

    private static ByteBuffer encoded(BsonDocument doc) {
        return new RawBsonDocument(doc, BSON).getByteBuffer().asNIO();
    }

    Change prepare(UUID channel, BsonDocument before, BsonDocument after, byte[] seal, boolean port) {
        var a = encoded(before);
        var b = encoded(after);
        long size = (long) HEADER + a.remaining() + b.remaining() + HASH;
        if (size > limit - part.length()) return null;
        var entry = new Entry(UUID.randomUUID(), channel, revision(before), revision(after), port);
        var out = ByteBuffer.allocate((int)size);
        out.putInt(MAGIC).putInt((int)size).putLong(sequence + 1);
        put(out, entry.operation);
        put(out, channel);
        out.putLong(entry.from).putLong(entry.to).put((byte)(port ? 1 : 0));
        out.put(tail == null ? digest().digest(seal) : tail);
        int growth = b.remaining() - a.remaining();
        var result = out.slice(HEADER + a.remaining(), b.remaining()).asReadOnlyBuffer();
        out.putInt(a.remaining()).putInt(b.remaining()).put(a).put(b);
        var sha = digest();
        sha.update(out.array(), 0, out.position());
        byte[] hash = sha.digest();
        out.put(hash);
        return new Change(entry, out.array(), hash, growth, result);
    }

    void check(boolean full) throws IOException { part.check(full); }
    void readBack() throws IOException { part.readBack(); }
    void release() throws IOException { part.release(); }
    boolean active() { return sequence != 0; }
    boolean present() { return part.bytes() != null; }
    int length() { return part.length(); }
    void append(Change change) throws IOException { part.append(change.row); }
    void undo(int previous) throws IOException { part.rewind(previous); }
    Entry last(UUID channel) { return last.get(channel); }
    boolean incomplete() { return incomplete; }

    void accepted(Change change) {
        tail = change.hash;
        sequence++;
        last.put(change.entry.channel, change.entry);
        proposed.put(change.entry.channel, change.result);
    }

    void confirm(Map<UUID,BsonDocument> records) throws IOException {
        for (var item : proposed.entrySet()) {
            if (!item.getValue().equals(encoded(records.get(item.getKey()))))
                throw new IOException("Unexpected channel image " + item.getKey());
        }
    }

    /** Keep interrupted records as operator evidence. Never attach a new run to them. */
    private void archive() throws IOException {
        var file = part.archive();
        System.getLogger(ChannelJournal.class.getName()).log(System.Logger.Level.WARNING,
            "Stowage retained interrupted channel evidence at " + file + ". Last records "
            + last.values().stream().limit(5).toList() + ". " + ChannelRecovery.BACKUP);
    }

    void preserve() throws IOException {
        if (inherited) {
            archive();
            inherited = false;
        }
    }

    void checkpointed(boolean hold) throws IOException {
        if (hold) archive();
        else {
            part.rewind(0);
            proposed.keySet().forEach(last::remove);
        }
        proposed.clear();
        tail = null;
        sequence = 0;
    }

    /** Read bounded checksummed rows solely for diagnostics. Reject a journal
     * restored alongside another checkpoint. A truncated tail never authorises
     * a payment or removes a hold. */
    void inspect(byte[] seal, Set<UUID> held, Map<UUID,BsonDocument> records) throws IOException {
        if (part.bytes() == null) return;
        if (seal == null || held.isEmpty()) throw new IOException("Journal without its dirty checkpoint");
        inherited = true;
        byte[] expected = digest().digest(seal);
        var in = ByteBuffer.wrap(part.bytes());
        var images = new HashMap<UUID,ByteBuffer>();
        var operations = new java.util.HashSet<UUID>();
        boolean linked = true;
        long index = 0;
        while (in.hasRemaining()) {
            int start = in.position();
            if (in.remaining() < HEADER) break;
            if (in.getInt() != MAGIC) throw new IOException("Unknown channel journal format");
            int length = in.getInt();
            if (length < HEADER + HASH || length > limit) throw new IOException("Invalid channel journal length");
            if (length > in.limit() - start) break;
            var hash = digest();
            hash.update(in.array(), start, length - HASH);
            byte[] actual = hash.digest();
            if (!Arrays.equals(actual, 0, HASH, in.array(), start + length - HASH, start + length))
                throw new IOException("Invalid channel journal checksum");
            if (in.getLong() != ++index) throw new IOException("Channel journal out of order");
            var operation = id(in);
            var channel = id(in);
            long from = in.getLong(), to = in.getLong();
            byte type = in.get();
            if (!operations.add(operation) || (type != 0 && type != 1))
                throw new IOException("Repeated operation or invalid payment type");
            var entry = new Entry(operation, channel, from, to, type == 1);
            byte[] parent = new byte[HASH];
            in.get(parent);
            if (!Arrays.equals(parent, expected)) {
                if (index != 1) throw new IOException("Broken channel journal chain");
                linked = false; // crash after checkpoint, before journal removal
            }
            expected = actual;
            int a = in.getInt(), b = in.getInt();
            if (a < 5 || b < 5 || (long)a + b + HEADER + HASH != length || !held.contains(entry.channel)
                    || !records.containsKey(entry.channel) || entry.from >= entry.to)
                throw new IOException("Journal row outside its held channel");
            var before = in.slice(in.position(), a);
            var after = in.slice(in.position() + a, b);
            var previous = images.put(entry.channel, after);
            if (previous == null && linked) previous = encoded(records.get(entry.channel));
            if (previous != null && !previous.equals(before)) throw new IOException("Channel before-image mismatch");
            last.put(entry.channel, entry);
            in.position(start + length);
        }
        incomplete = in.hasRemaining() || index == 0;
        if (!linked) {
            for (var image : images.entrySet()) {
                if (!image.getValue().equals(encoded(records.get(image.getKey()))))
                    throw new IOException("Channel journal checkpoint mismatch");
            }
        }
    }
}
