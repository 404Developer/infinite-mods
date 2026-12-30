package com.hytaleinfinite.stowage;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.Objects;

/** Filesystem operations for one bank. All temporary files stay beside the destination. */
class ChannelFiles {
    private final ByteBuffer buffer = ByteBuffer.allocate(16 * 1024);

    // Leave room for the decoded records, staging and the rest of the server. An interrupted
    // session expands into UUID sets. Even on large heaps do not allocate from a giant marker.
    int markerLimit() { return (int) Math.min(64L << 20, Runtime.getRuntime().maxMemory() / 128); }
    int ledgerLimit() { return (int) Math.min(Integer.MAX_VALUE - 8, Runtime.getRuntime().maxMemory() / 16); }
    long nanos() { return System.nanoTime(); }

    record Stamp(long length, FileTime modified, FileTime created, Object key) {}

    private static Stamp stamp(Path file) throws IOException {
        try {
            var attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile()) throw new IOException("Not a regular channel file " + file);
            return new Stamp(attributes.size(), attributes.lastModifiedTime(), attributes.creationTime(), attributes.fileKey());
        } catch (NoSuchFileException absent) {
            return null;
        }
    }

    /** A preview only needs three attribute queries. Always compare actual bytes at checkout. */
    final class Part {
        final Path file;
        private Stamp last, rejected;
        private long retry;
        private byte[] bytes;

        Part(Path file, int limit, boolean bson) throws IOException {
            this.file = file;
            last = stamp(file);
            if (last != null) {
                if (last.length > limit) throw new IOException("Channel file too large " + file);
                try (var in = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                    // A truncated or oversized ledger must not dictate an allocation from file size alone.
                    if (bson) {
                        var header = ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                        while (header.hasRemaining()) if (in.read(header) <= 0) throw changed(file);
                        if (last.length < 5 || header.getInt(0) != last.length) throw changed(file);
                        in.position(0);
                    }
                    bytes = new byte[(int) last.length];
                    var data = ByteBuffer.wrap(bytes);
                    while (data.hasRemaining()) if (in.read(data) <= 0) throw changed(file);
                }
                if (!last.equals(stamp(file))) throw changed(file);
            }
        }

        byte[] bytes() { return bytes; }

        void check(boolean full) throws IOException {
            var now = stamp(file);
            if (bytes == null ? now != null : now == null || now.length != bytes.length) throw changed(file);
            if (now != null && (full || !now.equals(last))) {
                // A busy route may ask hundreds of times about the same damaged ledger. Retry a
                // fresh version immediately, and periodically recheck an unchanged failed stamp.
                if (!full && now.equals(rejected) && nanos() - retry < 0) throw changed(file);
                last = null;
                try {
                    compare(file, bytes);
                    if (!now.equals(stamp(file))) throw changed(file);
                    last = now;
                    rejected = null;
                } catch (IOException damaged) {
                    rejected = now;
                    retry = nanos() + 250_000_000L;
                    throw damaged;
                }
            }
        }
    }

    private static IOException changed(Path file) {
        return new IOException("Channel file changed externally " + file);
    }

    void compare(Path file, byte[] expected) throws IOException {
        try (var in = FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            if (in.size() != expected.length) throw changed(file);
            int at = 0;
            while (at < expected.length) {
                buffer.clear();
                buffer.limit(Math.min(buffer.capacity(), expected.length - at));
                int n = in.read(buffer);
                if (n <= 0 || !Arrays.equals(buffer.array(), 0, n, expected, at, at + n)) throw changed(file);
                at += n;
            }
        }
    }

    // Package scope permits a test filesystem to fail a particular operation without disk pressure.
    void write(Path target, FileChannel output, ByteBuffer source) throws IOException {
        while (source.hasRemaining()) {
            if (output.write(source) <= 0) throw new IOException("Short write preparing " + target);
        }
    }

    void replace(Path source, Path target) throws IOException {
        if (source == null) Files.delete(target);
        else Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    // A hard link retains the previous inode without copying a large ledger or flushing its
    // unchanged bytes a second time. Unsupported filesystems use a separately forced copy.
    boolean link(Path existing, Path backup) {
        try {
            Files.createLink(backup, existing);
            return true;
        } catch (IOException | UnsupportedOperationException unavailable) {
            return false;
        }
    }

    private Path backup(Path file, byte[] content) throws IOException {
        if (content == null) return null;
        var previous = file.resolveSibling("Stowage-" + java.util.UUID.randomUUID() + ".tmp");
        return link(file, previous) ? previous : stage(file, content);
    }

    private Path stage(Path file, byte[] content) throws IOException {
        if (content == null) return null;
        var temp = Files.createTempFile(file.getParent(), "Stowage-", ".tmp");
        boolean ready = false;
        try {
            try (var output = FileChannel.open(temp, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                write(file, output, ByteBuffer.wrap(content).asReadOnlyBuffer());
                if (output.size() != content.length) throw new IOException("Incomplete write preparing " + file);
                output.force(true);
            }
            ready = true;
            return temp;
        } finally {
            if (!ready) Files.deleteIfExists(temp);
        }
    }

    /** Prepare both directions before touching any live path or requesting an inventory payment. */
    final class Change implements AutoCloseable {
        private final Part part;
        private final byte[] before, after;
        private Path incoming, previous;
        private boolean installed;

        Change(Part part, byte[] after) {
            this.part = part;
            this.before = part.bytes;
            this.after = after;
        }

        void prepare() throws IOException {
            if (Arrays.equals(before, after)) return;
            incoming = stage(part.file, after);
            previous = backup(part.file, before);
        }

        void install() throws IOException {
            if (incoming == null && previous == null) return;
            if (!Objects.equals(part.last, stamp(part.file))) throw changed(part.file);
            replace(incoming, part.file);
            installed = true;
            incoming = null;
            part.bytes = after;
            part.last = null;
        }

        void undo() throws IOException {
            if (!installed) return;
            part.check(true);
            if (previous != null) compare(previous, before);
            replace(previous, part.file);
            previous = null;
            part.bytes = before;
            part.last = null;
        }

        @Override public void close() throws IOException {
            try {
                if (incoming != null) Files.deleteIfExists(incoming);
            } finally {
                if (previous != null) Files.deleteIfExists(previous);
            }
        }
    }
}
