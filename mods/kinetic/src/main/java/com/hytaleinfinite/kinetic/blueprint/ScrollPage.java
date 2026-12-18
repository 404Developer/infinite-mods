package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.ui.HeldItemPage;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Move the preview independently of the printer without changing the recorded geometry. */
public final class ScrollPage extends HeldItemPage {
    public static final String ITEM = BlueprintPlan.ITEM;
    private static final List<String> BUTTONS = List.of("Pin", "Follow", "Rotate", "Mirror", "Move",
        "XMinus", "XPlus", "YMinus", "YPlus", "ZMinus", "ZPlus");
    private final BlueprintPlan plan;
    private BlueprintPose pose;
    private String coords = "";
    private String notice = "";

    private ScrollPage(PlayerRef reader, World world, ItemContainer bar, short slot) {
        super(reader, world, bar, slot, "Kinetic_Drawing");
        plan = BlueprintPlan.read(held);
        pose = BlueprintPose.read(world, held);
    }

    public static boolean open(PlayerRef reader, World world, @Nullable InteractionContext context) {
        return openItem(reader, world, context, ITEM, ScrollPage::new);
    }

    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }
    @Override @Nonnull protected List<String> textFields() { return List.of("Coords"); }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        coords = value.length() <= 42 ? value.strip() : "";
    }

    @Override protected void click(@Nonnull String button) {
        var ref = WorkshopKit.live(world, playerRef);
        if (ref == null || plan == null) return;
        var pos = pose.anchor();
        int turns = pose.turns(), mirror = pose.mirror();
        notice = "";
        switch (button) {
            case "Rotate" -> turns = (turns + 1) & 3;
            case "Mirror" -> mirror = (mirror + 1) & 3;
            case "Follow" -> pos = null;
            case "Move" -> {
                try {
                    var xyz = coords.split("[ ,]+", 4);
                    if (xyz.length != 3) throw new NumberFormatException();
                    pos = new Vector3i(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]));
                } catch (NumberFormatException invalid) {
                    notice = "Enter three whole numbers for X Y Z";
                    return;
                }
            }
            default -> {
                var at = pose.target(world, ref, pose.layout(plan));
                if (at == null) {
                    notice = "Aim at a surface or enter world coordinates";
                    return;
                }
                pos = new Vector3i(at);
                if (!button.equals("Pin")) {
                    int axis = button.charAt(0) - 'X';
                    pos.setComponent(axis, pos.get(axis) + (button.endsWith("Plus") ? 1 : -1));
                }
            }
        }
        if (pos != null && !BlueprintPose.inRange(world, ref, pos)) {
            notice = "Choose a loaded corner within " + BlueprintStation.OFFSET + " on each axis";
            return;
        }
        var next = new BlueprintPose(turns, mirror, pos);
        if (!next.equals(pose) && update(next.write(world, held))) pose = next;
    }

    @Override protected void show(@Nonnull View view) {
        var at = pose.anchor();
        view.text("#Size", plan == null ? "Right-click two corners to draw a plan"
            : pose.layout(plan).dimensions() + "   ·   " + plan.cells().size() + " blocks");
        view.text("#Position", at == null ? "Following aim" : "Pinned at " + BlockPos.toString(BlockPos.pack(at.x, at.y, at.z)));
        view.text("#RotateText", "Turn  ·  " + 90 * pose.turns() + "°");
        view.text("#MirrorText", "Flip  ·  " + List.of("Off", "X", "Z", "X + Z").get(pose.mirror()));
        view.text("#Notice", !notice.isEmpty() ? notice : at == null ? "Pin the preview to keep it still as you move"
            : "At the printer choose Jobs, leave X Y Z empty and click Apply");
    }
}
