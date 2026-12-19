package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.blueprint.BlueprintGhosts;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Choose an absolute direction, then revalidate the physical wrench action on the world tick. */
public final class WrenchPage extends BlockScreen implements BlueprintGhosts.Tool {
    public static final String ID = "Kinetic_Wrench_Wheel";
    private static final List<String> DIRECTIONS = List.of("NORTH", "SOUTH", "WEST", "EAST", "UP", "DOWN");
    private final GadgetHand hand;
    private final ToolPlan.Block anchor;
    private boolean picked, shortcut, released;
    @Nullable private String hovered;

    /** The toolbox shortcut opens the direction wheel first when a wrench is aimed at a turnable part. */
    public static boolean shortcut(World world, PlayerRef player, Ref<EntityStore> actor, InputActionTrigger trigger) {
        if (!actor.equals(WorkshopKit.live(world, player))) return false;
        var pages = actor.getStore().getComponent(actor, Player.getComponentType()).getPageManager();
        if (pages.getCustomPage() instanceof WrenchPage page && page.shortcut) {
            if (trigger == InputActionTrigger.Completed) page.released = true;
            if (trigger == InputActionTrigger.Canceled) page.shortcut = false;
            return true;
        }
        if (trigger != InputActionTrigger.Started || pages.getCustomPage() != null) return false;
        var hand = GadgetHand.read(world, player);
        if (hand == null || !WrenchInteraction.ID.equals(hand.tool().getItemId())) return false;
        var at = WorkshopAim.find(world, actor, 8);
        var page = at == null ? null : open(player, world, at);
        if (page == null) return false;
        page.shortcut = true;
        pages.openCustomPage(actor, actor.getStore(), page);
        return true;
    }

    private WrenchPage(GadgetHand hand, Vector3i at, ToolPlan.Block anchor) {
        super(hand.player(), hand.world(), at, "Pages/Infinite/Kinetic_Wrench_Wheel.ui");
        this.hand = hand;
        this.anchor = anchor;
    }

    @Nullable static WrenchPage open(PlayerRef player, World world, Vector3i at) {
        var hand = GadgetHand.read(world, player);
        if (hand == null || hand.crouch() || !WrenchInteraction.ID.equals(hand.tool().getItemId())) return null;
        var aim = hand.aim(at);
        var block = aim == null ? null : ToolPlan.block(world, aim.pos());
        if (block == null || block.empty() || WrenchParts.orient(block, Direction.NORTH) == null) return null;
        return new WrenchPage(hand, at, block);
    }

    @Override protected boolean isThere() {
        return !picked && hand.valid() && anchor.equals(ToolPlan.block(world, BlockPos.pack(x, y, z)))
            && GadgetHand.visible(world, hand.ref(), new Vector3i(x, y, z));
    }

    @Override @Nonnull protected List<String> buttons() { return DIRECTIONS; }

    @Override @Nonnull protected List<String> hoverButtons() { return DIRECTIONS; }

    @Override protected void hover(@Nonnull String button, boolean entered) {
        if (entered && WrenchParts.orient(anchor, Direction.valueOf(button)) != null) hovered = button;
        else if (button.equals(hovered)) hovered = null;
    }

    @Override @Nullable public BlueprintGhosts.Preview preview() {
        if (hovered == null || picked || !isThere()) return null;
        var rotation = WrenchParts.orient(anchor, Direction.valueOf(hovered));
        return rotation == null ? null : new BlueprintGhosts.Preview(x, y, z, anchor.id(), rotation);
    }

    @Override protected void showLive(@Nonnull View view) {
        // Process release after all pointer events received in this tick, including a final exit.
        if (shortcut && released) {
            shortcut = false;
            if (hovered != null) click(hovered);
        }
        var labels = new KineticText(playerRef);
        view.text("#Choice", hovered == null ? "" : labels.ui("face." + hovered));
        view.text("#Hint", labels.ui(shortcut ? "tools.shortcut" : "tools.hover"));
    }

    @Override protected void show(@Nonnull View view) {
        view.text("#Part", GadgetSettings.name(anchor.id(), playerRef.getLanguage()));
        boolean axial = WrenchParts.orient(anchor, Direction.UP) != null;
        view.visible("#UP", axial);
        view.visible("#DOWN", axial);
        view.visible("#Level", !axial);
    }

    @Override protected void click(@Nonnull String button) {
        if (!DIRECTIONS.contains(button)) return;
        Direction choice = Direction.valueOf(button);
        var rotation = WrenchParts.orient(anchor, choice);
        if (rotation == null) return;
        picked = rotation.equals(anchor.rotation()) || Gadgets.enqueue(hand, new Vector3i(x, y, z), true, choice);
    }
}
