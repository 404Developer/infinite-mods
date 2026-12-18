package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailGates;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Two real worlds with different directions, ticking independently. Keep all test reporting on the first. */
record WorldGateTests(SelfTest test, World world, int x, int y, int z, UUID owner) {
    private static final String GATE = "Ash Pass";
    private static final String PEER = "farshore";

    private long pos() { return BlockPos.pack(x, y, z); }

    void run(Runnable finish) {
        test.when(() -> Universe.get().getWorld(PEER) != null, 260, () -> {
            var other = Universe.get().getWorld(PEER);
            if (!test.expect(other != null && other != world && !other.isInThread()
                    && !other.getWorldConfig().getUuid().equals(world.getWorldConfig().getUuid()),
                    "the rail gate test owns two independent worlds")) {
                finish.run();
                return;
            }
            var loaded = other.getChunkStore().getChunkSectionReferenceAtBlockAsync(x, y, z);
            var prepared = loaded.thenApplyAsync(ref -> {
                if (ref == null) return false;
                var store = ref.getStore();
                var section = store.getComponent(ref, ChunkSection.getComponentType());
                var chunk = other.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(x, z), WorldChunk.getComponentType());
                chunk.addKeepLoaded();
                section.addKeepLoaded();
                WorldTicks.register(w -> {
                    if (w != other || !ref.isValid()) return;
                    section.resetActiveTimer();
                    var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
                    if (store.getComponent(ref, sleeping) != null) store.tryRemoveComponent(ref, sleeping);
                });
                return build(other, Direction.SOUTH);
            }, other);
            test.expect(build(world, Direction.EAST), "lay the departure station and its approach");
            test.when(prepared::isDone, 420, () -> {
                if (!test.expect(prepared.getNow(false), "lay a receiving station on the other world's own thread")) {
                    finish.run();
                    return;
                }
                test.later(9, () -> connect(other, finish));
            });
        });
    }

    private boolean build(World where, Direction along) {
        var turn = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == along).findFirst().orElseThrow();
        for (int d = -6; d <= 7; d++) {
            int bx = x + d * along.dx, bz = z + d * along.dz;
            for (int h = 4; h >= -1; h--) {
                if (Blocks.type(where, bx, y + h, bz) != BlockType.EMPTY) Blocks.place(where, bx, y + h, bz, "air", Direction.UP);
            }
            Blocks.place(where, bx, y - 1, bz, "Rock_Stone", Direction.UP);
            if (!Blocks.place(where, bx, y, bz, Railways.TRACK.get(d == 0 || d == -6 ? Rail.STOP : Rail.STRAIGHT), turn))
                return false;
        }
        return true;
    }

    private void on(World other, BooleanSupplier action, String label, Runnable next) {
        var answer = CompletableFuture.supplyAsync(action::getAsBoolean, other);
        test.when(answer::isDone, 90, () -> {
            test.expect(answer.getNow(false), label);
            next.run();
        });
    }

    private void connect(World other, Runnable finish) {
        test.expect(!RailGates.configure(world, pos(), owner, true) && RailDispatch.name(world, pos(), GATE)
            && RailGates.configure(world, pos(), owner, true) && RailGates.status(world, pos()).startsWith("Waiting"),
            "only an explicitly named station can become a gate");
        var stranger = UUID.randomUUID();
        on(other, () -> RailDispatch.name(other, pos(), GATE) && RailGates.configure(other, pos(), stranger, true)
                && RailGates.status(other, pos()).startsWith("Waiting"),
            "someone else's matching name cannot divert the train", () -> {
            test.expect(RailGates.status(world, pos()).startsWith("Waiting"), "both owners have isolated channels");
            on(other, () -> RailGates.configure(other, pos(), stranger, false)
                    && RailGates.configure(other, pos(), owner, true)
                    && RailGates.status(other, pos()).startsWith("Gate linked"),
                "the same operator links both worlds", () -> {
                long second = BlockPos.pack(x - 6, y, z);
                test.expect(RailGates.status(world, pos()).startsWith("Gate linked")
                    && RailDispatch.name(world, second, GATE) && RailGates.configure(world, second, owner, true)
                    && RailGates.status(world, pos()).startsWith("More than two"),
                    "an ambiguous third station closes the link");
                test.expect(RailGates.configure(world, second, owner, false)
                    && RailGates.status(world, pos()).startsWith("Gate linked"), "removing the extra gate restores the pair");
                finish.run();
            });
        });
    }
}
