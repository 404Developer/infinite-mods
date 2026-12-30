package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

/** Every case owns its own temporary directory. No edits to a live plugin or system settings. */
@SuppressWarnings("deprecation")
final class ChannelFaultChecks {
    private static final BsonDocumentCodec BSON = new BsonDocumentCodec();
    private static final String BANK = "Channels.bson", IDS = BANK + ".session", SEAL = BANK + ".receipt";
    private static final List<String> PARTS = List.of(IDS, BANK, SEAL);
    private static final String HEADER = "Stowage channels 1\n";

    private enum Failure { FULL, SHORT, BEFORE_MOVE, AFTER_MOVE }

    private static final class Disk extends ChannelFiles {
        String target;
        Failure fail;
        int remaining, hits, scans, writes, links;
        int markerBudget = super.markerLimit(), ledgerBudget = super.ledgerLimit();
        long clock;
        @Override int markerLimit() { return markerBudget; }
        @Override int ledgerLimit() { return ledgerBudget; }
        @Override long nanos() { return clock == 0 ? super.nanos() : clock; }

        void arm(String name, Failure type, int nth) {
            target = name;
            fail = type;
            remaining = nth;
            hits = 0;
        }

        boolean trip(Path file) {
            if (!file.getFileName().toString().equals(target) || --remaining != 0) return false;
            hits++;
            return true;
        }

        @Override void compare(Path file, byte[] expected) throws IOException {
            if (file.getFileName().toString().equals(BANK)) scans++;
            super.compare(file,expected);
        }

        @Override boolean link(Path existing, Path backup) {
            // Exercise both the normal fast path and failures in the portable copy fallback.
            if (fail == Failure.FULL || fail == Failure.SHORT || !super.link(existing, backup)) return false;
            links++;
            return true;
        }

        @Override void write(Path file, FileChannel output, ByteBuffer bytes) throws IOException {
            writes++;
            if ((fail == Failure.FULL || fail == Failure.SHORT) && trip(file)) {
                // A partial temporary write, both with an explicit ENOSPC and with a short return.
                bytes.limit(bytes.limit()/2);
                super.write(file,output,bytes);
                if (fail == Failure.FULL) throw new IOException("Simulated out of space");
            } else super.write(file,output,bytes);
        }

        @Override void replace(Path from, Path file) throws IOException {
            boolean failed = (fail == Failure.BEFORE_MOVE || fail == Failure.AFTER_MOVE) && trip(file);
            if (failed && fail == Failure.BEFORE_MOVE) throw new IOException("Simulated unavailable destination");
            super.replace(from,file);
            if (failed) throw new IOException("Simulated lost move acknowledgement");
        }
    }

    private static byte[] encode(BsonDocument entries, int version) {
        var doc = new BsonDocument("Version",new BsonInt32(version)).append("Channels",entries);
        var data = new RawBsonDocument(doc,BSON).getByteBuffer().asNIO();
        var bytes = new byte[data.remaining()];
        data.get(bytes);
        return bytes;
    }

    private record View(String kind, String one, String two, ItemStack sample) {
        UUID id() { return Channels.Ticket.read(one).id(); }
        Cabinet live() {
            var a = Channels.resolve(kind,one);
            return a == null ? null : a.tray();
        }
        boolean has(int n) {
            var tray = live();
            var peer = Channels.resolve(kind,two);
            return tray != null && peer != null && tray == peer.tray() && id().equals(tray.id())
                && tray.quantity(sample) == n && tray.quantity(new ItemStack(sample.getItemId())) == 0
                && sample.withQuantity(n).equals(tray.take(n+1,s -> true,true));
        }
        boolean blocked() {
            return live() == null && Channels.resolve(kind,two) == null && !Channels.retired(one) && !Channels.retired(two);
        }
        Cabinet offer(Cabinet from) {
            var copy = from.clone();
            if (copy.put(sample,false) != 1) throw new AssertionError("Offer refused");
            return copy;
        }
    }

    private static final class Trial implements AutoCloseable {
        final Path folder = Files.createTempDirectory("stowage-checkout-");
        final Path ledger = folder.resolve(BANK);
        final Disk disk = new Disk();
        final UUID owner = UUID.randomUUID();
        final View echo, bag;
        int failures;

        Trial(String ore) throws IOException {
            var entries = new BsonDocument();
            echo = entry(entries, StoreKind.ECHO, ore, "Opal", 7);
            bag = entry(entries, Pack.IRON, ore, "Pearl", 11);
            Files.write(ledger,encode(entries,1));
        }

        View entry(BsonDocument entries, String kind, String ore, String tag, int n) {
            var sample = new ItemStack(ore,1,new BsonDocument("Origin",new BsonString(tag)));
            var tray = NetworkChecks.create(Channels.schema(kind).id());
            var primary = UUID.randomUUID();
            var secondary = UUID.randomUUID();
            if (tray.put(sample.withQuantity(n),false) != n) throw new AssertionError("Seed refused");
            var balance = new Channels.Balance(owner,kind,List.of(primary,secondary),tray);
            entries.append(tray.id().toString(),balance.encode());
            return new View(kind,new Channels.Ticket(tray.id(),primary).encode(),
                new Channels.Ticket(tray.id(),secondary).encode(),sample);
        }

        void open() {
            Channels.open(ledger, (level,message,cause) -> {
                if (level == System.Logger.Level.ERROR && cause instanceof IOException) failures++;
                else if (level != System.Logger.Level.WARNING) throw new AssertionError(message,cause);
            }, disk);
        }

        boolean edit(BooleanSupplier payment) {
            var a = echo.live();
            var b = bag.live();
            return Channels.commit(List.of(a,b), List.of(echo.offer(a), bag.offer(b)), payment);
        }

        void migrate() {
            open();
            check(echo.has(7) && bag.has(11) && edit(() -> true), "First paid v1 edit");
            Channels.close();
            open();
            check(echo.has(8) && bag.has(12) && !Files.exists(folder.resolve(IDS)), "Clean v2 pair");
        }

        byte[] read(String file) throws IOException {
            var path = folder.resolve(file);
            return Files.exists(path) ? Files.readAllBytes(path) : null;
        }

        byte[][] snapshot() throws IOException {
            return new byte[][] { read(IDS),read(BANK),read(SEAL) };
        }

        boolean same(byte[][] expected) throws IOException {
            try (var entries = Files.list(folder)) {
                return entries.allMatch(p -> PARTS.contains(p.getFileName().toString()))
                    && Arrays.deepEquals(expected,snapshot());
            }
        }

        @Override public void close() throws IOException {
            Channels.close();
            for (var part : PARTS) Files.deleteIfExists(folder.resolve(part));
            Files.delete(folder); // Also catches a leaked staging or rollback file.
        }
    }

    private static void migration(String ore) throws IOException {
        try (var f = new Trial(ore)) {
            var original = f.snapshot();
            f.open();
            check(f.echo.has(7) && f.bag.has(11) && f.same(original), "A v1 read preserves both exact tagged stacks and the old format");
            check(!f.edit(() -> false) && f.same(original) && f.echo.has(7) && f.bag.has(11),
                "A declined first checkout restores the entire v1 directory");
            var old = f.echo.live();
            var trial = f.echo.offer(old);
            var cancelled = old.clone();
            cancelled.touch();
            check(!Channels.commit(List.of(old), List.of(cancelled), () -> { throw new AssertionError("Phantom payment"); })
                && f.same(original), "Revision alone cannot request a debit or migrate an old ledger");
            check(!Channels.commit(List.of(old,old),List.of(trial,trial),() -> { throw new AssertionError("Double spend"); })
                && !Channels.replace(old,old.clone()),"Two seats for one balance cannot request two payments");
            var paid = new AtomicInteger();
            check(f.edit(() -> f.echo.blocked() && f.bag.blocked() && !Channels.replace(old,trial)
                    && paid.incrementAndGet() == 1) && paid.get()==1 && !Channels.replace(old,trial)
                    && f.echo.has(8) && f.bag.has(12), "Nested checkout, stale trial and both live views");
            check(new RawBsonDocument(f.read(BANK)).getInt32("Version").getValue() == 2
                && f.read(SEAL).length < 160 && f.read(IDS) != null, "Receipt holds checksums, no second inventory");
            Channels.close();
            var migrated = f.snapshot();
            f.open();
            check(f.echo.has(8) && f.bag.has(12) && migrated[0]==null && f.same(migrated)
                && f.failures==0,"Two exact identities migrate together once");
        }
        try (var f = new Trial(ore)) {
            var marker = HEADER + f.echo.id() + "\n";
            Files.writeString(f.folder.resolve(IDS),marker);
            f.open();
            var bag = f.bag.live();
            check(f.echo.blocked() && Channels.held(f.echo.two) && Channels.replace(bag,f.bag.offer(bag)),
                "Legacy interrupted ID remains frozen during another balance's migration");
            Channels.close();
            f.open();
            check(f.echo.blocked() && f.bag.has(12) && Files.readString(f.folder.resolve(IDS)).equals(marker),
                "A migrated bank retains the exact old unresolved marker");
        }
    }

    private static void boundaries(String ore) throws IOException {
        // The first join has no previous images. Failure at each live path must leave a virgin bank.
        for (var part : PARTS) try (var f = new Trial(ore)) {
            Files.delete(f.ledger);
            var virgin = f.snapshot();
            f.open();
            f.disk.arm(part,Failure.BEFORE_MOVE,1);
            var paid = new AtomicInteger();
            check(!Channels.retired(f.echo.one)
                && Channels.join(f.owner,StoreKind.ECHO,UUID.randomUUID(),null,s -> paid.incrementAndGet()==1).startsWith("Could not")
                && paid.get()==0 && f.disk.hits==1 && f.same(virgin) && f.failures==1,
                "First creation declined on unavailable " + part);
            check(Channels.join(f.owner,StoreKind.ECHO,UUID.randomUUID(),null,s -> paid.incrementAndGet()==1).startsWith("Primary")
                && paid.get()==1,"First creation retries once");
        }
        for (var part : PARTS) for (var fault : Failure.values()) try (var f = new Trial(ore)) {
            f.migrate();
            // The bag was paid earlier in this session. Adding Echo changes all three files.
            var first = f.bag.live();
            check(Channels.replace(first,f.bag.offer(first)), "Earlier charge");
            var previous = f.snapshot();
            var paid = new AtomicInteger();
            boolean writing = fault == Failure.SHORT || fault == Failure.FULL;
            for (int i=1; i<=(writing ? 2 : 1); i++) {
                f.disk.arm(part,fault,i);
                check(!f.edit(() -> paid.incrementAndGet()==1) && f.disk.hits==1 && paid.get()==0 && f.failures==i,
                    fault + " before checkout on " + part + " image " + i);
                if (fault != Failure.AFTER_MOVE) {
                    check(f.same(previous) && f.echo.has(8) && f.bag.has(13), "Exact rollback on " + part + " " + fault);
                }
            }
            if (fault == Failure.AFTER_MOVE) {
                var evidence = f.snapshot();
                check(f.echo.blocked() && f.bag.blocked(), "Uncertain rename freezes all live views");
                Channels.close();
                f.open();
                check(f.echo.blocked() && f.bag.blocked() && f.same(evidence), "Never pay or repair a torn checkpoint on boot");
            } else {
                check(f.edit(() -> paid.incrementAndGet()==1) && paid.get()==1,
                    "Only the complete retry may ask for payment");
                Channels.close();
                f.open();
                check(f.echo.has(9) && f.bag.has(14), "Earlier payment and successful retry settled exactly once");
            }
        }

        for (var part : PARTS) try (var f = new Trial(ore)) {
            f.migrate();
            f.disk.arm(part,Failure.BEFORE_MOVE,2);
            var called = new AtomicInteger();
            check(!f.edit(() -> called.incrementAndGet()==0) && f.disk.hits==1 && called.get()==1
                && f.echo.blocked() && f.bag.blocked(), "Rejected payment plus failed rollback at " + part);
            var evidence = f.snapshot();
            Channels.close();
            f.open();
            check(f.echo.blocked() && f.bag.blocked() && f.same(evidence), "Preserve rollback failure on restart " + part);
        }

        for (var part : List.of(IDS,SEAL)) try (var f = new Trial(ore)) {
            f.migrate();
            var a = f.echo.live();
            check(Channels.replace(a,f.echo.offer(a)), "Dirty before shutdown");
            var dirty = f.snapshot();
            f.disk.arm(part,Failure.BEFORE_MOVE,1);
            Channels.close();
            f.open();
            check(f.disk.hits == 1 && f.failures==1 && f.echo.blocked() && Channels.held(f.echo.one)
                && f.bag.has(12) && f.same(dirty), "Failed shutdown keeps only the dirty channel held " + part);
        }
    }

    private static void disruption(String ore) throws IOException {
        for (var part : PARTS) for (int mode=0; mode<3; mode++) try (var f = new Trial(ore)) {
            f.migrate();
            var previous = f.snapshot();
            var first = f.echo.live();
            check(Channels.replace(first,f.echo.offer(first)), "Payment before live file fault");
            var good = f.snapshot();
            var target = f.folder.resolve(part);
            var backup = f.read(part);
            var saved = f.echo.live();
            var trial = f.echo.offer(saved);
            if (mode==0) Files.delete(target);
            else if (mode==1) Files.write(target,Arrays.copyOf(backup,backup.length/2));
            else {
                // Syntactically valid previous ledger / receipt or another seat's well-formed marker.
                if (part.equals(IDS)) Files.writeString(target,HEADER + f.bag.id() + "\n");
                else Files.write(target,previous[PARTS.indexOf(part)]);
                Files.setLastModifiedTime(target,FileTime.fromMillis(1000));
            }
            var payment = new AtomicInteger();
            var broken = f.snapshot();
            check(!Channels.commit(List.of(saved),List.of(trial),() -> payment.incrementAndGet()==1)
                && payment.get()==0 && f.echo.blocked() && f.bag.blocked() && f.same(broken),
                "Same ID cannot bypass pending " + part + " fault " + mode);
            Files.write(target,backup);
            check(f.same(good) && f.echo.has(9) && f.bag.has(12),
                "Exact byte restoration resumes access without replay");
            if (mode==0) Files.delete(target); else Files.write(target,broken[PARTS.indexOf(part)]);
            int writes = f.disk.writes;
            Channels.close();
            f.open();
            check(f.echo.blocked() && f.bag.blocked()
                && !Channels.join(f.owner,StoreKind.ECHO,UUID.randomUUID(),null,s -> payment.incrementAndGet()==1).startsWith("Primary")
                && payment.get()==0 && f.same(broken) && f.disk.writes==writes,
                "Shutdown and restart preserve evidence, no bootstrap when missing or swapped " + part);
        }

        for (var part : List.of(BANK,SEAL)) try (var f = new Trial(ore)) {
            f.migrate();
            Files.delete(f.folder.resolve(part));
            var evidence = f.snapshot();
            f.open();
            check(f.echo.blocked() && f.bag.blocked() && f.same(evidence) && f.failures==1,
                "Clean shutdown still requires the matched pair " + part);
        }

        // Same size and timestamp can evade the preview fast path. Checkout compares actual bytes.
        try (var f = new Trial(ore)) {
            f.migrate();
            var live = f.echo.live();
            var stamp = Files.getLastModifiedTime(f.ledger);
            var original = f.read(BANK);
            var corrupt = original.clone();
            corrupt[corrupt.length/2] ^= 1;
            Files.write(f.ledger,corrupt);
            Files.setLastModifiedTime(f.ledger,stamp);
            var evidence = f.snapshot();
            check(!Channels.replace(live,f.echo.offer(live)) && f.same(evidence) && f.echo.blocked(),
                "Equal-length in-place edit with restored timestamp cannot be overwritten");
            Files.write(f.ledger,original);
            check(Channels.replace(live,f.echo.offer(live)) && f.echo.has(9), "Only exact restoration permits the pending edit");
        }

        for (boolean accept : List.of(true,false)) try (var f = new Trial(ore)) {
            f.migrate();
            var callbacks = new AtomicInteger();
            check(f.edit(() -> {
                callbacks.incrementAndGet();
                try { Files.delete(f.folder.resolve(IDS)); }
                catch (IOException e) { throw new AssertionError(e); }
                return accept;
            }) == accept && callbacks.get()==1 && f.echo.blocked() && f.bag.blocked(),
                "Only an acknowledged external payment gets a success result when a file disappears during checkout");
            var evidence = f.snapshot();
            Channels.close();
            f.open();
            check(f.echo.blocked() && f.bag.blocked() && f.same(evidence), "A missing dirty marker cannot masquerade as clean");
        }
    }

    private static void budgets(String ore) throws IOException {
        // Exercise the exact limits with small real files, including an older interrupted save.
        try (var f = new Trial(ore)) {
            f.disk.markerBudget = HEADER.length()+37;
            f.open();
            var previous = f.snapshot();
            var payments = new AtomicInteger();
            check(!f.edit(() -> payments.incrementAndGet()==1) && payments.get()==0 && f.failures==1
                && f.same(previous) && f.disk.writes==0, "Refuse marker growth before allocating or staging");
            var a = f.echo.live();
            check(Channels.replace(a,f.echo.offer(a)) && f.read(IDS).length==f.disk.markerBudget,
                "One channel fits the session budget exactly");
            var good = f.snapshot();
            var b = f.bag.live();
            check(!Channels.replace(b,f.bag.offer(b)) && f.same(good) && f.bag.has(11),
                "A new channel cannot overflow the session");
            a = f.echo.live();
            check(Channels.replace(a,f.echo.offer(a)) && f.echo.has(9), "Existing marked ID still fits");
            Channels.close();
            f.disk.ledgerBudget = f.read(BANK).length;
            f.open();
            previous = f.snapshot();
            check(f.echo.has(9) && Channels.join(f.owner,StoreKind.ECHO,UUID.randomUUID(),f.echo.id(),
                s -> payments.incrementAndGet()==1).startsWith("Could not") && payments.get()==0 && f.same(previous),
                "The exact bank fits but cannot grow past its budget");
            Channels.close();
            f.disk.ledgerBudget--;
            f.open();
            check(f.echo.blocked() && f.bag.blocked() && f.same(previous),
                "An oversized bank is preserved rather than reset");
        }
        try (var f = new Trial(ore)) {
            var marker = HEADER + f.echo.id() + "\n" + f.bag.id() + "\n";
            Files.writeString(f.folder.resolve(IDS), marker);
            var before = f.snapshot();
            f.disk.markerBudget = marker.length()-1;
            f.open();
            check(f.echo.blocked() && f.bag.blocked() && f.failures==1 && f.same(before)
                && f.disk.writes==0, "Reject oversized v1 marker from its file size");
            f.disk.markerBudget++;
            f.open();
            check(Channels.held(f.echo.two) && Channels.held(f.bag.two) && f.same(before),
                "An exact-size existing v1 marker retains its interrupted IDs");
        }
    }

    private static void previews(String ore) throws IOException {
        try (var f = new Trial(ore)) {
            var entries = new RawBsonDocument(f.read(BANK)).decode(BSON).getDocument("Channels");
            for (int i=0; i<512; i++) f.entry(entries,Pack.IRON,ore,"Shelf "+i,7);
            Files.write(f.ledger,encode(entries,1));
            f.migrate();
            int scans = f.disk.scans, writes = f.disk.writes, links = f.disk.links;
            for (int i=0; i<128; i++) {
                if (!f.echo.has(8) || !f.bag.has(12)) throw new AssertionError("Unstable read");
            }
            check(f.disk.scans==scans && f.disk.writes==writes, "512 live seat reads on a large bank perform no ledger scans or writes");
            check(f.edit(() -> true) && f.disk.scans-scans <= 3 && f.disk.writes-writes + f.disk.links-links == 5,
                "Two-balance payment takes one staged ledger pair independent of channel count");
            var ledger = f.read(BANK);
            var corrupt = ledger.clone();
            corrupt[corrupt.length-2] ^= 1;
            Files.write(f.ledger,corrupt);
            Files.setLastModifiedTime(f.ledger,FileTime.fromMillis(1000));
            scans = f.disk.scans;
            f.disk.clock = 1;
            check(f.echo.blocked() && f.bag.blocked() && f.disk.scans-scans==1,
                "Other seats do not keep rescanning the same damaged ledger");
            f.disk.clock += 250_000_000L;
            check(f.echo.blocked() && f.disk.scans-scans==2, "A failed unchanged stamp has a bounded recheck");
            Files.write(f.ledger,ledger);
            check(f.echo.has(9) && f.bag.has(13), "New file stamp with the exact paid ledger resumes both channels");
        }
    }

    static void run(String ore) {
        try {
            migration(ore);
            boundaries(ore);
            disruption(ore);
            budgets(ore);
            previews(ore);
        } catch (IOException e) { throw new AssertionError("Channel file faults",e); }
    }
}
