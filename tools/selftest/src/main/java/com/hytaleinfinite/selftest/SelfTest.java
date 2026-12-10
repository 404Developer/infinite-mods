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
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.power.HandCranks;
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
    // Rows built once the first ones are done: large cogs, a gearbox, stress gauges, a hand crank
    // and a water wheel, each in its own row along Z.
    private static final int LZ = OZ + 9;
    private static final int GZ = OZ + 13;
    private static final int TZ = OZ + 16;
    private static final int CZ = OZ + 20;
    private static final int WZ = OZ + 23;

    private final World world;
    private final HytaleLogger logger;
    private final TreeMap<Integer, Runnable> steps = new TreeMap<>();
    private final List<String> failures = new ArrayList<>();
    private int passes;
    private int tick = -1;
    private long solvesBefore;
    private long sendsBefore;
    private long sendsAfterJoin;
    private long solvesAfterJoin;
    private int wakes;
    private long chargedTo;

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
        steps.put(21, this::checkAngles);
        steps.put(45, this::joinRunning);
        steps.put(48, this::checkJoined);
        steps.put(58, this::checkResent);
        steps.put(60, this::checkCharging);
        steps.put(61, () -> place(OX + 2, OY, OZ, "air", Direction.UP));
        steps.put(64, this::checkCharged);
        steps.put(75, this::checkSplit);
        steps.put(110, this::checkSettled);
        steps.put(112, this::buildMore);
        steps.put(122, this::checkGears);
        steps.put(123, () -> turnCrank(false));
        steps.put(126, this::checkCranked);
        steps.put(127, this::overspeed);
        steps.put(130, this::checkTooFast);
        steps.put(133, this::checkUnderSpeed);
        steps.put(136, this::checkOldMotor);
        steps.put(140, this::checkStream);
        steps.put(170, this::checkWaterfall);
        steps.put(175, this::checkCrankStopped);
        steps.put(176, () -> turnCrank(true));
        steps.put(179, this::checkCrankedBack);
        steps.put(185, this::replaceInPlace);
        steps.put(188, this::checkReplaced);
        steps.put(200, this::checkStillWater);
        steps.put(201, this::finish);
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
        // The world is kept between runs: clear everything the last run left, its 0.2 rows and
        // water too, before anything is counted.
        for (int x = OX - 1; x <= OX + 8; x++) {
            for (int y = OY - 2; y <= OY + 3; y++) {
                for (int z = OZ - 1; z <= WZ + 2; z++) {
                    Blocks.place(world, x, y, z, "air", Direction.UP);
                    Fluids.set(world, x, y, z, null, 0);
                }
            }
        }
        // Row A: motor, a speed gauge and two shafts, a cogwheel meshing with one above it, a dynamo
        // and a battery.
        place(OX, OY, OZ, "Kinetic_Creative_Motor", Direction.EAST);
        place(OX + 1, OY, OZ, "Kinetic_Speed_Gauge", Direction.EAST);
        for (int x = OX + 2; x <= OX + 3; x++) {
            place(x, OY, OZ, "Kinetic_Shaft", Direction.EAST);
        }
        place(OX + 4, OY, OZ, "Kinetic_Cogwheel", Direction.EAST);
        place(OX + 5, OY, OZ, "Kinetic_Dynamo", Direction.WEST);
        place(OX + 6, OY, OZ, "Circuitry_Battery", Direction.UP);
        place(OX + 4, OY + 1, OZ, "Kinetic_Cogwheel", Direction.EAST);
        place(OX + 5, OY + 1, OZ, "Kinetic_Shaft", Direction.EAST);

        // Row J: two motors driving one shaft from both ends, in opposite directions.
        place(OX, OY, OZ + 3, "Kinetic_Creative_Motor", Direction.EAST);
        place(OX + 1, OY, OZ + 3, "Kinetic_Shaft", Direction.EAST);
        place(OX + 2, OY, OZ + 3, "Kinetic_Creative_Motor", Direction.WEST);

        // Row S: a motor too weak for the dynamo it drives.
        place(OX, OY, OZ + 6, "SelfTest_Weak_Motor", Direction.EAST);
        place(OX + 1, OY, OZ + 6, "Kinetic_Dynamo", Direction.WEST);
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
        if (!expect(first != null, "the speed gauge joined a network")) {
            return;
        }
        expect(first.network().status() == KineticNetworks.Status.RUNNING, "row A runs (" + first.network().status() + ")");
        expect(first.network().size() == 8, "row A has 8 blocks (" + first.network().size() + ")");
        expectSpeed(OX, OY, OZ, RPM, "motor");
        expectSpeed(OX + 1, OY, OZ, RPM, "speed gauge");
        for (int x = OX + 2; x <= OX + 3; x++) {
            expectSpeed(x, OY, OZ, RPM, "shaft at x+" + (x - OX));
        }
        expectSpeed(OX + 4, OY, OZ, RPM, "lower cogwheel");
        expectSpeed(OX + 4, OY + 1, OZ, -RPM, "upper cogwheel turns the other way");
        expectSpeed(OX + 5, OY + 1, OZ, -RPM, "shaft behind the upper cogwheel");
        expectSpeed(OX + 5, OY, OZ, -RPM, "dynamo (faces the other way, so its own speed is negative)");
        expectNear(first.network().stress(), 4 * RPM, "stress is the dynamo's 4 SU per RPM (" + first.network().stress() + ")");
        expectNear(first.network().capacity(), 16384 * RPM, "capacity is the motor's 16384 SU per RPM (" + first.network().capacity() + ")");

        expectAnimation(OX + 2, OY, OZ, RPM / 60, "shaft animation plays at speed/60");
        expectState(OX + 2, OY, OZ, Blocks.DEFAULT_STATE, "a forward shaft stays in its default state");
        expectState(OX + 5, OY + 1, OZ, "Reverse", "a backward shaft switches to its Reverse state");
        expectAnimation(OX + 5, OY + 1, OZ, RPM / 60, "the reversed shaft animates at the same rate");
        expect(BlockModule.getComponent(KineticBlock.getComponentType(), world, OX + 5, OY + 1, OZ) != null,
            "a block keeps its kinetic component after switching state");
        expectState(OX + 1, OY, OZ, "Gauge_4", "the speed gauge reads 16 RPM");
        expectAnimation(OX + 1, OY, OZ, RPM / 60, "the speed gauge still turns at speed/60 while showing its reading");
        expectState(OX, OY, OZ, Blocks.DEFAULT_STATE, "the motor, with no gauge, stays in its default state");
        expectAnimation(OX, OY, OZ, RPM / 60, "and its gears turn at speed/60");
        expectState(OX + 5, OY, OZ, "Reverse", "the dynamo, turning backwards, switches to its Reverse state");
        expectAnimation(OX + 5, OY, OZ, RPM / 60, "and turns at the same rate");
        int[][] readings = {{0, 0}, {4, 1}, {8, 2}, {16, 4}, {-64, 8}, {256, 12}, {10_000, 12}};
        for (int[] r : readings) {
            expect(KineticAnimation.gaugeLevel(r[0]) == r[1],
                "a gauge reads " + r[1] + " at " + r[0] + " RPM (" + KineticAnimation.gaugeLevel(r[0]) + ")");
        }

        KineticNetworks.Node jammed = networks.node(OX + 1, OY, OZ + 3);
        expect(jammed != null && jammed.network().status() == KineticNetworks.Status.JAMMED,
            "opposed motors jam (" + (jammed == null ? "no network" : jammed.network().status()) + ")");
        expectSpeed(OX + 1, OY, OZ + 3, 0, "a jammed shaft is still");

        KineticNetworks.Node weak = networks.node(OX + 1, OY, OZ + 6);
        expect(weak != null && weak.network().status() == KineticNetworks.Status.OVERSTRESSED,
            "a weak motor is overstressed (" + (weak == null ? "no network" : weak.network().status()) + ")");
        expectSpeed(OX + 1, OY, OZ + 6, 0, "an overstressed dynamo is still");
    }

    /** The angles every turning block is shown at: in step, meshed, lined up. */
    private void checkAngles() {
        expectNear(KineticAnimation.frame(0.25, false), 15, "a quarter turn is frame 15 of 60");
        expectNear(KineticAnimation.frame(0.25, true), 45, "and frame 45 of the backward animation");
        expectNear(KineticAnimation.frame(-1.25, false), 45, "angles wrap round whole turns");
        expectNear(KineticAnimation.frame(3.0, true), 0, "a whole turn is frame 0");

        KineticBlock cog = KineticBlock.of(Blocks.type(world, OX + 4, OY, OZ));
        KineticBlock shaft = KineticBlock.of(Blocks.type(world, OX + 3, OY, OZ));
        if (!expect(cog != null && shaft != null, "the cogwheel and shaft are kinetic")) {
            return;
        }
        expect(cog.teeth() == KineticAnimation.STANDARD_TEETH, "the cogwheel has the standard " + KineticAnimation.STANDARD_TEETH + " teeth (" + cog.teeth() + ")");
        KineticNetworks networks = KineticNetworks.of(world);
        KineticNetworks.Node lowerNode = networks.node(OX + 4, OY, OZ);
        KineticNetworks.Node upperNode = networks.node(OX + 4, OY + 1, OZ);
        KineticNetworks.Node shaftNode = networks.node(OX + 3, OY, OZ);
        if (!expect(lowerNode != null && upperNode != null && shaftNode != null, "the cogwheels and the shaft are in a network")) {
            return;
        }
        float lower = lowerNode.speed();
        float upper = upperNode.speed();
        float halfTooth = 0.5f / cog.teeth();
        for (double t : new double[] {0, 1.234, 987.65}) {
            // About the world's +X, which both cogs face: their teeth meet where the two angles add
            // up to half a tooth (mod a tooth), and they turn opposite ways, so that sum never moves.
            double sum = KineticAnimation.angle(lowerNode.rest(), Direction.EAST, lower, t)
                + KineticAnimation.angle(upperNode.rest(), Direction.EAST, upper, t);
            double inTooth = (sum - Math.floor(sum * cog.teeth()) / cog.teeth());
            expectNear((float) inTooth, halfTooth, "meshed cogs stay half a tooth apart at " + t + " s (" + inTooth + ")");

            double a = KineticAnimation.angle(shaftNode.rest(), Direction.EAST, lower, t);
            double b = KineticAnimation.angle(lowerNode.rest(), Direction.EAST, lower, t);
            expectNear((float) (a - b), 0, "a shaft and the cog on its axis line up at " + t + " s");

            // The same shaft placed facing the other way turns the other way about its own front,
            // and must still show the same angle in the world.
            double rest = KineticAnimation.restAngle(shaft.teeth(), 0, OX + 1, OY + 1, OZ);
            double east = KineticAnimation.angle(rest, Direction.EAST, RPM, t);
            double west = -KineticAnimation.angle(rest, Direction.WEST, -RPM, t);
            expectNear((float) (east - west), 0, "a shaft shows the same angle whichever way it faces, at " + t + " s");
        }
    }

    /** Adds a speed gauge to row A while it turns, behind the shaft behind the upper cogwheel. */
    private void joinRunning() {
        sendsBefore = KineticNetworks.of(world).angleSendCount();
        place(OX + 6, OY + 1, OZ, "Kinetic_Speed_Gauge", Direction.EAST);
    }

    /** When a block joins a turning network, every block in it is sent its angle, so they all meet. */
    private void checkJoined() {
        KineticNetworks networks = KineticNetworks.of(world);
        KineticNetworks.Node joined = networks.node(OX + 6, OY + 1, OZ);
        if (!expect(joined != null && joined.network().status() == KineticNetworks.Status.RUNNING,
            "a speed gauge placed onto a turning network joins it")) {
            return;
        }
        int size = joined.network().size();
        expect(size == 9, "row A has 9 blocks with it (" + size + ")");
        expectSpeed(OX + 6, OY + 1, OZ, -RPM, "the joined gauge turns with the shaft it touches");
        long sent = networks.angleSendCount() - sendsBefore;
        expect(sent >= size, "every block in the network is sent its angle when one joins (" + sent + " sent)");
        sendsAfterJoin = networks.angleSendCount();
        solvesAfterJoin = networks.solveCount();
    }

    /** And again a moment later, for a player's game that was still building the new block's model. */
    private void checkResent() {
        KineticNetworks networks = KineticNetworks.of(world);
        long sent = networks.angleSendCount() - sendsAfterJoin;
        long solves = networks.solveCount() - solvesAfterJoin;
        expect(solves == 0 && sent >= 9,
            "the network's angles are sent again a moment later (" + sent + " sent, " + solves + " solves since)");
        expectState(OX + 6, OY + 1, OZ, "Reverse_Gauge_4", "the joined gauge, turning backwards, reads 16 RPM");
    }

    private void checkCharging() {
        EnergyStorage battery = EnergyLookup.find(world, OX + 6, OY, OZ, null);
        if (!expect(battery != null, "the battery is energy storage")) {
            return;
        }
        long energy = battery.getAmount();
        log("battery holds " + energy + " E after ~60 ticks");
        expect(energy >= 8 * 30, "the dynamo charges the battery at about 8 E a tick (" + energy + " E)");
        expectState(OX + 6, OY, OZ, "Charge_1", "a battery with a little charge lights its first row of cells");
        EnergyStorage dynamo = EnergyLookup.find(world, OX + 5, OY, OZ, null);
        expect(dynamo != null, "the dynamo is still a dynamo after switching state");
        EnergyStorage idle = EnergyLookup.find(world, OX + 1, OY, OZ + 6, null);
        expect(idle != null && idle.getAmount() == 0, "the overstressed dynamo makes nothing");

        // Fill it to 7/16, a transfer at a time, for checkCharged to read back once its cells change:
        // four rows of eight, with room for what the dynamo adds before it stops.
        long target = battery.getCapacity() * 7 / 16;
        for (int i = 0; i < 100 && battery.getAmount() < target; i++) {
            battery.insert(target - battery.getAmount(), false);
        }
        chargedTo = battery.getAmount();
        log("battery filled to " + chargedTo + " E of " + battery.getCapacity());
    }

    /** Its cells follow its charge, and switching them keeps the charge. */
    private void checkCharged() {
        expectState(OX + 6, OY, OZ, "Charge_4", "a battery 7/16 full lights four rows of cells");
        EnergyStorage battery = EnergyLookup.find(world, OX + 6, OY, OZ, null);
        expect(battery != null && battery.getAmount() >= chargedTo,
            "the battery keeps its energy as its cells change (" + (battery == null ? "none" : battery.getAmount()) + " E)");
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
        expectState(OX + 6, OY + 1, OZ, "Reverse_Gauge_0", "the cut-off speed gauge falls back to 0");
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

    // --- 0.2: large cogs, the gearbox, stress gauges, the hand crank and the water wheel -------

    private void buildMore() {
        // Row L: a motor drives a large cog, which turns cogs at two of its diagonals and a large
        // cog at right angles to it, meshed at their rims.
        place(OX, OY, LZ, "Kinetic_Creative_Motor", Direction.EAST);
        place(OX + 1, OY, LZ, "Kinetic_Shaft", Direction.EAST);
        place(OX + 2, OY, LZ, "Kinetic_Large_Cogwheel", Direction.EAST);
        place(OX + 2, OY + 1, LZ + 1, "Kinetic_Cogwheel", Direction.EAST);
        place(OX + 2, OY - 1, LZ - 1, "Kinetic_Cogwheel", Direction.EAST);
        place(OX + 3, OY, LZ + 1, "Kinetic_Large_Cogwheel", Direction.SOUTH);

        // Row G: a motor drives an upright gearbox from the west; shafts leave its other three sides.
        place(OX, OY, GZ, "Kinetic_Creative_Motor", Direction.EAST);
        place(OX + 1, OY, GZ, "Kinetic_Gearbox", Direction.UP);
        place(OX + 2, OY, GZ, "Kinetic_Shaft", Direction.EAST);
        place(OX + 1, OY, GZ + 1, "Kinetic_Shaft", Direction.SOUTH);
        place(OX + 1, OY, GZ - 1, "Kinetic_Shaft", Direction.NORTH);

        // Row T: stress gauges between a motor and a dynamo, once with a creative motor and once
        // with one too weak for it.
        place(OX, OY, TZ, "Kinetic_Creative_Motor", Direction.EAST);
        place(OX + 1, OY, TZ, "Kinetic_Stress_Gauge", Direction.EAST);
        place(OX + 2, OY, TZ, "Kinetic_Dynamo", Direction.WEST);
        place(OX, OY, TZ + 2, "SelfTest_Weak_Motor", Direction.EAST);
        place(OX + 1, OY, TZ + 2, "Kinetic_Stress_Gauge", Direction.EAST);
        place(OX + 2, OY, TZ + 2, "Kinetic_Dynamo", Direction.WEST);

        // Row C: a hand crank facing west, mounted on the end of a shaft.
        place(OX, OY, CZ, "Kinetic_Hand_Crank", Direction.WEST);
        place(OX + 1, OY, CZ, "Kinetic_Shaft", Direction.EAST);

        // Row W: a water wheel on an east-west axle with stone either side of it, and a stream on
        // top of it flowing south, from level 6 to 4.
        place(OX + 1, OY + 1, WZ, "Kinetic_Water_Wheel", Direction.EAST);
        place(OX + 2, OY + 1, WZ, "Kinetic_Shaft", Direction.EAST);
        place(OX + 1, OY + 1, WZ - 1, "Rock_Stone", Direction.UP);
        place(OX + 1, OY + 1, WZ + 1, "Rock_Stone", Direction.UP);
        water(OX + 1, OY + 2, WZ - 1, "Water", 6);
        water(OX + 1, OY + 2, WZ, "Water", 5);
        water(OX + 1, OY + 2, WZ + 1, "Water", 4);
        log("built the 0.2 test machines");
    }

    private void checkGears() {
        KineticNetworks networks = KineticNetworks.of(world);
        // Large cogs.
        expectSpeed(OX + 2, OY, LZ, RPM, "a large cog turns with its shaft");
        expectSpeed(OX + 2, OY + 1, LZ + 1, -2 * RPM, "a cog at a large cog's diagonal turns twice as fast, the other way");
        expectSpeed(OX + 2, OY - 1, LZ - 1, -2 * RPM, "and so does one at its opposite diagonal");
        expectSpeed(OX + 3, OY, LZ + 1, RPM, "a large cog at right angles turns at the same speed");
        KineticNetworks.Node large = networks.node(OX + 2, OY, LZ);
        KineticNetworks.Node square = networks.node(OX + 3, OY, LZ + 1);
        KineticNetworks.Node small = networks.node(OX + 2, OY + 1, LZ + 1);
        if (expect(large != null && square != null && small != null, "row L's gears are in a network")) {
            expect(large.network().status() == KineticNetworks.Status.RUNNING, "row L runs (" + large.network().status() + ")");
            expectNear((float) large.rest(), 0.5f / 16, "the large cog rests half a tooth round, as its place says (" + large.rest() + ")");
            expectNear((float) small.rest(), 0.5f / 8, "the cog at its diagonal rests half its own tooth round (" + small.rest() + ")");
            // Both large cogs' places say "offset"; large cogs at right angles mesh only when
            // exactly one is, so the one no cog holds is turned back.
            expectNear((float) square.rest(), 0, "the large cog at right angles is turned back half a tooth to mesh (" + square.rest() + ")");
        }

        // Gearbox: straight through reverses; round a corner, as its sides turn.
        expectSpeed(OX + 2, OY, GZ, -RPM, "a shaft straight through a gearbox turns the other way");
        expectSpeed(OX + 1, OY, GZ + 1, RPM, "a shaft leaving its south side turns counterclockwise looking at it");
        expectSpeed(OX + 1, OY, GZ - 1, RPM, "and one leaving its north side the same way, looking at it");
        expectState(OX + 1, OY, GZ, "Reverse", "the gearbox, its west and east gears turning backwards, plays its Reverse spin");

        // Stress gauges.
        expectState(OX + 1, OY, TZ, "Gauge_1", "a stress gauge shows a light load as its first step");
        expectState(OX + 1, OY, TZ + 2, "Gauge_12", "a stress gauge on an overstressed network shows the top of its red");
        // Row G's motor: as if placed before motors had a speed of their own.
        var entity = BlockModule.getBlockEntity(world, OX, OY, GZ);
        if (entity != null) {
            world.getChunkStore().getStore().tryRemoveComponent(entity, KineticSource.getComponentType());
            networks.markDirty(OX, OY, GZ);
        }
    }

    private void turnCrank(boolean back) {
        try {
            expect(HandCranks.turn(world, OX, OY, CZ, back), "the hand crank takes a turn" + (back ? " backwards" : ""));
        } catch (LinkageError e) {
            fail("the self-test can't reach the Kinetic mod: " + e);
        }
    }

    private void checkCranked() {
        expectSpeed(OX + 1, OY, CZ, 2 * RPM, "a turned crank drives its shaft at 32 RPM, clockwise looking at the crank");
        KineticNetworks.Node node = KineticNetworks.of(world).node(OX + 1, OY, CZ);
        expect(node != null && Math.abs(node.network().capacity() - 8 * 32) < 1.0e-3f,
            "a crank carries 8 SU per RPM (" + (node == null ? "no network" : node.network().capacity()) + ")");
    }

    /** Row L's motor at 256 RPM would turn its small cogs at 512. */
    private void overspeed() {
        expect(KineticSource.set(world, OX, OY, LZ, 256), "a motor's speed can be set");
        expect(!KineticSource.set(world, OX + 1, OY, LZ, 256), "a shaft has no speed of its own to set");
    }

    private void checkTooFast() {
        KineticNetworks.Node node = KineticNetworks.of(world).node(OX + 2, OY, LZ);
        expect(node != null && node.network().status() == KineticNetworks.Status.TOO_FAST,
            "a network whose gears would turn a block faster than 256 RPM stops (" + (node == null ? "no network" : node.network().status()) + ")");
        expectSpeed(OX + 2, OY + 1, LZ + 1, 0, "and its cogs stand still");
        KineticSource.set(world, OX, OY, LZ, 300);
        Float clamped = KineticSource.get(world, OX, OY, LZ);
        expect(clamped != null && clamped == 256, "a motor can't be set past 256 RPM (" + clamped + ")");
        KineticSource.set(world, OX, OY, LZ, RPM);
    }

    private void checkUnderSpeed() {
        expectSpeed(OX + 2, OY + 1, LZ + 1, -2 * RPM, "set back to 16 RPM, row L turns again");
        // Row G's motor lost its own speed at checkGears: it must turn at its type's.
        expectSpeed(OX + 2, OY, GZ, -RPM, "a motor placed before motors had a speed of their own still turns at 16 RPM");
        expect(KineticSource.set(world, OX, OY, GZ, 24), "and its speed can be set, which gives it one");
    }

    private void checkOldMotor() {
        expectSpeed(OX + 2, OY, GZ, -24, "the older motor now drives at the speed it was set to");
        expect(BlockModule.getComponent(KineticSource.getComponentType(), world, OX, OY, GZ) != null, "and keeps it with the block");
    }

    /** The stream over the wheel turns it; then it's drained, and water falls past its north side. */
    private void checkStream() {
        expectSpeed(OX + 2, OY + 1, WZ, 8, "water flowing south over a wheel turns it counterclockwise looking east, at 8 RPM");
        KineticNetworks.Node node = KineticNetworks.of(world).node(OX + 2, OY + 1, WZ);
        expect(node != null && Math.abs(node.network().capacity() - 32 * 8) < 1.0e-3f,
            "a water wheel carries 32 SU per RPM (" + (node == null ? "no network" : node.network().capacity()) + ")");
        water(OX + 1, OY + 2, WZ, null, 0);
        place(OX + 1, OY + 1, WZ - 1, "air", Direction.UP);
        water(OX + 1, OY + 1, WZ - 1, "Water", 8);
        water(OX + 1, OY + 2, WZ - 1, "Water", 8);
    }

    /** Water falling past its north side turns it the other way; then every block of water is made still. */
    private void checkWaterfall() {
        expectSpeed(OX + 2, OY + 1, WZ, -8, "water falling past the wheel's north side turns it the other way");
        water(OX + 1, OY + 1, WZ - 1, "Water_Source", 1);
        water(OX + 1, OY + 2, WZ - 1, "Water_Source", 1);
        water(OX + 1, OY + 2, WZ, "Water_Source", 1);
        water(OX + 1, OY, WZ, "Water_Source", 1);
    }

    private void checkStillWater() {
        expectSpeed(OX + 2, OY + 1, WZ, 0, "still water doesn't turn a water wheel");
    }

    private void checkCrankStopped() {
        expectSpeed(OX + 1, OY, CZ, 0, "a crank stops soon after it was last turned");
    }

    private void checkCrankedBack() {
        expectSpeed(OX + 1, OY, CZ, -2 * RPM, "a crank turned while crouching turns the other way");
    }

    private void water(int x, int y, int z, String fluid, int level) {
        if (!Fluids.set(world, x, y, z, fluid, level)) {
            fail("could not set " + fluid + " at " + x + " " + y + " " + z);
        }
    }

    /**
     * Replaces a stress gauge and the gearbox with fresh copies of themselves within one tick, as a
     * builder's paste would. The new blocks start in their default state, so they must be sent their
     * reading and spin again, though nothing in their networks changed.
     */
    private void replaceInPlace() {
        place(OX + 1, OY, TZ, "Kinetic_Stress_Gauge", Direction.EAST);
        place(OX + 1, OY, GZ, "Kinetic_Gearbox", Direction.UP);
    }

    private void checkReplaced() {
        expectState(OX + 1, OY, TZ, "Gauge_1", "a stress gauge replaced by a fresh copy of itself shows its reading again");
        expectState(OX + 1, OY, GZ, "Reverse", "a gearbox replaced by a fresh copy of itself spins backwards again");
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
