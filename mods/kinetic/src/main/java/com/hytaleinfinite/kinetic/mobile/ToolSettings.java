package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.kinetic.blueprint.MobileDrawing;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** A mounted head keeps its own immutable selection. A filter sample is never a supply of items. */
record ToolSettings(String operation, String sample, boolean extended, @Nullable MobileDrawing drawing,
                    @Nullable UUID operator) {
    ToolSettings(String operation, String sample, boolean extended) { this(operation, sample, extended, null, null); }
    ToolSettings(String operation, String sample, boolean extended, MobileDrawing drawing) {
        this(operation, sample, extended, drawing, null);
    }

    static final ToolSettings DEFAULT = new ToolSettings("", "", false);

    enum Mode {
        TILL("Cultivate", "Turn exposed dirt and grass into farmland beneath the blade"),
        SWEEP("Sweep", "Clear light brush and snow into a Mobile Chest"),
        STRIP("Strip", "Cut a layer of natural soil in the blade's direction"),
        PAVE("Pave", "Clear two blocks ahead and pave below · bridge deep dry gaps at road level"),
        FILL("Fill gaps", "Fill only dry gaps with a solid bottom"),
        LEVEL("Level", "Shave raised terrain ahead and fill dips from a Mobile Chest"),
        BANK("Embankment", "Face down for a three-wide bed with sloping sides · supply a single material"),
        TUNNEL("Tunnel", "Face down and clear the two blocks above the road ahead · leaves the floor intact"),
        TRACK("Track bed", "Face down on a train · full blocks support the rails, half blocks finish sloping shoulders"),
        TREE("Fell trees", "Face a trunk or its roots · allow space for the whole tree"),
        REPLANT("Replant trees", "Fell a tree and use a matching sapling from cargo"),
        PRUNE("Prune", "Trim individual leaf blocks without cutting trunks"),
        PRINT("Print", "Load the pinned Blueprint and matching blocks in cargo"),
        AUTO("Automatic", "Plant seed packets on farmland or place simple blocks on solid ground"),
        BUILD("Build", "Set one supported building block from a Mobile Chest"),
        PLANT("Plant", "Sow seed packets or plant saplings in suitable soil"),
        DRESS("Fertilize", "Use Field Dressing for crops or Tree Dressing for saplings"),
        WATER("Water", "Supply 250 mB of water from a Mobile Tank per dry plot"),
        FEED("Supply", "Deliver one matching item to an adjacent input"),
        USE("Use", "Operate a control empty or use a matching supply from cargo"),
        STRIKE("Strike", "Swing a matching tool or melee weapon from cargo and return it after contact");

        boolean cutsTunnel() { return this == PAVE || this == TUNNEL; }

        final String title;
        final String hint;

        Mode(String title, String hint) {
            this.title = title;
            this.hint = hint;
        }
    }

    private static final List<Mode> PLOUGH_MODES = List.of(Mode.TILL, Mode.SWEEP, Mode.STRIP);
    private static final List<Mode> ROLLER_MODES = List.of(Mode.PAVE, Mode.FILL, Mode.LEVEL, Mode.BANK, Mode.TUNNEL, Mode.TRACK);
    private static final List<Mode> SAW_MODES = List.of(Mode.TREE, Mode.REPLANT, Mode.PRUNE);
    private static final List<Mode> DEPLOYER_MODES = List.of(Mode.AUTO, Mode.BUILD, Mode.PLANT, Mode.DRESS, Mode.WATER, Mode.FEED, Mode.USE, Mode.STRIKE);

    private static List<Mode> modes(String name) {
        return switch (name) {
            case PLOUGH -> PLOUGH_MODES;
            case ROLLER -> ROLLER_MODES;
            case SAW -> SAW_MODES;
            case DEPLOYER -> DEPLOYER_MODES;
            default -> List.of();
        };
    }

    static boolean configurable(String name) {
        return !modes(name).isEmpty();
    }

    Mode mode(String name) {
        if (DEPLOYER.equals(name) && Mode.PRINT.name().equals(operation)) return Mode.PRINT;
        var options = modes(name);
        for (Mode choice : options) {
            if (choice.name().equals(operation)) return choice;
        }
        return options.getFirst();
    }

    /** Only the explicit operation, reach and sample can leave the head. A print job stays with its owner. */
    @Nullable int[] preset(String name) {
        if (!configurable(name) || mode(name) == Mode.PRINT) return null;
        return (mode(name).name() + "/" + (extended ? "2" : "1") + "/" + sample).chars().toArray();
    }

    @Nullable static ToolSettings parse(String name, int[] data) {
        if (data == null || data.length < 4 || data.length > 224) return null;
        for (int code : data) if (code < 32 || code > 126) return null;
        String[] fields = new String(data, 0, data.length).split("/", -1);
        if (fields.length != 3 || !fields[1].equals("1") && !(DEPLOYER.equals(name) && fields[1].equals("2"))) return null;
        var settings = new ToolSettings(fields[0], "", fields[1].equals("2"));
        if (modes(name).stream().noneMatch(mode -> mode.name().equals(fields[0]))) return null;
        if (fields[2].isEmpty()) return settings;
        if (!ROLLER.equals(name) && !DEPLOYER.equals(name) || fields[2].length() > 192
            || Item.getAssetMap().getAsset(fields[2]) == null) return null;
        var picked = WorkshopSupply.sample(name, settings, new ItemStack(fields[2]));
        return picked != null && picked.operation.equals(settings.operation) ? picked : null;
    }

    ToolSettings next(String name) {
        List<Mode> options = modes(name);
        Mode choice = options.get((options.indexOf(mode(name)) + 1) % options.size());
        var next = new ToolSettings(choice.name(), "", extended);
        // A print pin belongs to one job. Ordinary samples can stay if the new mode can actually use them.
        if (sample.isEmpty() || mode(name) == Mode.PRINT || Item.getAssetMap().getAsset(sample) == null) return next;
        var picked = WorkshopSupply.sample(name, next, new ItemStack(sample));
        return picked != null && picked.mode(name) == choice ? picked : next;
    }

    ToolSettings withMode(String value) { return new ToolSettings(value, sample, extended, drawing, operator); }
    ToolSettings withSample(String value) { return new ToolSettings(operation, value, extended, drawing, operator); }
    ToolSettings withReach(boolean value) { return new ToolSettings(operation, sample, value, drawing, operator); }
    ToolSettings withDrawing(String value) { return new ToolSettings(operation, sample, extended, MobileDrawing.load(value), operator); }
    ToolSettings withOperator(UUID value) { return new ToolSettings(operation, sample, extended, drawing, value); }

    boolean accepts(String id) { return sample.isEmpty() || id.equals(sample); }

    String describe(String name) {
        return mode(name).title + (DEPLOYER.equals(name) ? " · reach " + (extended ? 2 : 1) : "")
            + (sample.isEmpty() ? "" : " · " + sample.replace('_', ' '));
    }

    static String controls(String name) {
        return switch (name) {
            case DEPLOYER -> "F mode · F with sample to filter · crouch + F reach";
            case ROLLER -> "F mode · F with paving sample to lock or clear it";
            default -> "F changes mode";
        };
    }
}
