package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

/** Each simulated crash abandons only this class's private bank. */
@SuppressWarnings("deprecation")
final class ChannelJournalChecks {
    private enum Failure { SHORT, FULL, AFTER_WRITE, COMPACT }

    private static final class Disk extends ChannelFiles {
        int capacity = super.journalLimit(), hits;
        Failure failure;
        boolean portable, interruptDiscard;
        @Override boolean pinJournal(Path path) { return !portable && super.pinJournal(path); }
        @Override int journalLimit() { return capacity; }
        @Override void write(Path path, FileChannel out, ByteBuffer bytes) throws IOException {
            if (failure == null || !path.getFileName().toString().endsWith(".journal")) {
                super.write(path, out, bytes);
                return;
            }
            hits++;
            if (failure != Failure.AFTER_WRITE) bytes.limit(bytes.limit() / 2);
            super.write(path, out, bytes);
            if (failure != Failure.SHORT) throw new IOException("Simulated interrupted journal write");
        }
        @Override void discard(Path journal) throws IOException {
            if (interruptDiscard) throw new IOException("Interrupted between checkpoint and journal retirement");
            super.discard(journal);
        }
        @Override void replace(Path source, Path target) throws IOException {
            if (failure == Failure.COMPACT && target.getFileName().toString().endsWith(".receipt")) {
                hits++;
                throw new IOException("Simulated checkpoint failure");
            }
            super.replace(source, target);
        }
    }

    private record Account(UUID id, String token, ItemStack unit) {
        Cabinet tray() { return Channels.get(id).tray(); }
        Cabinet offer(Cabinet old, int amount) {
            var next = old.clone();
            if (next.put(unit.withQuantity(amount), false) != amount) throw new AssertionError("Trial did not fit");
            return next;
        }
        boolean put(int amount) {
            var old = tray();
            return Channels.replace(old, offer(old, amount));
        }
        boolean charge(BooleanSupplier callback) {
            var old = tray();
            return Channels.commit(List.of(old), List.of(offer(old, 1)), callback);
        }
        boolean held() {
            return Channels.get(id) == null && Channels.held(token) && !Channels.retired(token)
                && Channels.resolve(StoreKind.ECHO, token) == null;
        }
        boolean exact(int amount) {
            var view = Channels.get(id);
            return view != null && view.tray().quantity(unit) == amount && view.tray().count(0) == amount
                && view.tray().quantity(new ItemStack(unit.getItemId())) == 0;
        }
        String checkReceipt() { return String.join("\n", ChannelRecovery.inspect(id.toString())); }
    }

    private static final class Bank implements AutoCloseable {
        final Path folder = Files.createTempDirectory("stowage-paid-");
        final Path ledger = folder.resolve("Channels.bson");
        final Path marker = folder.resolve("Channels.bson.session");
        final Path receipt = folder.resolve("Channels.bson.receipt");
        final Path journal = folder.resolve("Channels.bson.journal");
        final Disk disk = new Disk();
        final Account a, b;
        int errors;

        Bank(String ore, String other) throws IOException {
            // Start each scenario with real Version 1 documents and no receipt.
            var list = new BsonDocument();
            a = seed(list, ore, "from a");
            b = seed(list, other, "from b");
            var root = new BsonDocument("Version", new BsonInt32(1)).append("Channels", list);
            var buffer = new RawBsonDocument(root, new BsonDocumentCodec()).getByteBuffer().asNIO();
            byte[] data = new byte[buffer.remaining()];
            buffer.get(data);
            Files.write(ledger, data);
            open();
            check(a.exact(7) && b.exact(7) && !Files.exists(receipt), "An initial read leaves v1 intact");
        }
        private Account seed(BsonDocument list, String item, String label) {
            var tray = NetworkChecks.create(Cabinet.DRAWER);
            var sample = new ItemStack(item, 1, new BsonDocument("Origin", new BsonString(label)));
            var seat = UUID.randomUUID();
            if (tray.put(sample.withQuantity(7), false) != 7) throw new AssertionError("Seed did not fit");
            var balance = new Channels.Balance(UUID.randomUUID(), StoreKind.ECHO, List.of(seat), tray);
            list.put(tray.id().toString(), balance.encode());
            return new Account(tray.id(), new Channels.Ticket(tray.id(), seat).encode(), sample);
        }
        void open() {
            Channels.open(ledger, (level, message, error) -> {
                if (level == System.Logger.Level.ERROR) errors++;
            }, disk);
        }
        byte[][] files() throws IOException {
            return new byte[][] {Files.readAllBytes(ledger), Files.readAllBytes(marker), Files.readAllBytes(receipt)};
        }
        void reboot() { Channels.close(); open(); }
        boolean archived(byte[] bytes) throws IOException {
            try (var entries = Files.list(folder)) {
                for (var name : entries.toList())
                    if (name.toString().endsWith(".held") && Arrays.equals(Files.readAllBytes(name), bytes)) return true;
            }
            return false;
        }
        @Override public void close() throws IOException {
            Channels.close();
            try (var entries = Files.list(folder)) {
                for (var path : entries.toList()) {
                    if (!path.getFileName().toString().startsWith("Channels.bson")) throw new AssertionError("Leaked stage");
                    Files.delete(path);
                }
            }
            Files.delete(folder);
        }
    }

    static void run(String ore, String other, Map<String, Item> definitions) throws IOException {
        ChannelEchoChecks.run(definitions);
        normal(ore, other, false);
        normal(ore, other, true);
        paymentFault(ore, other);
        compacted(ore, other);
        interrupted(ore, other);
        uncertain(ore, other);
        restored(ore, other, definitions);
        saturation(ore, other);
        damaged(ore, other);
        for (var failure : Failure.values()) writeFailure(ore, other, failure);
    }

    private static void normal(String ore, String other, boolean portable) throws IOException {
        try (var bank = new Bank(ore, other)) {
            bank.disk.portable = portable;
            var a = bank.a;
            check(a.put(1) && Files.exists(bank.marker) && Files.exists(bank.receipt) && !Files.exists(bank.journal),
                "A forced migration checkpoint protects the first payment");
            var baseline = bank.files();
            var called = new AtomicInteger();
            check(!a.charge(() -> { called.incrementAndGet(); return false; }) && called.get() == 1
                && a.exact(8) && !Files.exists(bank.journal), "Refused first row leaves no journal");
            check(a.put(2) && a.exact(10) && Files.exists(bank.journal) && Arrays.deepEquals(baseline, bank.files()),
                "A repeated single-user payment changes only its ordered journal");
            byte[] first = Files.readAllBytes(bank.journal);
            check(!a.charge(() -> { called.incrementAndGet(); return false; }) && called.get() == 2
                && Arrays.equals(first, Files.readAllBytes(bank.journal)) && a.exact(10), "Rollback restores the exact prefix");
            var stale = a.tray();
            check(a.charge(() -> Channels.get(a.id) == null && called.incrementAndGet() == 3)
                && !Channels.replace(stale, a.offer(stale, 1)) && a.exact(11), "One payer, no re-entry and no stale write");
            check(bank.b.put(1) && a.exact(11) && bank.b.exact(8), "Cross-account work compacts accepted edits first");
            check(bank.b.put(1) && a.put(1) && bank.b.put(1), "Interleave both dirty channels");
            bank.reboot();
            check(a.exact(12) && bank.b.exact(10) && !Files.exists(bank.journal) && !Files.exists(bank.marker)
                && bank.errors == 0, "Both exact tagged balances survive clean compaction without an outstanding row");
        }
    }

    private static void paymentFault(String ore, String other) throws IOException {
        for (boolean paid : List.of(true, false)) try (var bank = new Bank(ore, other)) {
            check(bank.a.put(1) && bank.a.put(1), "A verified prefix before the payment window");
            var calls = new AtomicInteger();
            check(bank.a.charge(() -> {
                calls.incrementAndGet();
                try { Files.delete(bank.marker); }
                catch (IOException failure) { throw new AssertionError(failure); }
                return paid;
            }) == paid && calls.get() == 1 && Channels.get(bank.a.id) == null && Channels.get(bank.b.id) == null,
                "Callback can change the marker and only an acknowledged inventory payment succeeds");
            bank.reboot();
            check(Channels.get(bank.a.id) == null && Channels.get(bank.b.id) == null && !Files.exists(bank.marker)
                && Files.exists(bank.journal) && calls.get() == 1, "A journal missing its payment marker cannot unlock");
        }
    }

    private static void compacted(String ore, String other) throws IOException {
        try (var bank = new Bank(ore, other)) {
            check(bank.a.put(1) && bank.a.put(2), "Two paid changes before a compaction interruption");
            var baseline = Files.readAllBytes(bank.ledger);
            var rows = Files.readAllBytes(bank.journal);
            bank.disk.interruptDiscard = true;
            bank.reboot();
            check(!Arrays.equals(baseline, Files.readAllBytes(bank.ledger)) && Arrays.equals(rows, Files.readAllBytes(bank.journal))
                && bank.a.held() && bank.b.exact(7) && bank.errors == 1,
                "A fully compacted after-image proves the scope of the hold across the retirement gap");
            bank.disk.interruptDiscard = false;
            check(bank.b.put(1) && bank.archived(rows), "No duplicate replay when the terminal image is already installed");
            bank.reboot();
            check(bank.b.exact(8) && bank.a.held(), "Successful unrelated work survives another recovery");
        }
    }

    private static void interrupted(String ore, String other) throws IOException {
        try (var bank = new Bank(ore, other)) {
            var a = bank.a;
            var b = bank.b;
            var stale = Channels.get(b.id);
            check(stale.tray().put(b.unit, false) == 1 && Channels.lock(stale, 0)
                && !Files.exists(bank.marker) && !Channels.lock(stale, 0), "A sample lock uses the last paid record, never a mutable view");
            bank.open();
            check(b.exact(7) && b.tray().locked() && a.exact(7), "A verified ledger-only edit reopens after interruption");
            check(a.put(1) && a.put(2), "Two real payments before interruption");
            var trial = a.tray().clone();
            check(trial.take(3, s -> true, false).equals(a.unit.withQuantity(3)) && Channels.replace(a.tray(), trial)
                && a.exact(7), "Returning to the same quantity still leaves external uncertainty");
            var bytes = Files.readAllBytes(bank.journal);
            var baseline = bank.files();
            bank.open();
            for (int boot = 1; boot <= 3; boot++) {
                check(a.held() && a.checkReceipt().contains(" / port / revision ") && a.held()
                    && b.exact(7) && b.tray().locked() && bank.errors == 0, "Operator cannot guess net-zero payment on boot " + boot);
                bank.reboot();
                check(Arrays.deepEquals(baseline, bank.files()) && Arrays.equals(bytes, Files.readAllBytes(bank.journal)),
                    "Repeated inspection never mutates or replays receipt " + boot);
            }
            check(b.put(3) && bank.archived(bytes), "New work isolates old journal evidence without overwriting it");
            bank.reboot();
            check(a.held() && b.exact(10) && bank.archived(bytes), "Another checkpoint cannot accidentally release a prior hold");
        }
    }

    private static void uncertain(String ore, String other) throws IOException {
        try (var bank = new Bank(ore, other)) {
            check(bank.a.put(1) && bank.b.put(1) && bank.a.put(2), "Two modified accounts before a failed payment");
            var calls = new AtomicInteger();
            check(!bank.a.charge(() -> {
                calls.incrementAndGet();
                throw new IllegalStateException("Participant disconnected");
            }) && calls.get() == 1 && bank.a.held() && bank.a.checkReceipt().contains(" / inventory / revision ")
                && bank.b.exact(8) && bank.b.put(2), "An ambiguous callback isolates just the affected channel immediately");
            bank.reboot();
            check(bank.a.held() && bank.b.exact(10) && calls.get() == 1 && bank.errors == 1,
                "A clean stop keeps only the uncertain external transfer held");
        }
    }

    private static void restored(String ore, String other, Map<String, Item> definitions) throws IOException {
        try (var bank = new Bank(ore, other)) {
            check(bank.a.put(5), "Pay original definition");
            bank.reboot();
            var original = definitions.remove(ore);
            try {
                check(bank.a.held() && bank.a.checkReceipt().contains("unreadable") && bank.b.put(1),
                    "Unresolvable account remains unavailable while an independent account can pay");
                bank.reboot();
                check(bank.a.held() && bank.b.exact(8), "Missing definition retained through a real checkpoint");
            } finally {
                definitions.put(ore, original);
            }
            check(bank.a.checkReceipt().contains("verified and available") && bank.a.exact(12)
                && bank.a.checkReceipt().contains("verified and available") && bank.b.exact(8),
                "Verified original providers can reopen just the previously unreadable record once");
        }
    }

    private static void saturation(String ore, String other) throws IOException {
        try (var bank = new Bank(ore, other)) {
            var a = bank.a;
            check(a.put(1) && a.put(1), "Sample a real row size for the journal limit");
            bank.disk.capacity = Math.toIntExact(Files.size(bank.journal)) + 64;
            bank.reboot();
            for (int i = 0; i < 9; i++) {
                check(a.put(1) && (!Files.exists(bank.journal) || Files.size(bank.journal) <= bank.disk.capacity),
                    "Bounded compaction accepts one paid item " + i);
            }
            bank.reboot();
            check(a.exact(18) && bank.b.exact(7) && bank.errors == 0, "All compacted segments conserved their quantities");
        }
    }

    private static void damaged(String ore, String other) throws IOException {
        try (var bank = new Bank(ore, other)) {
            var a = bank.a;
            check(a.put(1) && a.put(1) && a.put(1), "Make multiple checksummed entries");
            var original = Files.readAllBytes(bank.journal);
            var stamp = Files.getLastModifiedTime(bank.journal);
            var corrupt = original.clone();
            corrupt[corrupt.length / 2] ^= 1;
            Files.write(bank.journal, corrupt);
            Files.setLastModifiedTime(bank.journal, stamp);
            var view = Channels.get(a.id);
            var old = view == null ? null : view.tray();
            var payments = new AtomicInteger();
            check((old == null || !Channels.commit(List.of(old), List.of(a.offer(old, 1)), () -> payments.incrementAndGet() == 1))
                && payments.get() == 0 && Arrays.equals(Files.readAllBytes(bank.journal), corrupt),
                "A same-stamp edit cannot authorise a payment");
            bank.open();
            check(Channels.get(a.id) == null && Channels.get(bank.b.id) == null && !Channels.retired(a.token),
                "A broken chain cannot disappear into an unlocked checkpoint");
            Files.write(bank.journal, original);
            bank.open();
            check(a.held() && bank.b.exact(7), "Restored journal proves the scope of the hold, not the external payment");
            int cut = ByteBuffer.wrap(original).getInt(4);
            var repeated = original.clone();
            System.arraycopy(original, 0, repeated, cut, cut);
            Files.write(bank.journal, repeated);
            bank.open();
            check(Channels.get(bank.b.id) == null, "A repeated operation with a valid individual checksum is rejected");
            Files.write(bank.journal, Arrays.copyOf(original, cut));
            bank.open();
            check(a.held() && bank.b.exact(7), "A rollback to an earlier exact boundary cannot release the hold");
            Files.delete(bank.journal);
            bank.open();
            check(a.held() && bank.b.exact(7), "Even a completely missing journal cannot authorise a dirty account");
            check(bank.b.put(1), "Only the other account can pay");
            bank.reboot();
            Files.write(bank.journal, original);
            bank.open();
            check(Channels.get(bank.b.id) == null && !Channels.retired(a.token), "Journal restored against the wrong checkpoint");
        }
        try (var bank = new Bank(ore, other)) {
            check(bank.a.put(1) && bank.a.put(1), "Seed a journal for the orphan check");
            var old = Files.readAllBytes(bank.journal);
            bank.reboot();
            Files.write(bank.journal, old);
            bank.open();
            check(Channels.get(bank.a.id) == null && !Channels.retired(bank.a.token),
                "A journal restored over a clean checkpoint cannot be replayed");
        }
    }

    private static void writeFailure(String ore, String other, Failure fault) throws IOException {
        try (var bank = new Bank(ore, other)) {
            var a = bank.a;
            check(a.put(1) && a.put(2), "Begin with an accepted durable prefix");
            var prefix = Files.readAllBytes(bank.journal);
            var paid = bank.files();
            var called = new AtomicInteger();
            bank.disk.failure = fault;
            if (fault == Failure.COMPACT) {
                check(!bank.b.charge(() -> called.incrementAndGet() == 1) && a.exact(10),
                    "A failed compacting receipt leaves the old live view intact");
            } else {
                check(!a.charge(() -> called.incrementAndGet() == 1), "No acceptance on a failed journal write " + fault);
            }
            check(bank.disk.hits == 1 && called.get() == 0 && Arrays.deepEquals(paid, bank.files())
                && Arrays.equals(prefix, Arrays.copyOf(Files.readAllBytes(bank.journal), prefix.length)),
                "No callback and no damage to the receipted prefix " + fault);
            bank.open();
            var receipt = a.checkReceipt();
            check(a.held() && receipt.contains("held /") && bank.b.exact(7)
                && receipt.contains("incomplete journal tail") == (fault == Failure.FULL || fault == Failure.SHORT),
                "Restart confines a torn or unacknowledged operation to its dirty channel " + fault);
        }
    }
}
