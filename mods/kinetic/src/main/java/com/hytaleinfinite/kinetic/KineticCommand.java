package com.hytaleinfinite.kinetic;

import com.hypixel.hytale.codec.ExtraInfo;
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
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.journal.MilestoneTracker;
import com.hytaleinfinite.kinetic.journal.Milestones;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences.Overlay;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import javax.annotation.Nonnull;
import org.bson.BsonValue;

/** The journal belongs to the caller. Cross-world diagnostics have their own permission. */
final class KineticCommand extends AbstractCommandCollection {
    private static final String INSPECT = "kinetic.inspect";

    KineticCommand() {
        super("kinetic", "Review your goals or diagnose workshop machinery.");
        requireNoPermission();
        addSubCommand(new Goals());
        addSubCommand(new Captions());
        addSubCommand(new Instruments());
        addSubCommand(new Network());
        addSubCommand(new Settings());
    }

    private static void tell(CommandContext context, String text) {
        context.sendMessage(Message.raw("[Kinetic] " + text));
    }

    private static final class Captions extends AbstractWorldCommand {
        private final RequiredArg<String> mode = withRequiredArg("mode", "on, alerts or off", ArgTypes.STRING);

        Captions() {
            super("captions", "Show workshop sounds on your screen. Choose on, alerts or off.");
            requireNoPermission();
        }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            var ref = context.isPlayer() ? context.senderAsPlayerRef() : null;
            if (ref == null || !ref.isValid() || ref.getStore() != store) {
                tell(context, "Use this command on your own character in the current world.");
                return;
            }
            var choice = switch (context.get(mode).toLowerCase(Locale.ROOT)) {
                case "on" -> WorkshopPreferences.Captions.ON;
                case "off" -> WorkshopPreferences.Captions.OFF;
                case "alerts" -> WorkshopPreferences.Captions.ALERTS;
                default -> null;
            };
            if (choice == null) {
                tell(context, "Use /kinetic captions on, alerts or off.");
                return;
            }
            WorkshopPreferences.captions(ref, choice);
            tell(context, switch (choice) {
                case ON -> "Workshop sound captions on.";
                case ALERTS -> "Only workshop alerts will be shown.";
                case OFF -> "Workshop sound captions off.";
            });
        }
    }

    private static final class Instruments extends AbstractCommandCollection {
        Instruments() {
            super("overlay", "Position the workshop readout and choose an accent color.");
            requireNoPermission();
            addSubCommand(new OverlayOption("move", "Move the panel relative to the crosshair.") {
                private final RequiredArg<Integer> x = withRequiredArg("x", "Right (+) or left (-), up to 320", ArgTypes.INTEGER);
                private final RequiredArg<Integer> y = withRequiredArg("y", "Down (+) or up (-), up to 160", ArgTypes.INTEGER);

                @Override Overlay choose(CommandContext context, Overlay current) {
                    int dx = context.get(x), dy = context.get(y);
                    if (dx < -Overlay.MAX_X || dx > Overlay.MAX_X || dy < -Overlay.MAX_Y || dy > Overlay.MAX_Y) {
                        tell(context, "Use an X from -320 to 320 and a Y from -160 to 160.");
                        return null;
                    }
                    return new Overlay(dx, dy, current.accent());
                }
            });
            addSubCommand(new OverlayOption("color", "Choose a six-digit RGB accent color.") {
                private final RequiredArg<String> rgb = withRequiredArg("rgb", "Six hex digits, such as ffc47d", ArgTypes.STRING);

                @Override Overlay choose(CommandContext context, Overlay current) {
                    var color = context.get(rgb);
                    if (color.startsWith("#")) color = color.substring(1);
                    if (!color.matches("[0-9a-fA-F]{6}")) {
                        tell(context, "Use six hex digits, such as /kinetic overlay color ffc47d.");
                        return null;
                    }
                    return new Overlay(current.x(), current.y(), Integer.parseInt(color, 16));
                }
            });
            addSubCommand(new OverlayOption("reset", "Restore the default position and color.") {
                @Override Overlay choose(CommandContext context, Overlay current) { return Overlay.DEFAULT; }
            });
        }
    }

    private abstract static class OverlayOption extends AbstractWorldCommand {
        OverlayOption(String name, String description) {
            super(name, description);
            requireNoPermission();
        }

        abstract Overlay choose(CommandContext context, Overlay current);

        @Override protected final void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            var ref = context.isPlayer() ? context.senderAsPlayerRef() : null;
            if (ref == null || !ref.isValid() || ref.getStore() != store) {
                tell(context, "Use this command on your own character in the current world.");
                return;
            }
            var next = choose(context, WorkshopPreferences.overlay(ref));
            if (next == null) return;
            WorkshopPreferences.overlay(ref, next);
            tell(context, "Workshop overlay at " + next.x() + ", " + next.y() + " with accent " + next.color() + ".");
        }
    }

    private static final class Goals extends AbstractWorldCommand {
        Goals() {
            super("goals", "Show your progress and the next unfinished goal.");
            requireNoPermission();
        }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            if (!KineticSettings.current().milestones()) {
                tell(context, "Workshop goals are disabled here.");
                return;
            }
            var ref = context.isPlayer() ? context.senderAsPlayerRef() : null;
            var player = ref == null || !ref.isValid() || ref.getStore() != store ? null
                : store.getComponent(ref, PlayerRef.getComponentType());
            var journal = player == null ? null : MilestoneTracker.journal(player);
            if (journal == null) {
                tell(context, "Use this command on your own character in the current world.");
                return;
            }
            tell(context, KineticText.get(player.getLanguage(), "journal.command") + " · " + journal.total() + " / " + Milestones.ALL.size());
            for (var goal : Milestones.ALL) {
                if (journal.earned(goal)) continue;
                tell(context, goal.chapter().title(player.getLanguage()) + " · " + goal.title(player.getLanguage()));
                for (var need : goal.needs()) {
                    if (!journal.met(need)) tell(context, need.description(player.getLanguage())
                        + (need.amount() > 1 ? " · " + journal.count(need) + " / " + need.amount() : ""));
                }
                return;
            }
            tell(context, KineticText.get(player.getLanguage(), "journal.finished"));
        }
    }

    private static final class Network extends AbstractWorldCommand {
        private final RequiredArg<Integer> x = withRequiredArg("x", "Block X", ArgTypes.INTEGER);
        private final RequiredArg<Integer> y = withRequiredArg("y", "Block Y", ArgTypes.INTEGER);
        private final RequiredArg<Integer> z = withRequiredArg("z", "Block Z", ArgTypes.INTEGER);

        Network() {
            super("network", "Find the largest load, power source and fault on a loaded drive.");
            requirePermission(INSPECT);
        }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            int bx = context.get(x), by = context.get(y), bz = context.get(z);
            long requested = BlockPos.pack(bx, by, bz);
            if (bx != BlockPos.x(requested) || bz != BlockPos.z(requested) || by < 0 || by >= 320) {
                tell(context, "Outside the block coordinate range.");
                return;
            }
            if (Blocks.type(world, bx, by, bz) == null) {
                tell(context, "This area is unloaded.");
                return;
            }
            long pos = Blocks.base(world, bx, by, bz);
            var drives = KineticNetworks.of(world);
            var node = drives.node(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (node == null) {
                tell(context, "No solved drive at " + BlockPos.toString(pos) + ".");
                return;
            }
            var net = node.network();
            tell(context, BlockPos.toString(pos) + " · " + net.status() + " · "
                + Format.number(node.speed()) + " RPM · " + Format.number(net.size()) + (net.size() == 1 ? " block" : " blocks"));
            tell(context, Format.number(net.stress()) + " / " + Format.number(net.capacity()) + " SU"
                + (DriveRules.current().stressEnabled() ? "" : " · Stress disabled"));
            switch (net.status()) {
                case TOO_FAST -> tell(context, "Speed limit exceeded at " + BlockPos.toString(net.firstTooFast()));
                case TOO_LARGE -> tell(context, "Use at most " + DriveRules.current().networkLimit() + " blocks per drive.");
                case JAMMED -> tell(context, "Check for conflicting speeds or directions.");
                case OVERSTRESSED -> tell(context, "Remove " + Format.number(net.stress() - net.capacity()) + " SU of load or add power.");
                case IDLE -> tell(context, "No active power source.");
                case RUNNING -> { }
            }
            long source = 0, load = 0;
            float capacity = 0, stress = 0;
            for (var it = net.blocks().iterator(); it.hasNext();) {
                long part = it.nextLong();
                var member = drives.node(BlockPos.x(part), BlockPos.y(part), BlockPos.z(part));
                if (member == null || member.network() != net) continue;
                if (member.capacity() > capacity) {
                    capacity = member.capacity();
                    source = part;
                }
                if (member.stress() > stress) {
                    stress = member.stress();
                    load = part;
                }
            }
            if (capacity > 0) tell(context, "Largest source · " + Format.number(capacity) + " SU at " + BlockPos.toString(source));
            if (stress > 0) tell(context, "Largest load · " + Format.number(stress) + " SU at " + BlockPos.toString(load));
        }
    }

    private static final class Settings extends AbstractWorldCommand {
        private static final int LIMIT = 8;
        private final RequiredArg<String> search = withRequiredArg("search", "Part of a setting name", ArgTypes.STRING);
        private final Map<String, String> values = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        Settings() {
            super("settings", "Search the server settings in effect since startup.");
            requirePermission(INSPECT);
            var settings = KineticSettings.current();
            var all = KineticSettings.CODEC.encode(settings, new ExtraInfo()).asDocument();
            all.forEach((key, value) -> values.put(key, display(value)));
            values.put("BoostedRailSpeed", Integer.toString(settings.boostedRailSpeed()));
        }

        private static String display(BsonValue value) {
            if (value.isBoolean()) return Boolean.toString(value.asBoolean().getValue());
            if (value.isNumber()) {
                var number = value.asNumber();
                return value.isDouble() ? Double.toString(number.doubleValue()) : Long.toString(number.longValue());
            }
            if (value.isArray()) return value.asArray().size() + " entries";
            if (value.isDocument()) return value.asDocument().size() + " entries";
            return "Configured";
        }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            String query = context.get(search).toLowerCase(Locale.ROOT);
            int matches = 0;
            for (var entry : values.entrySet()) {
                var key = entry.getKey();
                if (!key.toLowerCase(Locale.ROOT).contains(query)) continue;
                if (++matches <= LIMIT) tell(context, key + " = " + entry.getValue());
            }
            if (matches == 0) tell(context, "No matching setting. Try rail, pump or stress.");
            if (matches > LIMIT) tell(context, "Showing " + LIMIT + " of " + matches + " settings. Use a longer name.");
        }
    }
}
