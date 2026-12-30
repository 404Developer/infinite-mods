package com.hytaleinfinite.stowage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * The server can save player inventories and worlds at different times. Before checkout, persist
 * the affected IDs and bind their exact marker to this ledger in a small, independent receipt.
 * Losing any one file must never look like a clean shutdown. No receipt contains inventory data.
 * All operations run under the Channels monitor.
 */
final class ChannelSession {
    private static final String HEADER = "Stowage channels 1\n";
    private static final int ROW = 37; // Canonical UUID and line feed.
    private static final String SEAL = "Stowage receipt 1\n";
    private final ChannelFiles files;
    private final ChannelFiles.Part ledger, marker, receipt;
    private final Set<UUID> interrupted = new HashSet<>();
    private final Set<UUID> modified = new HashSet<>();
    private final byte[] original;
    private boolean uncertain;

    ChannelSession(Path path, ChannelFiles files) throws IOException {
        this.files = files;
        var file = path.toAbsolutePath();
        receipt = files.new Part(file.resolveSibling(file.getFileName() + ".receipt"), SEAL.length() + 130, false);
        ledger = files.new Part(file, files.ledgerLimit(), true);
        marker = files.new Part(file.resolveSibling(file.getFileName() + ".session"), files.markerLimit(), false);
        original = marker.bytes();
        if (ledger.bytes() == null && (original != null || receipt.bytes() != null)) {
            throw new IOException("Missing channel ledger");
        }
        if (receipt.bytes() != null && !Arrays.equals(receipt.bytes(), receipt(ledger.bytes(), original))) {
            throw new IOException("Mismatched Stowage channel checkpoint");
        }
        if (original == null) return;
        String text = new String(original, StandardCharsets.US_ASCII);
        if (!text.startsWith(HEADER) || !text.endsWith("\n")) throw new IOException("Damaged channel session");
        for (int i = HEADER.length(); i < text.length(); i += ROW) {
            if (i + 36 >= text.length() || text.charAt(i + 36) != '\n') throw new IOException("Bad channel session row");
            var row = text.substring(i, i + 36);
            var id = UUID.fromString(row);
            if (!id.toString().equals(row) || !interrupted.add(id)) throw new IOException("Bad channel session ID");
        }
        if (interrupted.isEmpty()) throw new IOException("Empty channel session");
    }

    byte[] ledger() { return ledger.bytes(); }
    boolean held(UUID id) { return interrupted.contains(id); }
    boolean uncertain() { return uncertain; }

    void verify(int version, Channels.Reporter report) throws IOException {
        // A version 1 save predates receipts. It migrates on the first accepted edit only.
        if (version != (receipt.bytes() == null ? 1 : 2)) {
            throw new IOException("Unsupported or incomplete Stowage channel checkpoint");
        }
        check(false);
        if (!interrupted.isEmpty()) report.log(System.Logger.Level.WARNING,
            "Stowage closed " + interrupted.size() + " channel(s) after an interrupted save. "
            + "Restore the whole Stowage plugin directory with the matching worlds and players. See " + marker.file, null);
    }

    private static byte[] receipt(byte[] bank, byte[] session) {
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            var hex = HexFormat.of();
            String text = SEAL + hex.formatHex(hash.digest(bank)) + "\n"
                + (session == null ? "-" : hex.formatHex(hash.digest(session))) + "\n";
            return text.getBytes(StandardCharsets.US_ASCII);
        } catch (NoSuchAlgorithmException absent) {
            throw new IllegalStateException(absent);
        }
    }

    void check(boolean full) throws IOException {
        marker.check(full);
        receipt.check(full);
        ledger.check(full);
    }

    boolean save(byte[] next, Set<UUID> ids, BooleanSupplier pay) throws IOException {
        if (ids.stream().anyMatch(this::held)) throw new IOException("Channel requires recovery");
        byte[] active = marker.bytes();
        if (!modified.containsAll(ids)) {
            long count = (long) modified.size() + interrupted.size();
            for (var id : ids) if (!modified.contains(id)) count++;
            long size = HEADER.length() + ROW * count;
            if (size > files.markerLimit()) throw new IOException("Channel session exceeds the server memory budget");
            var touched = new HashSet<>(modified);
            touched.addAll(interrupted);
            touched.addAll(ids);
            var text = new StringBuilder((int) size).append(HEADER);
            touched.stream().sorted().forEach(id -> text.append(id).append('\n'));
            active = text.toString().getBytes(StandardCharsets.US_ASCII);
        }
        if (ledger.bytes() == null) Files.createDirectories(ledger.file.getParent());
        if (!exchange(next, active, pay)) return false;
        modified.addAll(ids);
        return true;
    }

    private boolean exchange(byte[] bank, byte[] session, BooleanSupplier pay) throws IOException {
        try (var ids = files.new Change(marker, session);
             var stock = files.new Change(ledger, bank);
             var seal = files.new Change(receipt, receipt(bank, session))) {
            ids.prepare();
            stock.prepare();
            seal.prepare();
            // Even a second transfer on the very same channel checks every byte again.
            check(true);
            uncertain = true;
            boolean mayHavePaid = false;
            try {
                ids.install();
                stock.install();
                seal.install();
                check(true);
                // A throwing callback may have already delivered the item. Never undo it by guess.
                mayHavePaid = true;
                mayHavePaid = pay.getAsBoolean();
                if (!mayHavePaid) return false;
                check(true);
                uncertain = false;
                return true;
            } finally {
                if (!mayHavePaid) {
                    // Preserve externally changed evidence. If rollback itself fails, stay locked.
                    check(true);
                    seal.undo();
                    stock.undo();
                    ids.undo();
                    check(true);
                    uncertain = false;
                }
            }
        }
    }

    void finish() throws IOException {
        if (modified.isEmpty() || uncertain) return;
        check(false);
        exchange(ledger.bytes(), original, () -> true);
    }
}
