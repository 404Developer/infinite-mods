package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.command.system.ParseResult;
import com.hypixel.hytale.server.core.command.system.ParserContext;
import com.hypixel.hytale.server.core.command.system.Tokenizer;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One command from a Command Relay. It may do what an operator may, except run the server itself. */
final class CommandRun implements CommandSender {
    /** Gets the result on the world's thread. */
    interface Done { void done(boolean worked, String answer); }

    private static final UUID SENDER = UUID.nameUUIDFromBytes("Infinite Command Relay".getBytes(StandardCharsets.UTF_8));
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?"), NEAR = Pattern.compile("~(-?\\d+(\\.\\d+)?)?"),
        WRONG = Pattern.compile("(?i)error|not_?found|invalid|failed|unknown"), COLOURS = Pattern.compile("\\x1b\\[[0-9;]*m");

    private volatile String answer = "";
    private volatile boolean refused;

    private CommandRun() {}

    static void start(World world, long pos, String text, Done done) {
        String line = text.strip();
        if (line.startsWith("/")) line = line.substring(1).strip();
        var words = line.split("\\s+");
        var command = line.isEmpty() ? null : CommandManager.get().resolveCommand(words[0].toLowerCase(Locale.ROOT));
        if (command == null) {
            done.done(false, line.isEmpty() ? "No command set" : "Unknown command " + words[0]);
            return;
        }
        if (SignalSettings.blockedCommands().contains(command.getName().toLowerCase(Locale.ROOT))) {
            done.done(false, "Not allowed from a block: " + command.getName());
            return;
        }
        var sender = new CommandRun();
        try {
            var last = command;
            for (int i = 1; i < words.length; i++) {
                var next = last.getSubCommand(words[i].toLowerCase(Locale.ROOT));
                if (next == null) break;
                last = next;
            }
            line = placed(line, last, pos);
            if (last.getOptionalArgument("world") != null && !line.contains("--world")) line += " --world=" + world.getName();
            var parsed = new ParseResult();
            var tokens = Tokenizer.parseArguments(line, parsed);
            var context = parsed.failed() ? null : ParserContext.of(tokens, line, parsed);
            var running = parsed.failed() ? null : command.acceptCall(sender, context, parsed);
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
    @Override public boolean hasPermission(@Nonnull String permission) { return true; }
    @Override public boolean hasPermission(@Nonnull String permission, boolean otherwise) { return true; }
}
