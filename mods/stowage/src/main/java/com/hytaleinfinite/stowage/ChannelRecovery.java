package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Operator diagnostics. There is deliberately no command that clears payment holds. */
final class ChannelRecovery extends AbstractCommand {
    static final String PERMISSION = "stowage.channel.recover";
    static final String BACKUP = "Stop the server. Back up the complete plugin directory, worlds and players together. "
        + "Restore a matching stopped snapshot for uncertain payments. Never replay a transfer.";

    ChannelRecovery() {
        super("stowagerecovery", "Inspect shared channel receipts and check restored item definitions.");
        requirePermission(PERMISSION);
        addUsageVariant(new AbstractCommand("List a page or check one channel by its full UUID.") {
            private final RequiredArg<String> selection = withRequiredArg("selection", "Page or UUID", ArgTypes.STRING);
            { requirePermission(PERMISSION); }
            @Override protected CompletableFuture<Void> execute(CommandContext context) {
                return reply(context, context.get(selection));
            }
        });
    }

    @Override protected CompletableFuture<Void> execute(CommandContext context) {
        return reply(context, "1");
    }

    private static CompletableFuture<Void> reply(CommandContext context, String selection) {
        if (context.sender().hasPermission(PERMISSION, false)) {
            for (var line : inspect(selection)) context.sendMessage(Message.raw("[Stowage] " + line));
        }
        return CompletableFuture.completedFuture(null);
    }

    static List<String> inspect(String selection) {
        if (selection != null) {
            try {
                if (selection.length() == 36) {
                    var id = UUID.fromString(selection);
                    if (id.toString().equalsIgnoreCase(selection)) return Channels.status(1, id);
                } else if (selection.length() <= 9) {
                    int page = Integer.parseInt(selection);
                    if (page > 0) return Channels.status(page, null);
                }
            } catch (IllegalArgumentException invalid) {
                // Only page numbers and canonical IDs are accepted.
            }
        }
        return List.of("Use /stowagerecovery [page or full channel UUID].");
    }
}
