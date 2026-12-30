package com.hytaleinfinite.selftest;

import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.server.core.HytaleServer;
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

    private void unavailable() {
        int chest = phase == Phase.Quarantine ? 12 : 11;
        if (round++ == 0) {
            require(closed(home,ONE),"The interrupted channel refuses reads and writes");
            require(has(home,BAG,12) && has(home,ALSO,12),"An unrelated shared pack remains usable");
            require(has(home,RIGHT,chest) && has(home,HUB,chest),"Another shared chest is still usable via its controller");
            peer = CompletableFuture.supplyAsync(() -> closed(other,TWO),other);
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

    private void restore() {
        int expected = phase == Phase.Restore ? 10 : 9;
        if (round++ == 0) {
            require(has(home,ONE,expected) && has(home,HUB,12) && has(home,BAG,12),"Original stopped-world quantities");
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

    private void compete() throws IOException {
        // One world sends and the other takes, swapping sides every round.
        // Two writes can legitimately race. Retry only the side which made no change.
        if (round < ROUNDS) {
            require(has(home,ONE,10),"Conserved across both clocks at round " + round);
            boolean deposit = (round & 1) == 0;
            peer = CompletableFuture.supplyAsync(() -> {
                for (int i=0; i<3; i++) if (move(other,TWO,!deposit)) return true;
                return false;
            },other);
            int tries = 0;
            while (tries < 3 && !move(home,ONE,deposit)) tries++;
            require(tries < 3,"Local change accepted");
            round++;
            return;
        }
        if (round++ == ROUNDS) {
            require(has(home,ONE,10),"All paired transfers settled");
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
