package com.hytaleinfinite.stowage;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.bson.BsonDocument;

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
    private final ChannelJournal journal;
    private byte[] original;
    private int projected;
    private boolean preserve;
    enum Edit { PORT, CHECKOUT, MEMBERSHIP, LOCK }
    private boolean uncertain;

    ChannelSession(Path path, ChannelFiles files) throws IOException {
        this.files = files;
        var file = path.toAbsolutePath();
        receipt = files.new Part(file.resolveSibling(file.getFileName() + ".receipt"), SEAL.length() + 130, false);
        ledger = files.new Part(file, files.ledgerLimit(), true);
        marker = files.new Part(file.resolveSibling(file.getFileName() + ".session"), files.markerLimit(), false);
        journal = new ChannelJournal(files.new Part(file.resolveSibling(file.getFileName() + ".journal"),
            files.journalLimit(), false), files.journalLimit());
        if (journal.present() && (marker.bytes() == null || receipt.bytes() == null))
            throw new IOException("Orphaned Stowage channel journal");
        projected = ledger.bytes() == null ? 0 : ledger.bytes().length;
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
    Set<UUID> holds() { return Set.copyOf(interrupted); }

    String evidence(UUID id) {
        var last = journal.last(id);
        String evidence = last == null ? "checkpoint " + fingerprint() + " (check logs and *.held archives)" : last.describe();
        return journal.incomplete() ? evidence + " / incomplete journal tail" : evidence;
    }

    String fingerprint() {
        if (receipt.bytes() == null) return ledger.bytes() == null ? "new bank" : "legacy (no receipt)";
        try {
            var hash = MessageDigest.getInstance("SHA-256").digest(receipt.bytes());
            return HexFormat.of().formatHex(hash, 0, 12);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    void inspect(Map<UUID,BsonDocument> records) throws IOException {
        journal.inspect(receipt.bytes(), interrupted, records);
    }

    // The external callback threw after it was allowed to charge its inventory.
    // Keep the affected views in the existing durable hold across orderly stops.
    void hold(Set<UUID> ids) throws IOException {
        interrupted.addAll(ids);
        modified.removeAll(ids);
        original = rows(interrupted);
        preserve = journal.active();
    }
    boolean held(UUID id) { return interrupted.contains(id); }
    boolean dirty(UUID id) { return modified.contains(id); }
    boolean uncertain() { return uncertain; }

    void verify(int version, Channels.Reporter report) throws IOException {
        // A version 1 save predates receipts. It migrates on the first accepted edit only.
        if (version != (receipt.bytes() == null ? 1 : 2)) {
            throw new IOException("Unsupported or incomplete Stowage channel checkpoint");
        }
        check(false);
        if (!interrupted.isEmpty()) report.log(System.Logger.Level.WARNING,
            "Stowage closed " + interrupted.size() + " channel(s) after an interrupted save. "
            + "Held IDs " + interrupted.stream().limit(5).toList() + ". Receipt " + fingerprint()
            + ". Use /stowagerecovery for details. "
            + ChannelRecovery.BACKUP + " See " + marker.file, null);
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
        journal.check(full);
    }

    private byte[] rows(Set<UUID> ids) throws IOException {
        long size = HEADER.length() + (long) ROW * ids.size();
        if (size > files.markerLimit()) throw new IOException("Channel session exceeds the server memory budget");
        var text = new StringBuilder((int) size).append(HEADER);
        ids.stream().sorted().forEach(id -> text.append(id).append('\n'));
        return text.toString().getBytes(StandardCharsets.US_ASCII);
    }

    boolean save(Map<UUID,BsonDocument> previous, Map<UUID,BsonDocument> next,
                 Set<UUID> ids, Edit edit, BooleanSupplier pay) throws IOException {
        if (ids.stream().anyMatch(this::held)) throw new IOException("Channel requires recovery");
        // A journal row can only concern an account already protected by a
        // forced, independently receipted dirty checkpoint. Losing the entire
        // journal cannot make one of these balances spendable on restart.
        if (ids.size() == 1 && (edit == Edit.PORT || edit == Edit.CHECKOUT)) {
            var id = ids.iterator().next();
            if (modified.contains(id)) {
                var change = journal.prepare(id, previous.get(id), next.get(id), receipt.bytes(), edit == Edit.PORT);
                if (change != null) return append(change, edit, pay);
            }
        }
        byte[] active = marker.bytes();
        if (edit != Edit.LOCK && !modified.containsAll(ids)) {
            var touched = new HashSet<>(modified);
            touched.addAll(interrupted);
            touched.addAll(ids);
            active = rows(touched);
        }
        if (ledger.bytes() == null) Files.createDirectories(ledger.file.getParent());
        byte[] bank = Channels.encode(next);
        journal.preserve();
        checkpoint(previous);
        if (!exchange(bank, active, pay)) return false;
        projected = bank.length;
        if (edit != Edit.LOCK) modified.addAll(ids);
        return true;
    }

    void release() throws IOException { journal.release(); }

    // A hot payment compares all four files, without redundant attribute
    // probes on each side of every path open. Stamps never authorise a transfer.
    private void readBack(FileChannel ids, FileChannel seal, FileChannel bank) throws IOException {
        marker.readBack(ids);
        receipt.readBack(seal);
        ledger.readBack(bank);
        journal.readBack();
    }

    private boolean append(ChannelJournal.Change change, Edit edit, BooleanSupplier pay) throws IOException {
        long length = (long)projected + change.growth();
        if (length > files.ledgerLimit()) throw new IOException("Channel checkpoint would exceed the memory budget");
        int previous = journal.length();
        files.stage(ChannelFiles.Stage.BEFORE);
        try (var ids = marker.guard(); var seal = receipt.guard(); var bank = ledger.guard()) {
            readBack(ids, seal, bank);
            uncertain = true;
            files.stage(ChannelFiles.Stage.WRITE);
            journal.append(change);
            files.stage(ChannelFiles.Stage.VERIFY);
            readBack(ids, seal, bank);
        }
        // A synchronous port has no inventory callback. Its caller only learns
        // of acceptance after the forced row and all four read-backs succeed.
        if (edit != Edit.PORT) {
            boolean paid = pay.getAsBoolean();
            check(true);
            if (!paid) {
                journal.undo(previous);
                check(true);
                uncertain = false;
                return false;
            }
        }
        projected = (int)length;
        journal.accepted(change);
        uncertain = false;
        return true;
    }

    private void checkpoint(Map<UUID,BsonDocument> records) throws IOException {
        if (!journal.active()) return;
        journal.confirm(records);
        byte[] bank = Channels.encode(records);
        if (bank.length != projected) throw new IOException("Unexpected channel checkpoint length");
        // Never clear a hold until a fully verified ledger contains every
        // acknowledged change. Keep the marker installed through compaction.
        exchange(bank, marker.bytes(), () -> true);
        uncertain = true;
        journal.checkpointed(preserve);
        preserve = false;
        uncertain = false;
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

    void finish(Map<UUID,BsonDocument> records) throws IOException {
        if (uncertain || records == null || modified.isEmpty() && !journal.active()) return;
        check(false);
        checkpoint(records);
        if (!modified.isEmpty()) exchange(ledger.bytes(), original, () -> true);
    }
}
