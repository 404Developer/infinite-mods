package com.hytaleinfinite.selftest;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSounds;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.power.HandCranks;
import com.hytaleinfinite.signals.SignalNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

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
    // Row P: blocks to place by hand, for the placement rules.
    private static final int PZ = OZ + 28;
    // A section of its own, below the others: a machine built, broken and built again; and belts.
    private static final int SY = OY - 32;
    // And another, above them: cables.
    private static final int CY = OY + 32;
    // And above that: fans, and the water, fire and lava they blow through.
    private static final int FY = CY + 32;
    // And above those, in the open air: drills; and below them, in their section, crushing wheels.
    private static final int DY = FY + 32;
    private static final int MY = DY + 32;
    private static final int NY = MY + 12;
    private static final int PIPE_Y = NY + 36;
    private static final int[] TEST_HEIGHTS = {OY, SY, CY, FY, DY, MY, NY, PIPE_Y, 16, 48};
    // A second yard keeps the field machines away from the old crop, power and plumbing fixtures.
    private static final int YARD = OX + 64;
    private static final int[] YARD_HEIGHTS = {104, 136, 168, 200, 232};
    // Each floor in the third yard has two clear rings at the chunk edges and room for
    // travel above and below the machines. Keep both floors of every section awake.
    private static final int LAB = OX + 128;
    private static final int[] LAB_HEIGHTS = {18, 40, 72, 104, 136, 168, 200, 232, 264, 296};
    private static final int WORKS = OX + 192;
    private static final int MOVING = OX + 256;
    private static final int RAIL_YARD = OX + 320;
    private static final int FACTORY = OX + 384;
    // Both rigs measure loose items, including any that would fall from a station above them.
    private static final int FREIGHT_LOOP = OX + 448;
    private static final int LIFT_TESTS = OX + 512;
    private static final int BOARDING_TESTS = OX + 576;
    private static final int ROUTE_TESTS = OX + 640;
    private static final int ROLLING_STOCK = OX + 704;
    private static final int MAIN_LINE = OX + 768;
    private static final int TOWER = OX + 832;
    private static final int GROVE = MAIN_LINE + 448;
    private static final int RECIPE_TRIALS = GROVE + 64;
    private static final int INTERFACES = RECIPE_TRIALS + 64;
    private static final int SIGNALS = INTERFACES + 64;
    private static final int CIRCUITS = SIGNALS + 32;
    private static final int DEVICES = CIRCUITS + 64;
    private static final int FLIGHTS = DEVICES + 32;
    private static final int AIMS = FLIGHTS + 32;
    private static final int CARTS = AIMS + 64;

    private record Yard(int x, int[] heights) {}

    // One entry per chunk. The lab and the works use two workshop floors in each section.
    private static final List<Yard> YARDS = List.of(new Yard(OX, TEST_HEIGHTS), new Yard(YARD, YARD_HEIGHTS),
        new Yard(LAB, LAB_HEIGHTS), new Yard(WORKS, LAB_HEIGHTS), new Yard(MOVING, LAB_HEIGHTS),
        new Yard(RAIL_YARD, LAB_HEIGHTS), new Yard(FACTORY, LAB_HEIGHTS),
        new Yard(FREIGHT_LOOP, new int[]{136, 264}), new Yard(LIFT_TESTS, new int[]{136, 264}),
        new Yard(BOARDING_TESTS, new int[]{40, 72, 104, 136, 168, 200, 232, 264, 296, 18}),
        new Yard(ROUTE_TESTS, LAB_HEIGHTS), new Yard(ROLLING_STOCK, new int[]{40, 72, 104, 136, 168, 200, 232, 264}),
        new Yard(MAIN_LINE, new int[]{264}), new Yard(MAIN_LINE + 32, new int[]{264}),
        new Yard(MAIN_LINE + 64, new int[]{264}), new Yard(MAIN_LINE + 96, new int[]{264}),
        new Yard(MAIN_LINE + 128, new int[]{264}), new Yard(MAIN_LINE + 160, new int[]{264}),
        new Yard(MAIN_LINE + 192, new int[]{264}), new Yard(MAIN_LINE + 224, new int[]{168, 200, 232, 264}),
        new Yard(MAIN_LINE + 256, new int[]{168, 200, 232, 264}), new Yard(MAIN_LINE + 288, new int[]{168, 200, 232, 264}),
        new Yard(MAIN_LINE + 320, new int[]{232, 264}), new Yard(MAIN_LINE + 352, new int[]{40, 264}),
        new Yard(TOWER, new int[]{136, 168, 200, 232, 264, 296}), new Yard(GROVE, new int[]{104, 136, 168, 200, 232, 264, 296}),
        new Yard(RECIPE_TRIALS, new int[]{43, 68, 104, 148, 180, 212, 232, 264, 296}),
        new Yard(INTERFACES, new int[]{264, 296}), new Yard(SIGNALS, new int[]{200, 232, 264, 296}),
        new Yard(CIRCUITS, new int[]{200, 232, 264, 296}), new Yard(DEVICES, new int[]{200, 232, 264, 296}),
        new Yard(FLIGHTS, new int[]{200, 232, 264, 296}), new Yard(AIMS, new int[]{200, 232, 264, 296}),
        new Yard(CARTS, new int[]{200, 232, 264, 296}));

    private final World world;
    private final HytaleLogger logger;
    private final TreeMap<Integer, Runnable> steps = new TreeMap<>();
    private final List<String> failures = new ArrayList<>();
    private final MachineTests machines;
    private final CableTests cables;
    private final ElectricTests electric;
    private final ScreenTests screens;
    private final AssemblyTests assemblies;
    private final PressTests presses;
    private final BeltTests belts;
    private final FanTests fans;
    private final MixerTests mixers;
    private final WindmillTests windmills;
    private final DrillTests drills;
    private final CrushingTests crushers;
    private int passes;
    private int tick = -1;
    private int scheduleOrigin;
    private long solvesBefore;
    private long solvesAtBuild;
    private long sendsBefore;
    private long sendsAfterJoin;
    private long solvesAfterJoin;
    private long chargedTo;
    private KineticNetworks.Node crankTurning;
    private KineticNetworks.Node crankStopped;
    /** The crank's shaft as first solved stopped, before any solve since (as a section waking). */
    private KineticNetworks.Node crankFirstStopped;
    private long countBefore;

    private final List<Yard> yards = new ArrayList<>(YARDS);

    SelfTest(World world, HytaleLogger logger) {
        if ("tuning".equals(System.getProperty("infinite.test"))) {
            for (int i : new int[]{384, 416, 480, 512}) yards.add(new Yard(MAIN_LINE + i, new int[]{264}));
        }
        if ("treeCorpus".equals(System.getProperty("infinite.test"))) yards.clear();
        // The wiring suites are short. Generate only the ground they stand on.
        var wiring = switch (System.getProperty("infinite.test", "full")) {
            case "signals" -> List.of(SIGNALS, WORKS, FACTORY, AIMS);
            case "signalsDevices" -> List.of(OX, YARD, LAB, WORKS, DEVICES, FLIGHTS, AIMS);
            case "signalsWiring" -> List.of(OX, WORKS, BOARDING_TESTS, ROUTE_TESTS);
            case "signalsGates" -> List.of(OX);
            case "signalsRails" -> List.of(CARTS);
            case "signalsRandom" -> List.of(CIRCUITS, CIRCUITS + 32);
            case "signalsCost" -> List.of(CIRCUITS, CIRCUITS + 32, CIRCUITS + 160);
            default -> null;
        };
        if ("signalsRandom".equals(System.getProperty("infinite.test"))) yards.add(new Yard(CIRCUITS + 32, new int[]{200, 232, 264, 296}));
        if ("signalsCost".equals(System.getProperty("infinite.test"))) {
            yards.add(new Yard(CIRCUITS + 32, new int[]{200, 232}));
            yards.add(new Yard(CIRCUITS + 160, new int[]{200}));
        }
        if (wiring != null) yards.removeIf(yard -> !wiring.contains(yard.x));
        this.world = world;
        this.logger = logger;
        machines = new MachineTests(this, world, OX + 12, OY, OZ + 1);
        presses = new PressTests(this, world, OX + 11, OY, OZ + 20);
        belts = new BeltTests(this, world, OX, SY, OZ + 4);
        fans = new FanTests(this, world, OX, FY, OZ);
        // Under the fans' floor, in their section.
        mixers = new MixerTests(this, world, OX, FY - 16, OZ);
        // Between the mixers and the fans' floor, in their section.
        windmills = new WindmillTests(this, world, OX, FY - 7, OZ);
        drills = new DrillTests(this, world, OX, DY, OZ + 4);
        crushers = new CrushingTests(this, world, OX, DY - 8, OZ + 14);
        cables = new CableTests(this, world, OX + 4, CY, OZ + 4);
        electric = new ElectricTests(this, world, OX + 4, CY - 16, OZ + 4);
        assemblies = new AssemblyTests(this, world, OX + 22, CY - 16, OZ + 3);
        // The screen fixtures also use Circuitry and Signals, absent on the minimal server.
        screens = WITHOUT_SIGNALS.contains(System.getProperty("infinite.test", "")) ? null : new ScreenTests(this, assemblies, presses, belts, fans, drills, crushers, world, OX + 28, CY, OZ + 4);
    }

    private CollisionTests collisions() { return new CollisionTests(this, world, LAB + 2, 232, OZ + 2); }

    /** Suites which start without Signals or take it away. Its classes must stay out of their way. */
    private static final java.util.Set<String> WITHOUT_SIGNALS = java.util.Set.of("direct", "signalsReload");

    void begin() {
        log("starting in world " + world.getName());
        expect(HytaleServer.get().isBooted(), "the first simulation step waits for plugin startup");
        if ("railResume".equals(System.getProperty("infinite.test"))) {
            // No yard loads, keep-alives, visitors or waking. Only the saved rail hints can restart these trains.
            new MainLineTests(this, world, MAIN_LINE, 264, OZ + 5).resume(this::finish);
            tick = 0;
            return;
        }
        boolean direct = "direct".equals(System.getProperty("infinite.test"));
        boolean glyph = System.getProperty("infinite.test", "").startsWith("glyph");
        boolean rootstock = System.getProperty("infinite.test", "").startsWith("rootstock");
        boolean reload = "signalsReload".equals(System.getProperty("infinite.test"));
        boolean gate = System.getProperty("infinite.test", "").startsWith("gate");
        boolean stockWorld = "stockWorld".equals(System.getProperty("infinite.test"));
        boolean printer = System.getProperty("infinite.test", "").startsWith("printer");
        boolean rift = "acceleratorResume".equals(System.getProperty("infinite.test"));
        boolean fission = System.getProperty("infinite.test", "").startsWith("fission");
        boolean lattice = System.getProperty("infinite.test", "").startsWith("lattice");
        boolean restart = "circuitryFreeze".equals(System.getProperty("infinite.test"))
            || "circuitryResume".equals(System.getProperty("infinite.test"));
        if (direct || lattice || glyph || rootstock || reload || gate || stockWorld || printer || restart || rift || fission || "grid".equals(System.getProperty("infinite.test"))) {
            var center = world.getChunkStore().getChunkSectionReferenceAtBlockAsync(OX, DY, OZ);
            // Cold terrain generation can outlast 600 ticks on a busy host.
            // Only the initial section wait changes. All in-world deadlines
            // and the whole-suite watchdog still apply.
            int startupTicks = lattice ? Math.max(600, 90 * world.getTps()) : 600;
            step(0, () -> when(center::isDone, startupTicks, () -> {
                var ref = center.getNow(null);
                if (ref == null) {
                    fail("test section did not load");
                    finish();
                    return;
                }
                var column = world.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(OX, OZ), WorldChunk.getComponentType());
                column.addKeepLoaded();
                ref.getStore().getComponent(ref, ChunkSection.getComponentType()).addKeepLoaded();
                if (glyph) later(4, () -> new GlyphTests(this, world, OX + 2, DY + 3, OZ + 2)
                    .run("glyphResume".equals(System.getProperty("infinite.test")), this::finish));
                else if (rootstock) later(4, () -> new RootstockTests(this, world, OX + 2, DY + 3, OZ + 2)
                    .run("rootstockResume".equals(System.getProperty("infinite.test")), this::finish));
                else if ("latticeScale".equals(System.getProperty("infinite.test"))) later(4, () ->
                    new LatticeScaleTests(this, world, OX + 6, DY - 16, OZ + 6).run(this::finish));
                else if ("latticeSurvival".equals(System.getProperty("infinite.test"))) later(4, () ->
                    new LatticeSurvivalTests(this, world, OX + 7, DY, OZ + 7).run(this::finish));
                else if (lattice) later(4, () -> new LatticeTests(this, world, OX + 2, DY + 3, OZ + 2)
                    .run("latticeResume".equals(System.getProperty("infinite.test")), this::finish));
                else if (restart) later(4, () -> new CircuitryRestartTests(this, world, OX, DY, OZ)
                    .run("circuitryResume".equals(System.getProperty("infinite.test")), this::finish));
                else if (fission) later(4, () -> new FissionRestartTests(this, world, OX, DY, OZ)
                    .run("fissionResume".equals(System.getProperty("infinite.test")), this::finish));
                else if (rift) later(4, () -> RiftTests.resume(this, world, collisions().freightGate(), this::finish));
                else if (printer) later(4, () -> new PrinterRestartTests(this, world, OX + 8, DY + 5, OZ + 8)
                    .run("printerResume".equals(System.getProperty("infinite.test")), this::finish));
                else if (stockWorld) later(4, () -> new WorldStockTests(this, world, OX + 12, DY + 5, OZ + 12).run(this::finish));
                else if (gate) later(4, () -> new WorldGateTests(this, world, OX + 12, DY + 5, OZ + 12, new java.util.UUID(7, 18)).run(this::finish));
                else if (reload) later(4, () -> new SignalReloadTests(this, world, OX + 4, DY + 4, OZ + 4).run(this::finish));
                else if (direct) later(4, () -> {
                    new GuideSceneTests(this).standalone();
                    new DirectSignalTests(this, world, OX + 4, DY + 2, OZ + 4).run(this::finish);
                });
                else later(4, () -> new GridTrial(this, world).run(() ->
                    new GridWagonTests(this, world, OX + 6, DY, OZ + 14).run(this::finish)));
            }));
            // The full gate run includes the original transfer, a terminal, a two-hop trip and a mail round.
            // The resumed rift also scans three full 33³ shells for vetoed and approved pulls.
            int deadline = rift ? 1200 + 3 * (282 + 3 * world.getTps()) : "gate".equals(System.getProperty("infinite.test")) ? 2600
                : glyph ? 2100 + ("glyphFreeze".equals(System.getProperty("infinite.test")) ? 150 : 90) * world.getTps()
                // Survival plays the progression chain, then pays 703 fixed orders and the wall batches across
                // 18 production lanes (up to 150 seconds), and finishes with the dye trials.
                : "latticeSurvival".equals(System.getProperty("infinite.test")) ? 1800 + 240 * world.getTps()
                // The restart visitor now runs the tray and two-player input
                // trials before the final scene reloads. Allow time for the
                // whole itinerary without extending any individual wait.
                : lattice ? 1800 + ("latticeResume".equals(System.getProperty("infinite.test")) ? 450 : 120) * world.getTps()
                : restart || reload ? 1200 + 24 * world.getTps() : 1200;
            step(deadline, () -> {
                fail(lattice ? "Lattice server trial timed out" : glyph ? "Glyph workshop timed out" : rootstock ? "Rootstock test timed out" : rift ? "Accelerator restart timed out" : fission ? "Fission restart timed out" : restart ? "Circuitry restart timed out" : printer ? "printer restart timed out" : stockWorld ? "stock world test timed out" : gate ? "world gate test timed out" : reload ? "Signals reload timed out" : direct ? "direct signal trial did not complete" : "moving grid trial did not complete");
                finish();
            });
            tick = 0;
            return;
        }
        loadSection(0, 0);
    }

    // The full suite has real motors running in the other workshops. Keep caption tests
    // out of their hearing radius without changing the sound packets or the player's settings.
    void listeningRoom(PretendPlayer visitor) {
        visitor.stand(MAIN_LINE + 368.5, 40, OZ + 16.5);
    }

    /** Keep every test section loaded before running the first step. */
    private void loadSection(int yard, int index) {
        if (yard == yards.size()) {
            if ("treeCorpus".equals(System.getProperty("infinite.test"))) {
                step(1, () -> new TreeCorpusTests(this, world, OX, 160, OZ).run(this::finish));
            } else if ("railFreeze".equals(System.getProperty("infinite.test"))) {
                new MainLineTests(this, world, MAIN_LINE, 264, OZ + 5).freeze(this::finish);
            } else if ("cab".equals(System.getProperty("infinite.test"))) {
                var driver = new RailDriverTests(this, world, RAIL_YARD + 2, 242, OZ + 2);
                var wrench = new RailWrenchTests(this, world, ROUTE_TESTS, 290, OZ);
                step(Math.max(driver.schedule(), wrench.schedule()) + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a cab driver")) {
                            later(15, () -> wrench.use(visitor, () -> driver.use(visitor, this::finish)));
                        } else finish();
                    });
                });
            } else if ("tracks".equals(System.getProperty("infinite.test"))) {
                int last = new TrackBuilderTests(this, world, BOARDING_TESTS, 242, OZ).schedule();
                var flex = new FlexTrackTests(this, world, ROLLING_STOCK, 34, OZ);
                last = Math.max(last, flex.schedule());
                last = Math.max(last, new TrackBedTests(this, world, ROLLING_STOCK, 226, OZ).schedule());
                last = Math.max(last, new RailGradeTests(this, world, BOARDING_TESTS, 274, OZ).schedule());
                last = Math.max(last, new AssemblyProgramTests(this, world, MAIN_LINE + 106, 278, OZ + 4).schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a track builder")) {
                            later(15, () -> flex.use(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("rail".equals(System.getProperty("infinite.test"))) {
                int last = new MainLineTests(this, world, MAIN_LINE, 264, OZ + 5).schedule();
                last = Math.max(last, new JunctionTests(this, world, MAIN_LINE + 16, 264, OZ + 23).schedule());
                last = Math.max(last, new ChainSignalTests(this, world, MAIN_LINE + 194, 264, OZ + 22).schedule());
                last = Math.max(last, new CartWorksTests(this, world, RAIL_YARD + 2, 274, OZ + 2).schedule());
                last = Math.max(last, new LongCartTests(this, world, MAIN_LINE + 106, 278, OZ + 14).schedule());
                last = Math.max(last, new AssemblyProgramTests(this, world, MAIN_LINE + 106, 278, OZ + 4).schedule());
                last = Math.max(last, new RailTests(this, world, WORKS + 2, 66, OZ + 2).schedule());
                var driver = new RailDriverTests(this, world, RAIL_YARD + 2, 242, OZ + 2);
                last = Math.max(last, driver.schedule());
                var timetable = new RailScheduleTests(this, world, FREIGHT_LOOP + 2, 258, OZ + 2);
                last = Math.max(last, timetable.schedule());
                last = Math.max(last, new DepartureTests(this, world, FREIGHT_LOOP + 2, 270, OZ + 2, LAB + 5).schedule());
                last = Math.max(last, new StandardTrainTests(this, world, ROUTE_TESTS, 34, OZ).schedule());
                last = Math.max(last, new TrainWorkshopTests(this, world, ROLLING_STOCK, 66, OZ).schedule());
                last = Math.max(last, new TrainWorkshopTests(this, world, ROLLING_STOCK, 194, OZ, true).schedule());
                last = Math.max(last, new TrainDockTests(this, world, ROLLING_STOCK, 98, OZ).schedule());
                last = Math.max(last, new TrackBedTests(this, world, ROLLING_STOCK, 226, OZ).schedule());
                last = Math.max(last, new RailGradeTests(this, world, BOARDING_TESTS, 274, OZ).schedule());
                last = Math.max(last, new CouplerTests(this, world, ROUTE_TESTS, 98, OZ).schedule());
                last = Math.max(last, new BodyLinkTests(this, world, ROUTE_TESTS, 258, OZ).schedule());
                last = Math.max(last, new TrainAssemblyTests(this, world, BOARDING_TESTS, 34, OZ).schedule());
                last = Math.max(last, new BogieSizeTests(this, world, ROLLING_STOCK, 162, OZ).schedule());
                last = Math.max(last, new BogieSwitchTests(this, world, RECIPE_TRIALS, 244, OZ).schedule());
                last = Math.max(last, new AdjacentCouplingTests(this, world, ROLLING_STOCK, 130, OZ).schedule());
                last = Math.max(last, new GaugeCouplingTests(this, world, ROUTE_TESTS, 66, OZ).schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a timetable editor")) {
                            later(15, () -> timetable.use(visitor, () -> driver.use(visitor, this::finish)));
                        } else finish();
                    });
                });
            } else if ("automation".equals(System.getProperty("infinite.test"))) {
                new AutomationTests(this, world, WORKS + 2, 198, OZ + 2).run(this::finish);
            } else if ("transmission".equals(System.getProperty("infinite.test"))) {
                new ConduitTests(this, world, WORKS + 2, 198, OZ + 2).schedule();
                int last = new GridLinkTests(this, world, LAB + 2, 226, OZ + 2).schedule();
                last = Math.max(last, new MachineShapeTests(this, world, LAB + 2, 18, OZ + 2).schedule());
                last = Math.max(last, new DroneScreenTests(this, world, screens, LAB + 2, 226, OZ + 2).schedule());
                var transit = new TransitTests(this, world, WORKS + 2, 266, OZ + 2);
                last = Math.max(last, transit.schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect the zipline rider")) {
                            visitor.keepUp(true);
                            later(15, () -> DroneScreenTests.use(this, world, visitor, LAB + 2, 226, OZ + 2,
                                () -> transit.ride(visitor, this::finish)));
                        } else finish();
                    });
                });
            } else if ("accelerator".equals(System.getProperty("infinite.test"))) {
                var collisions = collisions();
                int last = collisions.schedule();
                last = Math.max(last, new AcceleratorTests(this, world, FACTORY + 2, 18, OZ + 2).schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect the accelerator operator")) {
                            visitor.keepUp(true);
                            later(15, () -> collisions.portals(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if (productionRate() != 0) {
                world.setTps(productionRate());
                expect(world.getTps() == productionRate(), "run production at " + productionRate() + " TPS");
                step(production() + 15, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect for industrial currents at " + productionRate() + " TPS")) {
                            visitor.keepUp(true);
                            var springs = new IndustrialLiquidTests(this, world, RECIPE_TRIALS, 55, OZ);
                            later(15, () -> springs.use(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("pulverizerGuard".equals(System.getProperty("infinite.test"))) {
                step(3, () -> new PulverizerGuardTests(this, world, LAB + 8, 241, OZ + 5).run(this::finish));
            } else if ("industry".equals(System.getProperty("infinite.test"))) {
                int last = new IndustryTests(this, world, FACTORY + 2, 66, OZ + 2).schedule();
                var interfaces = new MachineInterfaceTests(this, world, INTERFACES + 4, 258, OZ + 4);
                last = Math.max(last, interfaces.schedule());
                last = Math.max(last, new RackCapacityTests(this, world, RECIPE_TRIALS, OZ).schedule());
                last = Math.max(last, new SplicerRackTests(this, world, RECIPE_TRIALS, 284, OZ).schedule());
                last = Math.max(last, new PipeFlowTests(this, world, RECIPE_TRIALS, 276, OZ).schedule());
                last = Math.max(last, production());
                last = Math.max(last, new SlotModuleTests(this, world, RECIPE_TRIALS, 137, OZ).rotatedRigs());
                last = Math.max(last, electric.schedule(16));
                last = Math.max(last, new GeneratorModuleTests(this, world, OX + 1, PIPE_Y + 6, OZ + 16).schedule());
                last = Math.max(last, new IndustryPartTests(this, world, YARD + 2, 111, OZ + 2).schedule());
                last = Math.max(last, new ProductionAddonTests(this, world, WORKS + 2, 258, OZ + 2).schedule());
                last = Math.max(last, new FluidProcessorTests(this, world, OX + 1, 45, OZ + 1).schedule());
                last = Math.max(last, new CoreTests(this, world, LAB + 2, 162, OZ + 2).schedule());
                last = Math.max(last, new LiquidFuelTests(this, world, OX + 2, 39, OZ + 2).schedule());
                last = Math.max(last, new WorkshopTests(this, world, screens, OX + 6, DY - 15, OZ + 7).schedule(20));
                var workshop = new AdvancedProductionTests(this, world, FACTORY + 2, 82, OZ + 2);
                last = Math.max(last, workshop.schedule());
                last = Math.max(last, new UpgradeTests(this, world, OX, NY + 24, OZ).schedule());
                last = Math.max(last, new AdvancedUpgradeTests(this, world, LAB + 2, 178, OZ + 2).schedule());
                last = Math.max(last, new CompactGeneratorTests(this, world, OX, NY + 24, OZ).schedule());
                last = Math.max(last, new ForgeTests(this, world, WORKS + 2, 178, OZ + 2).schedule());
                last = Math.max(last, new SolarTests(this, world, OX, MY - 6, OZ).schedule());
                last = Math.max(last, new SteamTurbineTests(this, world, YARD + 2, 141, OZ + 2).schedule());
                last = Math.max(last, new LongTurbineTests(this, world, MAIN_LINE + 8, 282, OZ + 16).schedule());
                last = Math.max(last, new SeparationTests(this, world, OX + 2, 34, OZ + 3).schedule());
                step(last + 5, () -> GaugeRecoveryTests.visit(this, world, OX, OZ, YARD, workshop,
                    () -> interfaces.visit(() -> new PulverizerGuardTests(this, world, LAB + 8, 241, OZ + 5).run(this::finish))));
            } else if ("layouts".equals(System.getProperty("infinite.test"))) {
                int last = new MachineShapeTests(this, world, LAB + 2, 18, OZ + 2).schedule();
                last = Math.max(last, new InstantDisassemblyTests(this, world, YARD + 2, 194, OZ + 2).schedule());
                last = Math.max(last, new SteamTurbineTests(this, world, YARD + 2, 141, OZ + 2).schedule());
                last = Math.max(last, new GridLinkTests(this, world, LAB + 2, 226, OZ + 2).schedule());
                last = Math.max(last, new DroneScreenTests(this, world, screens, LAB + 2, 226, OZ + 2).schedule());
                last = Math.max(last, new CoreQualityScreenTests(this, world, LAB + 2, 306, OZ + 2).schedule());
                last = Math.max(last, new RefineryTests(this, world, screens, OX + 18, DY - 21, OZ + 24).schedule(15));
                last = Math.max(last, new TransportTests(this, world, screens, OX + 3, DY - 23, OZ + 4).schedule(75));
                last = Math.max(last, new UpgradeTests(this, world, OX, NY + 24, OZ).schedule());
                last = Math.max(last, new ProductionAddonTests(this, world, WORKS + 2, 258, OZ + 2).schedule());
                last = Math.max(last, new ModuleSpliceTests(this, world, FACTORY + 2, 114, OZ + 2).schedule());
                last = Math.max(last, new CropPickerTests(this, world, MOVING + 2, 194, OZ + 2).schedule());
                last = Math.max(last, new AcceleratorTests(this, world, FACTORY + 2, 18, OZ + 2).schedule());
                last = Math.max(last, new QuarryDepthTests(this, world, FACTORY + 2, 178, OZ + 2).schedule());
                last = Math.max(last, new LaserVoidTests(this, world, ROUTE_TESTS, 10, OZ).schedule());
                last = Math.max(last, new QuarryCoverTests(this, world, ROUTE_TESTS, 130, OZ).schedule());
                last = Math.max(last, new QuarryFlightTests(this, world, ROUTE_TESTS, 162, OZ).schedule());
                last = Math.max(last, new LaserContactTests(this, world, YARD + 2, 210, OZ + 2).schedule());
                step(last + 5, () -> new AssemblyPracticeTests(this, world, LAB + 16, 20, OZ + 16).visit(this::finish));
            } else if ("arcana".equals(System.getProperty("infinite.test"))) {
                var arcane = new ArcaneTests(this, world, FACTORY + 2, 50, OZ + 2);
                int last = arcane.schedule();
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect the soul workshop operator")) {
                            visitor.keepUp(true);
                            later(15, () -> arcane.use(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("equipment".equals(System.getProperty("infinite.test"))) {
                int last = new EquipmentTests(this, world, LAB + 2, 210, OZ + 2).schedule();
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect the field equipment operator")) {
                            visitor.keepUp(true);
                            later(15, () -> EquipmentTests.use(this, world, visitor, LAB + 2, 210, OZ + 2, this::finish));
                        } else finish();
                    });
                });
            } else if ("augments".equals(System.getProperty("infinite.test"))) {
                var chips = new AugmentationTests(this, world, WORKS + 2, 146, OZ + 2);
                var pages = new UpgradeLabScreenTests(this, world, screens, WORKS + 2, 162, OZ + 2);
                var implants = new ImplantTests(this, world, screens, WORKS + 2, 162, OZ + 2);
                var suit = new SuitTests(this, world, WORKS + 2, 242, OZ + 2);
                int last = Math.max(chips.schedule(), Math.max(pages.schedule(), suit.schedule()));
                last = Math.max(last, implants.schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (!expect(visitor.hasJoined(), "connect the augmentation test pilot")) {
                            finish();
                            return;
                        }
                        visitor.keepUp(true);
                        later(15, () -> pages.use(visitor, () -> chips.use(visitor,
                            () -> suit.use(visitor, () -> implants.use(visitor, () -> implants.death(visitor, this::finish))))));
                    });
                });
            } else if ("field".equals(System.getProperty("infinite.test")) && Boolean.getBoolean("infinite.fieldRates")) {
                new FieldRateTests(this, world, YARD + 2, 130, OZ + 2, this::finish).run();
            } else if ("field".equals(System.getProperty("infinite.test"))) {
                int last = new FieldMachineTests(this, world, YARD + 3, 130, OZ + 3).schedule();
                last = Math.max(last, new AzureTreeTests(this, world, YARD + 15, 232, OZ + 15, false).schedule());
                last = Math.max(last, new AzureTreeTests(this, world, LAB + 15, 232, OZ + 15, true).schedule());
                last = Math.max(last, new FieldUpgradeTests(this, world, FACTORY + 2, 210, OZ + 2).schedule());
                last = Math.max(last, new NativeTreeTests(this, world, YARD + 8, 165, OZ + 9, 1).schedule());
                last = Math.max(last, new NativeTreeTests(this, world, YARD + 22, 165, OZ + 9, 2).schedule());
                last = Math.max(last, new NativeTreeTests(this, world, YARD + 15, 165, OZ + 23, 3).schedule());
                last = Math.max(last, new NativeTreeTests(this, world, YARD + 15, 200, OZ + 23, 3, 2).schedule());
                last = Math.max(last, new AdvancedUpgradeTests(this, world, LAB + 2, 178, OZ + 2).schedule());
                step(last + 5, this::finish);
            } else if ("construction".equals(System.getProperty("infinite.test"))) {
                int last = new ConstructionTests(this, world, FACTORY + 2, 274, OZ + 2).schedule();
                step(last + 5, this::finish);
            } else if ("reactor".equals(System.getProperty("infinite.test"))) {
                var fission = new FissionTests(this, world, screens, FACTORY + 2, 242, OZ + 2);
                fission.schedule();
                fission.emergency(YARD + 4, 104, OZ + 15);
                int last = new ReactorTests(this, world, FACTORY + 2, 2, OZ + 2).schedule();
                last = Math.max(last, new ForgeTests(this, world, WORKS + 2, 178, OZ + 2).schedule());
                step(Math.max(last, 60 + 34 * world.getTps()) + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect the fission plant operator")) {
                            visitor.keepUp(true);
                            later(15, () -> fission.controls(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("circuitry".equals(System.getProperty("infinite.test"))) {
                int last = new FieldMachineTests(this, world, YARD + 3, 130, OZ + 3).schedule();
                last = Math.max(last, new NativeTreeTests(this, world, YARD + 8, 165, OZ + 9, 1).schedule());
                last = Math.max(last, new NativeTreeTests(this, world, YARD + 22, 165, OZ + 9, 2).schedule());
                last = Math.max(last, new NativeTreeTests(this, world, YARD + 15, 165, OZ + 23, 3).schedule());
                var fluids = new FluidTests(this, world, OX + 18, OY - 5, OZ + 22);
                last = Math.max(last, fluids.schedule(32));
                var power = new PowerTests(this, world, OX + 14, MY - 6, OZ + 18);
                power.schedule();
                last = Math.max(last, new LargeBatteryTests(this, world, screens, OX + 5, NY + 18, OZ + 5).schedule());
                last = Math.max(last, new AdvancedUpgradeTests(this, world, LAB + 2, 178, OZ + 2).schedule());
                var depth = new QuarryDepthTests(this, world, FACTORY + 2, 178, OZ + 2);
                var flight = new QuarryFlightTests(this, world, ROUTE_TESTS, 162, OZ);
                var cover = new QuarryCoverTests(this, world, ROUTE_TESTS, 130, OZ);
                last = Math.max(last, depth.schedule());
                last = Math.max(last, flight.schedule());
                last = Math.max(last, cover.schedule());
                var mining = new MiningTests(this, world, LAB + 2, 194, OZ + 2);
                last = Math.max(last, mining.schedule());
                last = Math.max(last, new EquipmentTests(this, world, LAB + 2, 210, OZ + 2).schedule());
                last = Math.max(last, new SolarTests(this, world, OX, MY - 6, OZ).schedule());
                last = Math.max(last, new CompactGeneratorTests(this, world, OX, NY + 24, OZ).schedule());
                last = Math.max(last, new SeparationTests(this, world, OX + 2, 34, OZ + 3).schedule());
                last = Math.max(last, new ArcaneTests(this, world, FACTORY + 2, 50, OZ + 2).schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect the mining laser owner")) {
                            visitor.keepUp(true);
                            later(15, () -> {
                                fluids.handFill(visitor);
                                mining.use(visitor, () -> power.use(screens, visitor,
                                    () -> screens.useLargeBattery(visitor,
                                        () -> depth.use(visitor, () -> cover.use(visitor, () -> flight.use(visitor, this::finish))))));
                            });
                        } else finish();
                    });
                });
            } else if ("assembly".equals(System.getProperty("infinite.test"))) {
                int last = new DeployerTests(this, world, OX + 2, 22, OZ + 2).schedule();
                last = Math.max(last, new StationaryProductionTests(this, world, RAIL_YARD + 2, 114, OZ + 2).schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a deployer builder")) {
                            later(15, () -> deployerProtection(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("tuning".equals(System.getProperty("infinite.test"))) {
                RoutePatternTests.check(this, false);
                var tuning = new ProcessingSettingsTests(this, world, LAB + 2, 114, OZ + 2);
                int last = Math.max(74, tuning.schedule());
                last = Math.max(last, new RecipeYieldTests(this, world, RECIPE_TRIALS + 3, 232, OZ + 4).schedule());
                var limits = new TrainLimitTests(this, world, MAIN_LINE, 281, OZ + 5);
                limits.schedule(true);
                last = Math.max(last, new MainLineTests(this, world, MAIN_LINE, 264, OZ + 5).tuning());
                new ControllerRailTests(this, world, ROLLING_STOCK + 2, 112, OZ + 5).tuning();
                new LongCartTests(this, world, MAIN_LINE + 106, 278, OZ + 14).restricted();
                last = new ClockTests(this, world, YARD + 8, 153, OZ + 9).schedule(last + 1);
                step(4, () -> new LivestockTests(this, world, GROVE + 3, 190, OZ + 3).pair(false));
                step(last + 4, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect to the custom processing configuration")) {
                            var drives = new DriveFaultTests(this, world, ROLLING_STOCK + 4, 236, OZ + 4);
                            later(12, () -> tuning.use(visitor, () -> drives.tuning(visitor, () -> limits.mark(visitor, this::finish))));
                        } else finish();
                    });
                });
            } else if ("kit".equals(System.getProperty("infinite.test"))) {
                var kit = new WorkshopKitTests(this, world, WORKS + 2, 82, OZ + 2);
                step(kit.schedule() + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a workshop builder")) {
                            later(15, () -> kit.use(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("workshop".equals(System.getProperty("infinite.test"))) {
                var finishes = new FinishingTests(this, world, RAIL_YARD + 3, 130, OZ + 6);
                step(finishes.schedule() + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a finishing workshop visitor")) {
                            later(15, () -> finishes.use(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("processing".equals(System.getProperty("infinite.test"))) {
                int last = new SawFilterTests(this, world, YARD + 2, 117, OZ + 20).schedule();
                last = Math.max(last, new BasinWorkTests(this, world, YARD + 2, 117, OZ + 2).schedule());
                last = Math.max(last, new MechanicalCrafterTests(this, world, OX + 2, 12, OZ + 2).schedule());
                last = Math.max(last, presses.schedule(24));
                last = Math.max(last, new RecipeYieldTests(this, world, RECIPE_TRIALS + 3, 232, OZ + 4).schedule());
                last = Math.max(last, new MovingProductionTests(this, world, RECIPE_TRIALS + 17, 226, OZ + 20).schedule());
                last = Math.max(last, mixers.schedule(34));
                last = Math.max(last, new SawPlantTests(this, world, RAIL_YARD + 3, 130, OZ + 21).schedule());
                last = Math.max(last, drills.schedule(36));
                last = Math.max(last, crushers.schedule(38));
                last = Math.max(last, new FieldTests(this, world, OX + 20, DY - 13, OZ + 10).schedule(370));
                step(last + 5, this::finish);
            } else if ("handling".equals(System.getProperty("infinite.test"))) {
                int last = new HandlingTests(this, world, LAB + 2, 98, OZ + 2).schedule();
                last = Math.max(last, new BeltArmTests(this, world, LAB + 2, 106, OZ + 2).schedule());
                last = Math.max(last, new RoutingTests(this, world, screens, OX + 3, SY - 21, OZ + 5).schedule(118));
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect an ejector builder")) {
                            var rig = new EjectorTests(this, world, LAB + 4, 198, OZ + 4);
                            var arm = new ArmRouteTests(this, world, LAB + 14, 198, OZ + 26);
                            later(12, () -> rig.use(visitor, () -> arm.use(visitor,
                                () -> new ListFilterTests(this, world).use(visitor, this::finish))));
                        } else finish();
                    });
                });
            } else if ("remote".equals(System.getProperty("infinite.test"))) {
                var instruments = new WorkshopInstrumentTests(this, world, RAIL_YARD + 2, 146, OZ + 2);
                int last = Math.max(instruments.schedule(), new InstrumentTests(this, world, YARD + 2, 153, OZ + 3).schedule());
                last = new ClockTests(this, world, YARD + 8, 153, OZ + 9).schedule(last + 1);
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a remote operator")) {
                            later(15, () -> instruments.use(visitor, () ->
                                new ScoreTests(this, world, YARD + 8, 153, OZ + 9).run(visitor, this::finish)));
                        } else finish();
                    });
                });
            } else if ("signals".equals(System.getProperty("infinite.test"))) {
                scheduleSignals();
            } else if ("signalsDevices".equals(System.getProperty("infinite.test"))) {
                scheduleSignalDevices();
            } else if ("signalsRails".equals(System.getProperty("infinite.test"))) {
                var rails = new CartRailTests(this, world, CARTS, 200, OZ);
                int last = Math.max(rails.schedule(), new TwinTimingTests(this, world, CARTS, 234, OZ).schedule());
                last = Math.max(last, new PistonLiquidTests(this, world, CARTS, 298, OZ).schedule());
                visitAfter(last, List.of(rails::use, new OperatorTests(this, world, CARTS, 266, OZ)::use, new WorldStopTests(this, world)::use));
            } else if ("signalsGates".equals(System.getProperty("infinite.test"))) {
                scheduleSignalGates();
            } else if ("signalsCost".equals(System.getProperty("infinite.test"))) {
                step(5, () -> new WiringCostTests(this, world, CIRCUITS, OZ, CIRCUITS + 160).run(this::finish));
            } else if ("signalsRandom".equals(System.getProperty("infinite.test"))) {
                // Two halves at once, for 216 circuits in all.
                int last = new RandomCircuitTests(this, world, CIRCUITS, OZ, 0).schedule(2);
                last = Math.max(last, new RandomCircuitTests(this, world, CIRCUITS + 32, OZ, 1).schedule(2));
                step(last, this::finish);
            } else if ("signalsWiring".equals(System.getProperty("infinite.test"))) {
                scheduleSignalWiring();
            } else if ("stock".equals(System.getProperty("infinite.test"))) {
                int last = new FreightTests(this, world, LAB + 2, 114, OZ + 2).schedule();
                last = Math.max(last, new FreightTests(this, world, RECIPE_TRIALS + 2, 250, OZ + 2).busyPulses());
                var ledger = new FreightScreenTests(this, world, screens, LAB + 2, 114, OZ + 2);
                last = Math.max(last, ledger.schedule());
                last = Math.max(last, new AdvancedStockTests(this, world, WORKS + 2, 34, OZ + 2).schedule());
                var market = new StockMarketScreenTests(this, world, screens, WORKS + 2, 50, OZ + 2);
                last = Math.max(last, market.schedule());
                var mail = new FreightStreamingTests(this, world, LAB + 4, 218, OZ + 32);
                step(last + 5, () -> mail.run(() -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a stock operator")) {
                            var tuning = new StockTuningTests(this, world, WORKS + 2, 18, OZ + 2);
                            later(15, () -> tuning.use(visitor, () -> ledger.use(visitor, () -> market.use(visitor, this::finish))));
                        } else finish();
                    });
                }));
            } else if ("chain".equals(System.getProperty("infinite.test"))) {
                int last = new ChainConveyorTests(this, world, WORKS + 2, 18, OZ + 2).schedule();
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect an overhead passenger")) {
                            var ride = new ChainRideTests(this, world, WORKS + 2, 18, OZ + 2);
                            later(15, () -> ride.use(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("fluids".equals(System.getProperty("infinite.test"))) {
                int last = new KineticTankTests(this, world, OX + 1, PIPE_Y, OZ + 1).schedule(60);
                var glass = new CasedPipeTests(this, world, OX + 2, 58, OZ + 2);
                last = Math.max(last, glass.schedule());
                last = Math.max(last, new FuelLineTests(this, world, OX + 9, PIPE_Y + 15, OZ + 7).schedule());
                last = Math.max(last, new SteamTests(this, world, YARD + 2, 98, OZ + 2).schedule());
                last = Math.max(last, new FluidValveTests(this, world, OX + 26, NY + 23, OZ + 18).schedule());
                last = Math.max(last, new MechanicalPumpTests(this, world, OX + 1, PIPE_Y + 10, OZ + 2).schedule());
                last = Math.max(last, new FillingTests(this, world, OX + 10, PIPE_Y + 14, OZ + 19).schedule());
                last = Math.max(last, new BasinWorkTests(this, world, YARD + 2, 117, OZ + 2).schedule());
                last = Math.max(last, new HosePulleyTests(this, world, OX + 1, PIPE_Y + 15, OZ + 18).schedule(160));
                last = Math.max(last, new LakeTests(this, world, LIFT_TESTS + 6, 258, OZ + 6).schedule());
                last = Math.max(last, new FilteredPipeTests(this, world, OX + 18, PIPE_Y + 2, OZ + 16).schedule());
                last = Math.max(last, new PressureNetworkTests(this, world, RAIL_YARD + 2, 210, OZ + 2).schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a tank operator")) {
                            var tanks = new FluidHandTests(this, world, LIFT_TESTS + 4, 260, OZ + 4);
                            var springs = new IndustrialLiquidTests(this, world, RECIPE_TRIALS, 55, OZ);
                            later(15, () -> glass.show(visitor, () -> tanks.use(visitor, () -> springs.use(visitor, this::finish))));
                        } else finish();
                    });
                });
            } else if ("fan".equals(System.getProperty("infinite.test"))) {
                step(fans.schedule(32) + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a fan operator")) {
                            later(15, () -> fans.use(visitor, () -> fans.crossings(visitor, this::finish)));
                        } else finish();
                    });
                });
            } else if ("visitors".equals(System.getProperty("infinite.test"))) {
                step(1, () -> new VisitorTests(this, world, RAIL_YARD + 6, 232, OZ + 6).run(this::finish));
            } else if ("ports".equals(System.getProperty("infinite.test"))) {
                step(1, () -> {
                    var reader = new PretendPlayer();
                    reader.join();
                    when(reader::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(reader.hasJoined(), "connect a workshop operator")) {
                            var ports = new WorkshopAccessTests(this, world, RAIL_YARD + 4, 231, OZ + 4);
                            later(15, () -> ports.use(reader, this::finish));
                        } else finish();
                    });
                });
            } else if ("building".equals(System.getProperty("infinite.test"))) {
                new ZincVeinTests(this, world, OX, OZ).schedule();
                int last = new BuildingTests(this, world, RAIL_YARD + 4, 234, OZ + 4).schedule();
                step(last + 5, this::finish);
            } else if ("guide".equals(System.getProperty("infinite.test"))) {
                step(0, () -> clearStation(RAIL_YARD + 12, 228, OZ + 14, 1, 4, 1));
                var guide = new FieldGuideTests(this, world, RAIL_YARD + 2, 226, OZ + 2);
                step(guide.schedule() + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a guide reader")) {
                            later(15, () -> guide.use(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("hud".equals(System.getProperty("infinite.test")) || "steam".equals(System.getProperty("infinite.test"))) {
                int start = "steam".equals(System.getProperty("infinite.test"))
                    ? new SteamTests(this, world, YARD + 2, 98, OZ + 2).schedule() + 5 : 8;
                var hud = new GoggleTests(this, world, RAIL_YARD + 9, 182, OZ + 24);
                step(start, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect an instrument operator")) {
                            later(15, () -> hud.use(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("lift".equals(System.getProperty("infinite.test"))) {
                new ExpressLiftTests(this, world, TOWER + 8, OZ + 8).schedule();
                var lift = new ElevatorTests(this, world, WORKS + 2, 2, OZ + 2);
                int last = Math.max(lift.schedule(), new CabinGlueTests(this, world, YARD + 12, 226, OZ + 12).schedule());
                last = Math.max(last, new CustomCabinTests(this, world, MOVING + 2, 226, OZ + 2).schedule());
                last = Math.max(last, new LiftWorkshopTests(this, world, YARD + 23, 226, OZ + 22).schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect an elevator passenger")) {
                            later(15, () -> lift.use(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("meters".equals(System.getProperty("infinite.test"))) {
                new WiredControlTests(this, world, OX, MY - 6, OZ).schedule();
                var pulsePages = new PulsePageTests(this, world, OX + 15, MY - 6, OZ + 29);
                var settings = new SensorSettingsTests(this, world, OX + 20, MY - 16, OZ + 3);
                int last = Math.max(settings.schedule(27), new WorkshopReadingTests(this, world, RAIL_YARD + 3, 187, OZ + 2).schedule());
                last = Math.max(last, new MonitorTests(this, world, OX + 1, MY - 16, OZ + 1).schedule(60));
                last = Math.max(last, new ControlTests(this, world, screens, OX + 2, DY - 18, OZ + 17).schedule(80));
                step(Math.max(365, last) + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a sensor operator")) {
                            later(15, () -> settings.use(screens, visitor, () -> pulsePages.use(screens, visitor, this::finish)));
                        } else finish();
                    });
                });
            } else if ("drive".equals(System.getProperty("infinite.test"))) {
                step(61, this::checkPlacement);
                var gadgets = new GadgetTests(this, world, RAIL_YARD + 2, 178, OZ + 2);
                int last = Math.max(gadgets.schedule(),
                    new ControlTests(this, world, screens, OX + 2, DY - 18, OZ + 17).schedule(80));
                last = Math.max(last, new CladdingTests(this, world, ROLLING_STOCK + 7, 258, OZ + 5).schedule());
                last = Math.max(last, new FilteredPipeTests(this, world, OX + 18, PIPE_Y + 2, OZ + 16).schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a workshop mechanic")) {
                            later(15, () -> gadgets.use(visitor, this::finish));
                        } else finish();
                    });
                });
            } else if ("grove".equals(System.getProperty("infinite.test"))) {
                var tree = new TreeDressingTests(this, world, GROVE + 16, 134, OZ + 16);
                var staff = new LandscapeTests(this, world, GROVE + 16, 176, OZ + 16);
                var field = new FarmSupplyTests(this, world, RAIL_YARD + 2, 194, OZ + 2);
                int animals = new LivestockTests(this, world, GROVE + 3, 190, OZ + 3).schedule();
                step(Math.max(animals, field.schedule()) + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect a gardener")) {
                            later(12, () -> field.use(visitor, () -> tree.use(visitor, () -> staff.use(visitor, this::finish))));
                        } else finish();
                    });
                });
            } else if ("print".equals(System.getProperty("infinite.test"))) {
                var printing = new BlueprintTests(this, world, WORKS + 2, 114, OZ + 2);
                var controls = new BlueprintScreenTests(this, world, screens, WORKS + 2, 130, OZ + 2);
                int last = Math.max(printing.schedule(), controls.schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect the workshop builder")) {
                            later(15, () -> new LargeDrawingTests(this, world, GROVE + 3, 201, OZ + 3)
                                .use(visitor, () -> printing.use(visitor, () -> controls.use(visitor, this::finish))));
                        } else finish();
                    });
                });
            } else if ("chutes".equals(System.getProperty("infinite.test"))) {
                var logistics = new LogisticsCompletionTests(this, world, RAIL_YARD + 2, 162, OZ + 2);
                int last = logistics.schedule();
                last = Math.max(last, new SlopedChuteTests(this, world, LAB + 2, 258, OZ + 2).schedule());
                var feeds = new SmartChuteTests(this, world, OX + 4, SY - 20, OZ + 25);
                last = Math.max(last, feeds.schedule(30));
                step(last + 4, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect the chute builder")) {
                            var ducts = new ChuteUseTests(this, world, LAB + 4, 252, OZ + 5);
                            later(12, () -> ducts.use(visitor, () -> feeds.use(screens, visitor,
                                () -> logistics.use(visitor, this::finish))));
                        } else finish();
                    });
                });
            } else if ("belts".equals(System.getProperty("infinite.test"))) {
                int last = belts.schedule(30);
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect the belt builder")) {
                            var edits = new BeltEditTests(this, world, LAB + 3, 252, OZ + 3);
                            later(12, () -> belts.use(visitor, () -> edits.use(visitor, this::finish)));
                        } else finish();
                    });
                });
            } else if ("rules".equals(System.getProperty("infinite.test"))) {
                int last = new DriveRuleTests(this, world, LAB + 2, 98, OZ + 2).schedule();
                var streamed = new DriveStreamingTests(this, world, LAB + 4, 218, OZ + 32);
                step(last + 5, () -> streamed.run(() -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "connect the drive builder")) {
                            var faults = new DriveFaultTests(this, world, LAB + 3, 134, OZ + 4);
                            later(12, () -> faults.use(visitor, this::finish));
                        } else finish();
                    });
                }));
            } else if ("motion".equals(System.getProperty("infinite.test"))) {
                var motion = new BlockMotionTests(this, world, LAB + 2, 34, OZ + 2);
                int last = Math.max(motion.schedule(), crushers.schedule(38));
                last = Math.max(last, windmills.schedule(112));
                last = Math.max(last, new LargeWheelTests(this, world, OX, NY, OZ).schedule());
                last = Math.max(last, new LinearMotionTests(this, world, LAB + 2, 66, OZ + 2).schedule());
                last = Math.max(last, new RotationTests(this, world, RAIL_YARD + 2, 290, OZ + 2).schedule());
                last = Math.max(last, new TubeTests(this, world, YARD + 2, 164, OZ + 2).schedule());
                last = Math.max(last, new ChassisTests(this, world, LAB + 15, 92, OZ + 11).schedule());
                last = Math.max(last, new BearingTests(this, world, LAB + 2, 82, OZ + 2).schedule());
                last = Math.max(last, new AxialBearingTests(this, world, LAB, 92, OZ).schedule());
                last = Math.max(last, new LongBearingTests(this, world, MAIN_LINE + 230, 166, OZ + 7).schedule());
                last = Math.max(last, new GlueDoorTests(this, world, MOVING + 2, 130, OZ + 2).schedule());
                last = Math.max(last, new PistonTravelTests(this, world, LAB + 2, 290, OZ + 2).schedule());
                last = Math.max(last, new MobileWorkshopTests(this, world, WORKS + 2, 98, OZ + 2).schedule());
                last = Math.max(last, new GlueMotionTests(this, world, MOVING + 2, 162, OZ + 2).schedule());
                last = Math.max(last, new MobileSurfaceTests(this, world, RAIL_YARD + 2, 306, OZ + 2).schedule());
                last = Math.max(last, new LinearControlTests(this, world, LIFT_TESTS + 2, 130, OZ + 2).schedule());
                step(last + 5, () -> {
                    var visitor = new PretendPlayer();
                    visitor.join();
                    when(visitor::hasJoined, 60 * world.getTps(), () -> {
                        if (expect(visitor.hasJoined(), "board the moving floor with a test visitor")) {
                            later(15, () -> motion.show(visitor, this::finish));
                        } else finish();
                    });
                });
            } else {
                schedule();
            }
            tick = 0;
            return;
        }
        Yard area = yards.get(yard);
        if (index == area.heights.length) {
            loadSection(yard + 1, 0);
            return;
        }
        int x = area.x;
        int y = area.heights[index];
        world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x, y, OZ).whenComplete((ref, error) -> world.execute(() -> {
            if (error != null || ref == null) {
                fail("the test section at " + x + ", " + y + " did not load: " + error);
                finish();
                return;
            }
            WorldChunk chunk = world.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(x, OZ), WorldChunk.getComponentType());
            if (chunk != null) {
                chunk.addKeepLoaded();
            }
            ChunkSection section = world.getChunkStore().getStore().getComponent(ref, ChunkSection.getComponentType());
            if (section != null) {
                section.addKeepLoaded();
            }
            loadSection(yard, index + 1);
        }));
    }

    void tick() {
        if (tick < 0) {
            return;
        }
        boolean woke = switch (System.getProperty("infinite.test", "full")) {
            // Both plants need a nearby player, including the small one beyond the far wall.
            case "fissionFreeze", "fissionResume" -> wake(OX, new int[]{DY, DY + 32, DY + 64})
                | wake(OX + 64, new int[]{DY + 64});
            case "latticeFreeze", "latticeResume", "latticeSurvival", "latticeScale" -> wake(OX, new int[]{DY, DY + 32, DY + 64, DY + 96});
            case "glyphFreeze", "glyphResume", "rootstockFreeze", "rootstockResume", "grid", "direct", "signalsReload", "acceleratorResume", "circuitryFreeze", "circuitryResume", "printerFreeze", "printerResume", "stockWorld", "gate", "gateRide", "gateCab", "gatePet", "gatePark", "gateWake", "gateFreeze", "gateResume" -> wake(OX, new int[]{DY});
            case "railResume" -> false;
            default -> wake();
        };
        watchCrank();
        Runnable step = steps.remove(tick);
        tick++;
        if (step != null && woke) {
            // Waking the section adds its blocks again, and their networks are solved anew next
            // tick: check them then.
            steps.merge(tick, step, (later, postponed) -> () -> {
                postponed.run();
                later.run();
            });
            return;
        }
        if (step != null) {
            try {
                step.run();
            } catch (RuntimeException e) {
                fail("step at tick " + (tick - 1) + " threw " + e);
                logger.atSevere().withCause(e).log("[SelfTest] step failed");
                // An interrupted callback may have been responsible for scheduling the rest of the suite.
                finish();
            }
        }
    }

    private static int productionRate() {
        return switch (System.getProperty("infinite.test", "")) {
            case "production20" -> 20;
            case "production60" -> 60;
            default -> 0;
        };
    }

    static boolean productionScreens() {
        return "industry".equals(System.getProperty("infinite.test")) || productionRate() != 0;
    }

    private int production() {
        int last = new ProductionMatrixTests(this, world, RECIPE_TRIALS, OZ).schedule();
        last = Math.max(last, new LiquidProgramTests(this, world, RECIPE_TRIALS, OZ).schedule());
        last = Math.max(last, new OreRunTests(this, world, RECIPE_TRIALS, OZ).schedule());
        last = Math.max(last, new AddonDriveTests(this, world, RECIPE_TRIALS, 55, OZ).schedule());
        return Math.max(last, new AcceptorTests(this, world, RECIPE_TRIALS, 219, OZ).schedule());
    }

    private void schedule() {
        steps.put(0, this::build);
        steps.put(1, () -> FluidStoreTests.run(this));
        steps.put(2, this::describe);
        steps.put(4, this::checkNeedleRising);
        steps.put(10, () -> {
            long walks = KineticNetworks.of(world).solveCount() - solvesAtBuild;
            expect(walks == 3, "three new networks are each walked once, with no churn from state changes (" + walks + " walks)");
        });
        steps.put(20, this::checkRunning);
        steps.put(21, this::checkAngles);
        steps.put(22, this::checkSounds);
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
        steps.put(150, this::checkNeedleArrived);
        steps.put(170, this::checkWaterfall);
        steps.put(175, this::checkCrankStopped);
        steps.put(176, () -> turnCrank(true));
        steps.put(179, this::checkCrankedBack);
        steps.put(185, this::replaceInPlace);
        steps.put(188, this::checkReplaced);
        steps.put(190, this::checkPlacement);
        steps.put(191, this::buildAlone);
        steps.put(193, this::breakAlone);
        steps.put(194, this::buildAlone);
        steps.put(196, this::checkCountRising);
        steps.put(200, this::checkStillWater);
        int last = Math.max(Math.max(machines.schedule(113), electric.schedule(16)), Math.max(cables.schedule(11), screens.schedule(11)));
        // The first stroke uses elapsed seconds. Observe both halves after the initial
        // builds, when one long frame can no longer hide the first plate.
        last = Math.max(last, Math.max(assemblies.schedule(16), presses.schedule(24, 810)));
        last = Math.max(last, Math.max(belts.schedule(30), fans.schedule(32)));
        last = Math.max(last, mixers.schedule(34));
        // Taking sails up and putting them down solves networks again: after the stretches in
        // which nothing may be (ticks 48 to 58, and 75 to 110).
        last = Math.max(last, windmills.schedule(112));
        last = Math.max(last, drills.schedule(36));
        last = Math.max(last, crushers.schedule(38));
        WorkshopTests workshop = new WorkshopTests(this, world, screens, OX + 6, DY - 15, OZ + 7);
        last = Math.max(last, workshop.schedule(20));
        last = Math.max(last, new RefineryTests(this, world, screens, OX + 18, DY - 21, OZ + 24).schedule(15));
        last = Math.max(last, new FluidTests(this, world, OX + 18, OY - 5, OZ + 22).schedule(32));
        last = Math.max(last, new TransmissionTests(this, world, OX + 18, DY - 17, OZ + 3).schedule(240));
        last = Math.max(last, new ControlTests(this, world, screens, OX + 2, DY - 18, OZ + 17).schedule(268));
        SignalTests signals = new SignalTests(this, world, OX + 1, DY - 21, OZ + 2);
        last = Math.max(last, new StepTests(this, world, OX + 2, SY - 16, OZ + 3).schedule(215));
        last = Math.max(last, new FieldTests(this, world, OX + 20, DY - 13, OZ + 10).schedule(370));
        last = Math.max(last, new TransportTests(this, world, screens, OX + 3, DY - 23, OZ + 4).schedule(75));
        last = Math.max(last, new RoutingTests(this, world, screens, OX + 3, SY - 21, OZ + 5).schedule(118));
        screens.smartChutes = new SmartChuteTests(this, world, OX + 4, SY - 20, OZ + 25);
        last = Math.max(last, screens.smartChutes.schedule(118));
        LogicTests logic = new LogicTests(this, world, OX + 3, OY - 16, OZ + 4);
        last = Math.max(last, new GateTests(this, world, OX + 2, OY - 10, OZ + 2).schedule(280));
        last = Math.max(last, new MonitorTests(this, world, OX + 1, MY - 16, OZ + 1).schedule(60));
        screens.sensors = new SensorSettingsTests(this, world, OX + 20, MY - 16, OZ + 3);
        last = Math.max(last, screens.sensors.schedule(27));
        last = Math.max(last, new WorkshopReadingTests(this, world, RAIL_YARD + 3, 187, OZ + 2).schedule());
        new WiredControlTests(this, world, OX, MY - 6, OZ).schedule();
        last = Math.max(last, new SolarTests(this, world, OX, MY - 6, OZ).schedule());
        last = Math.max(last, new LargeBatteryTests(this, world, screens, OX + 5, NY + 18, OZ + 5).schedule());
        last = Math.max(last, new InputSensorTests(this, world, OX, NY, OZ).schedule());
        last = Math.max(last, new LargeWheelTests(this, world, OX, NY, OZ).schedule());
        DriveRuleTests.settings(this);
        last = Math.max(last, new EnclosedTests(this, world, OX, NY, OZ).schedule());
        last = Math.max(last, new ValveTests(this, world, OX, NY, OZ).schedule());
        last = Math.max(last, new CompactGateTests(this, world, OX, NY + 10, OZ).schedule());
        last = Math.max(last, new MemoryGateTests(this, world, OX, NY + 10, OZ).schedule());
        last = Math.max(last, new TimingGateTests(this, world, OX, NY + 10, OZ).schedule());
        last = Math.max(last, new WireRouteTests(this, world, OX + 24, PIPE_Y + 14, OZ + 23).schedule());
        last = Math.max(last, new ChainDriveTests(this, world, OX, NY + 10, OZ).schedule());
        last = Math.max(last, new FlywheelTests(this, world, OX, NY + 10, OZ).schedule());
        last = Math.max(last, new UpgradeTests(this, world, OX, NY + 24, OZ).schedule());
        last = Math.max(last, new KineticTankTests(this, world, OX + 1, PIPE_Y, OZ + 1).schedule(60));
        last = Math.max(last, new FluidValveTests(this, world, OX + 26, NY + 23, OZ + 18).schedule());
        last = Math.max(last, new LavaPumpTests(this, world, OX + 10, PIPE_Y, OZ + 2).schedule(45));
        last = Math.max(last, new MechanicalPumpTests(this, world, OX + 1, PIPE_Y + 10, OZ + 2).schedule());
        last = Math.max(last, new CompactGeneratorTests(this, world, OX, NY + 24, OZ).schedule());
        screens.buildTowers(OX + 20, PIPE_Y + 7, OZ + 2);
        last = Math.max(last, new FuelLineTests(this, world, OX + 9, PIPE_Y + 15, OZ + 7).schedule());
        last = Math.max(last, new FillingTests(this, world, OX + 10, PIPE_Y + 14, OZ + 19).schedule());
        last = Math.max(last, new HosePulleyTests(this, world, OX + 1, PIPE_Y + 15, OZ + 18).schedule(545));
        last = Math.max(last, new IntakeTests(this, world, OX + 2, PIPE_Y + 9, OZ + 28).schedule());
        last = Math.max(last, new FilteredPipeTests(this, world, OX + 18, PIPE_Y + 2, OZ + 16).schedule());
        last = Math.max(last, new GeneratorModuleTests(this, world, OX + 1, PIPE_Y + 6, OZ + 16).schedule());
        // Keep the underground crafting rigs out of the inlet shafts and daylight tests above.
        last = Math.max(last, new BundledWireTests(this, world, OX + 1, 2, OZ + 1).schedule());
        last = Math.max(last, new SolderingTests(this, world, OX + 30, 9, OZ + 30).schedule());
        last = Math.max(last, new MechanicalCrafterTests(this, world, OX + 2, 12, OZ + 2).schedule());
        last = Math.max(last, new DeployerTests(this, world, OX + 2, 22, OZ + 2).schedule());
        last = Math.max(last, new SeparationTests(this, world, OX + 2, 34, OZ + 3).schedule());
        last = Math.max(last, new IndustrialAssemblyTests(this, world, OX + 3, 34, OZ + 21).schedule());
        last = Math.max(last, new LiquidFuelTests(this, world, OX + 2, 39, OZ + 2).schedule());
        last = Math.max(last, new FluidProcessorTests(this, world, OX + 1, 45, OZ + 1).schedule());
        last = Math.max(last, new IndustryTests(this, world, FACTORY + 2, 66, OZ + 2).schedule());
        last = Math.max(last, new RackCapacityTests(this, world, RECIPE_TRIALS, OZ).schedule());
        last = Math.max(last, new SplicerRackTests(this, world, RECIPE_TRIALS, 284, OZ).schedule());
        last = Math.max(last, new PipeFlowTests(this, world, RECIPE_TRIALS, 276, OZ).schedule());
        last = Math.max(last, production());
        last = Math.max(last, new SlotModuleTests(this, world, RECIPE_TRIALS, 137, OZ).rotatedRigs());
        last = Math.max(last, new ItemVaultTests(this, world, OX + 2, 51, OZ + 2).schedule());
        screens.glass = new CasedPipeTests(this, world, OX + 2, 58, OZ + 2);
        last = Math.max(last, screens.glass.schedule());
        last = Math.max(last, new IndustrialLightTests(this, world, OX + 3, 58, OZ + 20).schedule());
        last = Math.max(last, new SteamTests(this, world, YARD + 2, 98, OZ + 2).schedule());
        last = Math.max(last, new IndustryPartTests(this, world, YARD + 2, 111, OZ + 2).schedule());
        last = Math.max(last, new SawFilterTests(this, world, YARD + 2, 117, OZ + 20).schedule());
        last = Math.max(last, new BasinWorkTests(this, world, YARD + 2, 117, OZ + 2).schedule());
        last = Math.max(last, new IndustrialDoorTests(this, world, YARD + 2, 123, OZ + 2).schedule());
        last = Math.max(last, new FieldMachineTests(this, world, YARD + 3, 130, OZ + 3).schedule());
        last = Math.max(last, new FieldUpgradeTests(this, world, FACTORY + 2, 210, OZ + 2).schedule());
        last = Math.max(last, new FieldScreenTests(this, world, screens, YARD + 3, 130, OZ + 3).schedule());
        last = Math.max(last, new SteamTurbineTests(this, world, YARD + 2, 141, OZ + 2).schedule());
        last = Math.max(last, new LongTurbineTests(this, world, MAIN_LINE + 8, 282, OZ + 16).schedule());
        last = Math.max(last, new SteamScreenTests(this, world, screens, YARD + 2, 141, OZ + 2).schedule());
        last = Math.max(last, new InstrumentTests(this, world, YARD + 2, 153, OZ + 3).schedule());
        last = Math.max(last, new TubeTests(this, world, YARD + 2, 164, OZ + 2).schedule());
        last = Math.max(last, new FixtureTests(this, world, YARD + 2, 178, OZ + 2).schedule());
        // Clearing all three workshops on one tick stalls physics and lets loose drops tunnel through collectors.
        last = Math.max(last, scheduleLab(220));
        last = Math.max(last, scheduleWorkshops(330));
        last = Math.max(last, scheduleStations(450));
        // Let the world finish its cold builds before measuring eight consecutive physics flights.
        scheduleOrigin = 810;
        last = Math.max(last, scheduleOrigin + new OutputDeviceTests(this, world, WORKS + 2, 290, OZ + 2).schedule());
        scheduleOrigin = 0;
        screens.towerDeck = new Vector3i(OX + 12, 48, OZ + 5);
        screens.industrialChiller = new Vector3i(OX + 4, 45, OZ + 10);
        screens.fedGenerator = new Vector3i(OX + 6, 39, OZ + 8);
        step(3 * world.getTps() + 100, screens::processing);
        screens.upgraded = new Vector3i(OX + 10, NY + 24, OZ + 10);
        screens.solarOpen = new Vector3i(OX + 4, MY - 6, OZ + 21);
        screens.solarShade = new Vector3i(OX + 10, MY - 6, OZ + 24);
        screens.power = new PowerTests(this, world, OX + 14, MY - 6, OZ + 18);
        screens.power.schedule();
        screens.pulsePages = new PulsePageTests(this, world, OX + 15, MY - 6, OZ + 29);
        // These two tests count world-wide idle solves. Run their measurements after the last
        // fixture (including the six orientations of wire crossings) has stopped switching.
        // A production sweep can finish by removing an entire lane of signal receivers.
        // Give removal notifications and any delayed control edges time to settle first.
        last = logic.schedule(last + 2 * world.getTps());
        last = signals.schedule(last + 5);
        // The second grinder can keep working while the player visits the other machines.
        int visit = Math.max(201, last);
        int stackDone = workshop.grindStack(visit);
        step(visit, () -> screens.use(logic, () -> step(Math.max(tick, stackDone), () -> {
            signals.leavePulse();
            finish();
        })));
    }

    /** The first fixtures count network walks in the entire world through tick 110.
     * Register this second yard on its own timeline after that quiet period. */
    private int scheduleLab(int start) {
        scheduleOrigin = start;
        int last = 0;
        EquipmentMeterTests.run(this);
        last = Math.max(last, new RecipeYieldTests(this, world, RECIPE_TRIALS + 3, 232, OZ + 4).schedule());
        last = Math.max(last, new MovingProductionTests(this, world, RECIPE_TRIALS + 17, 226, OZ + 20).schedule());
        last = Math.max(last, new LakeTests(this, world, LIFT_TESTS + 6, 258, OZ + 6).schedule());
        last = Math.max(last, new MovingLampTests(this, world, LAB + 2, 2, OZ + 2).schedule());
        last = Math.max(last, new MachineShapeTests(this, world, LAB + 2, 18, OZ + 2).schedule());
        last = Math.max(last, new InstantDisassemblyTests(this, world, YARD + 2, 194, OZ + 2).schedule());
        screens.laserContacts = new LaserContactTests(this, world, YARD + 2, 210, OZ + 2);
        last = Math.max(last, screens.laserContacts.schedule());
        screens.motion = new BlockMotionTests(this, world, LAB + 2, 34, OZ + 2);
        last = Math.max(last, screens.motion.schedule());
        last = Math.max(last, new PistonTests(this, world, LAB + 2, 50, OZ + 2).schedule());
        last = Math.max(last, new LinearMotionTests(this, world, LAB + 2, 66, OZ + 2).schedule());
        last = Math.max(last, new BearingTests(this, world, LAB + 2, 82, OZ + 2).schedule());
        last = Math.max(last, new AxialBearingTests(this, world, LAB, 92, OZ).schedule());
        last = Math.max(last, new LongBearingTests(this, world, MAIN_LINE + 230, 166, OZ + 7).schedule());
        last = Math.max(last, new ChassisTests(this, world, LAB + 15, 92, OZ + 11).schedule());
        last = Math.max(last, new HandlingTests(this, world, LAB + 2, 98, OZ + 2).schedule());
        last = Math.max(last, new BeltArmTests(this, world, LAB + 2, 106, OZ + 2).schedule());
        last = Math.max(last, new FreightTests(this, world, LAB + 2, 114, OZ + 2).schedule());
        last = Math.max(last, new FreightTests(this, world, RECIPE_TRIALS + 2, 250, OZ + 2).busyPulses());
        screens.freight = new FreightScreenTests(this, world, screens, LAB + 2, 114, OZ + 2);
        last = Math.max(last, screens.freight.schedule());
        last = Math.max(last, new TubeColourTests(this, world, LAB + 2, 130, OZ + 2).schedule());
        last = Math.max(last, new SensorsTests(this, world, LAB + 2, 146, OZ + 2).schedule());
        last = Math.max(last, new CoreTests(this, world, LAB + 2, 162, OZ + 2).schedule());
        last = Math.max(last, new AdvancedUpgradeTests(this, world, LAB + 2, 178, OZ + 2).schedule());
        var mining = new MiningTests(this, world, LAB + 2, 194, OZ + 2);
        last = Math.max(last, mining.schedule());
        screens.visit(mining::use);
        last = Math.max(last, new MiningScreenTests(this, world, screens, LAB + 2, 194, OZ + 2).schedule());
        last = Math.max(last, new EquipmentTests(this, world, LAB + 2, 210, OZ + 2).schedule());
        screens.equipment = new Vector3i(LAB + 2, 210, OZ + 2);
        last = Math.max(last, new ChargeScreenTests(this, world, screens, LAB + 2, 210, OZ + 2).schedule());
        last = Math.max(last, new GridLinkTests(this, world, LAB + 2, 226, OZ + 2).schedule());
        last = Math.max(last, new DroneScreenTests(this, world, screens, LAB + 2, 226, OZ + 2).schedule());
        screens.drone = new Vector3i(LAB + 2, 226, OZ + 2);
        last = Math.max(last, new FanProcessTests(this, world, LAB + 2, 242, OZ + 2).schedule());
        last = Math.max(last, new SlopedChuteTests(this, world, LAB + 2, 258, OZ + 2).schedule());
        last = Math.max(last, new FittingTests(this, world, LAB + 2, 274, OZ + 2).schedule());
        last = Math.max(last, new PistonTravelTests(this, world, LAB + 2, 290, OZ + 2).schedule());
        last = Math.max(last, new CoreQualityScreenTests(this, world, LAB + 2, 306, OZ + 2).schedule());
        scheduleOrigin = 0;
        return start + last;
    }

    /** Independent worksites stay assembled for the visitor after the machine checks. */
    private int scheduleWorkshops(int start) {
        scheduleOrigin = start;
        int last = 0;
        var elevator = new ElevatorTests(this, world, WORKS + 2, 2, OZ + 2);
        last = Math.max(last, elevator.schedule());
        new ExpressLiftTests(this, world, TOWER + 8, OZ + 8).schedule();
        screens.visit(elevator::use);
        last = Math.max(last, new CabinGlueTests(this, world, YARD + 12, 226, OZ + 12).schedule());
        last = Math.max(last, new TargetContactTests(this, world, YARD + 2, 242, OZ + 2).schedule());
        last = Math.max(last, new ChainConveyorTests(this, world, WORKS + 2, 18, OZ + 2).schedule());
        screens.visit(new ChainRideTests(this, world, WORKS + 2, 18, OZ + 2)::use);
        screens.visit(new StockTuningTests(this, world, WORKS + 2, 18, OZ + 2)::use);
        last = Math.max(last, new AdvancedStockTests(this, world, WORKS + 2, 34, OZ + 2).schedule());
        var market = new StockMarketScreenTests(this, world, screens, WORKS + 2, 50, OZ + 2);
        last = Math.max(last, market.schedule());
        screens.visit(market::use);
        last = Math.max(last, new RailTests(this, world, WORKS + 2, 66, OZ + 2).schedule());
        var kit = new WorkshopKitTests(this, world, WORKS + 2, 82, OZ + 2);
        last = Math.max(last, kit.schedule());
        screens.visit(kit::use);
        var finishes = new FinishingTests(this, world, RAIL_YARD + 3, 130, OZ + 6);
        last = Math.max(last, finishes.schedule());
        screens.visit(finishes::use);
        last = Math.max(last, new MobileWorkshopTests(this, world, WORKS + 2, 98, OZ + 2).schedule());
        var printing = new BlueprintTests(this, world, WORKS + 2, 114, OZ + 2);
        last = Math.max(last, printing.schedule());
        screens.visit(new LargeDrawingTests(this, world, GROVE + 3, 201, OZ + 3)::use);
        screens.visit(printing::use);
        var blueprints = new BlueprintScreenTests(this, world, screens, WORKS + 2, 130, OZ + 2);
        last = Math.max(last, blueprints.schedule());
        screens.visit(blueprints::use);
        var calibrations = new AugmentationTests(this, world, WORKS + 2, 146, OZ + 2);
        last = Math.max(last, calibrations.schedule());
        var augment = new UpgradeLabScreenTests(this, world, screens, WORKS + 2, 162, OZ + 2);
        last = Math.max(last, augment.schedule());
        screens.visit(augment::use);
        screens.visit(calibrations::use);
        var implants = new ImplantTests(this, world, screens, WORKS + 2, 162, OZ + 2);
        last = Math.max(last, implants.schedule());
        screens.visit(implants::use);
        last = Math.max(last, new ForgeTests(this, world, WORKS + 2, 178, OZ + 2).schedule());
        var forge = new ForgeScreenTests(this, world, screens, WORKS + 2, 194, OZ + 2);
        last = Math.max(last, forge.schedule());
        screens.visit(forge::use);
        var stores = new IndustrialStorageTests(this, world, WORKS + 2, 210, OZ + 2);
        last = Math.max(last, stores.schedule());
        screens.visit(stores::use);
        screens.visit(new FluidHandTests(this, world, LIFT_TESTS + 4, 260, OZ + 4)::use);
        screens.visit(new IndustrialLiquidTests(this, world, RECIPE_TRIALS, 55, OZ)::use);
        var storage = new StorageScreenTests(this, world, screens, WORKS + 2, 226, OZ + 2);
        last = Math.max(last, storage.schedule());
        screens.visit(storage::use);
        var suit = new SuitTests(this, world, WORKS + 2, 242, OZ + 2);
        last = Math.max(last, suit.schedule());
        screens.visit(suit::use);
        last = Math.max(last, new ProductionAddonTests(this, world, WORKS + 2, 258, OZ + 2).schedule());
        last = Math.max(last, new SurfaceWireTests(this, world, WORKS + 2, 274, OZ + 2).schedule());
        last = Math.max(last, new DeterminismTests(this, world, WORKS + 2, 306, OZ + 2).schedule());
        var glue = new GlueTests(this, world, MOVING + 2, 34, OZ + 2);
        last = Math.max(last, glue.schedule());
        screens.visit(glue::use);
        // Give the shaft and the track dry cells above any generated pools.
        last = Math.max(last, new CustomCabinTests(this, world, MOVING + 2, 226, OZ + 2).schedule());
        last = Math.max(last, new LiftWorkshopTests(this, world, YARD + 23, 226, OZ + 22).schedule());
        last = Math.max(last, new GlueTrainTests(this, world, MOVING + 2, 258, OZ + 2).schedule());
        last = Math.max(last, new MainLineTests(this, world, MAIN_LINE, 264, OZ + 5).schedule());
        last = Math.max(last, new JunctionTests(this, world, MAIN_LINE + 16, 264, OZ + 23).schedule());
        last = Math.max(last, new ChainSignalTests(this, world, MAIN_LINE + 194, 264, OZ + 22).schedule());
        last = Math.max(last, new LongCartTests(this, world, MAIN_LINE + 106, 278, OZ + 14).schedule());
        last = Math.max(last, new AssemblyProgramTests(this, world, MAIN_LINE + 106, 278, OZ + 4).schedule());
        last = Math.max(last, new GlueDoorTests(this, world, MOVING + 2, 130, OZ + 2).schedule());
        last = Math.max(last, new GlueMotionTests(this, world, MOVING + 2, 162, OZ + 2).schedule());
        var picker = new CropPickerTests(this, world, MOVING + 2, 194, OZ + 2);
        last = Math.max(last, picker.schedule());
        screens.visit(picker::use);
        scheduleOrigin = 0;
        return start + last;
    }

    /** Restore the empty space expected by a station on repeat runs in the same lab world. */
    private void clearStation(int x, int y, int z, int width, int height, int depth) {
        for (int dy = height - 1; dy >= 0; dy--) {
            for (int dx = 0; dx < width; dx++) {
                for (int dz = 0; dz < depth; dz++) {
                    var block = Blocks.type(world, x + dx, y + dy, z + dz);
                    if (block != null && block != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                    }
                }
            }
        }
    }

    /** Rail, building and production stations run in parallel on separate floors. */
    private int scheduleStations(int start) {
        scheduleOrigin = start;
        int last = 0;
        var railDriver = new RailDriverTests(this, world, RAIL_YARD + 2, 242, OZ + 2);
        last = Math.max(last, railDriver.schedule());
        screens.visit(railDriver::use);
        var railPlatforms = new RailPlatformTests(this, world, BOARDING_TESTS + 2, 130, OZ + 2);
        last = Math.max(last, railPlatforms.schedule());
        screens.visit(railPlatforms::use);
        var seatTargets = new RailSeatTargetTests(this, world, BOARDING_TESTS + 2, 162, OZ + 2);
        last = Math.max(last, seatTargets.schedule());
        screens.visit(seatTargets::use);
        var railSchedule = new RailScheduleTests(this, world, FREIGHT_LOOP + 2, 258, OZ + 2);
        last = Math.max(last, railSchedule.schedule());
        last = Math.max(last, new DepartureTests(this, world, FREIGHT_LOOP + 2, 270, OZ + 2, LAB + 5).schedule());
        screens.visit(railSchedule::use);
        last = Math.max(last, new CartWorksTests(this, world, RAIL_YARD + 2, 274, OZ + 2).schedule());
        var rotation = new RotationTests(this, world, RAIL_YARD + 2, 290, OZ + 2);
        last = Math.max(last, rotation.schedule());
        screens.visit(rotation::use);
        last = Math.max(last, new MobileSurfaceTests(this, world, RAIL_YARD + 2, 306, OZ + 2).schedule());
        last = Math.max(last, new StationaryProductionTests(this, world, RAIL_YARD + 2, 114, OZ + 2).schedule());
        last = Math.max(last, new LinearControlTests(this, world, LIFT_TESTS + 2, 130, OZ + 2).schedule());
        last = Math.max(last, new SawPlantTests(this, world, RAIL_YARD + 3, 130, OZ + 21).schedule());
        var workshopInstruments = new WorkshopInstrumentTests(this, world, RAIL_YARD + 2, 146, OZ + 2);
        last = Math.max(last, workshopInstruments.schedule());
        screens.visit(workshopInstruments::use);
        var logistics = new LogisticsCompletionTests(this, world, RAIL_YARD + 2, 162, OZ + 2);
        last = Math.max(last, logistics.schedule());
        screens.visit(logistics::use);
        step(0, () -> clearStation(RAIL_YARD + 2, 178, OZ + 2, 28, 5, 28));
        var gadgets = new GadgetTests(this, world, RAIL_YARD + 2, 178, OZ + 2);
        last = Math.max(last, gadgets.schedule());
        last = Math.max(last, new CladdingTests(this, world, ROLLING_STOCK + 7, 258, OZ + 5).schedule());
        screens.visit(gadgets::use);
        screens.visit(new GoggleTests(this, world, RAIL_YARD + 9, 182, OZ + 24)::use);
        var farmSupplies = new FarmSupplyTests(this, world, RAIL_YARD + 2, 194, OZ + 2);
        last = Math.max(last, farmSupplies.schedule());
        last = Math.max(last, new LivestockTests(this, world, GROVE + 3, 190, OZ + 3).schedule());
        screens.visit(farmSupplies::use);
        screens.visit(new TreeDressingTests(this, world, GROVE + 16, 134, OZ + 16)::use);
        screens.visit(new LandscapeTests(this, world, GROVE + 16, 176, OZ + 16)::use);
        last = Math.max(last, new PressureNetworkTests(this, world, RAIL_YARD + 2, 210, OZ + 2).schedule());
        step(0, () -> clearStation(RAIL_YARD + 12, 228, OZ + 14, 1, 4, 1));
        var guide = new FieldGuideTests(this, world, RAIL_YARD + 2, 226, OZ + 2);
        last = Math.max(last, guide.schedule());
        new ZincVeinTests(this, world, OX, OZ).schedule();
        last = Math.max(last, new BuildingTests(this, world, RAIL_YARD + 4, 234, OZ + 4).schedule());
        screens.visit(guide::use);
        screens.visit(new WorkshopAccessTests(this, world, RAIL_YARD + 4, 231, OZ + 4)::use);
        last = Math.max(last, new ReactorTests(this, world, FACTORY + 2, 2, OZ + 2).schedule());
        last = Math.max(last, new FissionTests(this, world, screens, FACTORY + 2, 242, OZ + 2).schedule());
        last = Math.max(last, new ConstructionTests(this, world, FACTORY + 2, 274, OZ + 2).schedule());
        last = Math.max(last, new AcceleratorTests(this, world, FACTORY + 2, 18, OZ + 2).schedule());
        var advancedScreens = new AdvancedScreenTests(this, world, screens, FACTORY + 2, 34, OZ + 2);
        last = Math.max(last, advancedScreens.schedule());
        screens.visit(advancedScreens::use);
        var arcane = new ArcaneTests(this, world, FACTORY + 2, 50, OZ + 2);
        last = Math.max(last, arcane.schedule());
        screens.visit(arcane::use);
        step(0, () -> clearStation(FACTORY + 9, 178, OZ + 4, 8, 14, 13));
        var quarryDepth = new QuarryDepthTests(this, world, FACTORY + 2, 178, OZ + 2);
        last = Math.max(last, quarryDepth.schedule());
        screens.visit(quarryDepth::use);
        var advancedProduction = new AdvancedProductionTests(this, world, FACTORY + 2, 82, OZ + 2);
        last = Math.max(last, advancedProduction.schedule());
        screens.visit(advancedProduction::use);
        var interfaces = new MachineInterfaceTests(this, world, INTERFACES + 4, 258, OZ + 4);
        last = Math.max(last, interfaces.schedule());
        screens.visit(interfaces::use);
        var ducts = new IndustrialDuctTests(this, world, FACTORY + 2, 98, OZ + 2);
        last = Math.max(last, ducts.schedule());
        screens.visit(ducts::use);
        var splice = new ModuleSpliceTests(this, world, FACTORY + 2, 114, OZ + 2);
        last = Math.max(last, splice.schedule());
        screens.visit(splice::use);
        last = Math.max(last, new TrainAssemblyTests(this, world, BOARDING_TESTS, 34, OZ).schedule());
        // These routes require dry air across the full width, including the grade shoulders.
        last = Math.max(last, new TrackBuilderTests(this, world, BOARDING_TESTS, 242, OZ).schedule());
        last = Math.max(last, new TrackBedTests(this, world, ROLLING_STOCK, 226, OZ).schedule());
        last = Math.max(last, new RailGradeTests(this, world, BOARDING_TESTS, 274, OZ).schedule());
        last = Math.max(last, new ReactorPortTests(this, world, BOARDING_TESTS, 226, OZ).schedule());
        var bends = new WireBendTests(this, world, BOARDING_TESTS, 258, OZ);
        last = Math.max(last, bends.schedule());
        screens.visit(bends::use);
        step(0, () -> clearStation(BOARDING_TESTS + 2, 290, OZ + 2, 27, 7, 16));
        var preview = new GluePreviewTests(this, world, BOARDING_TESTS, 290, OZ);
        last = Math.max(last, preview.schedule());
        screens.visit(preview::use);
        last = Math.max(last, new RailBendTests(this, world, BOARDING_TESTS, 12, OZ).schedule());
        var machineMenus = new MachineMenuTests(this, world, BOARDING_TESTS + 2, 194, OZ + 2);
        last = Math.max(last, machineMenus.schedule());
        screens.visit(machineMenus::use);

        last = Math.max(last, new StandardTrainTests(this, world, ROUTE_TESTS, 34, OZ).schedule());
        last = Math.max(last, new GaugeCouplingTests(this, world, ROUTE_TESTS, 66, OZ).schedule());
        last = Math.max(last, new CouplerTests(this, world, ROUTE_TESTS, 98, OZ).schedule());
        last = Math.max(last, new BodyLinkTests(this, world, ROUTE_TESTS, 258, OZ).schedule());
        var flex = new FlexTrackTests(this, world, ROLLING_STOCK, 34, OZ);
        last = Math.max(last, flex.schedule());
        screens.visit(flex::use);
        last = Math.max(last, new TrainWorkshopTests(this, world, ROLLING_STOCK, 66, OZ).schedule());
        last = Math.max(last, new TrainWorkshopTests(this, world, ROLLING_STOCK, 194, OZ, true).schedule());
        last = Math.max(last, new TrainDockTests(this, world, ROLLING_STOCK, 98, OZ).schedule());
        last = Math.max(last, new AdjacentCouplingTests(this, world, ROLLING_STOCK, 130, OZ).schedule());
        last = Math.max(last, new BogieSizeTests(this, world, ROLLING_STOCK, 162, OZ).schedule());
        last = Math.max(last, new BogieSwitchTests(this, world, RECIPE_TRIALS, 244, OZ).schedule());
        var railWrench = new RailWrenchTests(this, world, ROUTE_TESTS, 290, OZ);
        last = Math.max(last, railWrench.schedule());
        screens.visit(railWrench::use);
        step(0, () -> clearStation(ROUTE_TESTS + 5, 14, OZ + 2, 7, 8, 10));
        var laserVoid = new LaserVoidTests(this, world, ROUTE_TESTS, 10, OZ);
        last = Math.max(last, laserVoid.schedule());
        screens.visit(laserVoid::use);
        var quarryCover = new QuarryCoverTests(this, world, ROUTE_TESTS, 130, OZ);
        last = Math.max(last, quarryCover.schedule());
        screens.visit(quarryCover::use);
        var flight = new QuarryFlightTests(this, world, ROUTE_TESTS, 162, OZ);
        last = Math.max(last, flight.schedule());
        screens.visit(flight::use);
        var autoWire = new AutoWireTests(this, world, ROUTE_TESTS, 194, OZ);
        last = Math.max(last, autoWire.schedule());
        screens.visit(autoWire::use);
        var routing = new SurfaceRoutingTests(this, world, ROUTE_TESTS, 226, OZ);
        last = Math.max(last, routing.schedule());
        screens.visit(routing::use);
        last = Math.max(last, new SignalSupportTests(this, world, FACTORY + 2, 130, OZ + 2).schedule());
        last = Math.max(last, new SignalRecoveryTests(this, world, FACTORY + 2, 155, OZ + 2).schedule());
        last = Math.max(last, new WireAimTests(this, world, AIMS, 200, OZ).schedule());
        var parity = new SignalParityTests(this, world, SIGNALS, OZ);
        last = Math.max(last, parity.schedule());
        screens.visit(parity::use);
        last = Math.max(last, new RandomCircuitTests(this, world, CIRCUITS, OZ, 0).schedule(1));
        last = Math.max(last, new DeviceParityTests(this, world, DEVICES, OZ).schedule());
        last = Math.max(last, new PistonParityTests(this, world, DEVICES, 236, OZ).schedule());
        last = Math.max(last, new PistonParityTests(this, world, FLIGHTS, 196, OZ).moves());
        last = Math.max(last, new PistonParityTests(this, world, AIMS, 230, OZ).doors());
        last = Math.max(last, new PlateWeightTests(this, world, AIMS, 292, OZ).schedule());
        last = Math.max(last, new ToggleLampTests(this, world, AIMS, 306, OZ).schedule());
        last = Math.max(last, new StepTests(this, world, OX + 2, SY - 16, OZ + 3).schedule(215));
        last = Math.max(last, new IndustrialLightTests(this, world, OX + 3, 58, OZ + 20).schedule());
        last = Math.max(last, new FlyingMachineTests(this, world, FLIGHTS, 240, OZ).schedule());
        last = Math.max(last, new ComparatorSideTests(this, world, FLIGHTS, 267, OZ).schedule());
        last = Math.max(last, new DaylightParityTests(this, world, FLIGHTS, 283, OZ).schedule());
        var tripwires = new TripwireParityTests(this, world, DEVICES, 314, OZ);
        last = Math.max(last, tripwires.schedule());
        last = Math.max(last, new WoodenPartTests(this, world, FLIGHTS, 226, OZ).schedule());
        last = Math.max(last, new NoteVoiceTests(this, world, DEVICES, 226, OZ).schedule());
        var dispensers = new DispenserParityTests(this, world, DEVICES, 278, OZ);
        last = Math.max(last, dispensers.schedule());
        screens.visit(dispensers::use);
        screens.visit(tripwires::use);
        var rails = new CartRailTests(this, world, CARTS, 200, OZ);
        last = Math.max(last, rails.schedule());
        screens.visit(rails::use);
        screens.visit(new OperatorTests(this, world, CARTS, 266, OZ)::use);
        screens.visit(new WorldStopTests(this, world)::use);
        last = Math.max(last, new TwinTimingTests(this, world, CARTS, 234, OZ).schedule());
        last = Math.max(last, new PistonLiquidTests(this, world, CARTS, 298, OZ).schedule());
        screens.visit(new VibrationToneTests(this, world, FLIGHTS, 304, OZ)::use);
        screens.visit(new SlowTickTests(this, world, FLIGHTS, 304, OZ)::use);
        scheduleOrigin = 0;
        return start + last;
    }

    /** The wiring rules a builder relies on, without the other workshops. */
    private void scheduleSignals() {
        var parity = new SignalParityTests(this, world, SIGNALS, OZ);
        int last = parity.schedule();
        last = Math.max(last, new WireAimTests(this, world, AIMS, 200, OZ).schedule());
        last = Math.max(last, new DeterminismTests(this, world, WORKS + 2, 306, OZ + 2).schedule());
        last = Math.max(last, new SignalSupportTests(this, world, FACTORY + 2, 130, OZ + 2).schedule());
        last = Math.max(last, new SignalRecoveryTests(this, world, FACTORY + 2, 155, OZ + 2).schedule());
        visitAfter(last, List.of(parity::use));
    }

    /** Sensors, pistons, tubes and the other parts that act on a signal. */
    private void scheduleSignalDevices() {
        int last = new InputSensorTests(this, world, OX, NY, OZ).schedule();
        last = Math.max(last, new TubeTests(this, world, YARD + 2, 164, OZ + 2).schedule());
        last = Math.max(last, new OutputDeviceTests(this, world, WORKS + 2, 290, OZ + 2).schedule());
        last = Math.max(last, new PistonTests(this, world, LAB + 2, 50, OZ + 2).schedule());
        last = Math.max(last, new TubeColourTests(this, world, LAB + 2, 130, OZ + 2).schedule());
        last = Math.max(last, new SensorsTests(this, world, LAB + 2, 146, OZ + 2).schedule());
        last = Math.max(last, new PistonTravelTests(this, world, LAB + 2, 290, OZ + 2).schedule());
        last = Math.max(last, new TargetContactTests(this, world, YARD + 2, 242, OZ + 2).schedule());
        last = Math.max(last, new DeviceParityTests(this, world, DEVICES, OZ).schedule());
        last = Math.max(last, new PistonParityTests(this, world, DEVICES, 236, OZ).schedule());
        last = Math.max(last, new PistonParityTests(this, world, FLIGHTS, 196, OZ).moves());
        last = Math.max(last, new PistonParityTests(this, world, AIMS, 230, OZ).doors());
        last = Math.max(last, new PlateWeightTests(this, world, AIMS, 292, OZ).schedule());
        last = Math.max(last, new ToggleLampTests(this, world, AIMS, 306, OZ).schedule());
        last = Math.max(last, new FlyingMachineTests(this, world, FLIGHTS, 240, OZ).schedule());
        last = Math.max(last, new ComparatorSideTests(this, world, FLIGHTS, 267, OZ).schedule());
        last = Math.max(last, new DaylightParityTests(this, world, FLIGHTS, 283, OZ).schedule());
        var tripwires = new TripwireParityTests(this, world, DEVICES, 314, OZ);
        last = Math.max(last, tripwires.schedule());
        last = Math.max(last, new WoodenPartTests(this, world, FLIGHTS, 226, OZ).schedule());
        last = Math.max(last, new NoteVoiceTests(this, world, DEVICES, 226, OZ).schedule());
        var dispensers = new DispenserParityTests(this, world, DEVICES, 278, OZ);
        last = Math.max(last, dispensers.schedule());
        visitAfter(last, List.of(dispensers::use, tripwires::use, new VibrationToneTests(this, world, FLIGHTS, 304, OZ)::use,
                new SlowTickTests(this, world, FLIGHTS, 304, OZ)::use));
    }

    /** Every gate. The last two fixtures need a world with nothing else switching. */
    private void scheduleSignalGates() {
        int last = new CompactGateTests(this, world, OX, NY + 10, OZ).schedule();
        last = Math.max(last, new MemoryGateTests(this, world, OX, NY + 10, OZ).schedule());
        last = Math.max(last, new TimingGateTests(this, world, OX, NY + 10, OZ).schedule());
        last = Math.max(last, new BundledWireTests(this, world, OX + 1, 2, OZ + 1).schedule());
        last = new LogicTests(this, world, OX + 3, OY - 16, OZ + 4).schedule(last + 2 * world.getTps());
        last = new SignalTests(this, world, OX + 1, DY - 21, OZ + 2).schedule(last + 5);
        step(last + 5, this::finish);
    }

    /** Wire on every surface, including the runs a player lays by hand. */
    private void scheduleSignalWiring() {
        int last = new WireRouteTests(this, world, OX + 24, PIPE_Y + 14, OZ + 23).schedule();
        last = Math.max(last, new SurfaceWireTests(this, world, WORKS + 2, 274, OZ + 2).schedule());
        var bends = new WireBendTests(this, world, BOARDING_TESTS, 258, OZ);
        last = Math.max(last, bends.schedule());
        var autoWire = new AutoWireTests(this, world, ROUTE_TESTS, 194, OZ);
        last = Math.max(last, autoWire.schedule());
        var routing = new SurfaceRoutingTests(this, world, ROUTE_TESTS, 226, OZ);
        last = Math.max(last, routing.schedule());
        visitAfter(last, List.of(bends::use, autoWire::use, routing::use));
    }

    private void visitAfter(int last, List<BiConsumer<PretendPlayer, Runnable>> checks) {
        step(last + 5, () -> {
            var visitor = new PretendPlayer();
            visitor.join();
            when(visitor::hasJoined, 60 * world.getTps(), () -> {
                if (expect(visitor.hasJoined(), "connect a wiring builder")) {
                    later(15, () -> nextVisit(visitor, checks, 0));
                } else finish();
            });
        });
    }

    private void nextVisit(PretendPlayer visitor, List<BiConsumer<PretendPlayer, Runnable>> checks, int index) {
        if (index == checks.size()) finish();
        else later(2, () -> checks.get(index).accept(visitor, () -> nextVisit(visitor, checks, index + 1)));
    }

    /** Runs a step at a tick, after any that's already to run then. */
    void step(int at, Runnable step) {
        steps.merge(scheduleOrigin + at, step, (first, second) -> () -> {
            first.run();
            second.run();
        });
    }

    void deployerProtection(PretendPlayer visitor, Runnable next) {
        new DeployerPermissionTests(this, world, OX + 7, 22, OZ + 10).use(visitor, next);
    }

    /** Runs a step some ticks from now. */
    void later(int ticks, Runnable step) {
        step(tick + ticks - 1, step);
    }

    /** Runs a step as soon as something's so; or all the same, if it isn't within so many ticks. */
    void when(BooleanSupplier so, int ticks, Runnable step) {
        later(1, () -> {
            if (ticks <= 1 || so.getAsBoolean()) {
                step.run();
            } else {
                when(so, ticks - 1, step);
            }
        });
    }

    /**
     * The game puts block entities to sleep in sections no player is near (they get NonTicking). A
     * headless server has no players, so the test keeps its own sections awake, as a player standing
     * beside the machines would.
     */
    private boolean wake() {
        boolean woke = false;
        for (Yard area : yards) {
            woke |= wake(area.x, area.heights);
        }
        return woke;
    }

    private boolean wake(int x, int[] heights) {
        boolean woke = false;
        for (int y : heights) {
            var ref = Blocks.sectionRef(world, x, y, OZ);
            if (ref == null || !ref.isValid()) {
                continue;
            }
            var store = world.getChunkStore().getStore();
            ChunkSection section = store.getComponent(ref, ChunkSection.getComponentType());
            if (section != null) {
                section.resetActiveTimer();
            }
            var nonTicking = ChunkStore.REGISTRY.getNonTickingComponentType();
            if (store.getComponent(ref, nonTicking) != null) {
                store.tryRemoveComponent(ref, nonTicking);
                log("woke the test section at y " + y + " at tick " + tick);
                woke = true;
            }
        }
        return woke;
    }

    // --- the machines -------------------------------------------------------------------------

    private void build() {
        solvesAtBuild = KineticNetworks.of(world).solveCount();
        // The world is kept between runs: clear everything the last run left, its 0.2 rows and
        // water too, before anything is counted.
        for (int x = OX - 1; x <= OX + 8; x++) {
            for (int y = OY - 2; y <= OY + 3; y++) {
                for (int z = OZ - 1; z <= PZ + 4; z++) {
                    Blocks.place(world, x, y, z, "air", Direction.UP);
                    Fluids.set(world, x, y, z, null, 0);
                }
            }
        }
        for (int x = OX + 2; x <= OX + 3; x++) {
            Blocks.place(world, x, SY, OZ + 2, "air", Direction.UP);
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
        KineticNetworks.Node gauge = networks.node(OX + 1, OY, OZ);
        expect(gauge != null && gauge.reading() == 16, "the speed gauge reads 16 RPM (" + (gauge == null ? "none" : gauge.reading()) + ")");
        expect(networks.shownReading(OX + 1, OY, OZ) == 16, "and its needle has swung there (" + networks.shownReading(OX + 1, OY, OZ) + ")");
        expectState(OX + 1, OY, OZ, "BandSlow", "a 16 RPM gauge turns forward in its slow band");
        expectAnimation(OX + 1, OY, OZ, RPM / 60, "the speed gauge still turns at speed/60 while showing its reading");
        expect(networks.shownReading(OX + 2, OY, OZ) == -1, "a shaft has no needle");
        expectState(OX, OY, OZ, Blocks.DEFAULT_STATE, "the motor, with no gauge, stays in its default state");
        expectAnimation(OX, OY, OZ, RPM / 60, "and its gears turn at speed/60");
        expectState(OX + 5, OY, OZ, "Reverse", "the dynamo, turning backwards, switches to its Reverse state");
        expectAnimation(OX + 5, OY, OZ, RPM / 60, "and turns at the same rate");
        int[][] readings = {{0, 0}, {4, 4}, {8, 8}, {16, 16}, {-64, 32}, {256, 48}, {10_000, 48}};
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
        expectNear(KineticAnimation.spinFrame(0.25, false), 15, "a quarter turn is frame 15 of 60");
        expectNear(KineticAnimation.spinFrame(0.25, true), 45, "and frame 45 of the backward animation");
        expectNear(KineticAnimation.spinFrame(-1.25, false), 45, "angles wrap round whole turns");
        expectNear(KineticAnimation.spinFrame(3.0, true), 0, "a whole turn is frame 0");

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
        float halfTooth = 0.5f / cog.teeth();
        expectNear((float) (lowerNode.ratio() + upperNode.ratio()), 0, "meshed cogs turn opposite ways for each turn of their network");
        double start = lowerNode.network().solvedAt();
        for (double t : new double[] {start, start + 1.234, start + 987.65}) {
            // About the world's +X, which both cogs face: their teeth meet where the two angles add
            // up to half a tooth (mod a tooth), and they turn opposite ways, so that sum never moves.
            double sum = KineticAnimation.angle(lowerNode, Direction.EAST, t) + KineticAnimation.angle(upperNode, Direction.EAST, t);
            double inTooth = (sum - Math.floor(sum * cog.teeth()) / cog.teeth());
            expectNear((float) inTooth, halfTooth, "meshed cogs stay half a tooth apart at " + (t - start) + " s (" + inTooth + ")");

            double a = KineticAnimation.angle(shaftNode, Direction.EAST, t);
            double b = KineticAnimation.angle(lowerNode, Direction.EAST, t);
            expectNear((float) (a - b), 0, "a shaft and the cog on its axis line up at " + (t - start) + " s");

            // The same shaft placed facing the other way turns the other way about its own front,
            // and must still show the same angle in the world.
            double rest = KineticAnimation.restAngle(shaft.teeth(), 0, OX + 1, OY + 1, OZ);
            KineticNetworks.Network network = shaftNode.network();
            double east = KineticAnimation.angle(new KineticNetworks.Node(RPM, network, rest, 1, -1), Direction.EAST, t);
            double west = -KineticAnimation.angle(new KineticNetworks.Node(-RPM, network, rest, -1, -1), Direction.WEST, t);
            expectNear((float) (east - west), 0, "a shaft shows the same angle whichever way it faces, at " + (t - start) + " s");
        }

        // A gauge's frame lies in its reading's stretch of the gauges' animation, a turn into it.
        KineticNetworks.Node gauge = networks.node(OX + 1, OY, OZ);
        if (expect(gauge != null && gauge.isGauge(), "the speed gauge has a needle")) {
            float frame = KineticAnimation.frame(gauge, Direction.EAST, 5, false, false, start + 0.3);
            float stretch = 5 * KineticAnimation.GAUGE_SPAN_FRAMES;
            expect(frame >= stretch && frame < stretch + KineticAnimation.ANIMATION_RPM_FRAMES,
                "a gauge reading 5 is shown in the first turn of the sixth stretch of its animation (" + frame + ")");
            float backwards = KineticAnimation.frame(gauge, Direction.EAST, 5, false, true, start + 0.3);
            expect(backwards >= stretch + KineticAnimation.GAUGE_SPAN_FRAMES - KineticAnimation.ANIMATION_RPM_FRAMES
                    && backwards < stretch + KineticAnimation.GAUGE_SPAN_FRAMES,
                "and in its last turn when the game plays it backwards (" + backwards + ")");
        }
    }

    /** The overstressed stress gauge's needle, swinging since row T was built, is at the top by now. */
    private void checkNeedleArrived() {
        int shown = KineticNetworks.of(world).shownReading(OX + 1, OY, TZ + 2);
        expect(shown == KineticAnimation.GAUGE_LEVELS, "a needle swings all the way up its dial in about a second (" + shown + ")");
    }

    /** A gauge's needle swings up to its reading a step a tick, rather than jumping. */
    private void checkNeedleRising() {
        int shown = KineticNetworks.of(world).shownReading(OX + 1, OY, OZ);
        expect(shown > 0 && shown < 16, "a new speed gauge's needle is on its way up to 16, a few ticks in (" + shown + ")");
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
        expectState(OX + 6, OY + 1, OZ, "ReverseBandSlow", "the joined gauge, turning backwards, plays its Reverse animation");
        KineticNetworks.Node joined = networks.node(OX + 6, OY + 1, OZ);
        expect(joined != null && joined.reading() == 16, "and reads 16 RPM (" + (joined == null ? "none" : joined.reading()) + ")");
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
        KineticNetworks.Node cut = networks.node(OX + 6, OY + 1, OZ);
        expect(cut != null && cut.reading() == 0, "the cut-off speed gauge reads 0");
        expect(networks.shownReading(OX + 6, OY + 1, OZ) == 0, "and its needle has fallen back to 0 (" + networks.shownReading(OX + 6, OY + 1, OZ) + ")");
        expectState(OX + 6, OY + 1, OZ, "Reverse", "a stopped gauge holds the way it last turned");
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
        KineticNetworks.Node light = networks.node(OX + 1, OY, TZ);
        KineticNetworks.Node over = networks.node(OX + 1, OY, TZ + 2);
        expect(light != null && light.reading() == 1, "a stress gauge shows a light load as its first step (" + (light == null ? "none" : light.reading()) + ")");
        expect(over != null && over.reading() == KineticAnimation.GAUGE_LEVELS,
            "a stress gauge on an overstressed network shows the top of its red (" + (over == null ? "none" : over.reading()) + ")");
        int swinging = networks.shownReading(OX + 1, OY, TZ + 2);
        expect(swinging > 0 && swinging < KineticAnimation.GAUGE_LEVELS, "its needle is still swinging up, ten ticks in (" + swinging + ")");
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
        crankTurning = node;
        expect(node != null && Math.abs(node.network().capacity() - 8 * 32) < 1.0e-3f,
            "a crank carries 8 SU per RPM (" + (node == null ? "no network" : node.network().capacity()) + ")");
        KineticSounds.Heard click = heardAt(OX, OY, CZ, "SFX_Kinetic_Crank");
        expect(click != null && click.pitch() == 1f && Math.abs(click.everyNanos() - 468_750_000L) < 1_000L,
            "a turning crank's ratchet clicks four times a turn, as made: every 0.47 seconds at 32 RPM (" + click + ")");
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
        KineticSounds.Heard wheel = heardAt(OX + 1, OY + 1, WZ, "SFX_Kinetic_Water_Wheel");
        expect(wheel != null && Math.abs(wheel.pitch() - KineticSounds.pitch(8)) < 1.0e-6f && Math.abs(wheel.volume() - 0.7f) < 1.0e-6f
                && Math.abs(wheel.everyNanos() - 1_400_000_000L) < 1_000L,
            "a water wheel's rush plays pitched for 8 RPM, a new one every 1.4 seconds (" + wheel + ")");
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

    /** Notes the turned crank's shaft as it is first solved stopped. */
    private void watchCrank() {
        if (crankTurning == null || crankFirstStopped != null) {
            return;
        }
        KineticNetworks.Node node = KineticNetworks.of(world).node(OX + 1, OY, CZ);
        if (node != null && node.speed() == 0) {
            crankFirstStopped = node;
        }
    }

    private void checkCrankStopped() {
        expectSpeed(OX + 1, OY, CZ, 0, "a crank stops soon after it was last turned");
        expect(heardAt(OX, OY, CZ, "SFX_Kinetic_Crank") == null, "and its ratchet is quiet");
        crankStopped = KineticNetworks.of(world).node(OX + 1, OY, CZ);
        if (crankTurning == null || !expect(crankStopped != null, "the stopped crank's shaft is still in a network")) {
            return;
        }
        // When it stopped: its network may have been solved again since, still stopped.
        double stoppedAt = (crankFirstStopped != null ? crankFirstStopped : crankStopped).network().solvedAt();
        double held = KineticAnimation.angle(crankStopped, Direction.EAST, stoppedAt);
        expectSameAngle(held, KineticAnimation.angle(crankTurning, Direction.EAST, stoppedAt),
            "a crank stops at the angle it had turned to, not at its rest angle");
        expectSameAngle(KineticAnimation.angle(crankStopped, Direction.EAST, stoppedAt + 5), held, "and stays there");
    }

    private void checkCrankedBack() {
        expectSpeed(OX + 1, OY, CZ, -2 * RPM, "a crank turned while crouching turns the other way");
        KineticNetworks.Node node = KineticNetworks.of(world).node(OX + 1, OY, CZ);
        if (crankStopped == null || node == null) {
            fail("the crank's shaft has no network to compare");
            return;
        }
        double from = node.network().solvedAt();
        expectSameAngle(KineticAnimation.angle(node, Direction.EAST, from), KineticAnimation.angle(crankStopped, Direction.EAST, from),
            "a crank turned again starts from where it stopped");
    }

    private void water(int x, int y, int z, String fluid, int level) {
        if (!Fluids.set(world, x, y, z, fluid, level)) {
            fail("could not set " + fluid + " at " + x + " " + y + " " + z);
        }
    }

    /**
     * Replaces a stress gauge and the gearbox with fresh copies of themselves within one tick, as a
     * builder's paste would. The new blocks start in their default state, with no needle shown, so
     * they must be sent their reading and spin again, though nothing in their networks changed. (A
     * stress gauge turning forward is in its default state already, and the game won't place a block over
     * the same block; so it goes, and comes back, in the one tick.)
     */
    private void replaceInPlace() {
        place(OX + 1, OY, TZ, "air", Direction.UP);
        place(OX + 1, OY, TZ, "Kinetic_Stress_Gauge", Direction.EAST);
        place(OX + 1, OY, GZ, "Kinetic_Gearbox", Direction.UP);
    }

    private void checkReplaced() {
        KineticNetworks networks = KineticNetworks.of(world);
        KineticNetworks.Node gauge = networks.node(OX + 1, OY, TZ);
        expect(gauge != null && gauge.reading() == 1 && networks.shownReading(OX + 1, OY, TZ) == 1,
            "a stress gauge replaced by a fresh copy of itself shows its reading again (" + networks.shownReading(OX + 1, OY, TZ) + ")");
        expectState(OX + 1, OY, GZ, "Reverse", "a gearbox replaced by a fresh copy of itself spins backwards again");
    }

    /** What a player standing by row A hears: its turning machines, but not its shafts. */
    private void checkSounds() {
        List<String> sounds = new ArrayList<>(List.of("SFX_Kinetic_Water_Wheel", "SFX_Kinetic_Crank", KineticPlacement.REFUSED_SOUND));
        for (String machine : new String[] {"Gears", "Large_Gears", "Gearbox", "Motor", "Dynamo", "Millstone"}) {
            for (int band = 1; band <= KineticSounds.BAND_RPM.size(); band++) {
                sounds.add("SFX_Kinetic_" + machine + "_" + band);
            }
        }
        List<String> missing = new ArrayList<>();
        for (String sound : sounds) {
            if (SoundEvent.getAssetMap().getIndexOrDefault(sound, -1) < 0) {
                missing.add(sound);
            }
        }
        expect(missing.isEmpty(), "every turning sound exists, each machine's in four, by speed " + missing);

        List<KineticSounds.Heard> heard = KineticSounds.of(world).heard(OX + 4.5, OY + 0.5, OZ + 0.5);
        expect(heard.size() == 3
                && isHeard(heard.get(0), "SFX_Kinetic_Gears_1", OX + 4, OY, OZ, 2)
                && isHeard(heard.get(1), "SFX_Kinetic_Dynamo_1", OX + 5, OY, OZ, 1)
                && isHeard(heard.get(2), "SFX_Kinetic_Motor_1", OX, OY, OZ, 1),
            "a player by row A hears its two cogwheels as one, at the nearer, then its dynamo and its motor, and not its shafts or gauge " + heard);
        boolean tuned = !heard.isEmpty();
        for (KineticSounds.Heard h : heard) {
            float volume = Math.min(1f, KineticSounds.volume(RPM) * KineticSounds.crowd(h.count()));
            tuned &= Math.abs(h.pitch() - 1) < 1.0e-6f && Math.abs(h.volume() - volume) < 1.0e-6f && Math.abs(h.everyNanos() - 340_000_000L) < 1_000L;
        }
        expect(tuned, "at 16 RPM each plays as made, a new one every 0.34 seconds, the cogwheels a little louder for being two");
        expect(KineticSounds.pitch(256) > KineticSounds.pitch(64) && KineticSounds.pitch(64) > KineticSounds.pitch(16) && KineticSounds.pitch(64) == 1f,
            "a sound pitched by speed plays higher the faster its block turns, and as made at 64 RPM");

        // A machine's four sounds, at every speed: each its band's from its speed to the next's,
        // played higher with the speed just as one sound pitched by speed would be, and again
        // that much sooner, so that one always runs into the next.
        KineticBlock cog = KineticBlock.of(Blocks.type(world, OX + 4, OY, OZ));
        if (!expect(cog != null && cog.soundBySpeed() == KineticBlock.SoundBySpeed.BANDS, "a cogwheel's sound comes in four, by speed")) {
            return;
        }
        String wrong = null;
        int lastBand = 0;
        for (float rpm = 1; rpm <= 512 && wrong == null; rpm += 0.5f) {
            int band = KineticSounds.band(rpm);
            float pitch = KineticSounds.pitch(cog, rpm);
            float heardAs = pitch * KineticSounds.pitch(KineticSounds.BAND_RPM.get(band));
            double every = KineticSounds.everyNanos(cog, pitch) / 1.0e9;
            if (band < lastBand || band > 3 || rpm >= 16 && rpm < 32 && band != 0 || rpm >= 128 && band != 3) {
                wrong = rpm + " RPM plays band " + band;
            } else if (pitch < 1 - 1.0e-6f || pitch > Math.pow(2, 0.25) + 1.0e-6f || Math.abs(heardAs - KineticSounds.pitch(rpm)) > 1.0e-5f) {
                wrong = rpm + " RPM plays at " + pitch + ", heard as " + heardAs + " against " + KineticSounds.pitch(rpm);
            } else if (Math.abs(every * pitch - cog.soundEvery()) > 1.0e-6) {
                wrong = rpm + " RPM plays every " + every + " s at " + pitch;
            }
            lastBand = band;
        }
        expect(wrong == null, "a cogwheel's sound rises smoothly with its speed from 1 to 512 RPM, its plays closer together as it rises"
            + (wrong == null ? "" : " (" + wrong + ")"));
        expect("SFX_Kinetic_Gears_4".equals(KineticSounds.sound(cog, 256)) && "SFX_Kinetic_Gears_1".equals(KineticSounds.sound(cog, 4)),
            "a cogwheel plays its fourth sound at 256 RPM and its first at 4");
    }

    private static boolean isHeard(KineticSounds.Heard heard, String sound, int x, int y, int z, int count) {
        return heard.sound().equals(sound) && heard.pos() == BlockPos.pack(x, y, z) && heard.count() == count;
    }

    /** The sound a listener at a block hears by that name, or null. */
    @Nullable
    KineticSounds.Heard heardAt(int x, int y, int z, String sound) {
        for (KineticSounds.Heard heard : KineticSounds.of(world).heard(x + 0.5, y + 0.5, z + 0.5)) {
            if (heard.sound().equals(sound)) {
                return heard;
            }
        }
        return null;
    }

    /** Where and which way blocks go when a player places them, by {@link KineticPlacement#decide}. */
    private void checkPlacement() {
        // A shaft running east to west, a large cog standing on its own, and a cog.
        place(OX + 1, OY, PZ, "Kinetic_Shaft", Direction.EAST);
        place(OX + 2, OY, PZ, "Kinetic_Shaft", Direction.EAST);
        int lx = OX + 5;
        int lz = PZ + 1;
        place(lx, OY, lz, "Kinetic_Large_Cogwheel", Direction.UP);
        place(OX + 1, OY, PZ + 3, "Kinetic_Cogwheel", Direction.UP);
        place(OX + 8, OY, PZ + 3, "Rock_Stone", Direction.UP);
        place(lx - 1, OY, lz - 1, "Rock_Stone", Direction.UP);

        Vector3d west = new Vector3d(-1, -0.3, 0).normalize();
        Vector3d down = new Vector3d(0, -1, 0);
        Vector3d from = new Vector3d(OX + 5.5, OY + 1.6, PZ + 0.5);
        expectFacing("Kinetic_Hand_Crank", OX + 3, OY, PZ, from, west, false, Direction.EAST,
            "a crank placed at a shaft's end turns its back to the shaft");
        expectFacing("Kinetic_Creative_Motor", OX + 3, OY, PZ, from, west, false, Direction.WEST,
            "a motor placed at a shaft's end turns its shaft to it");
        expectFacing("Kinetic_Creative_Motor", OX + 3, OY, PZ, from, west, true, Direction.WEST,
            "crouching, a motor faces where the player looks, whatever is beside it");
        expectFacing("Kinetic_Hand_Crank", OX + 3, OY, PZ, from, west, true, Direction.WEST,
            "and so does a crank");
        expectFacing("Kinetic_Dynamo", OX + 7, OY, PZ + 3, new Vector3d(OX + 7.5, OY + 3, PZ + 3.5), down, false, Direction.UP,
            "a dynamo with nothing to connect to faces the player looking down on it");

        // Cogs on a large cog, which lies flat: on the side the player points at.
        Vector3i above = new Vector3i(lx, OY + 1, lz);
        expectSpot("Kinetic_Cogwheel", above, new Vector3d(lx + 0.8, OY + 3, lz + 0.8), down,
            new Vector3i(lx + 1, OY, lz + 1), Direction.UP, "a cog put on a large cog goes to the corner pointed at, to mesh");
        expectSpot("Kinetic_Cogwheel", above, new Vector3d(lx + 0.2, OY + 3, lz + 0.85), down,
            new Vector3i(lx - 1, OY, lz + 1), Direction.UP, "and to another corner, pointed at another");
        expectSpot("Kinetic_Cogwheel", above, new Vector3d(lx + 0.55, OY + 3, lz + 0.45), down,
            above, Direction.UP, "a cog put on a large cog's axle goes on that axle");
        expectSpot("Kinetic_Large_Cogwheel", above, new Vector3d(lx + 0.9, OY + 3, lz + 0.55), down,
            new Vector3i(lx + 1, OY + 1, lz), Direction.EAST, "a large cog put on a large cog goes at right angles to it, meshed at their rims");
        expectSpot("Kinetic_Cogwheel", new Vector3i(OX + 1, OY + 1, PZ + 3), new Vector3d(OX + 1.1, OY + 3, PZ + 3.5), down,
            new Vector3i(OX, OY, PZ + 3), Direction.UP, "a cog put on a cog goes beside it on the side pointed at, to mesh");
        expectSpot("Kinetic_Large_Cogwheel", new Vector3i(OX + 1, OY + 1, PZ + 3), new Vector3d(OX + 1.9, OY + 3, PZ + 3.1), down,
            new Vector3i(OX + 2, OY, PZ + 2), Direction.UP, "a large cog put on a cog goes to the corner pointed at, to mesh");
        expectSpot("Kinetic_Cogwheel", above, new Vector3d(lx + 0.2, OY + 3, lz + 0.2), down,
            null, null, "a cog can't go to a large cog's corner when something is there");

        // Cogs on a millstone, which has a cog's gear round it and stands upright.
        int mx = OX + 4;
        int mz = WZ + 1;
        place(mx, OY, mz, "Kinetic_Millstone", Direction.UP);
        Vector3d north = new Vector3d(0, 0, -1);
        expectSpot("Kinetic_Cogwheel", new Vector3i(mx, OY, mz + 1), new Vector3d(mx + 0.5, OY + 0.5, mz + 3), north,
            new Vector3i(mx, OY, mz + 1), Direction.UP, "a cog put on a millstone's side stands upright, to mesh");
        expectSpot("Kinetic_Cogwheel", new Vector3i(mx, OY + 1, mz), new Vector3d(mx + 0.9, OY + 3, mz + 0.5), down,
            new Vector3i(mx + 1, OY, mz), Direction.UP, "and one put on its top goes to the side pointed at");
        expectSpot("Kinetic_Large_Cogwheel", new Vector3i(mx, OY, mz + 1), new Vector3d(mx + 0.8, OY + 0.5, mz + 3), north,
            new Vector3i(mx + 1, OY, mz + 1), Direction.UP, "a large cog put on its side goes to the corner pointed at");
        expectFacing("Kinetic_Creative_Motor", mx, OY - 1, mz, from, west, false, Direction.UP, "a motor under a millstone turns its shaft up to it");
        place(mx, OY, mz, "air", Direction.UP);

        // Room for wide blocks, and for the blocks round them.
        expectRefused("Kinetic_Large_Cogwheel", OX + 7, OY, PZ + 2, Direction.UP, null,
            "a large cog can be built beside a stone corner");
        expectRefused("Kinetic_Large_Water_Wheel", OX + 8, OY + 1, PZ + 3, Direction.SOUTH, KineticPlacement.NO_ROOM,
            "the large wheel needs three clear blocks across");
        expectRefused("Rock_Stone", lx + 1, OY, lz, Direction.UP, null,
            "a wall can stand against the rim of a large cog");
        expectRefused("Kinetic_Cogwheel", lx + 1, OY, lz, Direction.UP, KineticPlacement.IN_THE_WAY,
            "the teeth of a small parallel cog still cannot cut into the large gear");
        expectRefused("Kinetic_Large_Cogwheel", lx + 1, OY, lz, Direction.UP, KineticPlacement.NO_ROOM,
            "adjacent large gears cannot overlap");
        expectRefused("Kinetic_Cogwheel", lx + 1, OY, lz, Direction.SOUTH, KineticPlacement.IN_THE_WAY,
            "a crossing cog cannot clip the face of a large cog");
        expectRefused("Kinetic_Large_Cogwheel", lx + 1, OY, lz - 1, Direction.UP, null,
            "a second large cog can stand at a diagonal");
        place(lx + 3, OY, lz, "Kinetic_Cogwheel", Direction.SOUTH);
        expectRefused("Kinetic_Large_Cogwheel", lx + 2, OY, lz, Direction.UP, KineticPlacement.NO_ROOM,
            "a large cog must also leave room for a crossing cog placed first");
        place(lx + 3, OY, lz, "air", Direction.UP);
        expectRefused("Kinetic_Speed_Gauge", lx + 1, OY, lz - 1, Direction.UP, null,
            "a gauge can stand at its corner");
        expectRefused("Kinetic_Shaft", lx + 1, OY, lz - 1, Direction.UP, null, "but a shaft can stand at its corner");
        expectRefused("Kinetic_Millstone", lx + 1, OY, lz - 1, Direction.UP, null, "and so can a millstone, to mesh with it");
        expectRefused("Kinetic_Chute", lx + 1, OY, lz - 1, Direction.UP, null, "transport can run alongside the gear");
        expectRefused("Rock_Stone", lx + 1, OY + 1, lz, Direction.UP, null, "and anything above it");

        // A large water wheel's paddles sweep even its corners, east of row W.
        int wx = OX + 7;
        place(wx, OY + 1, WZ + 1, "Kinetic_Shaft", Direction.EAST);
        expectRefused("Kinetic_Large_Water_Wheel", wx, OY + 2, WZ, Direction.EAST, KineticPlacement.NO_ROOM,
            "a large water wheel can't go with a shaft at its corner, which its paddles sweep");
        expectRefused("Kinetic_Large_Cogwheel", wx, OY + 2, WZ, Direction.EAST, null, "where a large cog can");
        place(wx, OY + 1, WZ + 1, "air", Direction.UP);
        place(wx, OY + 2, WZ, "Kinetic_Large_Water_Wheel", Direction.EAST);
        expectRefused("Kinetic_Shaft", wx, OY + 1, WZ + 1, Direction.EAST, KineticPlacement.IN_THE_WAY,
            "and not even a shaft can be put at a large water wheel's corner");
        expectRefused("Kinetic_Shaft", wx + 1, OY + 2, WZ, Direction.EAST, null, "but one can go on its axle");

        // Its paddles fill the blocks round it: no other wheel can turn through them.
        expectRefused("Kinetic_Large_Water_Wheel", wx, OY + 2, WZ + 2, Direction.EAST, KineticPlacement.WHEELS_MEET,
            "a second water wheel can't go two blocks from the first, where their paddles would run into each other");
        expectRefused("Kinetic_Large_Water_Wheel", wx, OY, WZ, Direction.EAST, KineticPlacement.WHEELS_MEET, "nor stacked two blocks below it");
        expectRefused("Kinetic_Large_Water_Wheel", wx, OY + 2, WZ + 3, Direction.EAST, null, "three blocks apart they turn clear of each other");
        expectRefused("Kinetic_Large_Water_Wheel", wx - 1, OY + 2, WZ + 1, Direction.SOUTH, KineticPlacement.WHEELS_MEET,
            "nor can one at right angles turn through the blocks round it");
        expectRefused("Kinetic_Large_Cogwheel", wx, OY + 2, WZ + 2, Direction.EAST, KineticPlacement.WHEELS_MEET,
            "nor a large cog");
        place(wx, OY + 2, WZ, "air", Direction.UP);

        // A large cog's teeth reach only partway into the blocks round it: two can share one.
        place(wx, OY + 2, WZ, "Kinetic_Large_Cogwheel", Direction.EAST);
        expectRefused("Kinetic_Millstone", wx, OY + 1, WZ + 1, Direction.UP, null,
            "a millstone may stand beside an upright cog without meshing with it");
        expectRefused("Kinetic_Large_Cogwheel", wx, OY + 2, WZ + 2, Direction.EAST, null,
            "two large cogs can share a block between them, their teeth clear of each other");
        expectRefused("Kinetic_Large_Water_Wheel", wx, OY + 2, WZ + 2, Direction.EAST, KineticPlacement.WHEELS_MEET,
            "but a large water wheel can't share one with a large cog");
        place(wx, OY + 2, WZ, "air", Direction.UP);
    }

    /** A motor and a shaft in a section of their own. */
    private void buildAlone() {
        place(OX + 2, SY, OZ + 2, "Kinetic_Creative_Motor", Direction.EAST);
        place(OX + 3, SY, OZ + 2, "Kinetic_Shaft", Direction.EAST);
    }

    private void breakAlone() {
        countBefore = animationCount(OX + 3, SY, OZ + 2);
        place(OX + 2, SY, OZ + 2, "air", Direction.UP);
        place(OX + 3, SY, OZ + 2, "air", Direction.UP);
        if (animationCount(OX + 3, SY, OZ + 2) >= 0) {
            log("the game kept the section's animation count when its last animated block went");
        }
    }

    /**
     * The game drops a section's count of animation changes when its last animated block goes, and
     * starts again from 1; players who saw the old count would ignore the new changes.
     */
    private void checkCountRising() {
        long count = animationCount(OX + 3, SY, OZ + 2);
        expect(countBefore > 0 && count > countBefore,
            "a machine rebuilt where the game dropped its section's animation count counts on past the old one, so players' games take its changes (" + countBefore + " then " + count + ")");
        expectAnimation(OX + 3, SY, OZ + 2, RPM / 60, "and its shaft turns");
    }

    /** How many changes the game has counted to the block's section's animations; -1 if it keeps none. */
    private long animationCount(int x, int y, int z) {
        BlockAnimationModule module = BlockAnimationModule.get();
        var ref = Blocks.sectionRef(world, x, y, z);
        if (module == null || ref == null) {
            return -1;
        }
        var section = world.getChunkStore().getStore().getComponent(ref, module.getBlockAnimationSectionComponentType());
        return section == null ? -1 : section.getRevision();
    }

    private void finish() {
        tick = -1;
        if (!WITHOUT_SIGNALS.contains(System.getProperty("infinite.test", ""))) WiringAudit.check(this);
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

    void place(int x, int y, int z, String id, Direction facing) {
        // Clearing a fresh, already empty cell is a successful fixture setup.
        if (!Blocks.place(world, x, y, z, id, facing)
                && !("air".equals(id) && Blocks.type(world, x, y, z) == BlockType.EMPTY)) {
            fail("could not place " + id + " at " + x + " " + y + " " + z);
        } else if ("Lattice_Interface".equals(id)) {
            // The shared machines use a direct grid inlet for inspection
            // and supply. Blank-slot fixtures use Blocks.place directly.
            var inlet=com.hytaleinfinite.lattice.Device.at(world,x,y,z);
            if (inlet!=null) inlet.configure(facing,null,0,0);
        }
    }

    void expectSpeed(int x, int y, int z, float expected, String what) {
        float actual = KineticNetworks.of(world).speed(x, y, z);
        expect(Math.abs(actual - expected) < 1.0e-3f, what + ": " + expected + " RPM (got " + actual + ")");
    }

    private void expectAnimation(int x, int y, int z, float expected, String what) {
        double rate = animationRate(x, y, z);
        expect(Math.abs(rate - expected) < 1.0e-3, what + ": " + expected + " (got " + rate + ")");
    }

    /** How fast the game plays a block's animation; not a number if it's not been told. */
    double animationRate(int x, int y, int z) {
        BlockAnimationModule module = BlockAnimationModule.get();
        OptionalDouble rate = module == null ? OptionalDouble.empty() : module.getBlockAnimationSpeedOverride(world.getChunkStore(), x, y, z);
        return rate.isPresent() ? rate.getAsDouble() : Double.NaN;
    }

    private void expectState(int x, int y, int z, String expected, String what) {
        String actual = Blocks.state(world, x, y, z);
        expect(expected.equals(actual), what + " (" + actual + ")");
    }

    private KineticPlacement.Placement placing(String id, Vector3i target, Direction front, Vector3d eye, Vector3d look, boolean crouching) {
        BlockType type = BlockType.getAssetMap().getAsset(id);
        if (type == null) {
            fail("no block type " + id);
            return null;
        }
        RotationTuple rotation = RotationTuple.get(Blocks.rotationFacing(front));
        return KineticPlacement.decide(world, type, target, rotation, eye, look, crouching);
    }

    private void expectFacing(String id, int x, int y, int z, Vector3d eye, Vector3d look, boolean crouching, Direction expected, String what) {
        KineticPlacement.Placement placement = placing(id, new Vector3i(x, y, z), Direction.UP, eye, look, crouching);
        Direction front = placement == null || placement.rotation() == null ? null : Direction.of(Blocks.rotate(placement.rotation(), 0, 1, 0));
        expect(placement != null && placement.refusal() == null && placement.target() == null && front == expected,
            what + " (" + (placement == null ? "none" : placement.refusal() != null ? placement.refusal() : front) + ")");
    }

    /** Expects a gear placed at {@code target} to go to {@code expected}, or to be refused if that's null. */
    private void expectSpot(String id, Vector3i target, Vector3d eye, Vector3d look, Vector3i expected, Direction front, String what) {
        KineticPlacement.Placement placement = placing(id, target, Direction.UP, eye, look, false);
        if (placement == null) {
            return;
        }
        if (expected == null) {
            expect(placement.refusal() != null, what + " (" + placement + ")");
            return;
        }
        Vector3i at = placement.target() == null ? target : placement.target();
        Direction facing = placement.rotation() == null ? null : Direction.of(Blocks.rotate(placement.rotation(), 0, 1, 0));
        expect(placement.refusal() == null && at.equals(expected) && facing == front,
            what + " (" + (placement.refusal() != null ? placement.refusal() : at.x + " " + at.y + " " + at.z + " facing " + facing) + ")");
    }

    private void expectRefused(String id, int x, int y, int z, Direction front, String why, String what) {
        KineticPlacement.Placement placement = placing(id, new Vector3i(x, y, z), front, null, null, false);
        expect(placement != null && java.util.Objects.equals(placement.refusal(), why),
            what + " (" + (placement == null ? "none" : placement.refusal()) + ")");
    }

    /** Expects two angles, in turns, to show a block the same way. */
    private void expectSameAngle(double actual, double expected, String what) {
        double off = actual - expected;
        off -= Math.rint(off);
        expect(Math.abs(off) < 1.0e-6, what + " (" + actual + " against " + expected + ")");
    }

    private void expectNear(float actual, float expected, String what) {
        expect(Math.abs(actual - expected) <= Math.max(1.0e-3f, Math.abs(expected) * 1.0e-4f), what);
    }

    /** How often the circuits of one rig have been solved. The count of the whole world takes in every rig that still runs. */
    static long solves(SignalNetwork signals, int x, int y, int z) {
        long solves = 0;
        for (int a = -1; a <= 23; a++) for (int b = -1; b <= 2; b++) for (int c = -1; c <= 17; c++) solves += signals.solveCount(x + a, y + b, z + c);
        return solves;
    }

    boolean expect(boolean ok, String what) {
        if (ok) {
            passes++;
            log("PASS " + what);
        } else {
            fail(what);
        }
        return ok;
    }

    void fail(String what) {
        failures.add(what);
        log("FAIL " + what);
    }

    void log(String message) {
        logger.atInfo().log("[SelfTest] %s", message);
    }
}
