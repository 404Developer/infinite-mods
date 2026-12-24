package com.hytaleinfinite.circuitry.journal;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractWorldCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.List;
import javax.annotation.Nonnull;

final class GoalCommand extends AbstractCommandCollection {
    private static final List<String> CHAPTERS = List.of("First workshop", "Field equipment", "Advanced machines", "Forge projects");
    private static final int SIZE = 7;

    GoalCommand() {
        super("circuitry", "Review your personal Circuitry goals.");
        requireNoPermission();
        addSubCommand(new Goals());
    }

    private static final class Goals extends AbstractWorldCommand {
        Goals() {
            super("goals", "Show your first unfinished page. Add a page number, notify or quiet.");
            requireNoPermission();
            addUsageVariant(new Selection());
        }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            show(context, world, store, "");
        }
    }

    private static final class Selection extends AbstractWorldCommand {
        private final RequiredArg<String> option = withRequiredArg("page", "1 to 4, notify or quiet", ArgTypes.STRING);

        Selection() {
            super("Choose a page or turn completion notifications on or off.");
            requireNoPermission();
        }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            show(context, world, store, context.get(option));
        }
    }

    private static void show(CommandContext context, World world, Store<EntityStore> store, String option) {
        var ref = context.isPlayer() ? context.senderAsPlayerRef() : null;
        if (ref == null || !ref.isValid() || ref.getStore() != store) return;
        var player = store.getComponent(ref, PlayerRef.getComponentType());
        if (player == null || !ref.equals(ChargeStations.live(world, player))) return;
        var goals = CircuitryGoals.update(world, player, ref);
        if ("notify".equalsIgnoreCase(option) || "quiet".equalsIgnoreCase(option)) {
            goals.notify = "notify".equalsIgnoreCase(option);
            player.sendMessage(Message.raw("Circuitry goal notifications " + (goals.notify ? "on." : "off.")));
            return;
        }
        int page = 0;
        if (option.isEmpty()) {
            for (int i = 0; i < Goal.ALL.size(); i++) {
                if (!goals.completed.contains(Goal.ALL.get(i))) {
                    page = i / SIZE;
                    break;
                }
            }
        } else if (option.length() == 1 && option.charAt(0) >= '1' && option.charAt(0) <= '0' + CHAPTERS.size()) {
            page = option.charAt(0) - '1';
        } else {
            player.sendMessage(Message.raw("Use /circuitry goals with a page from 1 to 4, notify or quiet."));
            return;
        }
        player.sendMessage(Message.raw("Circuitry goals · " + goals.completed.size() + "/" + Goal.ALL.size()
            + " · " + CHAPTERS.get(page) + " · " + (page + 1) + "/" + CHAPTERS.size()));
        for (int i = page * SIZE; i < Math.min(Goal.ALL.size(), (page + 1) * SIZE); i++) {
            var goal = Goal.ALL.get(i);
            boolean done = goals.completed.contains(goal);
            player.sendMessage(Message.raw((done ? "[x] " : "[ ] ") + (i + 1) + ". " + goal.step)
                .color(done ? "#74d7b2" : "#f4dfb5"));
        }
        player.sendMessage(Message.raw("Carry an item to mark it. /circuitry goals 1–4 · "
            + (goals.notify ? "/circuitry goals quiet" : "/circuitry goals notify")));
    }
}
