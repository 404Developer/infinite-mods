package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A liquid that is drained while the game saves leaves its section a step later. A world that stops first may not
 * bring it back. That world stands still for the test, so no step comes in between.
 */
final class WorldStopTests {
    private static final String NAME = "selftest_stop", OIL = WorldLiquids.sourceId("CrudeOil");
    /** Oil that is drained, and oil beside it that stays. */
    private static final int X = 8, KEPT = 12, Z = 8;
    /** Two sections: the save of the first is over, that of the second still runs. */
    private static final int[] Y = {72, 104};

    private final SelfTest test;
    private final int second;
    private World peer;
    private Runnable finish;
    /** What the second section held when its save was over. */
    private volatile int during = Fluid.EMPTY_ID;

    WorldStopTests(SelfTest test, World home) {
        this.test = test;
        second = home.getTps();
    }

    void use(PretendPlayer visitor, Runnable then) {
        finish = then;
        open(Universe.get().addWorld(NAME, "Void", null), () -> on(() -> {
            boolean done = true;
            for (int y : Y) {
                done &= Fluids.set(peer, X, y, Z, OIL, 1) && Fluids.set(peer, KEPT, y, Z, OIL, 1);
                chunk(y).setSaving(true);
                done &= Fluids.drain(peer, X, y, Z) && Fluids.fluid(peer, X, y, Z) == null && left(X, y).equals(OIL);
            }
            var saving = fluids(Y[1]);
            chunk(Y[0]).setSaving(false);
            // The game waits for this one before it closes the world.
            peer.getChunkStore().getStore().getResource(ChunkStore.SAVE_RESOURCE).pushSavingFuture(CompletableFuture.runAsync(
                () -> during = saving.getFluidId(X, Y[1], Z), CompletableFuture.delayedExecutor(2, TimeUnit.SECONDS)));
            return done;
        }, drained -> close(() -> open(Universe.get().loadWorld(NAME), () -> on(() -> List.of(left(X, Y[0]), left(KEPT, Y[0]), left(X, Y[1]), left(KEPT, Y[1])), oil -> {
            test.expect(drained, "oil is drained at once while the world is being saved");
            test.expect(oil.get(0).isEmpty() && oil.get(1).equals(OIL), "oil that waited for its turn is gone from the saved world, the rest is there, " + oil);
            test.expect(oil.get(2).isEmpty() && oil.get(3).equals(OIL), "and so with oil that waited for a save, " + oil);
            test.expect(name(during).equals(OIL), "that save got to finish first, " + name(during));
            peer.getWorldConfig().setDeleteOnRemove(true);
            close(finish);
        })))));
    }

    /** Stops the clock of the world, and loads both sections. */
    private void open(CompletableFuture<World> opening, Runnable then) {
        ready(opening, "open a world to stop", world -> {
            peer = world;
            peer.setTicking(false);
            var loading = new ArrayList<CompletableFuture<Ref<ChunkStore>>>();
            for (int y : Y) loading.add(peer.getChunkStore().getChunkSectionReferenceAtBlockAsync(X, y, Z));
            ready(CompletableFuture.allOf(loading.toArray(CompletableFuture[]::new)).thenApply(all -> true), "load two sections of it", all -> then.run());
        });
    }

    private void close(Runnable then) {
        ready(Universe.get().removeWorldAsync(NAME), "stop the world", stopped -> {
            test.expect(stopped && Universe.get().getWorld(NAME) == null, "the world has stopped");
            then.run();
        });
    }

    private <T> void on(Supplier<T> read, Consumer<T> then) { ready(CompletableFuture.supplyAsync(read, peer), "do that on its own thread", then); }

    /** Goes on when it's there. Without it there is nothing more to check. */
    private <T> void ready(CompletableFuture<T> soon, String what, Consumer<T> then) {
        test.when(soon::isDone, 30 * second, () -> {
            var got = soon.isDone() && !soon.isCompletedExceptionally() ? soon.join() : null;
            if (test.expect(got != null, what + (soon.isCompletedExceptionally() ? ", " + soon.exceptionNow() : ""))) then.accept(got);
            else finish.run();
        });
    }

    private ChunkSection chunk(int y) { return part(y, ChunkSection.getComponentType()); }
    private FluidSection fluids(int y) { return part(y, FluidSection.getComponentType()); }

    private <T extends Component<ChunkStore>> T part(int y, ComponentType<ChunkStore, T> type) {
        return peer.getChunkStore().getStore().getComponent(Blocks.sectionRef(peer, X, y, Z), type);
    }

    /** What the section itself holds, whatever has been drained. */
    private String left(int x, int y) { return name(fluids(y).getFluidId(x, y, Z)); }
    private static String name(int id) { return id == Fluid.EMPTY_ID ? "" : Fluid.getAssetMap().getAsset(id).getId(); }
}
