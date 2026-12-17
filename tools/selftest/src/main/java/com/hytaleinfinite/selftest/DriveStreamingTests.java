package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;

/** Motors and loads on opposite sides of a real section boundary. */
record DriveStreamingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String DYNAMO = "Kinetic_Dynamo";
    private static final String SHAFT = "Kinetic_Shaft";

    private void load(Runnable ready, Runnable done) {
        var future = world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x, y, z);
        test.when(future::isDone, 20 * world.getTps(), () -> {
            if (!test.expect(future.isDone() && !future.isCompletedExceptionally() && future.join() != null
                    && future.join().isValid(), "load the far drive section")) {
                done.run();
                return;
            }
            var ref = future.join();
            var store = world.getChunkStore().getStore();
            var section = store.getComponent(ref, ChunkSection.getComponentType());
            section.resetActiveTimer();
            var nonTicking = ChunkStore.REGISTRY.getNonTickingComponentType();
            if (store.getComponent(ref, nonTicking) != null) store.tryRemoveComponent(ref, nonTicking);
            test.later(2, ready);
        });
    }

    void run(Runnable done) {
        load(() -> {
            test.place(x, y, z, MOTOR, Direction.NORTH);
            test.expect(KineticSource.set(world, x, y, z, 32), "set the live source before unloading");
            test.place(x, y, z - 1, SHAFT, Direction.SOUTH);
            test.place(x, y, z - 2, DYNAMO, Direction.SOUTH);
            test.place(x + 5, y, z, DYNAMO, Direction.NORTH);
            test.place(x + 5, y, z - 1, SHAFT, Direction.SOUTH);
            test.place(x + 5, y, z - 2, MOTOR, Direction.SOUTH);
            test.later(6, () -> unload(done));
        }, done);
    }

    private void unload(Runnable done) {
        verify(32, 16, "before unloading");
        var ref = Blocks.sectionRef(world, x, y, z);
        var section = ref == null ? null : world.getChunkStore().getStore().getComponent(ref, ChunkSection.getComponentType());
        if (!test.expect(section != null && !section.shouldKeepLoaded(), "the test owns the unpinned boundary section")) {
            done.run();
            return;
        }
        world.getChunkStore().removeSection(ref, RemoveReason.UNLOAD);
        test.expect(absent(), "unload a remote motor and load without unloading the workshop");
        test.later(3 * world.getTps(), () -> {
            test.expect(absent(), "the far section stays absent after normal cleanup");
            KineticNetworks.of(world).markDirtyAround(x, y, z - 1);
            KineticSource.set(world, x + 5, y, z - 2, 40);
            test.later(5, () -> {
                verify(32, 40, "after recalculating the loaded side");
                var net = KineticNetworks.of(world);
                test.expect(absent() && net.node(x, y, z) == null && net.node(x + 5, y, z) == null,
                    "remembering torque and stress does not wake or simulate the far blocks");
                test.place(x, y, z - 1, "air", Direction.UP);
                test.later(6, () -> {
                    test.expect(net.speed(x, y, z - 2) == 0 && absent(), "cutting a live shaft stops the disconnected load");
                    load(() -> restore(done), done);
                });
            });
        });
    }

    private boolean absent() {
        return Blocks.sectionRef(world, x, y, z) == null && Blocks.sectionRef(world, x, y, z - 1) != null;
    }

    private void restore(Runnable done) {
        test.place(x, y, z, "air", Direction.UP);
        test.place(x, y, z, MOTOR, Direction.NORTH);
        test.expect(KineticSource.set(world, x, y, z, 12), "set the live source on reload");
        test.place(x, y, z - 1, SHAFT, Direction.SOUTH);
        test.place(x + 5, y, z, "air", Direction.UP);
        KineticNetworks.of(world).markDirtyAround(x + 5, y, z);
        test.later(8, () -> {
            var net = KineticNetworks.of(world);
            var drive = net.node(x, y, z - 2);
            var unloaded = net.node(x + 5, y, z - 2);
            test.expect(drive != null && Math.abs(drive.speed()) == 12 && drive.network().capacity() == 12 * 16384
                && unloaded != null && unloaded.network().stress() == 0 && unloaded.network().size() == 2,
                "on reload the changed source and removed load supersede their remembered values " + drive + " " + unloaded);
            done.run();
        });
    }

    private void verify(int supply, int draw, String when) {
        var net = KineticNetworks.of(world);
        var localLoad = net.node(x, y, z - 2);
        var localMotor = net.node(x + 5, y, z - 2);
        test.expect(localLoad != null && Math.abs(localLoad.speed()) == supply && localLoad.network().size() == 3
                && localLoad.network().capacity() == supply * 16384 && localLoad.network().stress() == supply * 4,
            "keep the remote source speed and capacity " + when + " " + localLoad);
        test.expect(localMotor != null && Math.abs(localMotor.speed()) == draw && localMotor.network().size() == 3
                && localMotor.network().stress() == draw * 4,
            "apply the remote load to the actual shaft speed " + when);
    }
}
