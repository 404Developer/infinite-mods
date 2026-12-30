package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class ChannelRecoveryChecks {
    private static final String ECHO = StoreKind.ECHO;

    private static String add(UUID owner, UUID channel) {
        var code = new AtomicReference<String>();
        String status = Channels.join(owner, ECHO, UUID.randomUUID(), channel, token -> {
            code.set(token);
            return true;
        });
        check(code.get() != null && Channels.resolve(ECHO, code.get()) != null, "Echo view " + status);
        return code.get();
    }

    private static Cabinet copy(Cabinet before, String ore, int n) {
        var next = before.clone();
        check(next.put(new ItemStack(ore, n), false) == n, "Prepare " + n + " units");
        return next;
    }

    private static void contend(List<String> codes, Cabinet live) throws Exception {
        var contenders = new ArrayList<Future<Boolean>>();
        var payments = new AtomicInteger();
        var ready = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (String code : codes) {
                var source = Channels.resolve(ECHO, code).tray();
                var trial = source.clone();
                check(source == live && trial.take(7, s -> true, false).getQuantity() == 7, "One balance in every preview");
                contenders.add(pool.submit(() -> {
                    if (!ready.await(15,TimeUnit.SECONDS)) throw new AssertionError("Channel contention timeout");
                    return Channels.commit(List.of(source),List.of(trial),() -> {
                        payments.incrementAndGet();
                        return true;
                    });
                }));
            }
            ready.countDown();
            int won = 0;
            for (var candidate : contenders) if (candidate.get(20,TimeUnit.SECONDS)) won++;
            check(won == 1 && payments.get() == 1 && Channels.get(live.id()).tray().count(0) == 0,
                "Sixty-four views and eight writers can charge the same seven units once");
        }
    }

    private static void ledger(Path dir, String ore, Channels.Reporter report) throws Exception {
        Path file = dir.resolve("Channels.bson");
        Path saved = dir.resolve("clean-copy");
        Path receipt = dir.resolve("Channels.bson.receipt");
        Path sealed = dir.resolve("clean-receipt");
        Path session = dir.resolve("Channels.bson.session");
        UUID owner = UUID.randomUUID();
        Channels.open(file, report);
        var primary = add(owner,null);
        var id = Channels.Ticket.read(primary).id();
        var codes = new ArrayList<>(List.of(primary));
        for (int i = 1; i < 64; i++) codes.add(add(owner,id));
        check(Channels.join(owner,ECHO,UUID.randomUUID(),id,s -> true).contains("no spare"),
            "The sixty-fifth view is refused");
        var tray = Channels.get(id).tray();
        var stock = copy(tray,ore,7);
        check(Channels.replace(tray,stock) && Channels.get(id).id()==tray.id(),
            "A published transaction keeps the exact live parcel key");
        stock.take(1, s -> true,false);
        check(Channels.get(id).tray().count(0)==7,"The caller cannot mutate a published snapshot");
        Channels.close();
        check(!Files.exists(session),"Orderly shutdown releases the session");
        Channels.open(file, report);
        var live = Channels.get(id);
        check(live.seats().size()==64 && live.tray().count(0)==7,"All sixty-four views survived a reload");
        contend(codes,live.tray());
        var removed = codes.getLast();
        var empty = Channels.resolve(ECHO,removed).tray();
        var stale = copy(empty,ore,5);
        check(Channels.leave(owner,ECHO,removed,false,s -> true).contains("cleared")
            && Channels.retired(removed) && !Channels.replace(empty,stale)
            && Channels.get(id).tray().count(0)==0,"An unlinked seat cannot spend a pending preview");

        var second = add(owner,null);
        var next = Channels.resolve(ECHO,second).tray();
        var first = Channels.get(id).tray();
        var trials = List.of(copy(first,ore,3),copy(next,ore,4));
        var originals = List.of(first,next);
        check(!Channels.commit(originals,trials,() -> false) && Channels.get(id).tray()==first
            && Channels.get(next.id()).tray()==next,"Failed payment leaves both channels unchanged");
        check(Channels.commit(originals,trials,() -> true),"Publish both trays together");
        Channels.close();
        Files.copy(file,saved);
        Files.copy(receipt,sealed);
        Channels.open(file, report);
        first = Channels.get(id).tray();
        check(first.count(0)==3 && Channels.get(next.id()).tray().count(0)==4,"Atomic pair survives reload");

        // Simulate process loss while an external player inventory is still unsaved.
        check(Channels.replace(first,copy(first,ore,5)) && Files.exists(session),"Record the affected channel");
        byte[] dirty = Files.readAllBytes(file);
        byte[] marker = Files.readAllBytes(session);
        Channels.open(file, report);
        check(Channels.get(id)==null && Channels.held(primary) && !Channels.retired(primary)
            && !Channels.leave(owner,ECHO,primary,true,s -> true).contains("cleared"),
            "No withdrawal, reset or forgetting on an uncertain ledger");
        var available = Channels.resolve(ECHO,second).tray();
        check(available.count(0)==4 && Channels.replace(available,copy(available,ore,2)),
            "An untouched channel remains usable after interrupted shutdown");
        Channels.close();
        check(Arrays.equals(Files.readAllBytes(session),marker) && !Arrays.equals(Files.readAllBytes(file),dirty),
            "A clean shutdown keeps previous unresolved IDs");
        Channels.open(file, report);
        check(Channels.held(primary) && Channels.get(next.id()).tray().count(0)==6,
            "A subsequent session still requires recovery only for the affected ID");
        Channels.close();

        // Restore the complete stopped-server fixture, including the absence of a session file.
        Files.copy(saved,file,StandardCopyOption.REPLACE_EXISTING);
        Files.copy(sealed,receipt,StandardCopyOption.REPLACE_EXISTING);
        Files.delete(session);
        Channels.open(file, report);
        var recovered = Channels.resolve(ECHO,primary).tray();
        check(recovered.count(0)==3 && Channels.resolve(ECHO,second).tray().count(0)==4,
            "Restore the original matching snapshot");
        var charge = new AtomicInteger();
        var offer = copy(recovered,ore,1);
        // The file destination becomes unavailable between read and commit. No game save is involved.
        Files.move(file,dir.resolve("previous"));
        Files.createDirectory(file);
        Files.createFile(file.resolve("obstruction"));
        try {
            check(!Channels.commit(List.of(recovered),List.of(offer),() -> charge.incrementAndGet()==1)
                && charge.get()==0 && Channels.get(id)==null && !Channels.retired(primary),"Disk failure suspends access before payment");
        } finally {
            Files.delete(file.resolve("obstruction"));
            Files.delete(file);
            Files.move(dir.resolve("previous"),file);
        }
        check(Files.mismatch(file,saved)==-1 && Files.mismatch(receipt,sealed)==-1 && Channels.get(id).tray()==recovered
            && Channels.replace(recovered,offer),"Retry from the unchanged balance");
        Channels.close();
        Channels.open(file, report);
        check(Channels.get(id).tray().count(0)==4 && Channels.get(next.id()).tray().count(0)==4,
            "One accepted write after recovery");
        var last = Channels.resolve(ECHO, primary).tray();
        var broken = copy(last,ore,1);
        check(!Channels.commit(List.of(last),List.of(broken),() -> {
            throw new IllegalStateException("Interrupted external checkout");
        }) && Channels.get(id)==null,"An ambiguous inventory response stops checkout");
        Channels.close();
        Channels.open(file, report);
        check(Channels.held(primary) && !Channels.held(second) && Channels.resolve(ECHO,second).tray().count(0)==4,
            "Only the uncertain payment remains closed on restart");
        Channels.close();
        Files.writeString(session,"Stowage channels 1\nbroken");
        Channels.open(file, report);
        check(Channels.get(id)==null && !Channels.retired(primary) && Channels.get(next.id())==null,
            "Damaged recovery markers cannot retire or reopen any balance");
        Channels.close();
        check(Files.readString(session).endsWith("broken"),"Leave damaged evidence intact");
        Files.delete(session);
        Files.delete(saved);
        Files.delete(sealed);
        Files.delete(receipt);
        Files.delete(file);
    }

    static void run(String ore) {
        var warnings = new AtomicInteger();
        var failures = new AtomicInteger();
        Channels.Reporter report = (level, text, cause) -> {
            if (level==System.Logger.Level.WARNING && cause==null
                    && text.startsWith("Stowage closed 1 channel(s) after an interrupted save.")) {
                warnings.incrementAndGet();
            } else if (level==System.Logger.Level.ERROR &&
                    (text.startsWith("Cannot load Stowage channels.") && cause instanceof IOException
                    || text.startsWith("Stowage channel files unavailable") && cause instanceof IOException
                    || text.startsWith("Stowage channel settlement uncertain") && cause instanceof IllegalStateException ex
                        && "Interrupted external checkout".equals(ex.getMessage()))) {
                failures.incrementAndGet();
            } else throw new AssertionError(text, cause);
        };
        try {
            var dir = Files.createTempDirectory("stowage-recovery");
            try {
                ledger(dir, ore, report);
                Files.delete(dir);
            } finally {
                Channels.close();
            }
            check(warnings.get()==3 && failures.get()==3,"Three interrupted sessions, one failed save, one interrupted payment and a damaged marker");
        } catch (Exception e) { throw new AssertionError("Channel recovery",e); }
    }
}
