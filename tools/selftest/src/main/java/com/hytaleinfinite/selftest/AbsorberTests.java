package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldRift;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.bson.BsonString;

/** Reproduce an already-paid pull in an empty, loaded section. No terrain authority is granted. */
record AbsorberTests(SelfTest test, World world, int x, int y, int z) {
    private long pos(int dx, int dy, int dz) { return BlockPos.pack(x + dx, y + dy, z + dz); }

    private void put(long at, String block) {
        test.expect(Blocks.place(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at), block, RotationTuple.NONE),
            "fit radiation test cell " + block + " at " + at);
    }

    void run(Runnable done) {
        var loaded = PeerWorld.prepare(world, x, y, z, () -> true);
        test.when(loaded::isDone, world.getTps() * 25, () -> {
            if (!test.expect(loaded.getNow(false), "open a separate section to measure radiation")) {
                done.run();
                return;
            }
            test.later(6, () -> saturated(done));
        });
    }

    @SuppressWarnings("unchecked")
    private void pull(int dx, int dy, int dz) {
        var state = new BsonDocument("Owner", new BsonString(new UUID(0, 52_820).toString()));
        state.put("Collapsed", BsonBoolean.TRUE);
        state.put("Growth", new BsonInt32(99));
        state.put("Pull", new BsonInt64(pos(-4 * dx, -4 * dy, -4 * dz)));
        state.put("Delay", new BsonInt32(1));
        var type = (ComponentType<ChunkStore, FieldRift>) ChunkStore.REGISTRY.getData().getComponentType("CircuitryFieldRift");
        var ref = BlockModule.getBlockEntity(world, x, y, z);
        ref.getStore().putComponent(ref, type, FieldRift.CODEC.decode(state, new ExtraInfo()));
    }

    private int growth() { return Accelerators.rift(world, pos(0, 0, 0)).growth(); }

    private void saturated(Runnable done) {
        put(pos(0, 0, 0), Accelerators.RIFT);
        long near = pos(1, 0, 0), far = pos(2, 0, 0);
        put(near, Accelerators.ABSORBER);
        put(far, Accelerators.ABSORBER);
        var front = Accelerators.power(world, near);
        var rear = Accelerators.power(world, far);
        front.setEnergy(front.getCapacity());
        pull(1, 0, 0);
        test.later(6, () -> {
            test.expect(growth() == 99 && front.getAmount() == 1_000_000 && rear.getAmount() == 0,
                "a full absorber intercepts all rays without passing power or feeding growth " + growth());
            front.extract(17, false);
            pull(1, 0, 0);
            test.later(6, () -> {
                test.expect(growth() == 99 && front.getAmount() == 1_000_000 && rear.getAmount() == 0,
                    "only seventeen free units enter the first collector");
                put(near, "Rock_Stone");
                pull(1, 0, 0);
                test.later(6, () -> {
                    test.expect(growth() == 100 && rear.getAmount() == 0, "a fully screened emission grows one stage");
                    put(near, "air");
                    put(far, "air");
                    spread(Direction.EAST, () -> spread(Direction.UP, () -> spread(Direction.NORTH, () -> transfer(done))));
                });
            });
        });
    }

    private void spread(Direction forward, Runnable done) {
        var row = new ArrayList<Long>();
        long centre = pos(5 * forward.dx, 5 * forward.dy, 5 * forward.dz);
        row.add(centre);
        for (var side : Direction.ALL) {
            if (side != forward && side != forward.opposite()) row.add(BlockPos.offset(centre, side));
        }
        for (long point : row) put(point, Accelerators.ABSORBER);
        pull(forward.dx, forward.dy, forward.dz);
        test.later(6, () -> {
            long[] levels = row.stream().mapToLong(p -> Accelerators.power(world, p).getAmount()).toArray();
            test.expect(levels.length == 5 && Arrays.stream(levels).allMatch(amount -> amount == 50_000) && growth() == 99,
                "five independent directions reach a collector five blocks " + forward + " " + Arrays.toString(levels));
            for (long point : row) put(point, "air");
            done.run();
        });
    }

    private void transfer(Runnable done) {
        put(pos(0, 0, 0), "air");
        long point = pos(0, 0, 5);
        put(point, Accelerators.ABSORBER);
        var collector = Accelerators.power(world, point);
        var sink = new Listener();
        sink.source = EnergyLookup.find(world, x, y, z + 5, Direction.NORTH);
        var here = world.getWorldConfig().getUuid();
        long receiver = pos(0, 0, 4);
        EnergyLookup.registerProvider((w, a, b, c, face) -> sink.source != null && BlockPos.pack(a, b, c) == receiver
            && here.equals(w.getWorldConfig().getUuid()) ? sink : null);
        collector.setEnergy(1000);
        test.later(6, () -> {
            sink.source = null;
            test.expect(sink.called && sink.drawn == 0 && sink.received == 321 && collector.getAmount() == 679,
                "a receiver cannot pull its own incoming offer twice " + sink.received + "/" + sink.drawn + "/" + collector.getAmount());
            put(point, "air");
            fitted(done);
        });
    }

    private void fitted(Runnable done) {
        String socket = "Circuitry_Acceptor_Module";
        long point = pos(0, 0, 5);
        put(point, Accelerators.ABSORBER);
        put(pos(0, 0, 3), "Circuitry_High_Capacity_Battery");
        test.later(6, () -> {
            test.expect(Blocks.place(world, x, y, z + 4, socket, ModulePlacement.rotation(Direction.NORTH)),
                "mount an Acceptor on the battery behind the absorber");
            test.later(8, () -> {
                var collector = Accelerators.power(world, point);
                var battery = EnergyLookup.find(world, x, y, z + 3, null);
                var checks = new AtomicInteger();
                var guard = MachinePermissions.register(c -> {
                    if (c.world() == world && c.x() == x && c.y() == y && c.z() == z + 4
                            && socket.equals(c.action()) && checks.incrementAndGet() == 2) {
                        put(point, "air");
                        put(point, Accelerators.ABSORBER);
                    }
                    return MachinePermissions.Decision.PASS;
                });
                collector.setEnergy(917);
                test.later(6, () -> {
                    guard.close();
                    var replacement = Accelerators.power(world, point);
                    test.expect(checks.get() == 2 && replacement != null && collector != replacement
                            && replacement.getAmount() == 0 && battery.getAmount() == 0 && collector.getAmount() == 917,
                        "the last Acceptor check cannot export from a removed absorber, got " + checks.get()
                            + " checks and " + battery.getAmount() + " E delivered");
                    replacement.setEnergy(279);
                    test.later(6, () -> {
                        test.expect(battery.getAmount() == 279 && replacement.getAmount() == 0,
                            "the new absorber exports its own 279 E to the rear Acceptor");
                        put(point, "air");
                        put(pos(0, 0, 4), "air");
                        put(pos(0, 0, 3), "air");
                        done.run();
                    });
                });
            });
        });
    }

    private static final class Listener implements EnergyStorage {
        private EnergyStorage source;
        private long drawn, received;
        private boolean called;

        @Override public long getCapacity() { return 321; }
        @Override public long getAmount() { return received; }
        @Override public long extract(long n, boolean simulate) { return 0; }
        @Override public long insert(long n, boolean simulate) {
            long accepted = Math.min(getCapacity() - received, n);
            if (simulate || called || accepted == 0) return accepted;
            called = true;
            received += accepted;
            drawn = source.extract(1000, false);
            return accepted;
        }
    }
}
