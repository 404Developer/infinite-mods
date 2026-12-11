package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.player.ChunkTracker;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.ui.BatteryPage;
import com.hytaleinfinite.kinetic.ui.MotorSpeedPage;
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
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

/**
 * The screens blocks open. A player's game throws them out of the world for a screen that asks for
 * something its layout hasn't got, and a server can't tell: so each screen is opened for a player
 * who isn't there, and everything it asks for is looked up.
 */
final class ScreenTests {
    private static final String LAYOUTS = "/Common/UI/Custom/";
    private static final Pattern ELEMENT = Pattern.compile("#[A-Z]\\w*");
    private static final Pattern PICTURE = Pattern.compile("\"([\\w/]+)\\.png\"");
    private static final Pattern WORDS = Pattern.compile("%([\\w.]+)");
    /** The parts of a battery's display that are lit for each digit. */
    private static final List<String> LIT = List.of("ABCDEF", "BC", "ABDEG", "ABCDG", "BCFG", "ACDFG", "ACDEFG", "ABC", "ABCDEFG", "ABCDFG");

    private final SelfTest test;
    private final World world;
    private final int x;
    private final int y;
    private final int z;

    ScreenTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        // The world is kept between runs: take away what the last one left.
        test.step(0, () -> {
            Blocks.place(world, x, y, z, "air", Direction.UP);
            Blocks.place(world, x, y, z + 2, "air", Direction.UP);
        });
        test.step(from, () -> {
            test.place(x, y, z, "Kinetic_Creative_Motor", Direction.UP);
            test.place(x, y, z + 2, "Circuitry_Battery", Direction.UP);
        });
        test.step(from + 5, this::check);
        return from + 6;
    }

    private void check() {
        PlayerRef nobody = new PlayerRef(EntityStore.REGISTRY.newHolder(), UUID.randomUUID(), "Nobody", I18nModule.DEFAULT_LANGUAGE, null, new ChunkTracker());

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
    }

    /** Opens a screen for nobody, and looks up everything it needs. Returns what it shows of what its layout hides. */
    private Set<String> open(String block, @Nullable BlockScreen screen) {
        if (!test.expect(screen != null, block + " opens a screen")) {
            return Set.of();
        }
        UICommandBuilder ui = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        screen.build(null, ui, events, null);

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

        Set<String> elements = all(ELEMENT, layout);
        Set<String> missing = new TreeSet<>();
        asked.forEach(selector -> all(ELEMENT, selector).stream().filter(element -> !elements.contains(element)).forEach(missing::add));
        test.expect(!asked.isEmpty() && missing.isEmpty(), "everything " + block + "'s screen sets or listens to is in its layout (" + asked.size() + ") " + missing);

        Set<String> pictures = all(PICTURE, layout);
        Path folder = Path.of(path).getParent();
        missing.clear();
        pictures.stream().map(p -> LAYOUTS + (folder + "/" + p).replace('\\', '/') + "@2x.png").filter(p -> read(screen, p) == null).forEach(missing::add);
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

    /** What a battery's display says, by which parts of it can be seen. */
    private static String display(Set<String> seen) {
        StringBuilder display = new StringBuilder();
        for (int place = 1; place <= 6; place++) {
            String lit = "";
            for (char part = 'A'; part <= 'G'; part++) {
                lit += seen.contains("#Digit" + place + " #" + part) ? part : "";
            }
            if (!lit.isEmpty()) {
                int digit = LIT.indexOf(lit);
                display.append(digit < 0 ? "?" : digit);
            }
            if (place == 3 && seen.contains("#Comma")) {
                display.append(',');
            }
        }
        return display.toString();
    }

    // --- in use -------------------------------------------------------------------------------

    /** Has a player use a battery's screen; then goes on. */
    void use(Runnable then) {
        PretendPlayer player = new PretendPlayer();
        player.join();
        test.when(player::hasJoined, 300, () -> {
            if (test.expect(player.hasJoined(), "a player joins")) {
                player.stand(x + 0.5, y + 1, z + 1.5); // Or the game would put the blocks there to sleep.
                test.later(30, () -> use(player, then));
            } else {
                then.run();
            }
        });
    }

    private void use(PretendPlayer player, Runnable then) {
        Battery battery = Batteries.at(world, x, y, z + 2);
        Runnable open = () -> player.open(BatteryPage.open(player.ref(), BlockModule.getBlockEntity(world, x, y, z + 2)));
        battery.setEnergy(100);
        open.run();
        test.later(3, () -> battery.setEnergy(101));
        test.later(4, () -> {
            test.expect(player.pagesSent() == 1 && "100".equals(display(player)),
                "a player who opens a battery's screen is sent nothing more till their game shows it (" + player.pagesSent() + ", " + display(player) + ")");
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
            test.expect(counted.equals(List.of("100", "101", "102", "103", "104", "105", "106", "107", "108", "109", "110")),
                "then they see it charge, tick by tick " + counted);
            player.keepUp(false);
        });
        test.later(17, () -> battery.setEnergy(99_000));
        test.later(19, () -> test.expect("112".equals(display(player)), "it waits for their game if that's behind (" + display(player) + ")"));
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
        test.later(39, () -> expectTop(player, SideMode.OFF, "and when it's not, just once for each click"));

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
            then.run();
        });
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
