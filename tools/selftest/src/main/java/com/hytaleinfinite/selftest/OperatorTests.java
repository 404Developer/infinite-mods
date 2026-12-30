package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.arguments.types.RelativeDoublePosition;
import com.hypixel.hytale.server.core.command.system.arguments.types.RelativeIntPosition;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractWorldCommand;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.signals.OperatorPage;
import com.hytaleinfinite.signals.SignalOperator;
import com.hytaleinfinite.signals.SignalSettings;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import org.bson.BsonDocument;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** The two blocks for operators, set up by a visitor who is one only for a while. */
final class OperatorTests {
    private static final String COMMAND = "Signals_Command_Relay", PREFAB = "Signals_Prefab_Relay", LEVER = "Signals_Lever",
        STONE = "Rock_Stone", BRICK = "Rock_Stone_Brick", WIRE = "Signals_Wire";
    private static final String PERMISSION = "infinite.signals.operator", BUILD = "selftest/relay_check",
        LOUD = "selftest.relay.loud", PART = "selftest.relay.part", LONGER = "selftest.relay.longer";

    /** Whoever sets the relay up may do all of this themselves. */
    private static final List<String> SERVER_RIGHTS = List.of("setgroup", "world", "world list", "world save", "world tps",
        "world tps reset", "world config", "world config seed", "world settings", "world settings ticking", "world settings ticking set",
        "world settings gamemode", "world settings gamemode set", "world settings keeploaded", "world settings keeploaded set",
        "setticking", "time", "time dilation", "chunk", "chunk savequeue", "voice", "voice status", "instances", "instances spawn",
        "glyph protect", "glyph unprotect", "glyph track", "lattice grids", "lattice logging");

    private final SelfTest test;
    private final World world;
    private final Rig rig, far, builder;
    private final List<String> ran = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private String told = "", inner = "";

    OperatorTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        rig = new Rig(test, world, x + 8, y, z + 8, EAST);
        far = new Rig(test, world, x + 24, y, z + 8, EAST);
        builder = new Rig(test, world, x + 14, y, z + 22, EAST);
    }

    // --- Commands that write down where they ran ---------------------------------------------------

    private final class Blocky extends AbstractWorldCommand {
        private final RequiredArg<RelativeIntPosition> at = withRequiredArg("at", "at", ArgTypes.RELATIVE_BLOCK_POSITION);

        Blocky() { super("selftestblock", "Write down a block"); }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World where, @Nonnull Store<EntityStore> store) {
            var p = at.get(context).getBlockPosition(context, store);
            ran.add(where.getName() + " " + p.x + " " + p.y + " " + p.z);
            context.sendMessage(Message.raw("Wrote it down"));
        }
    }

    private final class Exact extends AbstractWorldCommand {
        private final RequiredArg<RelativeDoublePosition> at = withRequiredArg("at", "at", ArgTypes.RELATIVE_POSITION);

        Exact() {
            super("selftestplace", "Write down a place");
            withOptionalArg("loud", "loud", ArgTypes.BOOLEAN).setPermission(LOUD);
        }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World where, @Nonnull Store<EntityStore> store) {
            Vector3d p = at.get(context).getRelativePosition(context, where, store);
            ran.add(p.x + " " + p.y + " " + p.z);
        }
    }

    private final class Broken extends AbstractWorldCommand {
        Broken() { super("selftestbroken", "Go wrong"); }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World where, @Nonnull Store<EntityStore> store) {
            ran.add("broken");
            throw new IllegalStateException("on purpose");
        }
    }

    private final class Plain extends AbstractWorldCommand {
        Plain(String name) { super(name, "Write down that it ran"); }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World where, @Nonnull Store<EntityStore> store) {
            ran.add(getName());
        }
    }

    /** Has a part and a longer form, each with a right of its own. */
    private final class Tree extends AbstractWorldCommand {
        Tree() {
            super("selftesttree", "Write down that it ran");
            var part = new Plain("part");
            part.requirePermission(PART);
            addSubCommand(part);
            var longer = new AbstractWorldCommand("Write down a word") {
                private final RequiredArg<String> word = withRequiredArg("word", "word", ArgTypes.STRING);

                @Override protected void execute(@Nonnull CommandContext context, @Nonnull World where, @Nonnull Store<EntityStore> store) {
                    ran.add(word.get(context));
                }
            };
            longer.requirePermission(LONGER);
            addUsageVariant(longer);
        }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World where, @Nonnull Store<EntityStore> store) {
            ran.add(getName());
        }
    }

    /** Runs another command for whoever sent it, as a server's own macros do. */
    private final class Macro extends AbstractAsyncCommand {
        Macro() { super("selftestmacro", "Run another command"); }

        @Override @Nonnull protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext context) {
            ran.add(getName());
            return CommandManager.get().handleCommand(context.sender(), inner);
        }
    }

    // --- The visit -----------------------------------------------------------------------------------

    private void allow(boolean on, String... blocked) {
        String more = blocked.length == 0 ? "" : ",\"BlockedCommands\":[\"" + String.join("\",\"", blocked) + "\"]";
        SignalSettings.use(SignalSettings.CODEC.decode(BsonDocument.parse("{\"OperatorBlocks\":" + on + more + "}"), new ExtraInfo()));
    }

    private void may(PretendPlayer visitor, boolean on, String... rights) {
        var id = visitor.ref().getUuid();
        if (on) PermissionsModule.get().addUserPermission(id, Set.of(rights));
        else PermissionsModule.get().removeUserPermission(id, Set.of(rights));
    }

    private static String right(String name) { return named(name).getPermission(); }

    /** A command, or a part of one such as "world save". */
    private static AbstractCommand named(String name) {
        var words = name.split(" ");
        var command = CommandManager.get().resolveCommand(words[0]);
        for (int i = 1; i < words.length && command != null; i++) command = command.getSubCommand(words[i]);
        return command;
    }

    private SignalOperator at(Rig r) { return SignalOperator.at(world, r.x(0, 0), r.oy, r.z(0, 0)); }
    private Vector3i block(Rig r) { return new Vector3i(r.ox, r.oy, r.oz); }

    /** On and off again. The relay runs at the first of the two. */
    private void pulse(Rig r, Runnable then) {
        r.use(-1, 0, 0);
        test.later(4, () -> r.use(-1, 0, 0));
        test.later(12, then);
    }

    private void set(PretendPlayer visitor, Rig r, Consumer<PretendPlayer> fill, String button, Runnable then) {
        visitor.stand(r.ox + .5, r.oy, r.oz + 2.5);
        var page = OperatorPage.open(visitor.ref(), world, block(r));
        if (!test.expect(page != null, "an operator opens the relay")) {
            then.run();
            return;
        }
        visitor.open(page);
        test.later(4, () -> fill.accept(visitor));
        test.later(8, () -> visitor.click(button));
        test.later(14, () -> {
            told = visitor.text("Notice");
            visitor.dismiss();
            // The game takes a moment to close it, and would close the next one instead.
            test.later(3, then);
        });
    }

    void use(PretendPlayer visitor, Runnable then) {
        var id = visitor.ref().getUuid();
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var commands = CommandManager.get();
        for (var command : List.of(new Blocky(), new Exact(), new Broken(), new Plain("selftestother"), new Tree(), new Macro())) {
            // The game would only make one up for a plugin's own command.
            command.requirePermission("selftest.relay." + command.getName());
            commands.register(command);
            names.add(command.getName());
        }
        for (String name : SignalSettings.blockedCommands()) {
            var known = named(name);
            test.expect(known != null && known.getFullyQualifiedName().equals(name), "the game still has the server command " + name);
            if (known != null) guarded(known);
        }
        sorted();
        for (var r : List.of(rig, far, builder)) {
            for (int a = -2; a <= 2; a++) for (int l = -2; l <= 3; l++) r.put(a, -1, l, STONE);
            r.put(0, 0, 0, r == builder ? PREFAB : COMMAND);
            r.put(-1, 0, 0, LEVER);
            r.aim(1, 0, 0, "Signals_Comparator", EAST);
        }
        var before = new Vector3d(store.getComponent(actor, TransformComponent.getComponentType()).getPosition());
        Runnable leave = () -> {
            if (visitor.hasPage()) visitor.dismiss();
            allow(false);
            may(visitor, false, PERMISSION, LOUD, PART, LONGER, right("stop"), op());
            may(visitor, false, SERVER_RIGHTS.stream().map(OperatorTests::right).toArray(String[]::new));
            for (String name : names) {
                may(visitor, false, right(name));
                commands.getCommandRegistration().remove(name);
            }
            try {
                Files.deleteIfExists(PrefabStore.get().getServerPrefabsPath().resolve(BUILD + ".prefab.json"));
            } catch (IOException ignored) {
                // It's in the test's own world folder.
            }
            visitor.stand(before.x, before.y, before.z);
            then.run();
        };
        test.later(8, () -> {
            test.expect(!SignalSettings.CODEC.encode(SignalSettings.CODEC.decode(new BsonDocument(), new ExtraInfo()), new ExtraInfo())
                .asDocument().getBoolean("OperatorBlocks").getValue(), "a new server has the operator blocks turned off");
            stranger(visitor);
            pulse(rig, () -> {
                test.expect(ran.isEmpty() && at(rig).answer().startsWith("Turned off") && rig.level(1, 0, 0) == 0,
                    "nothing runs while the server has them turned off, " + at(rig).answer());
                allow(true);
                pulse(rig, () -> {
                    test.expect(ran.isEmpty() && at(rig).answer().startsWith("An operator"), "nothing runs that no operator saved, " + at(rig).answer());
                    PermissionsModule.get().addUserPermission(id, Set.of(PERMISSION));
                    test.later(2, () -> rights(visitor, () -> commands(visitor, () -> prefabs(visitor, leave))));
                });
            });
        });
    }

    /** A command that the game or a mod adds has to be sorted one way or the other. */
    private void sorted() {
        var listed = new TreeSet<String>();
        try (var in = OperatorTests.class.getResourceAsStream("/relay-commands.txt")) {
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                if (line.isBlank() || line.startsWith("#")) continue;
                var words = line.strip().split(": ", 2);
                listed.add(words[0]);
                if (words.length > 1) for (String part : words[1].split(", ")) listed.add(words[0] + " " + part);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        var open = new TreeSet<String>();
        var rights = new HashSet<String>();
        for (var command : CommandManager.get().getCommandRegistration().values()) {
            if (!command.getName().startsWith("selftest")) sort(command, open, rights);
        }
        for (String name : open) {
            test.expect(listed.contains(name), "a relay may run " + name + ", or the server keeps it to itself");
            // A macro is stopped at the right, so one that both kinds share would stop this as well.
            String right = named(name).getPermission();
            test.expect(right == null || !rights.contains(right), "no command that the server keeps to itself shares the right of " + name);
        }
        listed.removeAll(open);
        test.expect(listed.isEmpty(), "every command that a relay may run is still there and not blocked, " + listed);
    }

    private static void sort(AbstractCommand command, Set<String> open, Set<String> rights) {
        String name = command.getFullyQualifiedName().strip();
        if (SignalSettings.blockedCommands().stream().anyMatch(blocked -> (name + " ").startsWith(blocked + " "))) rights.add(command.getPermission());
        else open.add(name);
        for (var part : command.getSubCommands().values()) sort(part, open, rights);
        for (var form : command.getVariantCommands()) sort(form, open, rights);
    }

    /** A macro is stopped at the rights of what it runs. Making oneself an operator needs none, but does need a player. */
    private void guarded(AbstractCommand command) {
        String name = command.getFullyQualifiedName();
        test.expect(command.getPermission() != null || List.of("op", "op self").contains(name), "the server command " + name + " needs a right");
        for (var part : command.getSubCommands().values()) guarded(part);
        for (var form : command.getVariantCommands()) guarded(form);
    }

    private void stranger(PretendPlayer visitor) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        visitor.forgetMessages();
        for (var r : List.of(rig, builder)) {
            var spot = block(r);
            var type = Blocks.type(world, spot.x, spot.y, spot.z);
            test.expect(OperatorPage.open(visitor.ref(), world, spot) == null, "nobody else can open a relay");
            var broken = new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY, spot, type);
            store.invoke(actor, broken);
            var dug = new DamageBlockEvent(world.getChunkStore(), ItemStack.EMPTY, spot, type, 0, 1);
            store.invoke(actor, dug);
            var placed = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(r == rig ? COMMAND : PREFAB, 1),
                new Vector3i(spot).add(0, 2, 0), RotationTuple.NONE);
            store.invoke(actor, placed);
            test.expect(broken.isCancelled() && dug.isCancelled() && placed.isCancelled(), "nobody else can break or place a relay");
            test.expect(type.getGathering() == null, "no tool or machine can dig up a relay");
        }
        var stone = new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY, new Vector3i(rig.ox, rig.oy - 1, rig.oz),
            Blocks.type(world, rig.ox, rig.oy - 1, rig.oz));
        store.invoke(actor, stone);
        test.expect(!stone.isCancelled(), "the block below one breaks as usual");
        test.later(2, () -> test.expect(!visitor.messages().isEmpty(), "they are told why, " + visitor.messages()));
    }

    // --- Whose rights a Command Relay has --------------------------------------------------------------

    private static String op() { return CommandManager.get().resolveCommand("op").getSubCommand("add").getPermission(); }

    /** A line they may not run themselves stays out, until they get the right. */
    private void needs(PretendPlayer visitor, String line, String right, String what, Runnable then) {
        set(visitor, rig, v -> v.type("Entry", line), "Apply", () -> {
            test.expect(!at(rig).text().equals(line) && told.startsWith("You may not run"), "nobody saves " + what + " that they may not run, "
                + at(rig).text() + " · " + told);
            may(visitor, true, right);
            set(visitor, rig, v -> v.type("Entry", line), "Apply", () -> {
                ran.clear();
                test.expect(at(rig).text().equals(line) && told.equals("Set up"), "with the right they save " + what + ", " + told);
                pulse(rig, () -> {
                    test.expect(ran.size() == 1 && at(rig).worked(), "and it runs, " + ran + " " + at(rig).answer());
                    then.run();
                });
            });
        });
    }

    private void rights(PretendPlayer visitor, Runnable then) {
        needs(visitor, "selftestblock ~ ~ ~", right("selftestblock"), "a command", () -> {
            // What they saved is the server's from then on.
            may(visitor, false, right("selftestblock"));
            pulse(rig, () -> {
                test.expect(ran.size() == 2 && at(rig).worked(), "a relay goes on when its operator has gone, " + ran + " " + at(rig).answer());
                may(visitor, true, right("selftestblock"), right("selftestplace"), right("selftestbroken"), right("selftestmacro"),
                    right("selftesttree"), right("stop"), op());
                needs(visitor, "selftestplace ~ ~ ~ --loud=true", LOUD, "an option", () ->
                    needs(visitor, "selftesttree part", PART, "a part of a command", () ->
                        needs(visitor, "selftesttree word", LONGER, "a longer form of a command", () -> macro(visitor, then))));
            });
        });
    }

    private void macro(PretendPlayer visitor, Runnable then) {
        inner = "selftestother";
        set(visitor, rig, v -> v.type("Entry", "selftestmacro"), "Apply", () -> {
            ran.clear();
            pulse(rig, () -> {
                test.expect(ran.equals(List.of("selftestmacro")) && !at(rig).worked(), "a macro can't pass on a right its saver doesn't have, "
                    + ran + " " + at(rig).answer());
                may(visitor, true, right("selftestother"));
                ran.clear();
                pulse(rig, () -> {
                    test.expect(ran.equals(List.of("selftestmacro", "selftestother")) && at(rig).worked(), "it does what they may do, "
                        + ran + " " + at(rig).answer());
                    allow(true, "selftestother");
                    ran.clear();
                    pulse(rig, () -> {
                        test.expect(ran.equals(List.of("selftestmacro")) && !at(rig).worked(), "and never what the server blocks, " + ran + " " + at(rig).answer());
                        allow(true);
                        may(visitor, true, SERVER_RIGHTS.stream().map(OperatorTests::right).toArray(String[]::new));
                        inside("world save", false, () -> inside("world tps 30", false, () -> inside("setgroup nobody Default", false, () ->
                            inside("setticking true", false, () -> inside("world settings ticking set true", false, () ->
                                inside("world settings gamemode", true, () -> inside("world list", true, () -> {
                                    ran.clear();
                                    set(visitor, rig, v -> v.type("Entry", ""), "Apply", then);
                                })))))));
                    });
                });
            });
        });
    }

    /** The macro passes on another command, which its operator may run themselves. */
    private void inside(String line, boolean works, Runnable then) {
        inner = line;
        pulse(rig, () -> {
            test.expect(at(rig).worked() == works, "a macro " + (works ? "may run " : "can't reach ") + line + ", " + at(rig).answer());
            then.run();
        });
    }

    // --- Command Relay -------------------------------------------------------------------------------

    private void commands(PretendPlayer visitor, Runnable then) {
        String here = world.getName() + " " + rig.ox + " " + (rig.oy + 1) + " " + (rig.oz - 2);
        set(visitor, rig, v -> v.type("Entry", "/selftestblock ~ ~1 ~-2"), "Apply", () -> {
            test.expect(ran.isEmpty() && at(rig).text().equals("/selftestblock ~ ~1 ~-2"), "saving doesn't run it");
            var probe = Inspector.inspect(world, rig.ox, rig.oy, rig.oz);
            test.expect(probe.stream().noneMatch(line -> line.contains("selftest")) && probe.contains("Runs a command on each pulse"),
                "the probe keeps the command to itself, " + probe);
            rig.use(-1, 0, 0);
            test.later(40, () -> {
                test.expect(ran.equals(List.of(here)), "one rising edge runs it once, beside the block, " + ran + " not " + here);
                test.expect(rig.level(1, 0, 0) == 1 && at(rig).answer().equals("Wrote it down"), "a comparator reads that it worked, "
                    + rig.level(1, 0, 0) + " " + at(rig).answer());
                reload(() -> {
                    var copy = SignalOperator.CODEC.decode(SignalOperator.CODEC.encode(at(rig), new ExtraInfo()), new ExtraInfo());
                    var pasted = BlockModule.getBlockEntity(world, far.ox, far.oy, far.oz);
                    pasted.getStore().replaceComponent(pasted, SignalOperator.getComponentType(), copy);
                    test.later(20, () -> {
                        test.expect(ran.size() == 1 && rig.level(1, 0, 0) == 1, "loading a relay that has power doesn't run it again, " + ran);
                        rig.use(-1, 0, 0);
                        test.later(6, () -> {
                            ran.clear();
                            // The copy still says it has power. Its first pulse ends that, the second one counts.
                            far.use(-1, 0, 0);
                            test.later(6, () -> far.use(-1, 0, 0));
                            test.later(12, () -> far.use(-1, 0, 0));
                            test.later(18, () -> far.use(-1, 0, 0));
                            test.later(26, () -> {
                                test.expect(ran.isEmpty() && at(far).answer().startsWith("An operator"), "a copy elsewhere runs nothing, " + at(far).answer());
                                each(visitor, 0, then);
                            });
                        });
                    });
                });
            });
        });
    }

    /** Take their section to disk and back. */
    private void reload(Runnable then) {
        var ref = Blocks.sectionRef(world, rig.ox, rig.oy, rig.oz);
        var before = at(rig);
        var saved = OldTorchTests.save(world, ref, rig.ox, rig.oy, rig.oz);
        world.getChunkStore().removeSection(ref, RemoveReason.UNLOAD);
        test.later(15, () -> {
            test.expect(saved.isDone() && !saved.isCompletedExceptionally(), "the relays went to disk");
            var loaded = world.getChunkStore().getChunkSectionReferenceAtBlockAsync(rig.ox, rig.oy, rig.oz);
            test.later(20, () -> {
                OldTorchTests.near(loaded);
                test.later(20, () -> {
                    test.expect(at(rig) != null && at(rig) != before && at(rig).worked(), "the relays came back from disk");
                    then.run();
                });
            });
        });
    }

    private record Case(String line, boolean works, int runs, String what) {
        /** One of the commands that no relay runs, whatever its operator may do. */
        static Case never(String line) { return new Case(line, false, 0, "/" + line + " from a block"); }
    }

    private void each(PretendPlayer visitor, int n, Runnable then) {
        var middle = (rig.ox + 2.5) + " " + (double) rig.oy + " " + (rig.oz + .5);
        var cases = List.of(new Case("selftestbroken", false, 1, "a command that goes wrong"),
            new Case("selftestplace ~2 ~ ~", true, 1, "a place in the middle of a block"),
            new Case("selftestnothing", false, 0, "an unknown command"),
            new Case("selftestblock ~", false, 0, "a command with too little"),
            new Case("op add someone", false, 0, "making an operator"),
            new Case("STOP", false, 0, "stopping the server"),
            Case.never("setgroup nobody Default"), Case.never("world save"), Case.never("World TPS 30"), Case.never("worlds tps reset"),
            Case.never("setticking true"), Case.never("world settings ticking set true"), Case.never("time dilation 1"),
            Case.never("glyph protect #17 program"), Case.never("glyph unprotect #17 program"), Case.never("glyph track start"),
            Case.never("lattice grids export"), Case.never("lattice channelmode x2"), Case.never("lattice logging"),
            Case.never("chunk savequeue"), Case.never("voice status"), Case.never("instances spawn Nowhere"),
            new Case("world settings gamemode set Creative", true, 0, "setting the default game mode"),
            new Case("world settings keeploaded", true, 0, "reading which area stays loaded"),
            new Case("world settings keeploaded set 0 0 0 31 319 31", true, 0, "keeping an area loaded"),
            new Case("world list", true, 0, "listing the worlds"),
            new Case("world config seed", true, 0, "reading the seed"),
            new Case("", false, 0, "no command"));
        if (n == cases.size()) {
            // Open while someone takes the permission away.
            var page = OperatorPage.open(visitor.ref(), world, block(rig));
            visitor.open(page);
            test.later(4, () -> PermissionsModule.get().removeUserPermission(visitor.ref().getUuid(), Set.of(PERMISSION)));
            test.later(40, () -> {
                test.expect(!visitor.hasPage(), "the screen closes for someone who is no longer an operator");
                PermissionsModule.get().addUserPermission(visitor.ref().getUuid(), Set.of(PERMISSION));
                test.later(2, then);
            });
            return;
        }
        var now = cases.get(n);
        set(visitor, rig, v -> v.type("Entry", now.line), "Apply", () -> {
            ran.clear();
            var config = world.getWorldConfig();
            var mode = config.getGameMode();
            var chunks = config.getChunkConfig();
            var area = chunks.getKeepLoadedRegion();
            pulse(rig, () -> {
                if (now.line.contains("gamemode")) {
                    test.expect(mode != GameMode.Creative && config.getGameMode() == GameMode.Creative, "a relay sets the default game mode, "
                        + mode + " to " + config.getGameMode());
                    config.setGameMode(mode);
                }
                if (now.line.contains("keeploaded set")) {
                    var kept = chunks.getKeepLoadedRegion();
                    test.expect(kept != null && !kept.equals(area) && kept.min.equals(0, 0, 0) && kept.max.equals(31, 319, 31), "a relay keeps an area loaded, "
                        + area + " to " + kept);
                    chunks.setKeepLoadedRegion(area);
                }
                test.expect(ran.size() == now.runs && at(rig).worked() == now.works && rig.level(1, 0, 0) == (now.works ? 1 : 0),
                    now.what + (now.works ? " works, " : " fails, ") + ran + " " + at(rig).answer());
                if (now.what.endsWith("from a block")) test.expect(at(rig).answer().startsWith("Not allowed from a block: "), "it says so, " + at(rig).answer());
                if (now.line.startsWith("selftestplace")) test.expect(ran.equals(List.of(middle)), "places count from the middle, " + ran + " not " + middle);
                each(visitor, n + 1, then);
            });
        });
    }

    // --- Prefab Relay ----------------------------------------------------------------------------------

    /** Three by two by three, with something in it that has a direction and a part that joins a circuit. */
    private void model(boolean there) {
        for (int a = 0; a < 3; a++) for (int l = 0; l < 3; l++) builder.put(a - 1, 3, l + 1, there ? a == 0 && l == 0 ? BRICK : STONE : "air");
        builder.put(0, 4, 2, there ? WIRE : BRICK);
        builder.put(1, 4, 2, "air");
    }

    private boolean stands(int x, int y, int z, int bx, int bz) {
        for (int a = 0; a < 3; a++) {
            for (int l = 0; l < 3; l++) {
                if (!is(x + a, y, z + l, a == bx && l == bz ? BRICK : STONE)) return false;
                if (!is(x + a, y + 1, z + l, a == 1 && l == 1 ? WIRE : null)) return false;
            }
        }
        return true;
    }

    private boolean is(int x, int y, int z, String id) {
        var type = Blocks.withoutState(Blocks.type(world, x, y, z));
        return id == null ? Blocks.isClear(type) : type != null && id.equals(type.getId());
    }

    private void prefabs(PretendPlayer visitor, Runnable then) {
        model(true);
        int lx = builder.ox - 1, ly = builder.oy + 3, lz = builder.oz - 3;
        test.later(6, () -> set(visitor, builder, v -> {
            v.type("Entry", "../" + BUILD);
            v.type("Offset", "-1 3 -3");
            v.type("Size", "3 2 3");
        }, "Apply", () -> {
            test.expect(at(builder).text().isEmpty(), "a name can't lead out of the server's folder, " + told);
            test.expect(told.startsWith("Use only"), "the screen says what a name may have");
            set(visitor, builder, v -> {
                v.type("Entry", BUILD);
                v.type("Offset", "-1 3 -3");
                v.type("Size", "3 2 3");
            }, "Apply", () -> pulse(builder, () -> test.later(30, () -> {
                test.expect(at(builder).worked() && builder.level(1, 0, 0) == 1
                    && Files.isRegularFile(PrefabStore.get().getServerPrefabsPath().resolve(BUILD + ".prefab.json")), "a pulse saves the build, " + at(builder).answer() + " · " + told);
                boolean whole = stands(lx, ly, lz, 0, 2);
                test.expect(whole, "the build stands as it was drawn");
                model(false);
                builder.put(0, 4, 1, STONE);
                load(visitor, "Mode", "-1 3 -3", () -> {
                    test.expect(at(builder).worked() && stands(lx, ly, lz, 0, 2), "the next pulse loads it where it was, air as well, " + at(builder).answer());
                    load(visitor, "Turn", "4 0 -3", () -> {
                        int x = builder.ox + 4, z = builder.oz - 3;
                        boolean one = stands(x, builder.oy, z, 0, 0), other = stands(x, builder.oy, z, 2, 2);
                        test.expect(at(builder).worked() && one != other, "a quarter turn stands on the same corner, " + at(builder).answer());
                        load(visitor, null, "-1 0 -1", () -> {
                            test.expect(!at(builder).worked() && at(builder).answer().contains("inside") && builder.level(1, 0, 0) == 0
                                && builder.is(0, 0, 0, PREFAB), "a relay never loads over itself, " + at(builder).answer());
                            for (int a = 0; a < 3; a++) for (int l = 0; l < 3; l++) for (int h = 0; h < 2; h++) {
                                test.place(x + a, builder.oy + h, z + l, "air", UP);
                                test.place(lx + a, ly + h, lz + l, "air", UP);
                            }
                            then.run();
                        });
                    });
                });
            })));
        }));
    }

    private void load(PretendPlayer visitor, String button, String offset, Runnable then) {
        set(visitor, builder, v -> {
            v.type("Offset", offset);
            if (button != null) v.click(button);
        }, "Apply", () -> pulse(builder, () -> test.later(30, then)));
    }
}
