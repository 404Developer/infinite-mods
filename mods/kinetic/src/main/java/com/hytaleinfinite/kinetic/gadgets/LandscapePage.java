package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.ui.HeldItemPage;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Change one part of a Creative brush at a time, persisting choices on the active staff. */
public final class LandscapePage extends HeldItemPage {
    public static final String ITEM = "Kinetic_Landscape_Staff";
    private static final List<String> DIMENSIONS = List.of("X", "Y", "Z", "R");
    private static final List<String> BUTTONS = controls();
    private static final List<String> HELP = List.of("Fill only the air inside the brush.",
        "Fill empty cells. Auto starts outside the clicked face.", "Swap existing materials for your sample.",
        "Remove blocks and decorations. No sample needed.", "Add a layer above exposed blocks.",
        "Trim hills and fill low spots to the height you click.");
    private LandscapeBrush brush;

    private static List<String> controls() {
        var names = new ArrayList<>(List.of("Reset"));
        for (int i = 0; i < LandscapeBrush.SHAPES.size(); i++) names.add("Shape" + i);
        for (int i = 0; i < LandscapeBrush.ACTIONS.size(); i++) names.add("Action" + i);
        for (int i = 0; i < LandscapeBrush.PATTERNS.size(); i++) names.add("Pattern" + i);
        for (int i = 0; i < LandscapeBrush.POSITIONS.size(); i++) names.add("Position" + i);
        for (String dim : DIMENSIONS) {
            for (String change : List.of("Less", "More", "Min", "Max")) names.add(dim + change);
        }
        return List.copyOf(names);
    }

    private LandscapePage(PlayerRef reader, World world, ItemContainer bar, short slot) {
        super(reader, world, bar, slot, "Kinetic_Landscape");
        brush = LandscapeBrush.read(held);
    }

    public static boolean use(World world, PlayerRef reader, @Nullable InteractionContext context, boolean primary) {
        var hand = GadgetHand.read(world, reader);
        if (hand == null || !ITEM.equals(hand.tool().getItemId())) return false;
        if (!hand.creative()) {
            hand.tell("The Landscape Staff requires Creative mode.");
            return false;
        }
        return primary ? openItem(reader, world, context, ITEM, LandscapePage::new) : Gadgets.landscape(hand);
    }

    @Override protected boolean isThere() {
        var hand = GadgetHand.read(world, playerRef);
        return hand != null && hand.creative() && super.isThere();
    }

    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }

    @Override protected void click(@Nonnull String button) {
        if (!BUTTONS.contains(button)) return;
        var next = switch (button) {
            case "Reset" -> LandscapeBrush.DEFAULT;
            default -> adjust(button);
        };
        if (!next.equals(brush) && update(next.write(held))) brush = next;
    }

    private LandscapeBrush adjust(String button) {
        int shape = brush.shape(), action = brush.action(), pattern = brush.pattern(), position = brush.position();
        int[] values = {brush.x(), brush.y(), brush.z(), brush.radius()};
        if (button.startsWith("Shape")) shape = button.charAt(5) - '0';
        else if (button.startsWith("Action")) action = button.charAt(6) - '0';
        else if (button.startsWith("Position")) position = button.charAt(8) - '0';
        else if (button.startsWith("Pattern")) pattern = button.charAt(7) - '0';
        else {
            int i = DIMENSIONS.indexOf(button.substring(0, 1));
            int limit = i == 3 ? 10 : 32;
            values[i] = switch (button.substring(1)) {
                case "Min" -> 1;
                case "Max" -> limit;
                case "Less" -> Math.max(1, values[i] - 1);
                default -> Math.min(limit, values[i] + 1);
            };
        }
        return new LandscapeBrush(shape, action, pattern, values[0], values[1], values[2], values[3], position);
    }

    @Override protected void show(@Nonnull View view) {
        view.text("#Summary", brush.label());
        view.visible("#Positions", !brush.connected());
        view.visible("#Connected", brush.connected());
        for (int i = 0; i < LandscapeBrush.POSITIONS.size(); i++) view.visible("#PickPosition" + i, i == brush.position());
        view.text("#Hint", brush.connected() && brush.action() <= LandscapeBrush.PLACE
            ? "Extend connected matching blocks along the clicked face." : HELP.get(brush.action()));
        for (int i = 0; i < LandscapeBrush.SHAPES.size(); i++) view.visible("#PickShape" + i, i == brush.shape());
        for (int i = 0; i < LandscapeBrush.ACTIONS.size(); i++) view.visible("#PickAction" + i, i == brush.action());
        for (int i = 0; i < LandscapeBrush.PATTERNS.size(); i++) view.visible("#PickPattern" + i, i == brush.pattern());
        int[] values = {brush.x(), brush.y(), brush.z(), brush.radius()};
        for (int i = 0; i < DIMENSIONS.size(); i++) {
            String key = DIMENSIONS.get(i);
            boolean used = brush.shape() == LandscapeBrush.BOX ? i != 3 : i == 3 || i == 1 && brush.shape() == LandscapeBrush.CYLINDER;
            view.visible("#Active" + key, used);
            view.text("#Value" + key, Integer.toString(values[i]));
        }
    }

    @Override protected void showLive(@Nonnull View view) {
        var hand = GadgetHand.read(world, playerRef);
        var ink = hand == null ? null : LandscapeStroke.sample(hand);
        view.text("#Material", brush.action() == LandscapeBrush.CLEAR ? "No material required"
            : ink == null ? "Put a building block, plant or decoration in the next slot" : "Next slot   ·   " + GadgetSettings.name(ink.id()));
    }
}
