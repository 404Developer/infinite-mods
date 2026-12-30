package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.player.ChunkTracker;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.energy.SolarPanels;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.circuitry.ui.FilterPage;
import com.hytaleinfinite.circuitry.ui.BatteryPage;
import com.hytaleinfinite.circuitry.ui.FuelGeneratorPage;
import com.hytaleinfinite.circuitry.ui.FurnacePage;
import com.hytaleinfinite.circuitry.ui.GeneratorPage;
import com.hytaleinfinite.circuitry.ui.LargeBatteryPage;
import com.hytaleinfinite.circuitry.ui.LargeGeneratorPage;
import com.hytaleinfinite.circuitry.ui.ProcessingPage;
import com.hytaleinfinite.circuitry.ui.PulverizerPage;
import com.hytaleinfinite.circuitry.ui.SolarPage;
import com.hytaleinfinite.circuitry.ui.WorkshopPage;
import com.hytaleinfinite.kinetic.ui.ControllerPage;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.ui.RoutingPage;
import com.hytaleinfinite.kinetic.ui.MotorSpeedPage;
import com.hytaleinfinite.kinetic.ui.SequencerPage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * The screens blocks open. A player's game throws them out of the world for a screen that asks for
 * something its layout hasn't got, and a server can't tell: so each screen is opened for a player
 * who isn't there, and everything it asks for is looked up.
 */
final class ScreenTests {
    private static final String LAYOUTS = "/Common/UI/Custom/";
    private static final Pattern ELEMENT = Pattern.compile("#[A-Z]\\w*");
    private static final Pattern TOP = Pattern.compile("#Top(Idle|[0-9]+)");
    private static final Pattern PICTURE = Pattern.compile("\"([\\w/]+)\\.png\"");
    private static final Pattern IMPORT = Pattern.compile("\\$\\w+ = \"([\\w./]+)\\.ui\"");
    private static final Pattern WORDS = Pattern.compile("%([\\w.]+)");
    /** The parts of a battery's display that are lit for each digit. */
    private static final List<String> LIT = List.of("ABCDEF", "BC", "ABDEG", "ABCDG", "BCFG", "ACDFG", "ACDEFG", "ABC", "ABCDEFG", "ABCDFG");

    // Where the blocks are, along Z, beside a motor and a battery.
    private static final int GENERATOR = 4;
    private static final int FURNACE = 6;
    private static final int PULVERIZER = 8;
    /** Where the large generator is, from there, along X and Z; and the furnace a player builds. */
    private static final int LARGE_X = -4;
    private static final int LARGE_Z = 12;
    private static final int BUILT_X = -3;
    private static final int BUILT_Z = 3;

    private static final String CHARCOAL = "Ingredient_Charcoal";
    private static final String STICK = "Ingredient_Stick";
    private static final String BRICK = "Rock_Stone_Brick";
    private static final String ORE = "Ore_Copper";
    private static final String BAR = "Ingredient_Bar_Copper";

    private final SelfTest test;
    private final List<BiConsumer<PretendPlayer, Runnable>> visits = new ArrayList<>();
    private final AssemblyTests assemblies;
    private final PressTests presses;
    private final BeltTests belts;
    private final FanTests fans;
    private final DrillTests drills;
    private final CrushingTests crushers;
    private final World world;
    private final int x;
    private final int y;
    private final int z;
    private Vector3i grinderPos;
    private Vector3i sequencerPos;
    private Vector3i controllerPos;
    private Vector3i assemblerPos;
    private Vector3i foundryPos;
    private Vector3i centrifugePos;
    private Vector3i filterPos;
    private Vector3i funnelPos;
    private Vector3i sorterPos;
    SmartChuteTests smartChutes;
    SensorSettingsTests sensors;
    PulsePageTests pulsePages;
    PowerTests power;
    CasedPipeTests glass;
    BlockMotionTests motion;
    LaserContactTests laserContacts;
    FreightScreenTests freight;
    Vector3i drone;
    Vector3i equipment;
    Vector3i upgraded;
    Vector3i towerDeck;
    Vector3i industrialChiller;
    Vector3i fedGenerator;
    Vector3i largeBattery;
    private Vector3i bioTower;
    private Vector3i lavaTower;
    Vector3i solarOpen;
    Vector3i solarShade;

    ScreenTests(SelfTest test, AssemblyTests assemblies, PressTests presses, BeltTests belts, FanTests fans, DrillTests drills, CrushingTests crushers, World world, int x, int y, int z) {
        this.test = test;
        this.assemblies = assemblies;
        this.presses = presses;
        this.belts = belts;
        this.fans = fans;
        this.drills = drills;
        this.crushers = crushers;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        // The world is kept between runs: take away what the last one left.
        test.step(0, () -> {
            for (int dx = LARGE_X - 1; dx <= 0; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = 0; dz <= LARGE_Z; dz++) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                    }
                }
            }
        });
        test.step(from, () -> {
            test.place(x, y, z, "Kinetic_Creative_Motor", Direction.UP);
            test.place(x, y, z + 2, "Circuitry_Battery", Direction.UP);
            test.place(x, y, z + GENERATOR, "Circuitry_Fuel_Generator", Direction.UP);
            test.place(x, y, z + FURNACE, "Circuitry_Powered_Furnace", Direction.UP);
            test.place(x, y + 1, z + FURNACE, "Circuitry_Heating_Coil", Direction.UP);
            test.place(x, y, z + PULVERIZER, "Circuitry_Pulverizer", Direction.UP);
            test.place(x + LARGE_X, y, z + LARGE_Z, "Circuitry_Large_Generator", Direction.UP);
            for (Assemblies.Missing part : Assemblies.of(world).missing(x + LARGE_X, y, z + LARGE_Z)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
            }
        });
        test.step(from + 105, this::check); // Once they've unfolded.
        test.step(from + 112, this::checkRunning);
        return from + 113;
    }

    private void check() {
        PlayerRef nobody = nobody();

        Set<String> motor = open("a motor", MotorSpeedPage.open(nobody, BlockModule.getBlockEntity(world, x, y, z)));
        test.expect(motor.equals(Set.of("#Needle16", "#Drum2 #Digit1", "#Drum3 #Digit6", "#Counterclockwise", "#Counterclockwise2")),
            "a motor's screen shows 16 RPM on its dial and its counter, and its cogs turn the motor's way " + motor);

        Batteries.at(world, x, y, z + 2).setEnergy(45_678);
        Set<String> battery = open("a battery", BatteryPage.open(nobody, BlockModule.getBlockEntity(world, x, y, z + 2)));
        test.expect("45,678".equals(display(battery)), "a battery's screen shows 45,678 on its display (" + display(battery) + ")");
        Set<String> cells = battery.stream().filter(s -> s.startsWith("#Cell")).collect(Collectors.toSet());
        test.expect(cells.equals(Set.of("#Cell1", "#Cell2", "#Cell3", "#Cell4")), "with four of its eight cells lit " + cells);
        Set<String> modes = battery.stream().filter(s -> s.contains("Side")).collect(Collectors.toSet());
        test.expect(modes.size() == 6 && modes.stream().allMatch(s -> s.endsWith("Side #Import")), "and each of its sides set to import " + modes);

        Generators.at(world, x, y, z + GENERATOR).setEnergy(62_500);
        Set<String> generator = open("a generator", GeneratorPage.open(nobody, BlockModule.getBlockEntity(world, x, y, z + GENERATOR)));
        checkTop(generator, false);
        test.expect("62,500".equals(display(generator)), "a generator's screen shows 62,500 on its display (" + display(generator) + ")");
        modes = generator.stream().filter(s -> s.contains("Side")).collect(Collectors.toSet());
        test.expect(modes.size() == 6 && modes.stream().allMatch(s -> s.endsWith("Side #Export")), "and each of its sides set to export " + modes);

        Generators.at(world, x + LARGE_X, y, z + LARGE_Z).setEnergy(1_000_000);
        Set<String> large = open("a large generator", LargeGeneratorPage.open(nobody, world, new Vector3i(x + LARGE_X, y, z + LARGE_Z)));
        test.expect("1,000,000".equals(display(large, 7)), "a large generator's screen shows 1,000,000 on its display (" + display(large, 7) + ")");
        test.expect(engine(large).equals(Set.of("#Stroke1")), "and its pistons still, with no fire " + engine(large));
        Generators.at(world, x + LARGE_X, y, z + LARGE_Z).setEnergy(100_002);
        large = open("a large generator", LargeGeneratorPage.open(nobody, world, new Vector3i(x + LARGE_X, y, z + LARGE_Z)));
        test.expect("100,002".equals(display(large, 7)), "or 100,002 (" + display(large, 7) + ")");
        Generators.at(world, x + LARGE_X, y, z + LARGE_Z).fuel().setItemStackForSlot((short) 1, new ItemStack("Ingredient_Charcoal", 1), false);

        PoweredMachines.at(world, x, y, z + FURNACE).setEnergy(7);
        Set<String> furnace = open("a furnace", FurnacePage.open(nobody, world, new Vector3i(x, y, z + FURNACE)));
        checkTop(furnace, false);
        test.expect("7".equals(display(furnace)), "a furnace's screen shows 7 on its display (" + display(furnace) + ")");
        modes = furnace.stream().filter(s -> s.contains("Side")).collect(Collectors.toSet());
        test.expect(modes.size() == 6 && modes.stream().allMatch(s -> s.endsWith("Side #Import")), "and each of its sides set to import " + modes);

        PoweredMachine pulverizer = PoweredMachines.at(world, x, y, z + PULVERIZER);
        pulverizer.setEnergy(25_000);
        pulverizer.input().setItemStackForSlot((short) 0, new ItemStack(ORE, 1), false);
        Set<String> idle = open("a pulverizer", PulverizerPage.open(nobody, BlockModule.getBlockEntity(world, x, y, z + PULVERIZER)));
        checkTop(idle, false);
        Set<String> still = mill(idle);
        test.expect(still.isEmpty(), "a pulverizer's screen shows nothing between its rollers till it starts " + still);
    }

    void workshop(Vector3i mill, Vector3i bench, int first, int last) {
        grinderPos = mill;
        assemblerPos = bench;
        Set<String> grinder = open("a grinder", WorkshopPage.grinder(nobody(), world, mill));
        Set<String> assembler = open("an assembler", WorkshopPage.assembler(nobody(), world, bench));
        for (Set<String> shown : List.of(grinder, assembler)) {
            checkTop(shown, first != 0);
            List<String> frames = shown.stream().filter(s -> s.startsWith("#Pass")).toList();
            int frame = frames.size() == 1 ? Integer.parseInt(frames.getFirst().substring(5)) : 0;
            test.expect(first == 0 ? frames.isEmpty() : frame >= first && frame <= last,
                "the work display should be on frame " + first + " through " + last + " (visible " + frames + ")");
            test.expect(!display(shown).isEmpty(), "its energy display is live");
        }
    }

    void refinery(Vector3i casting, Vector3i spinning) {
        foundryPos = casting;
        centrifugePos = spinning;
        for (Vector3i p : List.of(casting, spinning)) {
            boolean foundry = p == casting;
            Set<String> shown = foundry ? open("a foundry", WorkshopPage.foundry(nobody(), world, p))
                : open("a centrifuge", WorkshopPage.centrifuge(nobody(), world, p));
            PoweredMachine machine = PoweredMachines.at(world, p.x, p.y, p.z);
            int frame = (int) Math.ceil(machine.progressShare() * 16);
            boolean running = machine.status() == PoweredMachine.Status.WORKING;
            String top = checkTop(shown, running);
            if (foundry && running && frame != 0) {
                test.expect(top.equals("#Top" + frame), "the pour follows the casting progress " + frame);
            }
            List<String> visible = shown.stream().filter(s -> s.startsWith("#Pass")).toList();
            test.expect(frame == 0 ? visible.isEmpty() : visible.equals(List.of("#Pass" + frame)),
                (foundry ? "pour" : "spin") + " display follows the batch at frame " + frame);
            test.expect(!display(shown).isEmpty(), "the machine displays stored energy");
        }
    }

    private void checkRunning() {
        Set<String> engine = engine(open("a large generator at work", LargeGeneratorPage.open(nobody(), world, new Vector3i(x + LARGE_X, y, z + LARGE_Z))));
        test.expect(engine.size() == 3 && engine.contains("#Lamps") && engine.stream().anyMatch(s -> s.startsWith("#Stroke"))
                && engine.stream().anyMatch(s -> s.startsWith("#Fire")),
            "a large generator's pistons go as it runs, over its fire, with its lamps lit " + engine);
        Set<String> running = open("a pulverizer at work", PulverizerPage.open(nobody(), BlockModule.getBlockEntity(world, x, y, z + PULVERIZER)));
        checkTop(running, true);
        Set<String> mill = mill(running);
        test.expect(mill.equals(Set.of("#Lamps", "#Grind3")), "and what it's grinding once it has, with its lamps lit " + mill);
    }

    /** A hidden drive leaves a hole. Two frames at once leave trails. */
    private String checkTop(Set<String> shown, boolean running) {
        List<String> tops = shown.stream().filter(TOP.asMatchPredicate()).toList();
        String top = tops.size() == 1 ? tops.getFirst() : "";
        test.expect(running ? top.matches("#Top([1-9]|1[0-6])") : top.equals("#TopIdle"),
            "exactly one " + (running ? "working" : "parked") + " picture above the name " + tops);
        return top;
    }

    /** What a pulverizer's screen shows of its mill. */
    private static Set<String> mill(Set<String> shown) {
        return shown.stream().filter(s -> s.startsWith("#Grind") || s.equals("#Lamps")).collect(Collectors.toSet());
    }

    /** What a large generator's screen shows of its engine. */
    private static Set<String> engine(Set<String> shown) {
        return shown.stream().filter(s -> s.startsWith("#Stroke") || s.startsWith("#Fire") || s.equals("#Lamps")).collect(Collectors.toSet());
    }

    private static PlayerRef nobody() {
        return new PlayerRef(EntityStore.REGISTRY.newHolder(), UUID.randomUUID(), "Nobody", I18nModule.DEFAULT_LANGUAGE, null, new ChunkTracker());
    }

    /** Opens a screen for nobody, and looks up everything it needs. Returns what it shows of what its layout hides. */
    private Set<String> open(String block, @Nullable BlockScreen screen) {
        if (!test.expect(screen != null, block + " opens a screen")) {
            return Set.of();
        }
        UICommandBuilder ui = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        screen.build(null, ui, events, null);
        MenuGrids.check(test, block, ui.getCommands());

        String path = null;
        Set<String> asked = new TreeSet<>();
        Set<String> shown = new TreeSet<>();
        PretendPlayer.see(ui.getCommands(), shown);
        for (CustomUICommand command : ui.getCommands()) {
            if (command.type == CustomUICommandType.Append) {
                path = command.text;
            } else {
                asked.add(command.selector);
            }
        }
        for (CustomUIEventBinding event : events.getEvents()) {
            asked.add(event.selector);
        }
        String layout = path == null ? null : read(screen, LAYOUTS + path);
        if (!test.expect(layout != null, block + "'s screen has a layout (" + path + ")")) {
            return shown;
        }

        Path folder = Path.of(path).getParent();
        for (String shared : all(IMPORT, layout)) {
            String other = read(screen, LAYOUTS + folder.resolve(shared + ".ui").normalize().toString().replace('\\', '/'));
            layout += other == null ? "" : other; // The game's own aren't ours to read.
        }

        Set<String> elements = all(ELEMENT, layout);
        if (layout.contains("#TopIdle")) {
            Set<String> frames = elements.stream().filter(TOP.asMatchPredicate()).collect(Collectors.toSet());
            test.expect(frames.size() == 17 && frames.contains("#TopIdle")
                    && java.util.stream.IntStream.rangeClosed(1, 16).allMatch(i -> frames.contains("#Top" + i)),
                block + " has every pose of the mechanism above its name");
        }
        Set<String> missing = new TreeSet<>();
        asked.forEach(selector -> all(ELEMENT, selector).stream().filter(element -> !elements.contains(element)).forEach(missing::add));
        test.expect(!asked.isEmpty() && missing.isEmpty(), "everything " + block + "'s screen sets or listens to is in its layout (" + asked.size() + ") " + missing);

        Set<String> pictures = all(PICTURE, layout);
        missing.clear();
        // The build ships pixel-doubled panels at their logical size, without the @2x suffix.
        pictures.stream().map(p -> LAYOUTS + (folder + "/" + p).replace('\\', '/'))
            .filter(p -> read(screen, p + "@2x.png") == null && read(screen, p + ".png") == null).forEach(missing::add);
        test.expect(!pictures.isEmpty() && missing.isEmpty(), "and all the pictures in that are there (" + pictures.size() + ") " + missing);

        Set<String> words = all(WORDS, layout);
        missing.clear();
        words.stream().filter(key -> I18nModule.get().getMessage(I18nModule.DEFAULT_LANGUAGE, key) == null).forEach(missing::add);
        test.expect(!words.isEmpty() && missing.isEmpty(), "and all its words (" + words.size() + ") " + missing);
        return shown;
    }

    private static String display(PretendPlayer player) {
        return display(player.seen());
    }

    private static String display(Set<String> seen) {
        return display(seen, 6);
    }

    /** What a display of so many digits says, by which parts of it can be seen. */
    private static String display(Set<String> seen, int digits) {
        StringBuilder display = new StringBuilder();
        for (int place = 1; place <= digits; place++) {
            String lit = "";
            for (char part = 'A'; part <= 'G'; part++) {
                lit += seen.contains("#Digit" + place + " #" + part) ? part : "";
            }
            if (!lit.isEmpty()) {
                int digit = LIT.indexOf(lit);
                display.append(digit < 0 ? "?" : digit);
            }
            if (place == digits - 3 && seen.contains("#Comma") || place == digits - 6 && seen.contains("#Comma2")) {
                display.append(',');
            }
        }
        return display.toString();
    }

    // --- in use -------------------------------------------------------------------------------

    /** Has a player use a battery's screen; then goes on. */
    void visit(BiConsumer<PretendPlayer, Runnable> check) {
        visits.add(check);
    }

    private void nextVisit(PretendPlayer player, int index, Runnable then) {
        if (index == visits.size()) {
            then.run();
        } else {
            test.later(2, () -> visits.get(index).accept(player, () -> nextVisit(player, index + 1, then)));
        }
    }

    void use(LogicTests logic, Runnable then) {
        PretendPlayer player = new PretendPlayer();
        player.join();
        // The server generates spawn chunks asynchronously. Wait for the join event even on a cold world.
        test.when(player::hasJoined, 60 * world.getTps(), () -> {
            if (test.expect(player.hasJoined(), "a player joins")) {
                player.stand(x + 0.5, y + 1, z + 1.5); // Or the game would put the blocks there to sleep.
                Runnable deliveries = () -> DroneScreenTests.use(test, world, player, drone.x, drone.y, drone.z,
                    () -> freight.use(player, () -> EquipmentTests.use(test, world, player,
                        equipment.x, equipment.y, equipment.z,
                        () -> laserContacts.use(player, () -> nextVisit(player, 0, then)))));
                Runnable walk = () -> logic.walk(player, () -> {
                    player.stand(x + 0.5, y + 1, z + 1.5);
                    test.later(3, () -> use(player, deliveries));
                });
                test.later(30, () -> glass.show(player, () -> motion.show(player, walk)));
            } else {
                then.run();
            }
        });
    }

    // The scripted visitor has no client to breathe, eat or evade environmental
    // damage over the long menu tour. End the fixture before physical tests.
    private boolean visiting;

    private void maintainVisitor(PretendPlayer player) {
        if (!visiting) {
            return;
        }
        var ref = player.ref().getReference();
        EntityStatMap stats = ref.getStore().getComponent(ref, EntityStatMap.getComponentType());
        if (stats != null) {
            stats.maximizeStatValue(DefaultEntityStatTypes.getHealth());
            stats.maximizeStatValue(DefaultEntityStatTypes.getOxygen());
        }
        test.later(world.getTps(), () -> maintainVisitor(player));
    }

    private void use(PretendPlayer player, Runnable then) {
        visiting = true;
        maintainVisitor(player);
        Battery battery = Batteries.at(world, x, y, z + 2);
        Runnable open = () -> player.open(BatteryPage.open(player.ref(), BlockModule.getBlockEntity(world, x, y, z + 2)));
        // Earlier visits can open cargo pages on this same connection. Stall this page's
        // acknowledgements and count just the packets sent since the battery test began.
        player.keepUp(false);
        int priorPages = player.pagesSent();
        battery.setEnergy(100);
        open.run();
        test.later(3, () -> battery.setEnergy(101));
        test.later(4, () -> {
            test.expect(player.pagesSent() - priorPages == 1 && "100".equals(display(player)),
                "a player who opens a battery's screen is sent nothing more till their game shows it (" + (player.pagesSent() - priorPages) + ", " + display(player) + ")");
            player.keepUp(true);
        });

        // Once it does, they see each change on the tick after.
        List<String> counted = new ArrayList<>();
        for (int tick = 5; tick <= 15; tick++) {
            int energy = 97 + tick;
            test.later(tick, () -> {
                counted.add(display(player));
                battery.setEnergy(energy);
            });
        }
        test.later(16, () -> {
            test.expect(counted.equals(List.of("101", "102", "103", "104", "105", "106", "107", "108", "109", "110", "111")),
                "then they see it charge, tick by tick " + counted);
            player.keepUp(false);
        });
        test.later(17, () -> battery.setEnergy(120));
        test.later(18, () -> battery.setEnergy(99_000));
        test.later(20, () -> test.expect("120".equals(display(player)), "it waits for their game if that's behind (" + display(player) + ")"));
        test.later(33, () -> {
            test.expect("99,000".equals(display(player)) && player.seen().contains("#Cell7") && !player.seen().contains("#Cell8"),
                "but no more than a second (" + display(player) + ")");
            player.click("TopSide");
        });

        // The game itself would forget a click made while there's an update to confirm.
        test.later(35, () -> {
            expectTop(player, SideMode.EXPORT, "they can set a side by its button while their game's behind");
            player.keepUp(true);
        });
        test.later(37, () -> player.click("TopSide"));
        test.later(39, () -> expectTop(player, SideMode.BOTH, "and when it's not, just once for each click"));

        int[] sent = new int[1];
        test.later(40, () -> {
            player.dismiss();
            battery.setEnergy(5);
            sent[0] = player.pagesSent();
        });
        test.later(75, () -> {
            test.expect(!player.hasPage() && player.pagesSent() == sent[0], "they're sent no more of it once they've closed it (" + (player.pagesSent() - sent[0]) + ")");
            open.run();
        });
        test.later(76, () -> test.expect(player.hasPage() && "5".equals(display(player)), "they can open it again (" + display(player) + ")"));
        test.later(77, () -> player.click(BlockScreen.CLOSE));
        test.later(79, () -> {
            test.expect(!player.hasPage(), "and close it with its button");
            useFilter(player, () -> useRouting(player, () -> useControls(player, () -> useWorkshop(player,
                () -> useRefinery(player, () -> useGenerator(player, then))))));
        });
    }

    void filter(Vector3i pos, boolean active) {
        filterPos = pos;
        FilterPage page = FilterPage.open(nobody(), BlockModule.getBlockEntity(world, pos.x, pos.y, pos.z));
        checkTop(open("an item filter", page), active);
    }

    private void useFilter(PretendPlayer player, Runnable then) {
        Pockets pockets = new Pockets(player);
        pockets.clear();
        pockets.hotbar.setItemStackForSlot((short) 1, new ItemStack(STICK, 11));
        ItemFilter filter = ItemFilter.at(world, filterPos.x, filterPos.y, filterPos.z);
        filter.samples().clear();
        filter.configure(false, false, false);
        player.open(FilterPage.open(player.ref(), BlockModule.getBlockEntity(world, filterPos.x, filterPos.y, filterPos.z)));
        Steps steps = new Steps();
        steps.then(() -> {
            player.click("Hotbar", 1, false);
            player.click("Hotbar", 1, true);
        });
        steps.then(() -> {
            test.expect(player.slots("Sample0").equals(List.of("1 " + STICK)) && pockets.count(STICK) == 11
                && Containers.stacks(filter.samples()).size() == 1, "sample clicks neither move nor duplicate inventory");
            player.click("Rule");
            player.click("Wear");
            player.click("Data");
            player.click("Direction");
        });
        steps.then(() -> {
            test.expect(filter.blocksListed() && filter.matchesWear() && filter.matchesData() && filter.inputOnly()
                && "Input only".equals(player.text("DirectionText")) && "Block list".equals(player.text("RuleText")),
                "all filter switches change the actual rules");
            player.click("Data");
            player.click("Direction");
            player.click("Sample0", 0, true);
        });
        steps.then(() -> {
            test.expect(Containers.stacks(filter.samples()).isEmpty() && pockets.count(STICK) == 11,
                "removing a sample never hands out the example");
            test.expect(filter.matchesQuality() && !filter.inputOnly() && "Data + tier".equals(player.text("DataText"))
                && "Both ways".equals(player.text("DirectionText")), "select quality or restore bidirectional filtering");
            player.click("Hotbar", 1, false);
            player.click("Clear");
        });
        steps.then(() -> {
            test.expect(Containers.stacks(filter.samples()).isEmpty() && pockets.count(STICK) == 11, "clear forgets only samples");
            player.click(BlockScreen.CLOSE);
            pockets.clear();
        });
        steps.then(then);
    }

    void routing(Vector3i funnel, Vector3i sorter, boolean active) {
        funnelPos = funnel;
        sorterPos = sorter;
        checkTop(open("a filtered funnel", RoutingPage.open(nobody(),
            BlockModule.getBlockEntity(world, funnel.x, funnel.y, funnel.z))), active);
        checkTop(open("a sorting tunnel", RoutingPage.open(nobody(),
            BlockModule.getBlockEntity(world, sorter.x, sorter.y, sorter.z))), active);
    }

    private void useRouting(PretendPlayer player, Runnable then) {
        Pockets pockets = new Pockets(player);
        pockets.clear();
        pockets.hotbar.setItemStackForSlot((short) 1, new ItemStack(STICK, 11));
        BeltGate funnel = BeltGate.at(world, funnelPos.x, funnelPos.y, funnelPos.z);
        BeltGate sorter = BeltGate.at(world, sorterPos.x, sorterPos.y, sorterPos.z);
        player.open(RoutingPage.open(player.ref(), BlockModule.getBlockEntity(world, funnelPos.x, funnelPos.y, funnelPos.z)));
        Steps steps = new Steps();
        steps.then(() -> {
            player.click("Flow");
            player.click("More");
            player.click("Minus");
            player.click("Limit");
            player.click("Sample0", 0, false);
        });
        steps.then(() -> {
            test.expect(funnel.flow() == BeltGate.Flow.COLLECT && !funnel.exact() && funnel.amount() == 11
                && Containers.stacks(funnel.samples()).isEmpty(), "the funnel drawer edits the working direction, limit and sample");
            player.click("Hotbar", 1, false);
        });
        steps.then(() -> {
            test.expect(player.slots("Sample0").equals(List.of("1 " + STICK)) && pockets.count(STICK) == 11,
                "the funnel remembers one example without taking it");
            player.click(BlockScreen.CLOSE);
        });
        steps.then(() -> player.open(RoutingPage.open(player.ref(), BlockModule.getBlockEntity(world, sorterPos.x, sorterPos.y, sorterPos.z))));
        steps.then(() -> {
            player.click("Pick3");
            player.click("Hotbar", 1, true);
            player.click("Next");
        });
        steps.then(() -> {
            test.expect(sorter.mode() == BeltGate.Mode.SYNC && player.slots("Sample3").equals(List.of("1 " + STICK))
                && Containers.stacks(sorter.samples()).size() == 1 && pockets.count(STICK) == 11,
                "a tunnel remembers a sample on the chosen side and changes mode");
            player.click("Sample3", 0, false);
            player.click("Previous");
        });
        steps.then(() -> {
            test.expect(sorter.mode() == BeltGate.Mode.RANDOM && Containers.stacks(sorter.samples()).isEmpty()
                && pockets.count(STICK) == 11, "clearing a side leaves all real items in the drawer");
            player.click(BlockScreen.CLOSE);
            pockets.clear();
        });
        Runnable checkTowers = () -> useTowers(player, then);
        Runnable checkPower = () -> power.use(this, player, () -> useSolar(player, () -> useLargeBattery(player, () -> useUpgrades(player, checkTowers))));
        Runnable checkPulses = () -> pulsePages.use(this, player, checkPower);
        steps.then(() -> smartChutes.use(this, player, () -> sensors.use(this, player, checkPulses)));
    }

    void buildTowers(int x, int y, int z) {
        bioTower = new Vector3i(x, y, z);
        lavaTower = new Vector3i(x + 4, y, z);
        for (var pos : List.of(bioTower, lavaTower)) {
            test.step(0, () -> {
                Blocks.place(world, pos.x, pos.y + 1, pos.z, "air", Direction.UP);
                Blocks.place(world, pos.x, pos.y, pos.z, "air", Direction.UP);
            });
            test.step(25, () -> {
                String id = pos.equals(bioTower) ? CompactGenerators.BIO : CompactGenerators.LAVA;
                test.place(pos.x, pos.y, pos.z, id, Direction.UP);
                test.place(pos.x, pos.y + 1, pos.z, "Circuitry_Machine_Frame", Direction.UP);
            });
        }
    }

    private void useTowers(PretendPlayer player, Runnable then) {
        String wheat = "Plant_Crop_Wheat_Item";
        Pockets pockets = new Pockets(player);
        pockets.clear();
        pockets.hotbar.setItemStackForSlot((short) 0, new ItemStack(wheat, 2));
        var bio = CompactGenerators.at(world, bioTower.x, bioTower.y, bioTower.z);
        player.open(FuelGeneratorPage.openBio(player.ref(), world, bioTower));
        test.later(5, () -> {
            checkTop(player.seen(), false);
            test.expect("/ 250,000 E".equals(player.text("Capacity")), "the crop tower shows its reserve");
            test.expect("85.3 E/t".equals(player.text("Rate")) && "1,024 E/t".equals(player.text("Transfer")),
                "the two labels show generation and maximum combined export");
            test.expect("Empty".equals(player.text("Upgrade1")) && "Empty".equals(player.text("Upgrade2")),
                "the crop tower shows both unused upgrade sockets");
            player.click("Hotbar", 0, false);
        });
        test.later(13, () -> {
            checkTop(player.seen(), true);
            test.expect(bio.generating() && player.slots("Fuel").equals(List.of("1 " + wheat)) && pockets.count(wheat) == 0,
                "one crop burns and one waits in the visible fuel slot");
            player.click("Fuel", 0, false);
        });
        test.later(20, () -> {
            test.expect(pockets.count(wheat) == 1 && bio.generating(), "taking the spare crop leaves the first burning");
            player.click(BlockScreen.CLOSE);
            pockets.clear();
            pockets.hotbar.setItemStackForSlot((short) 0, new ItemStack(FluidContainers.LAVA, 1));
        });
        test.later(24, () -> player.open(FuelGeneratorPage.openLava(player.ref(), world, lavaTower)));
        test.later(29, () -> {
            checkTop(player.seen(), false);
            test.expect("0 / 4,000 mB".equals(player.text("TankAmount")) && !player.seen().contains("#Tank1"),
                "the lava meter opens empty");
            var inlet = FluidLookup.find(world, lavaTower.x, lavaTower.y, lavaTower.z, Direction.NORTH);
            test.expect(inlet != null && inlet.insert("Lava", 1100, false) == 1100, "supply 1,100 mB by pipe with the page open");
            player.click("Hotbar", 0, false);
        });
        test.later(37, () -> {
            checkTop(player.seen(), true);
            test.expect("2,000 / 4,000 mB".equals(player.text("TankAmount"))
                && player.seen().contains("#Tank6") && !player.seen().contains("#Tank7")
                && player.seen().contains("#Burn10"), "one burn leaves exactly half a tank on the live meter");
            test.expect(pockets.count(FluidContainers.LAVA) == 0
                && player.slots("CanisterOut").equals(List.of("1 " + FluidContainers.EMPTY)),
                "the fuel slot delivered one canister and returned its shell");
            player.click("CanisterOut", 0, false);
        });
        test.later(43, () -> {
            test.expect(pockets.count(FluidContainers.EMPTY) == 1, "collect the returned empty canister");
            player.click(BlockScreen.CLOSE);
            pockets.clear();
        });
        test.later(46, () -> useProcessing(player, then));
    }

    void processing() {
        var tower = open("a running refinery from a chamber", ProcessingPage.refinery(nobody(), world, towerDeck));
        checkTop(tower, true);
        test.expect(tower.contains("#Feed1") && tower.contains("#Progress1"), "the refinery shows fluid and a live progress bar");
        var cold = open("a running industrial chiller", ProcessingPage.chiller(nobody(), world, industrialChiller));
        checkTop(cold, true);
        test.expect(cold.contains("#Speed") && !cold.contains("#Efficiency"), "a chiller shows its fitted upgrade");
        test.expect(ProcessingPage.refinery(nobody(), world, industrialChiller) == null
            && ProcessingPage.chiller(nobody(), world, towerDeck) == null, "each processor only accepts its own menu");
    }

    private void useProcessing(PretendPlayer player, Runnable then) {
        player.open(ProcessingPage.refinery(player.ref(), world, towerDeck));
        test.later(6, () -> {
            checkTop(player.seen(), false);
            test.expect(player.text("BaseAmount").startsWith("500 / ") && player.text("MiddleAmount").startsWith("250 / ")
                && player.text("UpperAmount").startsWith("0 / "), "tower menu reflects both refitting and the diesel withdrawn from the top");
            player.click("Recipe");
        });
        test.later(13, () -> {
            test.expect("Crude Oil".equals(player.text("RecipeText")) && "1,000 mB".equals(player.text("Dose"))
                && player.text("Batch").contains("250 mB Diesel"), "the tower previews a three-output oil batch");
            player.click(BlockScreen.CLOSE);
        });
        test.later(16, () -> player.open(ProcessingPage.chiller(player.ref(), world, industrialChiller)));
        test.later(22, () -> {
            checkTop(player.seen(), false);
            test.expect(player.seen().contains("#Speed") && "Speed".equals(player.text("Upgrade"))
                && player.slots("Output").equals(List.of("2 Circuitry_Plastic")), "the chiller shows its fitted drive and plastic");
            player.click("Recipe");
        });
        test.later(29, () -> {
            test.expect("Water".equals(player.text("RecipeText")) && "1,000 mB".equals(player.text("Dose")),
                "changing a chiller recipe updates its required liquid");
            player.click(BlockScreen.CLOSE);
        });
        test.later(32, () -> player.open(LargeGeneratorPage.open(player.ref(), world, fedGenerator)));
        test.later(38, () -> {
            test.expect("Crude Oil".equals(player.text("Liquid")) && player.text("TankAmount").endsWith(" / 4,000 mB")
                && player.text("Dose").contains("100 mB") && player.seen().contains("#Tank1"),
                "the large generator shows the piped fuel, quantity and burn size");
            player.click(BlockScreen.CLOSE);
        });
        test.later(41, then);
    }

    private void useSolar(PretendPlayer player, Runnable then) {
        player.keepUp(true);
        var openPanel = SolarPanels.at(world, solarOpen.x, solarOpen.y, solarOpen.z);
        Set<String> roof = open("an exposed solar array", SolarPage.open(nobody(), world, solarOpen));
        checkTop(roof, openPanel.generating());
        Set<String> parked = open("a covered solar array", SolarPage.open(nobody(), world, solarShade));
        checkTop(parked, false);
        test.expect(parked.contains("#Cell1") && !parked.contains("#Cell2"),
            "a partially charged parked array lights one segment");
        player.open(SolarPage.open(player.ref(), world, solarShade));
        test.later(5, () -> {
            test.expect("4,096".equals(player.text("Stored")) && "/ 250,000 E".equals(player.text("Capacity"))
                && "0 / 42.7 E/t".equals(player.text("Made")), "the solar screen shows reserve, capacity and actual generation");
            // Demand through one of the open sockets while the screen stays open.
            test.place(solarShade.x + 1, solarShade.y, solarShade.z, "Circuitry_Battery", Direction.UP);
        });
        test.later(21, () -> {
            var panel = SolarPanels.at(world, solarShade.x, solarShade.y, solarShade.z);
            var receiver = Batteries.at(world, solarShade.x + 1, solarShade.y, solarShade.z);
            test.expect(panel != null && panel.getAmount() == 0 && receiver != null && receiver.getAmount() == 4_096,
                "the parked panel delivers exactly its reserve through the open outlet");
            // Page changes can be held for acknowledgement until the next 30-tick refresh.
            java.util.function.BooleanSupplier empty = () -> player.hasPage()
                && "0".equals(player.text("Stored")) && !player.seen().contains("#Cell1");
            test.when(empty, 32, () -> {
                test.expect(empty.getAsBoolean(), "the solar screen refreshes when its reserve drains under cover"
                    + " (display " + player.text("Stored") + ", lit " + player.seen().contains("#Cell1") + ")");
                test.place(solarShade.x + 1, solarShade.y, solarShade.z, "air", Direction.UP);
                player.click(BlockScreen.CLOSE);
                test.later(3, then);
            });
        });
    }

    void useLargeBattery(PretendPlayer player, Runnable then) {
        var pos = largeBattery;
        var bank = Batteries.at(world, pos.x, pos.y, pos.z);
        player.open(LargeBatteryPage.open(player.ref(), world, pos));
        test.later(5, () -> {
            checkTop(player.seen(), false);
            test.expect("36,000,000".equals(display(player.seen(), 9)), "the large battery digits show the full reserve");
            for (int bit = 1; bit <= 8; bit++) {
                test.expect(player.seen().contains("#Addon" + bit), "installed capacitor lights position " + bit);
            }
            test.expect("/ 36,000,000 E".equals(player.text("Capacity")) && "8 / 8".equals(player.text("Count"))
                && "100%".equals(player.text("Percent")) && player.seen().contains("#Cell22"),
                "the full bank shows eight capacitors and the exact capacity");
            test.place(pos.x + 1, pos.y + 1, pos.z - 1, "air", Direction.UP);
            player.click("LimitDown");
            player.click("WindowUp");
        });
        test.later(10, () -> {
            test.expect(bank.outputLimit() == 25_000 && "25,000 E".equals(player.text("Limit")),
                "the minus button lowers the actual output limit");
            test.expect("1 min".equals(player.text("Window")) && "-20 s".equals(player.text("Time3")),
                "changing the chart's time scale updates its axis");
            player.click("WindowDown");
            player.click("LimitUp");
        });
        test.later(15, () -> {
            test.expect("105%".equals(player.text("Percent")) && "/ 34,000,000 E".equals(player.text("Capacity"))
                && bank.getAmount() == 36_000_000, "the bank reports the reduced capacity and the full surplus");
            bank.setEnergy(24_000_000);
            bank.extract(12_000, false);
            player.click("TopSide");
        });
        test.later(23, () -> {
            checkTop(player.seen(), true);
            test.expect(bank.outputLimit() == 39_000 && BlockSides.energy(world, pos.x, pos.y, pos.z, Direction.UP) == SideMode.EXPORT,
                "restoring the maximum leaves the side buttons independent");
            test.expect("/ 34,000,000 E".equals(player.text("Capacity")) && "7 / 8".equals(player.text("Count"))
                && !player.seen().contains("#Addon8") && !player.seen().contains("#Cell22"),
                "the animated bank page follows a discharge and a removed capacitor while open");
            test.expect("400 E per tick".equals(player.text("Out")) && "0 E per tick".equals(player.text("In")),
                "the live meters distinguish output from input");
            // The graph samples on the battery's clock. A click refreshes the page between screen updates.
            test.when(() -> bank.netSample(0) == -400, 32, () -> {
                player.click("LimitDown");
                test.later(4, () -> {
                    test.expect("-400 E/t".equals(player.text("Net")) && player.seen().contains("#Bar1 #Loss1")
                        && !player.seen().contains("#Bar1 #Gain1"), "the newest graph column shows a loss");
                    bank.insert(18_000, false);
                });
                test.later(9, () -> test.expect("600 E per tick".equals(player.text("In")),
                    "the input meter refreshes after charging"));
                test.when(() -> bank.netSample(0) == 600, 35, () -> {
                    player.click("LimitUp");
                    test.later(4, () -> {
                        test.expect("+600 E/t".equals(player.text("Net")) && player.seen().contains("#Bar1 #Gain1")
                            && !player.seen().contains("#Bar1 #Loss1") && player.seen().contains("#Bar2 #Loss1"),
                            "charging moves the previous loss one column back");
                        player.click("OpenHistory");
                    });
                    test.later(8, () -> history(player, () -> BatterySocketTests.use(test, world, pos, player, then)));
                });
            });
        });
    }

    private void history(PretendPlayer player, Runnable then) {
        // Other tests also charged this bank. The last two points need not be the maximum in this window.
        var history = Batteries.at(world, largeBattery.x, largeBattery.y, largeBattery.z).history();
        long peak = 0;
        for (int i = 0; i < 30; i++) {
            var sample = history.sample(i, 1);
            peak = Math.max(peak, Math.max(sample.incoming(), sample.outgoing()));
        }
        long levels = Math.max(1, Math.round(8.0 * 600 / peak));
        test.expect("Battery history".equals(player.text("Heading")) && "600 E/t".equals(player.text("Received"))
            && "0 E/t".equals(player.text("Sent")) && player.seen().contains("#Point0 #Input #Lit" + levels)
            && !player.seen().contains("#Point0 #Input #Lit" + (levels + 1))
            && player.seen().contains("#Point1 #Output #Lit1") && player.seen().contains("#Point0 #Reserve #Lit1")
            && player.text("MaxIn").equals(player.text("MaxOut")) && !player.text("MaxIn").equals(player.text("MaxStored")),
            "history shows reserve and traffic on separate scales, got " + player.text("Heading") + " "
                + player.text("Received") + " / " + player.text("Sent") + " max " + player.text("MaxIn"));
        player.click("Freeze");
        player.click("Scale");
        player.hover("Point1", true);
        test.later(4, () -> {
            test.expect("Paused".equals(player.text("Mode")) && "Logarithmic".equals(player.text("ScaleLabel"))
                && "400 E/t".equals(player.text("Sent")) && player.seen().contains("#Point1 #Focus"),
                "the paused graph can inspect a previous second in log scale");
            player.click("Point1");
            player.hover("Point1", false);
        });
        test.later(35, () -> {
            test.expect("400 E/t".equals(player.text("Sent")) && player.seen().contains("#Point1 #Focus"),
                "a pinned reading stays in place as new seconds arrive");
            player.click("Span3");
        });
        test.later(39, () -> {
            test.expect("−30 min".equals(player.text("Oldest")) && player.seen().contains("#Span3 #Active")
                && "Paused".equals(player.text("Mode")), "the half-hour window works while paused");
            player.click("Span0");
            player.click("Freeze");
        });
        test.later(43, () -> {
            test.expect("Live".equals(player.text("Mode")) && "0 E/t".equals(player.text("Received"))
                && "0 E/t".equals(player.text("Sent")), "resume catches up with the recording machine");
            player.click("Back");
        });
        test.later(47, () -> {
            test.expect(player.hasPage() && player.seen().contains("#Overview"), "back returns to the bank controls");
            player.click(BlockScreen.CLOSE);
        });
        test.later(51, then);
    }

    private void useUpgrades(PretendPlayer player, Runnable then) {
        var pos = upgraded;
        var machine = PoweredMachines.at(world, pos.x, pos.y, pos.z);
        machine.setEnergy(3_400_000);
        player.open(WorkshopPage.assembler(player.ref(), world, pos));
        test.later(6, () -> {
            test.expect(player.seen().contains("#Upgrades") && "1".equals(player.text("SpeedModules"))
                && "1".equals(player.text("EfficiencyModules")) && "2".equals(player.text("Capacitors")),
                "the assembler shows each fitted upgrade on the live page");
            test.expect("1.5×".equals(player.text("SpeedFactor")) && "128 E/t".equals(player.text("WorkCost"))
                && "4,050,000 E".equals(player.text("ModuleCapacity")), "the page shows boosted rate, cost and capacity");
            test.expect(player.seen().contains("#Stored") && !player.seen().contains("#Digits")
                && "3,400,000".equals(player.text("Stored")), "an expanded reserve fits the full text meter");
            test.place(pos.x - 1, pos.y, pos.z - 1, "air", Direction.UP);
            test.place(pos.x, pos.y + 1, pos.z - 1, "air", Direction.UP);
        });
        test.later(15, () -> {
            test.expect("0".equals(player.text("SpeedModules")) && "1×".equals(player.text("SpeedFactor"))
                && "70.7 E/t".equals(player.text("WorkCost")) && "2,050,000 E".equals(player.text("ModuleCapacity")),
                "removing modules updates the open screen and keeps efficiency");
            test.expect("3,400,000".equals(player.text("Stored")) && "/ 2,050,000 E".equals(player.text("Capacity")),
                "the screen shows the actual surplus separately from the smaller capacity");
            machine.setEnergy(50_000);
            test.place(pos.x - 2, pos.y + 1, pos.z, "air", Direction.UP);
            test.place(pos.x - 1, pos.y, pos.z + 1, "air", Direction.UP);
        });
        test.later(24, () -> {
            test.expect(!player.seen().contains("#Upgrades") && !player.seen().contains("#Stored")
                && player.seen().contains("#Digits") && "50,000".equals(display(player.seen(), 6)),
                "the last module restores the compact energy display");
            player.click(BlockScreen.CLOSE);
        });
        test.later(27, then);
    }

    void fullBattery(BatteryPage page) {
        Set<String> shown = open("a high capacity battery", page);
        String charge = display(shown, 7);
        test.expect("1,000,000".equals(charge) && shown.contains("#Cell8"),
            "a full high capacity battery shows seven digits, two commas and the top row (" + charge + ")");
    }

    void checkFeed(String name, BlockScreen screen, boolean running) {
        checkTop(open(name, screen), running);
    }

    void controls(Vector3i sequencer, Vector3i controller) {
        sequencerPos = sequencer;
        controllerPos = controller;
        SequencerPage page = SequencerPage.open(nobody(), BlockModule.getBlockEntity(world, sequencer.x, sequencer.y, sequencer.z));
        Set<String> first = open("a sequenced gearshift", page);
        test.expect(first.containsAll(Set.of("#Mode1", "#Step1", "#Rate0", "#Plus0", "#Pulse"))
            && !first.contains("#Mode2") && !first.contains("#Rate1") && !first.contains("#Less1")
            && !first.contains("#Display1") && !first.contains("#Step2") && !first.contains("#Stop"),
            "the first End has no amount or speed and hides the rest of the program");
        // The screen only sends changes from hidden. A visible default leaks unused controls on first open.
        String layout = page == null ? null : read(page, LAYOUTS + "Pages/Infinite/Kinetic_Sequenced_Gearshift.ui");
        Pattern hidden = Pattern.compile("(?:Group|Button) (#\\w+)\\s*\\{[^{}]*Visible: false;");
        Set<String> defaults = layout == null ? Set.of() : all(hidden, layout);
        for (String prefix : List.of("Step", "Mode", "Display", "Less", "Minus", "Plus", "More", "Rate")) {
            test.expect(java.util.stream.IntStream.range(0, 5).allMatch(i -> defaults.contains("#" + prefix + i)),
                "all five " + prefix + " controls start hidden in the client layout");
        }
        test.expect(defaults.containsAll(Set.of("#Pulse", "#Stop")), "Run and Stop also start hidden");
        Set<String> second = open("a rotation speed controller", ControllerPage.open(nobody(),
            BlockModule.getBlockEntity(world, controller.x, controller.y, controller.z)));
        test.expect(second.contains("#ShaftForward1") && second.contains("#CogForward1"),
            "both cogs on the controller screen turn at the initial drive speed");
    }

    private void useControls(PretendPlayer player, Runnable then) {
        Steps steps = new Steps();
        Vector3i a = sequencerPos;
        Vector3i b = controllerPos;
        player.open(SequencerPage.open(player.ref(), BlockModule.getBlockEntity(world, a.x, a.y, a.z)));
        steps.then(() -> {
            test.expect("90 deg".equals(player.text("Value0")), "the first instruction is a quarter turn");
            player.click("More0");
            player.click("Rate0");
            player.click("Mode1");
        });
        steps.then(() -> {
            test.expect("135 deg".equals(player.text("Value0")) && "+2x".equals(player.text("Rate0Text"))
                && player.seen().contains("#Mode2"), "the program responds to amount, speed and action buttons");
            player.click("Pulse");
        });
        steps.then(() -> {
            test.expect(player.seen().contains("#Active0") && player.seen().contains("#Progress0"), "the running step lights up and counts up");
            test.expectSpeed(a.x + 1, a.y, a.z, 32, "Run engages the programmed speed");
            player.click("Stop");
        });
        steps.then(() -> {
            test.expectSpeed(a.x + 1, a.y, a.z, 0, "Stop releases the shaft");
            player.click(BlockScreen.CLOSE);
        });
        steps.then(() -> player.open(ControllerPage.open(player.ref(), BlockModule.getBlockEntity(world, b.x, b.y, b.z))));
        steps.then(() -> {
            player.click("Plus8");
            player.click("Reverse");
        });
        steps.then(() -> {
            test.expect("-24".equals(player.text("Target")) && player.seen().contains("#CogReverse1"),
                "the controller shows the new speed and direction");
            test.expectSpeed(b.x, b.y + 1, b.z + 1, -24, "the screen sets the cog speed");
            player.click("Stop");
        });
        steps.then(() -> {
            test.expect(player.seen().contains("#CogStill") && player.seen().contains("#ShaftForward1"),
                "the stopped cog and turning shaft are shown independently");
            player.click("Reset");
        });
        steps.then(() -> {
            test.expectSpeed(b.x, b.y + 1, b.z + 1, 16, "the preset restarts the cog");
            player.click(BlockScreen.CLOSE);
        });
        steps.then(then);
    }

    /** Collect the mill's three products, then click four different ingredients into the arm. */
    private void useWorkshop(PretendPlayer player, Runnable then) {
        Pockets pockets = new Pockets(player);
        pockets.clear();
        var ref = player.ref().getReference();
        test.expect(BlockScreen.open(WorkshopPage.GRINDER, ref, ref.getStore(), world, grinderPos), "the grinder's screen is registered");
        Steps steps = new Steps();
        steps.then(() -> {
            player.click("Output", 0, false);
            player.click("Output2", 0, false);
            player.click("Output3", 0, false);
        });
        steps.then(() -> {
            test.expect(pockets.count("Circuitry_Concentrate_Copper") == 4 && pockets.count("Circuitry_Concentrate_Small_Gold") == 9
                && pockets.count("Soil_Gravel") == 1, "clicks collect all three grinder outputs");
            player.click(BlockScreen.CLOSE);
        });
        steps.then(() -> {
            pockets.clear();
            test.expect(BlockScreen.open(WorkshopPage.ASSEMBLER, ref, ref.getStore(), world, assemblerPos), "the assembler's screen is registered");
            player.click("Output", 0, false);
        });
        String[] ingredients = {"Circuitry_Heating_Coil", BAR, "Circuitry_Machine_Frame", "Ingredient_Crystal_Cyan"};
        PoweredMachine machine = PoweredMachines.at(world, assemblerPos.x, assemblerPos.y, assemblerPos.z);
        steps.then(() -> {
            test.expect(pockets.count("Circuitry_Battery") == 1, "a player collects the assembled battery");
            machine.setEnergy(10 * 128 * 20 / world.getTps());
            for (short i = 0; i < ingredients.length; i++) {
                pockets.hotbar.setItemStackForSlot(i, new ItemStack(ingredients[i], 1));
                player.click("Hotbar", i, false);
            }
        });
        steps.then(() -> {
            for (int i = 0; i < ingredients.length; i++) {
                String grid = i == 0 ? "Input" : "Input" + (i + 1);
                test.expect(player.slots(grid).equals(List.of("1 " + ingredients[i])), grid + " takes " + ingredients[i]);
            }
        });
        steps.wait(25);
        steps.then(() -> {
            test.expect(machine.status() == PoweredMachine.Status.NO_ENERGY && machine.getAmount() == 0
                && Math.abs(machine.progressShare() - 10f / 72) < .001f, "the arm pauses at the exact step it ran out of power");
            checkTop(player.seen(), false);
            test.expect(player.seen().contains("#Pass3"), "parking the arm preserves its batch display");
            machine.setEnergy(48 * 128 - 10 * 128 * 20 / world.getTps());
        });
        steps.then(() -> checkTop(player.seen(), true));
        steps.wait(61);
        steps.then(() -> {
            test.expect(machine.getAmount() == 0 && player.slots("Output").equals(List.of("1 Circuitry_Battery")),
                "the remaining energy is enough to finish after a power cut");
            checkTop(player.seen(), false);
            player.click(BlockScreen.CLOSE);
        });
        steps.then(then);
    }

    private void useRefinery(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        Pockets pockets = new Pockets(player);
        pockets.clear();
        test.expect(BlockScreen.open(WorkshopPage.CENTRIFUGE, ref, ref.getStore(), world, centrifugePos), "the centrifuge screen is registered");
        PoweredMachine rotor = PoweredMachines.at(world, centrifugePos.x, centrifugePos.y, centrifugePos.z);
        Steps steps = new Steps();
        steps.then(() -> player.click("WashMode"));
        steps.then(() -> {
            test.expect(rotor.washOnly(), "the centrifuge can wait for water before the attachment is fitted");
            player.click("WashMode");
        });
        steps.then(() -> test.expect(!rotor.washOnly(), "the second click restores automatic separation"));
        steps.then(() -> {
            pockets.hotbar.setItemStackForSlot((short) 0, new ItemStack(FluidContainers.WATER));
            player.click("Hotbar", 0, false);
        });
        steps.then(() -> test.expect(FluidContainers.empty(pockets.hotbar.getItemStack((short) 0))
            && rotor.feed(world, centrifugePos.x, centrifugePos.y, centrifugePos.z).inlet().amount() == 1000,
            "a water canister fills the centrifuge through the open screen"));
        steps.then(() -> player.click("Output2", 0, false));
        steps.then(() -> {
            test.expect(pockets.count("Circuitry_Dust_Small_Gold") == 6, "the second tray gives up the gold dust");
            player.click(BlockScreen.CLOSE);
        });
        steps.then(() -> {
            pockets.clear();
            test.expect(BlockScreen.open(WorkshopPage.FOUNDRY, ref, ref.getStore(), world, foundryPos), "the foundry screen is registered");
            player.click("Output", 0, false);
        });
        steps.then(() -> {
            test.expect(pockets.count("Ingredient_Bar_Copper") == 3, "collect the three cast bars");
            pockets.clear();
            pockets.hotbar.setItemStackForSlot((short) 0, new ItemStack("Ingredient_Bar_Iron", 1));
            pockets.hotbar.setItemStackForSlot((short) 1, new ItemStack("Circuitry_Carbon_Dust", 1));
            player.click("Hotbar", 0, false);
            player.click("Hotbar", 1, false);
        });
        steps.then(() -> test.expect(player.slots("Input2").equals(List.of("1 Circuitry_Carbon_Dust")), "the second alloy ingredient is visible"));
        steps.wait(8);
        steps.then(() -> {
            String pour = checkTop(player.seen(), true);
            test.expect(player.seen().contains(pour.replace("#Top", "#Pass")), "the ladle follows the short alloy recipe");
        });
        steps.wait(17);
        steps.then(() -> {
            test.expect(player.slots("Output").equals(List.of("1 Circuitry_Ingot_Steel")), "the new alloy appears in the output tray");
            checkTop(player.seen(), false);
            player.click(BlockScreen.CLOSE);
        });
        steps.then(then);
    }

    /** Has them put fuel in a generator, by clicking on it, and take it out again. */
    private void useGenerator(PretendPlayer player, Runnable then) {
        Generator generator = Generators.at(world, x, y, z + GENERATOR);
        generator.setEnergy(generator.getCapacity()); // So that it burns nothing.
        Pockets pockets = new Pockets(player);
        pockets.clear();
        pockets.storage.setItemStackForSlot((short) 4, new ItemStack(CHARCOAL, 10));
        pockets.storage.setItemStackForSlot((short) 5, new ItemStack(BRICK, 3));
        pockets.hotbar.setItemStackForSlot((short) 2, new ItemStack(STICK, 20));
        player.open(GeneratorPage.open(player.ref(), BlockModule.getBlockEntity(world, x, y, z + GENERATOR)));
        player.keepUp(true);

        Steps steps = new Steps();
        steps.then(() -> {
            List<String> storage = player.slots("Storage");
            List<String> hotbar = player.slots("Hotbar");
            test.expect(storage.size() == 36 && storage.get(4).equals("10 " + CHARCOAL) && storage.get(5).equals("3 " + BRICK)
                    && hotbar.size() == 9 && hotbar.get(2).equals("20 " + STICK) && player.slots("Fuel").equals(List.of("")),
                "a generator's screen shows what its player carries, and an empty slot for fuel " + storage + " " + hotbar + " " + player.slots("Fuel"));
            player.click("Storage", 4, false);
        });
        steps.then(() -> {
            expectFuel(player, generator, "10 " + CHARCOAL, "a click on charcoal they carry puts it all in");
            test.expect(player.slots("Storage").get(4).isEmpty() && pockets.count(CHARCOAL) == 0, "and it's gone from their pockets");
            player.click("Storage", 5, false);
        });
        steps.then(() -> {
            expectFuel(player, generator, "10 " + CHARCOAL, "a click on bricks, which don't burn, puts none in");
            test.expect(pockets.count(BRICK) == 3, "and they keep them");
            player.click("Hotbar", 2, true);
        });
        steps.then(() -> {
            expectFuel(player, generator, "10 " + CHARCOAL, "a right click on other fuel puts none in, as there's no room");
            player.click("Hotbar", 2, false);
        });
        steps.then(() -> {
            expectFuel(player, generator, "20 " + STICK, "but a click on it swaps the two");
            test.expect("10 Ingredient_Charcoal".equals(player.slots("Hotbar").get(2)) && pockets.count(CHARCOAL) == 10 && pockets.count(STICK) == 0,
                "and what was in there is where that was " + player.slots("Hotbar"));
            player.click("Fuel", 0, false);
        });
        steps.then(() -> {
            expectFuel(player, generator, "", "a click on the fuel takes it all out");
            test.expect(pockets.count(STICK) == 20, "into their pockets (" + pockets.count(STICK) + ")");
            player.click("Hotbar", 2, true);
        });
        steps.then(() -> {
            expectFuel(player, generator, "1 " + CHARCOAL, "a right click puts one in");
            test.expect(pockets.count(CHARCOAL) == 9, "and only one");
            player.click("Hotbar", 2, true);
            player.click("Hotbar", 2, false);
        });
        steps.then(() -> {
            expectFuel(player, generator, "10 " + CHARCOAL, "two clicks on one tick do what two would");
            test.expect(pockets.count(CHARCOAL) == 0, "with none left over");
            player.click("Fuel", 0, true);
        });
        steps.then(() -> {
            expectFuel(player, generator, "9 " + CHARCOAL, "a right click on the fuel takes one out");
            test.expect(pockets.count(CHARCOAL) == 1, "into their pockets");
            pockets.fill(new ItemStack(BRICK, 1));
            player.click("Fuel", 0, false);
        });
        steps.then(() -> {
            expectFuel(player, generator, "9 " + CHARCOAL, "with their pockets full, it stays in");
            test.expect(pockets.count(BRICK) == 45 && player.slots("Storage").stream().allMatch(s -> s.equals("1 " + BRICK)), "and nothing's changed in those " + player.slots("Storage"));
            pockets.storage.setItemStackForSlot((short) 7, new ItemStack(CHARCOAL, new ItemStack(CHARCOAL).getItem().getMaxStack() - 4));
            player.click("Fuel", 0, false);
        });
        steps.then(() -> {
            expectFuel(player, generator, "5 " + CHARCOAL, "with room for four, they get four");
            // Clicks that make no sense.
            player.click("Storage", 99, false);
            player.click("Storage", -1, false);
            player.click("Hotbar", 36, true);
            player.click("Nonsense", 0, false);
            player.click("Nonsense");
            player.click("TopSide");
        });
        steps.then(() -> {
            expectFuel(player, generator, "5 " + CHARCOAL, "clicks that make no sense do nothing");
            SideMode mode = BlockSides.energy(world, x, y, z + GENERATOR, Direction.UP);
            test.expect(player.hasPage() && mode == SideMode.OFF && player.seen().contains("#TopSide #Off"), "and its sides' buttons still work (" + mode + ")");
            test.expect("Full: it burns nothing until energy goes out".equals(player.text("Status")), "it says why it's not burning (" + player.text("Status") + ")");
            checkTop(player.seen(), false);
            generator.setEnergy(0);
        });
        steps.then(() -> {
            test.expect("Burning: 6 s left".equals(player.text("Status")) && player.seen().contains("#Flame8") && player.slots("Fuel").equals(List.of("4 " + CHARCOAL)),
                "then that it is, with a full flame, and shows what's left (" + player.text("Status") + ", " + player.slots("Fuel") + ")");
        });
        List<String> drum = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            steps.then(() -> drum.add(checkTop(player.seen(), true)));
        }
        steps.wait(42);
        steps.then(() -> {
            test.expect(Set.copyOf(drum).size() > 8, "the generator drum turns in the open screen " + drum);
            test.expect(player.seen().contains("#Flame4") && !player.seen().contains("#Flame5"), "half way through, the flame's half as high");
            player.click(BlockScreen.CLOSE);
        });
        steps.then(() -> {
            test.expect(!player.hasPage(), "and the screen closes with its button");
            useFurnace(player, pockets, then);
        });
    }

    /** Has them put ore in a furnace, and take out the bars. */
    private void useFurnace(PretendPlayer player, Pockets pockets, Runnable then) {
        PoweredMachine furnace = PoweredMachines.at(world, x, y, z + FURNACE);
        pockets.clear();
        pockets.storage.setItemStackForSlot((short) 35, new ItemStack(ORE, 5));
        pockets.hotbar.setItemStackForSlot((short) 8, new ItemStack(BAR, 2));
        furnace.setEnergy(0);
        player.open(FurnacePage.open(player.ref(), world, new Vector3i(x, y, z + FURNACE)));

        Steps steps = new Steps();
        steps.then(() -> {
            test.expect("Put something in to smelt".equals(player.text("Status")), "a furnace's screen says what to do (" + player.text("Status") + ")");
            player.click("Storage", 35, false);
            player.click("Hotbar", 8, false);
        });
        steps.then(() -> {
            test.expect(player.slots("Input").equals(List.of("5 " + ORE)) && furnace.input().getItemStack((short) 0).getQuantity() == 5 && pockets.count(ORE) == 0,
                "a click on ore they carry puts it in " + player.slots("Input"));
            test.expect(player.slots("Output").equals(List.of("")) && pockets.count(BAR) == 2, "but bars don't go in either slot " + player.slots("Output"));
            test.expect("It needs more energy".equals(player.text("Status")), "it says that it needs energy (" + player.text("Status") + ")");
            furnace.setEnergy(10_000);
        });
        steps.then(() -> {
            test.expect("Smelting: 5 s left".equals(player.text("Status")), "then how long it'll be (" + player.text("Status") + ")");
            checkTop(player.seen(), true);
        });
        steps.wait(75);
        steps.then(() -> test.expect(player.seen().contains("#Coil4") && !player.seen().contains("#Coil6"), "half way through, half its coil glows"));
        steps.wait(80);
        steps.then(() -> {
            var ref = player.ref().getReference();
            var stats = ref.getStore().getComponent(ref, EntityStatMap.getComponentType());
            var hp = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
            test.expect(player.hasPage() && hp != null && hp.get() > 0,
                "the visitor is still at the furnace after smelting, health " + (hp == null ? "unknown" : hp.get()));
            test.expect(player.slots("Output").equals(List.of("1 " + BAR)) && player.slots("Input").equals(List.of("4 " + ORE)),
                "the bar's there when it's done " + player.slots("Input") + " " + player.slots("Output"));
            player.click("Output", 0, false);
        });
        steps.then(() -> {
            test.expect(player.slots("Output").equals(List.of("")) && pockets.count(BAR) == 3, "and a click on it takes it out (" + pockets.count(BAR) + ")");
            player.click("Input", 0, false);
        });
        steps.then(() -> {
            test.expect(player.slots("Input").equals(List.of("")) && pockets.count(ORE) == 4, "one on the ore does too (" + pockets.count(ORE) + ")");
            Blocks.place(world, x, y, z + FURNACE, "air", Direction.UP);
        });
        steps.wait(30);
        steps.then(() -> {
            test.expect(!player.hasPage(), "and the screen closes if the furnace goes");
            visiting = false;
            pockets.clear();
            Blocks.place(world, x, y + 1, z + FURNACE, "air", Direction.UP);
            // The menu tour visits distant workshops. Outlines and depot models require a nearby player.
            player.stand(x + .5, y + 1, z + 1.5);
            assemblies.use(player, x + BUILT_X, y, z + BUILT_Z,
                () -> CoreTests.use(test, world, player, x + BUILT_X, y, z + BUILT_Z,
                    () -> presses.use(player, x + BUILT_X, y, z + BUILT_Z,
                        () -> belts.use(player, () -> fans.use(player, () -> drills.use(player, () -> crushers.use(player, then)))))));
        });
    }

    private void expectFuel(PretendPlayer player, Generator generator, String expected, String what) {
        ItemStack stack = generator.fuel().getItemStack((short) 0);
        String fuel = ItemStack.isEmpty(stack) ? "" : stack.getQuantity() + " " + stack.getItemId();
        test.expect(fuel.equals(expected) && player.slots("Fuel").equals(List.of(expected)), what + " (" + fuel + ", seen as " + player.slots("Fuel") + ")");
    }

    /** Steps to do one after another, with time between for what each does to be seen. */
    private final class Steps {
        private int at;

        void then(Runnable step) {
            at += 3;
            test.later(at, step);
        }

        void wait(int ticks) {
            at += ticks;
        }
    }

    /** What a player carries. */
    private static final class Pockets {
        private final ItemContainer storage;
        private final ItemContainer hotbar;

        private Pockets(PretendPlayer player) {
            Ref<EntityStore> entity = player.ref().getReference();
            storage = entity.getStore().getComponent(entity, InventoryComponent.Storage.getComponentType()).getInventory();
            hotbar = entity.getStore().getComponent(entity, InventoryComponent.Hotbar.getComponentType()).getInventory();
        }

        private void clear() {
            storage.clear();
            hotbar.clear();
        }

        /** Puts this in every slot. */
        private void fill(ItemStack stack) {
            for (ItemContainer container : List.of(storage, hotbar)) {
                for (short slot = 0; slot < container.getCapacity(); slot++) {
                    container.setItemStackForSlot(slot, stack);
                }
            }
        }

        private int count(String item) {
            int count = 0;
            for (ItemContainer container : List.of(storage, hotbar)) {
                for (ItemStack stack : Containers.stacks(container)) {
                    count += stack.getItemId().equals(item) ? stack.getQuantity() : 0;
                }
            }
            return count;
        }
    }

    /** Expects a side's button to have set what the battery's top does, and to show it. */
    private void expectTop(PretendPlayer player, SideMode expected, String what) {
        SideMode mode = BlockSides.energy(world, x, y, z + 2, Direction.UP);
        Set<String> shown = player.seen().stream().filter(s -> s.startsWith("#TopSide ")).collect(Collectors.toSet());
        String icon = expected.name().charAt(0) + expected.name().substring(1).toLowerCase(Locale.ROOT);
        test.expect(mode == expected && shown.equals(Set.of("#TopSide #" + icon)), what + " (" + mode + ", " + shown + ")");
    }

    private static Set<String> all(Pattern pattern, String text) {
        return pattern.matcher(text).results()
            .map(m -> m.groupCount() == 0 ? m.group() : m.group(1))
            .collect(Collectors.toCollection(TreeSet::new));
    }

    /** A file in the mod a screen is from, or null if it hasn't got it. */
    @Nullable
    private static String read(BlockScreen screen, String path) {
        try (InputStream in = screen.getClass().getResourceAsStream(path)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
