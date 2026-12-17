package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractWorldCommand;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

final class ScoreCommand extends AbstractCommandCollection {
    private static final String PERMISSION = "kinetic.score.edit";

    ScoreCommand() {
        super("kineticscore", "Edit the scoreboards in this world.");
        requirePermission(PERMISSION);
        addSubCommand(new Edit("set"));
        addSubCommand(new Edit("add"));
        addSubCommand(new Edit("remove"));
    }

    private static final class Edit extends AbstractWorldCommand {
        private final String action;
        private final RequiredArg<String> board = withRequiredArg("board", "Board name or MAIN", ArgTypes.STRING);
        private final RequiredArg<String> name = withRequiredArg("name", "Score label", ArgTypes.STRING);
        private final RequiredArg<Integer> value;

        Edit(String action) {
            super(action, "Change a scoreboard entry.");
            this.action = action;
            requirePermission(PERMISSION);
            value = action.equals("remove") ? null : withRequiredArg("points", "Points", ArgTypes.INTEGER);
        }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            var scores = WorkshopScores.of(world);
            String group = context.get(board), row = context.get(name);
            if (value == null) {
                context.sendMessage(Message.raw(scores.remove(group, row) ? "Score removed" : "Unknown score"));
                return;
            }
            int number = context.get(value);
            if (action.equals("add")) number = Math.clamp((long) number + scores.points(group, row), Integer.MIN_VALUE, Integer.MAX_VALUE);
            context.sendMessage(Message.raw(scores.set(group, row, number) ? group + " · " + row + " " + number
                : "Use 1 to 15 letters, digits, underscores or hyphens. Each world holds up to 4096 scores."));
        }
    }
}
