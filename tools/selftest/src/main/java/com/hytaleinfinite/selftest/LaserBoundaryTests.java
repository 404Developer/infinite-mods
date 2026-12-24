package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import java.util.List;

/** Load a saved rig in stages. Separate sections hold the receiver, barrel, optical fittings and signal. */
record LaserBoundaryTests(SelfTest test, World world, int x, int y, int z) {
    private record Rig(int x, int z) {}
    private static final Rig BARREL = new Rig(6, 31), TARGET = new Rig(16, 29);
    private static final Rig OPTIC = new Rig(0, 5), REMOVED = new Rig(0, 11), SIGNAL = new Rig(0, 18);
    private static final List<Rig> ALL = List.of(BARREL, TARGET, OPTIC, REMOVED, SIGNAL);
    private static final String STONE = "Rock_Stone";

    private boolean send(Rig rig) { return rig == BARREL || rig == TARGET; }
    private MiningMachine lens(Rig rig) { return MiningMachines.at(world, x + rig.x, y, z + rig.z); }
    private void put(Rig rig, int dz, String id) { test.place(x + rig.x, y, z + rig.z + dz, id, Direction.UP); }

    private void sides(Runnable loaded) {
        var edge = PeerWorld.prepare(world, x - 1, y, z + 5, () -> true);
        var far = PeerWorld.prepare(world, x + 6, y, z + 32, () -> true);
        var all = edge.thenCombine(far, (a,b) -> a && b);
        test.when(all::isDone, world.getTps() * 12, () -> {
            test.expect(all.isDone() && !all.isCompletedExceptionally() && all.getNow(false), "load the other two sections");
            test.later(3, loaded);
        });
    }

    void build(Runnable done) {
        sides(() -> {
            for (var rig : ALL) {
                put(rig, 0, MiningMachines.LASER);
                put(rig, 5, send(rig) ? Batteries.HIGH_CAPACITY : STONE);
            }
            test.later(5, () -> {
                for (var rig : ALL) put(rig, 1, Cores.FRAME);
                for (var rig : List.of(OPTIC, REMOVED)) {
                    test.expect(Blocks.place(world, x - 1, y, z + rig.z, "Circuitry_Quarry_Module",
                        ModulePlacement.rotation(Direction.EAST)), "mount a cross-section optical fitting at " + rig);
                }
                test.place(x - 1, y, z + SIGNAL.z, "Signals_Constant", Direction.UP);
                done.run();
            });
        });
    }

    void arm(PretendPlayer owner) {
        for (var rig : ALL) {
            int cx = x + rig.x, cz = z + rig.z;
            owner.stand(cx + .5, y + 1, cz - 1.5);
            if (send(rig)) test.expect(QuarryWork.aim(world, owner.ref().getUuid(), lens(rig), BlockPos.pack(cx, y, cz),
                BlockPos.pack(cx, y, cz + 5)), "aim at a receiver in the next section");
            test.expect(QuarryWork.configure(world, cx, y, cz, owner.ref(), QuarryWork.Action.START), "start the job " + rig);
        }
    }

    void saving() {
        test.expect(lens(OPTIC).radius() == 2 && lens(REMOVED).radius() == 2
                && lens(SIGNAL).status() == MiningMachine.Status.PAUSED,
            "save both active optics and the stop signal");
        for (var rig : ALL) {
            test.expect(lens(rig).running(), "save a job spanning the section boundary at " + rig);
            BlockEntities.markChanged(world, x + rig.x, y, z + rig.z);
        }
    }

    void resume(Runnable done) {
        test.expect(Blocks.type(world, x - 1, y, z + 5) == null && Blocks.type(world, x + 6, y, z + 32) == null
            && world.getPlayerCount() == 0, "only the original controller section is loaded");
        for (var rig : ALL) {
            var lens = lens(rig);
            test.expect(lens != null && lens.running(), "still authorized with adjacent section absent " + rig + " state " + (lens == null ? null : lens.status()));
            if (lens == null) {
                done.run();
                return;
            }
            if (rig != REMOVED) lens.setEnergy(send(rig) ? 1234 : MiningMachine.laserCost(STONE));
        }
        test.later(2 * world.getTps(), () -> {
            for (var rig : ALL) {
                if (rig != REMOVED) test.expect(lens(rig).getAmount() > 0, "no work through a missing section " + rig);
            }
            sides(() -> {
                test.place(x - 1, y, z + REMOVED.z, "air", Direction.UP);
                lens(REMOVED).setEnergy(MiningMachine.laserCost(STONE));
                test.later(3 * world.getTps(), () -> verify(done));
            });
        });
    }

    private void verify(Runnable done) {
        test.expect(!lens(REMOVED).running() && lens(REMOVED).getAmount() == MiningMachine.laserCost(STONE)
                && lens(REMOVED).output().isEmpty() && STONE.equals(Blocks.type(world, x, y, z + REMOVED.z + 5).getId()),
            "a truly removed fitting cancels the job without falling back to a straight cut");
        for (var rig : List.of(BARREL, TARGET)) {
            var battery = Batteries.at(world, x + rig.x, y, z + rig.z + 5);
            test.expect(lens(rig).getAmount() == 0 && battery != null && battery.getAmount() == 1234,
                "pay the late receiver once " + rig + " state " + lens(rig).status());
        }
        test.expect(lens(OPTIC).radius() == 2 && lens(OPTIC).getAmount() == 0 && !lens(OPTIC).output().isEmpty(),
            "resume with a late optical fitting " + lens(OPTIC).status());
        test.expect(lens(SIGNAL).getAmount() == MiningMachine.laserCost(STONE) && lens(SIGNAL).status() == MiningMachine.Status.PAUSED,
            "still paused with stop source loaded " + lens(SIGNAL).status() + " signal " + SignalInputs.level(world, x, y, z + SIGNAL.z));
        test.place(x - 1, y, z + SIGNAL.z, "air", Direction.UP);
        test.later(3 * world.getTps(), () -> {
            test.expect(lens(SIGNAL).getAmount() == 0 && !lens(SIGNAL).output().isEmpty(), "intentional unpause works after both sides load");
            done.run();
        });
    }
}
