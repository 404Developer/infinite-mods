package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.command.system.ParseResult;
import com.hypixel.hytale.server.core.command.system.ParserContext;
import com.hypixel.hytale.server.core.command.system.Tokenizer;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.world.World;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One command from a Command Relay. It may do what the operator who saved it could, except run the server itself. */
class CommandRun implements CommandSender {
    /** Gets the result on the world's thread. */
    interface Done { void done(boolean worked, String answer); }

    private static final UUID SENDER = UUID.nameUUIDFromBytes("Infinite Command Relay".getBytes(StandardCharsets.UTF_8));
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?"), NEAR = Pattern.compile("~(-?\\d+(\\.\\d+)?)?"),
        WRONG = Pattern.compile("(?i)error|not_?found|invalid|failed|unknown"), COLOURS = Pattern.compile("\\x1b\\[[0-9;]*m");

    private volatile String answer = "";
    private volatile boolean refused;
    private final Set<String> rights, blocked = new HashSet<>();
    @Nullable private final UUID saver;

    private CommandRun(Set<String> rights, String saver) {
        this.rights = rights;
        this.saver = id(saver);
        for (String name : SignalSettings.blockedCommands()) block(named(name));
    }

    /** Some commands have no right of their own, only their parts do. */
    private void block(@Nullable AbstractCommand command) {
        if (command == null) return;
        if (command.getPermission() != null) blocked.add(command.getPermission());
        command.getSubCommands().values().forEach(this::block);
        command.getVariantCommands().forEach(this::block);
    }

    /** A command by its full name, or the part that the rest of the name leads to. */
    @Nullable
    private static AbstractCommand named(String name) {
        var words = name.split(" ");
        var command = CommandManager.get().resolveCommand(words[0]);
        for (int i = 1; i < words.length && command != null; i++) command = command.getSubCommand(words[i]);
        return command;
    }

    private static boolean blocked(AbstractCommand command) {
        String name = command.getFullyQualifiedName().toLowerCase(Locale.ROOT) + " ";
        return SignalSettings.blockedCommands().stream().anyMatch(blocked -> name.startsWith(blocked + " "));
    }

    @Nullable
    private static UUID id(String text) {
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException nobody) {
            return null;
        }
    }

    private static String line(String text) {
        String line = text.strip();
        return line.startsWith("/") ? line.substring(1).strip() : line;
    }

    @Nullable
    private static AbstractCommand command(String line) {
        return line.isEmpty() ? null : CommandManager.get().resolveCommand(line.split("\\s+")[0].toLowerCase(Locale.ROOT));
    }

    /** Whether the game can take the line apart at all. */
    @Nullable
    private static ParserContext words(String line, ParseResult parsed) {
        var tokens = Tokenizer.parseArguments(line, parsed);
        var context = parsed.failed() ? null : ParserContext.of(tokens, line, parsed);
        return parsed.failed() ? null : context;
    }

    /** The part or form of a command that the game would run for these words, found the way the game does. */
    private static AbstractCommand meant(AbstractCommand command, ParserContext words) {
        words.convertToSubCommand();
        while (words.getNumPreOptSingleValueTokensBeforeListTokens() >= 0) {
            String first = words.getPreOptionalSingleValueToken(0);
            var part = first == null ? null : command.getSubCommand(first);
            if (part != null) words.convertToSubCommand();
            else part = command.getVariantByArgCount(words.getNumPreOptionalTokens());
            if (part == null) break;
            command = part;
        }
        return command;
    }

    /**
     * The rights that the game asks for before it runs this line, or null if this player lacks one of them. A line
     * that means nothing yet needs none. If it ever does, it goes by what the player may do then.
     */
    @Nullable
    static Set<String> needs(String text, CommandSender player) {
        String line = line(text);
        var command = command(line);
        var words = command == null ? null : words(line, new ParseResult());
        if (words == null) return Set.of();
        var asked = new HashSet<String>();
        var all = new CommandRun(Set.of(), "") {
            @Override public boolean hasPermission(@Nonnull String permission, boolean otherwise) {
                asked.add(permission);
                return true;
            }
        };
        var last = meant(command, words);
        if (!last.hasPermission(player)) return null;
        last.hasPermission(all);
        for (var option : words.getOptionalArgs()) {
            var argument = last.getOptionalArgument(option.getKey());
            if (argument == null) continue;
            if (!argument.hasPermission(player)) return null;
            argument.hasPermission(all);
        }
        return asked;
    }

    static void start(World world, long pos, String text, String saver, Set<String> rights, Done done) {
        String line = line(text);
        var command = command(line);
        if (command == null) {
            done.done(false, line.isEmpty() ? "No command set" : "Unknown command " + line.split("\\s+")[0]);
            return;
        }
        var sender = new CommandRun(rights, saver);
        try {
            var parsed = new ParseResult();
            var words = words(line, parsed);
            var last = words == null ? command : meant(command, words);
            if (blocked(last)) {
                done.done(false, "Not allowed from a block: " + last.getFullyQualifiedName());
                return;
            }
            if (words != null) {
                line = placed(line, last, pos);
                if (last.getOptionalArgument("world") != null && !line.contains("--world")) line += " --world=" + world.getName();
                words = words(line, parsed);
            }
            var running = parsed.failed() ? null : command.acceptCall(sender, words, parsed);
            if (parsed.failed()) {
                parsed.sendMessages(sender);
                done.done(false, sender.answer);
            } else if (running == null) {
                done.done(!sender.refused, sender.answer);
            } else {
                running.whenComplete((nothing, failure) -> world.execute(() ->
                    done.done(failure == null && !sender.refused, failure == null ? sender.answer : reason(failure))));
            }
        } catch (RuntimeException failure) {
            // The game reports a command's own mistakes this way as well.
            done.done(false, reason(failure));
        }
    }

    private static String reason(Throwable failure) {
        while (failure.getCause() != null) failure = failure.getCause();
        return failure.getMessage() == null ? "The command failed" : failure.getMessage();
    }

    /** The game measures ~ from a player. Here it means the block: x, y and z in turn, or x and z for a pair. */
    static String placed(String line, AbstractCommand command, long pos) {
        if (line.indexOf('~') < 0) return line;
        // Commands that place blocks want whole numbers. Those that place anything else get the middle.
        boolean middle = Stream.concat(command.getRequiredArguments().stream(), command.getOptionalArguments().values().stream())
            .anyMatch(argument -> argument.getArgumentType() == ArgTypes.RELATIVE_POSITION);
        var words = line.split(" ", -1);
        for (int i = 0; i < words.length; i++) {
            int end = i;
            while (end < words.length && (NEAR.matcher(words[end]).matches() || NUMBER.matcher(words[end]).matches())) end++;
            // Numbers before the place, such as an amount, aren't part of it. The place comes last.
            int start = Math.max(i, end - 3);
            while (start < end && end - start > 1 && Stream.of(words).skip(start).limit(end - start).noneMatch(w -> w.startsWith("~"))) start++;
            for (int n = start; n < end; n++) {
                if (!words[n].startsWith("~")) continue;
                int axis = end - start == 2 ? 2 * (n - start) : n - start;
                double by = words[n].length() == 1 ? 0 : Double.parseDouble(words[n].substring(1));
                double at = (axis == 0 ? x(pos) : axis == 1 ? y(pos) : z(pos)) + by + (middle && axis != 1 ? .5 : 0);
                words[n] = at == Math.rint(at) ? Long.toString((long) at) : Double.toString(at);
            }
            i = Math.max(i, end - 1);
        }
        return String.join(" ", words);
    }

    @Override public void sendMessage(@Nonnull Message message) {
        String id = message.getMessageId();
        // Many commands only say that something is wrong, and end as if they had worked.
        if (id != null && WRONG.matcher(id).find()) refused = true;
        String said = COLOURS.matcher(String.valueOf(message.getAnsiMessage())).replaceAll("").strip();
        if (!said.isEmpty()) answer = said.length() > 200 ? said.substring(0, 200) : said;
    }

    @Override public String getUsername() { return "Command Relay"; }
    @Override public UUID getUuid() { return SENDER; }
    @Override public boolean hasPermission(@Nonnull String permission) { return hasPermission(permission, false); }

    /** A command can run others, as a server's own macros do, or ask for more on the way. */
    @Override public boolean hasPermission(@Nonnull String permission, boolean otherwise) {
        return !blocked.contains(permission) && (rights.contains(permission)
            || saver != null && PermissionsModule.get().hasPermission(saver, permission, otherwise));
    }
}
