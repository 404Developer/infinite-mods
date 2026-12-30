package com.hytaleinfinite.selftest;

import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.StockView;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.selftest.ChannelTests.*;

/** The Gradle parent owns the disposable copies, process interruption and file fault tests. */
public final class StowageRecovery extends JavaPlugin {
    private static final ItemStack COPPER = new ItemStack("Ingredient_Bar_Copper");
    private static final int ROUNDS = 256;
    private enum Phase { Seed, Interrupt, Quarantine, Recheck, Restore, Resume, Probe, Blocked, Settled }
    private final Phase phase = Phase.valueOf(System.getProperty("infinite.test","").replaceFirst("^stowage(Recovery|FileFaults)",""));
    private final PretendPlayer first = new PretendPlayer(911), second = new PretendPlayer(912);
    private volatile World home;
    private World other;
    private ChannelTests workshop;
    private CompletableFuture<Boolean> warm;
    private CompletableFuture<World> shore;
    private CompletableFuture<Boolean> peer;
    private int elapsed, start, checks, round;
    private boolean finished;

    public StowageRecovery(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        try {
            if (!phase.name().equals(Files.readString(Path.of("disposable-recovery-world")))) {
                throw new IllegalStateException("Not a disposable recovery fixture");
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Missing disposable recovery fixture",failure);
        }
        getEventRegistry().registerGlobal(EventPriority.LAST,StartWorldEvent.class,event -> {
            if ("default".equals(event.getWorld().getName())) home = event.getWorld();
        });
    }

    @Override protected void start() { WorldTicks.register(this::tick); }

    private void require(boolean ok,String action) {
        if (!ok) throw new AssertionError(phase + " / " + action);
        checks++;
    }

    private void tick(World w) {
        if (finished || w != home || !HytaleServer.get().isBooted()) return;
        try {
            if (++elapsed > 2400) throw new AssertionError("Timed out at round " + round);
            if (elapsed == 1) {
                workshop = new ChannelTests(home,first,second,this::require);
                warm = PeerWorld.prepare(home,x(ONE),y(ONE),z(ONE),() -> true);
                if (phase != Phase.Seed) {
                    var existing = Universe.get().getWorld(SHORE);
                    var loaded = existing != null ? CompletableFuture.completedFuture(existing) : Universe.get().loadWorld(SHORE);
                    shore = loaded.thenCompose(world -> PeerWorld.prepare(world,x(TWO),y(TWO),z(TWO),
                        () -> Cabinet.at(world,TWO) != null).thenApply(ok -> ok ? world : null));
                }
            }
            if (!warm.isDone() || !warm.join()) return;
            if (phase == Phase.Seed) {
                seed();
                return;
            }
            if (other == null) {
                if (!shore.isDone()) return;
                other = shore.join();
                require(other != null && Cabinet.at(home,ONE) != null,"Both original Echo blocks are loaded");
                start = elapsed + 6;
            }
            if (elapsed < start || peer != null && !peer.isDone()) return;
            if (peer != null) {
                require(peer.join(),"Peer read or transfer at round " + round);
                peer = null;
            }
            if (phase == Phase.Quarantine || phase == Phase.Recheck) unavailable();
            else if (phase == Phase.Interrupt) compete();
            else if (phase == Phase.Probe || phase == Phase.Blocked || phase == Phase.Settled) probe();
            else restore();
        } catch (Throwable failure) {
            getLogger().atSevere().withCause(failure).log("[SelfTest] Recovery failure %s",phase);
            stop(false);
        }
    }

    private void seed() {
        if (start == 0) {
            first.join();
            second.join();
            start = -1;
        }
        if (start < 0) {
            if (first.hasJoined() & second.hasJoined()) start = elapsed + 16;
            return;
        }
        if (elapsed < start) return;
        int step = elapsed - start;
        if (step == 0) {
            first.keepUp(true);
            second.keepUp(true);
        }
        workshop.play(step);
        if (step == 799) {
            workshop.verify();
            stop(true);
        }
    }

    private static ItemPort port(World w,long p) { return ItemLookup.find(w,x(p),y(p),z(p),Direction.UP); }

    private static boolean has(World w,long p,int n) {
        var access = port(w,p);
        return access != null && COPPER.withQuantity(n).equals(access.extract(25,COPPER::isStackableWith,true));
    }

    private static boolean closed(World w,long p) {
        var access = port(w,p);
        var view = StockView.read(w,p,Direction.UP,null);
        return Cabinet.at(w,p) != null && (view == null || view.members().isEmpty())
            && (access == null || !access.canExtract() && !access.canInsert()
                && access.extract(1,s -> true,false) == null && access.insert(COPPER,false) == 0
                && access.stockSources().isEmpty() && access.stockInputs(COPPER).isEmpty());
    }

    private static final class Audit implements CommandSender {
        private final UUID id = UUID.randomUUID();
        private final boolean allowed;
        private final StringBuffer reply = new StringBuffer();
        Audit(boolean allowed) { this.allowed = allowed; }
        @Override public UUID getUuid() { return id; }
        @Override public String getUsername() { return "Archivist"; }
        @Override public boolean hasPermission(String key) { return allowed && key.equals("stowage.channel.recover"); }
        @Override public boolean hasPermission(String key, boolean fallback) { return hasPermission(key); }
        @Override public void sendMessage(Message message) { reply.append(message.getRawText()).append('\n'); }
        CompletableFuture<Void> run(String suffix) {
            return CommandManager.get().handleCommand(this, "stowagerecovery" + suffix);
        }
    }

    private CompletableFuture<Boolean> receipts() {
        var operator = new Audit(true);
        var guest = new Audit(false);
        var command = CommandManager.get().getCommandRegistration().get("stowagerecovery");
        require(command != null && command.hasPermission(operator) && !command.hasPermission(guest),
            "Receipt diagnostics require the explicit permission");
        return operator.run("").thenCompose(done -> {
            String listing = operator.reply.toString();
            var line = listing.lines().filter(row -> row.contains(" held / ")).findFirst().orElseThrow();
            String id = UUID.fromString(line.substring(line.indexOf(" held / ") - 36, line.indexOf(" held / "))).toString();
            operator.reply.setLength(0);
            return operator.run(" " + id).thenCompose(ignored -> guest.run(" " + id).handle((result, denial) ->
                listing.contains("1 payment holds") && listing.contains("matching stopped snapshot")
                && (phase != Phase.Quarantine || listing.contains(" / port / revision "))
                && operator.reply.toString().contains(id + " held / ") && !guest.reply.toString().contains(id)));
        });
    }

    private void unavailable() {
        int chest = phase == Phase.Quarantine ? 12 : 11;
        if (round++ == 0) {
            require(closed(home,ONE),"The interrupted channel refuses reads and writes");
            require(has(home,BAG,12) && has(home,ALSO,12),"An unrelated shared pack remains usable");
            require(has(home,RIGHT,chest) && has(home,HUB,chest),"Another shared chest is still usable via its controller");
            peer = receipts().thenCombine(CompletableFuture.supplyAsync(() -> closed(other,TWO),other),
                (receipt, remote) -> receipt && remote);
            return;
        }
        require(closed(home,ONE),"The remote seat did not unlock the affected channel");
        if (phase == Phase.Quarantine) {
            require(COPPER.equals(port(home,HUB).extract(1,COPPER::isStackableWith,false)) && has(home,RIGHT,11),
                "New work on an unaffected balance is allowed");
        }
        stop(true);
    }

    // Optional external fault probe on a separate disposable copy of Seed. The test plugin
    // never edits a ledger. Its parent temporarily removes or swaps ONE file at each gate.
    // Run Settled on the result, or Blocked on a copy with a missing checkpoint component.
    private ItemPort bagPort, echoPort, hubPort;
    private static boolean refuses(ItemPort p) {
        return p != null && !p.canInsert() && !p.canExtract() && !p.canInsertAll(java.util.List.of(COPPER))
            && p.stockInputs(COPPER).isEmpty() && p.stockSources().isEmpty()
            && p.insert(COPPER,false)==0 && p.extract(1,s -> true,false)==null
            && p.extractStock(COPPER,1,false)==0 && p.insertStock(COPPER,1,false)==0;
    }

    private void probe() throws IOException {
        if (phase != Phase.Probe) {
            if (round++ != 0) { stop(true); return; }
            if (phase == Phase.Blocked) {
                require(closed(home,ONE) && closed(home,HUB) && closed(home,RIGHT)
                    && port(home,BAG)==null && port(home,ALSO)==null, "No source or payment with an incomplete checkpoint");
                peer = CompletableFuture.supplyAsync(() -> closed(other,TWO),other);
            } else {
                require(has(home,ONE,9) && has(home,HUB,11) && has(home,RIGHT,11)
                    && has(home,BAG,10) && has(home,ALSO,10), "Exactly four withdrawals across live file faults and reboot");
                peer = CompletableFuture.supplyAsync(() -> has(other,TWO,9),other);
            }
            return;
        }
        if (round == 0) {
            bagPort = port(home,BAG);
            echoPort = port(home,ONE);
            hubPort = port(home,HUB);
            require(has(home,ONE,10) && has(home,HUB,12) && has(home,BAG,12)
                && move(home,ALSO,false) && has(home,BAG,11), "Start with one paid pack edit");
            Files.createFile(Path.of("probe-ready-1"));
            round++;
            return;
        }
        // Gates 1..3 exercise the marker, ledger and receipt respectively.
        if (round <= 9) {
            int gate = (round+2)/3;
            if (round%3 == 1) {
                if (!Files.exists(Path.of("probe-obstructed-"+gate))) return;
                require(refuses(bagPort) && refuses(echoPort) && refuses(hubPort),
                    "Retained views refuse previews and transfers at gate " + gate);
                require(closed(home,ONE) && closed(home,RIGHT) && port(home,ALSO)==null,
                    "New lookups refuse transfers at gate " + gate);
                peer = CompletableFuture.supplyAsync(() -> closed(other,TWO),other);
            } else if (round%3 == 2) {
                Files.createFile(Path.of("probe-refused-"+gate));
            } else {
                if (!Files.exists(Path.of("probe-restored-"+gate))) return;
                require(has(home,ONE,10) && has(home,HUB,12) && has(home,RIGHT,12)
                    && has(home,ALSO,11) && has(home,BAG,11), "Exact restoration at gate " + gate);
                if (gate < 3) Files.createFile(Path.of("probe-ready-"+(gate+1)));
            }
            round++;
            return;
        }
        if (round++ == 10) {
            require(bagPort.extractStock(COPPER,1,false)==1 && hubPort.extractStock(COPPER,1,false)==1,
                "Retained ports resume after exact restoration");
            peer = CompletableFuture.supplyAsync(() -> move(other,TWO,false),other);
            return;
        }
        require(has(home,ONE,9) && has(home,HUB,11) && has(home,ALSO,10), "One successful debit per restored channel");
        stop(true);
    }

    private boolean fullTest;

    private static boolean echo(World world, long pos, int expected) {
        var view = StockView.read(world, pos, Direction.UP, null);
        if (view == null || view.members().size() != 1) return false;
        var member = view.members().getFirst();
        return member.slots() == 128 && member.stock().size() == 1 && member.stock().getFirst().quantity() == expected
            && COPPER.isStackableWith(member.stock().getFirst().example());
    }

    private void restore() {
        int expected = phase == Phase.Restore ? 10 : 9;
        if (phase == Phase.Restore && !fullTest) {
            fullTest = true;
            int max = 128 * COPPER.getItem().getMaxStack();
            int space = max - expected;
            var entry = port(home, ONE).stockInputs(COPPER).getFirst();
            require(echo(home, ONE, expected) && entry.insertStock(COPPER, space + 1, true) == space
                && has(home, ONE, expected), "Preview the full 128-stack channel without charging");
            require(entry.insertStock(COPPER, space + 1, false) == space && echo(home, ONE, max)
                && port(home, ONE).insert(COPPER, false) == 0, "The 128th stack fits and the next unit does not");
            peer = CompletableFuture.supplyAsync(() -> {
                if (!echo(other, TWO, max)) return false;
                var source = port(other, TWO).stockSources().getFirst();
                return source.extractStock(COPPER, max + 1, true) == max
                    && source.extractStock(COPPER, space, false) == space && echo(other, TWO, expected);
            }, other);
            return;
        }
        if (round++ == 0) {
            require(has(home,ONE,expected) && has(home,HUB,12) && has(home,BAG,12),"Original stopped-world quantities");
            require(echo(home, ONE, expected), "A single 128-stack account remains after remote redemption and reboot");
            peer = CompletableFuture.supplyAsync(() -> has(other,TWO,expected) && (phase == Phase.Resume
                || COPPER.equals(port(other,TWO).extract(1,COPPER::isStackableWith,false))),other);
            return;
        }
        require(has(home,ONE,9) && has(home,RIGHT,12) && has(home,ALSO,12),"One remote withdrawal, no duplicated stock");
        stop(true);
    }

    private static boolean move(World w,long pos,boolean giving) {
        var access = port(w,pos);
        return giving ? access.insert(COPPER,false) == 1
            : COPPER.equals(access.extract(1,COPPER::isStackableWith,false));
    }

    private final long[] durations = new long[2 * ROUNDS];
    private final int[] attempts = new int[2 * ROUNDS];

    private boolean measured(World w, long pos, boolean giving, int slot) {
        long start = System.nanoTime();
        for (int i = 1; i <= 3; i++) {
            if (!move(w, pos, giving)) continue;
            durations[slot] = System.nanoTime() - start;
            attempts[slot] = i;
            return true;
        }
        return false;
    }

    private void compete() throws IOException {
        // One world sends and the other takes, swapping sides every round.
        // Two writes can legitimately race. Retry only the side which made no change.
        if (round < ROUNDS) {
            require(has(home,ONE,10),"Conserved across both clocks at round " + round);
            boolean deposit = (round & 1) == 0;
            int slot = round * 2;
            peer = CompletableFuture.supplyAsync(() -> measured(other,TWO,!deposit,slot + 1),other);
            require(measured(home,ONE,deposit,slot),"Local change accepted");
            round++;
            return;
        }
        if (round++ == ROUNDS) {
            require(has(home,ONE,10),"All paired transfers settled");
            var ordered = durations.clone();
            Arrays.sort(ordered);
            int n = ordered.length;
            require(ordered[0] > 0 && Arrays.stream(attempts).min().orElse(0) > 0, "Count accepted transfers only");
            getLogger().atInfo().log("[SelfTest] %d durable transfers in %d attempts including both worlds and retries, "
                + "total %d us, mean %d us, p50 %d us, p95 %d us, max %d us", n, Arrays.stream(attempts).sum(),
                Arrays.stream(ordered).sum()/1000, Arrays.stream(ordered).sum()/n/1000,
                ordered[n/2]/1000, ordered[n*95/100]/1000, ordered[n-1]/1000);
            peer = CompletableFuture.supplyAsync(() -> COPPER.withQuantity(3)
                .equals(port(other,TWO).extract(3,COPPER::isStackableWith,false)),other);
            return;
        }
        require(has(home,ONE,7) && has(home,HUB,12) && has(home,ALSO,12),"Stop after exactly one affected debit");
        getLogger().atInfo().log("[SelfTest] %d cross-world rounds, %d checks, Echo 10 to 7, chest 12, pack 12",ROUNDS,checks);
        Files.createFile(Path.of("recovery-stop-ready.tmp"));
        Files.writeString(Path.of("recovery-stop-ready.tmp"),"Echo debited");
        Files.move(Path.of("recovery-stop-ready.tmp"),Path.of("recovery-stop-ready"));
        finished = true;
    }

    private void stop(boolean ok) {
        finished = true;
        getLogger().atInfo().log("[SelfTest] DONE: %s %s %d checks",phase,ok ? "passed" : "checks failed",checks);
        HytaleServer.get().shutdownServer();
    }
}
