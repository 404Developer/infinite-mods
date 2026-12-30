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

/** Six disposable boots. The Gradle parent owns the interruption and both stopped-world copies. */
public final class StowageRecovery extends JavaPlugin {
    private static final ItemStack COPPER = new ItemStack("Ingredient_Bar_Copper");
    private static final int ROUNDS = 256;
    private enum Phase { Seed, Interrupt, Quarantine, Recheck, Restore, Resume }
    private final Phase phase = Phase.valueOf(System.getProperty("infinite.test","").replaceFirst("^stowageRecovery",""));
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
