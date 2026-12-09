package com.hytaleinfinite.selftest;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.TreeMap;

/**
 * Builds small machines far from spawn and checks what the Infinite mods make of them, tick by
 * tick. Every check logs PASS or FAIL; at the end it logs a summary line and stops the server.
 */
final class SelfTest {
    private static final int OX = 2048;
    private static final int OY = 120;
    private static final int OZ = 2048;
    private static final float RPM = 16;

    private final World world;
    private final HytaleLogger logger;
    private final TreeMap<Integer, Runnable> steps = new TreeMap<>();
    private final List<String> failures = new ArrayList<>();
    private int passes;
    private int tick = -1;
    private long solvesBefore;
    private int wakes;

    SelfTest(World world, HytaleLogger logger) {
        this.world = world;
        this.logger = logger;
    }

    void begin() {
        log("starting in world " + world.getName());
        world.getChunkStore().getChunkSectionReferenceAtBlockAsync(OX, OY, OZ).whenComplete((ref, error) -> world.execute(() -> {
            if (error != null || ref == null) {
                fail("the test chunk did not load: " + error);
                finish();
                return;
            }
            WorldChunk chunk = world.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(OX, OZ), WorldChunk.getComponentType());
            if (chunk != null) {
                chunk.addKeepLoaded();
            }
            schedule();
            tick = 0;
        }));
    }

    void tick() {
        if (tick < 0) {
            return;
        }
        wake();
        Runnable step = steps.remove(tick);
        tick++;
        if (step != null) {
            try {
                step.run();
            } catch (RuntimeException e) {
                fail("step at tick " + (tick - 1) + " threw " + e);
                logger.atSevere().withCause(e).log("[SelfTest] step failed");
            }
        }
    }

    private void schedule() {
        steps.put(0, this::build);
        steps.put(2, this::describe);
        steps.put(10, () -> {
            long walks = KineticNetworks.of(world).solveCount();
            expect(walks == 3, "three new networks are each walked once, with no churn from state changes (" + walks + " walks)");
        });
        steps.put(20, this::checkRunning);
        steps.put(60, this::checkCharging);
        steps.put(61, () -> place(OX + 2, OY, OZ, "air", Direction.UP));
        steps.put(75, this::checkSplit);
        steps.put(110, this::checkSettled);
        steps.put(111, this::finish);
    }

    /**
     * The game keeps block entities dormant in sections no player is near (they carry NonTicking).
     * A headless server has no players, so the test keeps its own section awake each tick, as a
     * player standing beside the machines would.
     */
    private void wake() {
        var ref = Blocks.sectionRef(world, OX, OY, OZ);
        if (ref == null || !ref.isValid()) {
            return;
        }
        var store = world.getChunkStore().getStore();
        var nonTicking = ChunkStore.REGISTRY.getNonTickingComponentType();
        if (store.getComponent(ref, nonTicking) != null) {
            store.tryRemoveComponent(ref, nonTicking);
            if (wakes++ < 3) {
                log("woke the test section at tick " + tick);
            }
        }
    }

    // --- the machines -------------------------------------------------------------------------

    private void build() {
        for (int x = OX - 1; x <= OX + 8; x++) {
            for (int y = OY - 1; y <= OY + 2; y++) {
                for (int z = OZ - 1; z <= OZ + 8; z++) {
                    Blocks.place(world, x, y, z, "air", Direction.UP);
                }
            }
        }
        // Row A: motor, three shafts, a cogwheel meshing with one above it, a dynamo and a battery.
        place(OX, OY, OZ, "Kinetic_Creative_Motor", Direction.EAST);
        for (int x = OX + 1; x <= OX + 3; x++) {
            place(x, OY, OZ, "Kinetic_Shaft", Direction.EAST);
        }
        place(OX + 4, OY, OZ, "Kinetic_Cogwheel", Direction.EAST);
        place(OX + 5, OY, OZ, "Circuitry_Dynamo", Direction.WEST);
        place(OX + 6, OY, OZ, "Circuitry_Battery", Direction.UP);
        place(OX + 4, OY + 1, OZ, "Kinetic_Cogwheel", Direction.EAST);
        place(OX + 5, OY + 1, OZ, "Kinetic_Shaft", Direction.EAST);

        // Row J: two motors driving one shaft from both ends, in opposite directions.
        place(OX, OY, OZ + 3, "Kinetic_Creative_Motor", Direction.EAST);
        place(OX + 1, OY, OZ + 3, "Kinetic_Shaft", Direction.EAST);
        place(OX + 2, OY, OZ + 3, "Kinetic_Creative_Motor", Direction.WEST);

        // Row S: a motor too weak for the dynamo it drives.
        place(OX, OY, OZ + 6, "SelfTest_Weak_Motor", Direction.EAST);
        place(OX + 1, OY, OZ + 6, "Circuitry_Dynamo", Direction.WEST);
        log("built the test machines");
    }

    /** Logs what the world holds where the machines were built, to explain any failure. */
    private void describe() {
        int[][] spots = {{OX, OY, OZ}, {OX + 1, OY, OZ}, {OX + 4, OY, OZ}, {OX + 5, OY, OZ}, {OX + 6, OY, OZ}};
        for (int[] p : spots) {
            var type = Blocks.type(world, p[0], p[1], p[2]);
            var entity = BlockModule.getBlockEntity(world, p[0], p[1], p[2]);
            log("at " + p[0] + " " + p[1] + " " + p[2] + ": " + (type == null ? "nothing" : type.getId())
                + ", block entity " + (entity != null && entity.isValid() ? "live" : "none")
                + ", kinetic " + (BlockModule.getComponent(KineticBlock.getComponentType(), world, p[0], p[1], p[2]) != null));
        }
    }

    private void checkRunning() {
        KineticNetworks networks = KineticNetworks.of(world);
        KineticNetworks.Node first = networks.node(OX + 1, OY, OZ);
        if (!expect(first != null, "the first shaft joined a network")) {
            return;
        }
        expect(first.network().status() == KineticNetworks.Status.RUNNING, "row A runs (" + first.network().status() + ")");
        expect(first.network().size() == 8, "row A has 8 blocks (" + first.network().size() + ")");
        expectSpeed(OX, OY, OZ, RPM, "motor");
        for (int x = OX + 1; x <= OX + 3; x++) {
            expectSpeed(x, OY, OZ, RPM, "shaft at x+" + (x - OX));
        }
        expectSpeed(OX + 4, OY, OZ, RPM, "lower cogwheel");
        expectSpeed(OX + 4, OY + 1, OZ, -RPM, "upper cogwheel turns the other way");
        expectSpeed(OX + 5, OY + 1, OZ, -RPM, "shaft behind the upper cogwheel");
        expectSpeed(OX + 5, OY, OZ, -RPM, "dynamo (faces the other way, so its own speed is negative)");
        expectNear(first.network().stress(), 4 * RPM, "stress is the dynamo's 4 SU per RPM (" + first.network().stress() + ")");
        expectNear(first.network().capacity(), 65536 * RPM, "capacity is the motor's (" + first.network().capacity() + ")");

        expectAnimation(OX + 2, OY, OZ, RPM / 60, "shaft animation plays at speed/60");
        expectState(OX + 2, OY, OZ, Blocks.DEFAULT_STATE, "a forward shaft stays in its default state");
        expectState(OX + 5, OY + 1, OZ, "Reverse", "a backward shaft switches to its Reverse state");
        expectAnimation(OX + 5, OY + 1, OZ, RPM / 60, "the reversed shaft animates at the same rate");
        expect(BlockModule.getComponent(KineticBlock.getComponentType(), world, OX + 5, OY + 1, OZ) != null,
            "a block keeps its kinetic component after switching state");

        KineticNetworks.Node jammed = networks.node(OX + 1, OY, OZ + 3);
        expect(jammed != null && jammed.network().status() == KineticNetworks.Status.JAMMED,
            "opposed motors jam (" + (jammed == null ? "no network" : jammed.network().status()) + ")");
        expectSpeed(OX + 1, OY, OZ + 3, 0, "a jammed shaft is still");

        KineticNetworks.Node weak = networks.node(OX + 1, OY, OZ + 6);
        expect(weak != null && weak.network().status() == KineticNetworks.Status.OVERSTRESSED,
            "a weak motor is overstressed (" + (weak == null ? "no network" : weak.network().status()) + ")");
        expectSpeed(OX + 1, OY, OZ + 6, 0, "an overstressed dynamo is still");
    }

    private void checkCharging() {
        EnergyStorage battery = EnergyLookup.find(world, OX + 6, OY, OZ, null);
        if (!expect(battery != null, "the battery is energy storage")) {
            return;
        }
        long energy = battery.getAmount();
        log("battery holds " + energy + " E after ~60 ticks");
        expect(energy >= 8 * 30, "the dynamo charges the battery at about 8 E a tick (" + energy + " E)");
        EnergyStorage dynamo = EnergyLookup.find(world, OX + 5, OY, OZ, null);
        expect(dynamo != null, "the dynamo is still a dynamo after switching state");
        EnergyStorage idle = EnergyLookup.find(world, OX + 1, OY, OZ + 6, null);
        expect(idle != null && idle.getAmount() == 0, "the overstressed dynamo makes nothing");
    }

    private void checkSplit() {
        KineticNetworks networks = KineticNetworks.of(world);
        KineticNetworks.Node head = networks.node(OX + 1, OY, OZ);
        expect(head != null && head.network().size() == 2 && head.network().status() == KineticNetworks.Status.RUNNING,
            "after a shaft is removed, the motor still turns the shaft it touches ("
                + (head == null ? "no network" : head.network().size() + " blocks, " + head.network().status()) + ")");
        expectSpeed(OX + 3, OY, OZ, 0, "the cut-off shaft stops");
        expectSpeed(OX + 4, OY + 1, OZ, 0, "the cut-off cogwheel stops");
        expectSpeed(OX + 5, OY, OZ, 0, "the cut-off dynamo stops");
        KineticNetworks.Node tail = networks.node(OX + 3, OY, OZ);
        expect(tail != null && tail.network().status() == KineticNetworks.Status.IDLE,
            "the cut-off part is idle (" + (tail == null ? "no network" : tail.network().status()) + ")");
        expectAnimation(OX + 3, OY, OZ, 0, "a stopped shaft's animation stops");
        expect(networks.node(OX + 2, OY, OZ) == null, "the removed shaft left its network");
        solvesBefore = networks.solveCount();
    }

    private void checkSettled() {
        long solves = KineticNetworks.of(world).solveCount() - solvesBefore;
        expect(solves == 0, "networks settle: nothing re-solved while nothing changed (" + solves + " solves)");
    }

    private void finish() {
        tick = -1;
        if (failures.isEmpty()) {
            log("DONE: all " + passes + " checks passed");
        } else {
            log("DONE: " + failures.size() + " of " + (passes + failures.size()) + " checks failed");
            for (String f : failures) {
                log("  failed: " + f);
            }
        }
        HytaleServer.get().shutdownServer();
    }

    // --- helpers ------------------------------------------------------------------------------

    private void place(int x, int y, int z, String id, Direction facing) {
        if (!Blocks.place(world, x, y, z, id, facing)) {
            fail("could not place " + id + " at " + x + " " + y + " " + z);
        }
    }

    private void expectSpeed(int x, int y, int z, float expected, String what) {
        float actual = KineticNetworks.of(world).speed(x, y, z);
        expect(Math.abs(actual - expected) < 1.0e-3f, what + ": " + expected + " RPM (got " + actual + ")");
    }

    private void expectAnimation(int x, int y, int z, float expected, String what) {
        BlockAnimationModule module = BlockAnimationModule.get();
        OptionalDouble rate = module == null ? OptionalDouble.empty() : module.getBlockAnimationSpeedOverride(world, x, y, z);
        expect(rate.isPresent() && Math.abs(rate.getAsDouble() - expected) < 1.0e-3,
            what + ": " + expected + " (got " + (rate.isPresent() ? rate.getAsDouble() : "none") + ")");
    }

    private void expectState(int x, int y, int z, String expected, String what) {
        String actual = Blocks.state(world, x, y, z);
        expect(expected.equals(actual), what + " (" + actual + ")");
    }

    private void expectNear(float actual, float expected, String what) {
        expect(Math.abs(actual - expected) <= Math.max(1.0e-3f, Math.abs(expected) * 1.0e-4f), what);
    }

    private boolean expect(boolean ok, String what) {
        if (ok) {
            passes++;
            log("PASS " + what);
        } else {
            fail(what);
        }
        return ok;
    }

    private void fail(String what) {
        failures.add(what);
        log("FAIL " + what);
    }

    private void log(String message) {
        logger.atInfo().log("[SelfTest] %s", message);
    }
}
