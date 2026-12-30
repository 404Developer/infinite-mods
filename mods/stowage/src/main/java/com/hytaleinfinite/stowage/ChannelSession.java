package com.hytaleinfinite.stowage;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A ledger write and Hytale's world and player saves are separate durability boundaries.
 * Record each changed channel before its first write of a session. An interrupted session
 * leaves those IDs unavailable until a matching stopped-server backup is restored. No
 * second copy of the stock is exposed, and untouched channels remain usable.
 * All calls run under the Channels monitor.
 */
final class ChannelSession {
    private static final String HEADER = "Stowage channels 1\n";
    private final Path path;
    private final Set<UUID> interrupted = new HashSet<>();
    private final Set<UUID> modified = new HashSet<>();
    private final byte[] original;
    private byte[] expected;

    ChannelSession(Path file, Channels.Reporter report) throws IOException {
        path = file.resolveSibling(file.getFileName() + ".session");
        original = expected = snapshot();
        if (original == null) return;
        String text = new String(original, StandardCharsets.US_ASCII);
        if (!text.startsWith(HEADER) || !text.endsWith("\n")) throw new IOException("Damaged channel session");
        for (var row : text.substring(HEADER.length()).lines().toList()) {
            var id = UUID.fromString(row);
            if (!id.toString().equals(row) || !interrupted.add(id)) throw new IOException("Bad channel session ID");
        }
        if (interrupted.isEmpty()) throw new IOException("Empty channel session");
        report.log(System.Logger.Level.WARNING,
            "Stowage closed " + interrupted.size() + " channel(s) after an interrupted save. "
            + "Restore Channels.bson with the matching worlds, players and plugin data. See " + path, null);
    }

    boolean held(UUID id) { return interrupted.contains(id); }

    private byte[] snapshot() throws IOException {
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid session file " + path);
        return Files.readAllBytes(path);
    }

    private void validate() throws IOException {
        if (!Arrays.equals(expected, snapshot())) throw new IOException("Channel session was changed externally");
    }

    void mark(Set<UUID> ids) throws IOException {
        if (modified.containsAll(ids)) return;
        if (ids.stream().anyMatch(this::held)) throw new IOException("Channel requires recovery");
        validate();
        var next = new HashSet<>(modified);
        next.addAll(interrupted);
        next.addAll(ids);
        var text = new StringBuilder(HEADER);
        next.stream().sorted().forEach(id -> text.append(id).append('\n'));
        byte[] encoded = text.toString().getBytes(StandardCharsets.US_ASCII);
        replace(path, ByteBuffer.wrap(encoded));
        expected = encoded;
        modified.addAll(ids);
    }

    void finish() throws IOException {
        if (modified.isEmpty()) return;
        validate();
        if (original == null) Files.delete(path);
        else replace(path, ByteBuffer.wrap(original));
    }

    static void replace(Path file, ByteBuffer data) throws IOException {
        Files.createDirectories(file.getParent());
        var temp = Files.createTempFile(file.getParent(), "Stowage-", ".tmp");
        try {
            try (var out = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                while (data.hasRemaining()) out.write(data);
                out.force(true);
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
