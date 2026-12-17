package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Choose an absolute direction, then revalidate the physical wrench action on the world tick. */
public final class WrenchPage extends BlockScreen {
    public static final String ID = "Kinetic_Wrench_Wheel";
    private static final List<String> DIRECTIONS = List.of("NORTH", "SOUTH", "WEST", "EAST", "UP", "DOWN");
    private final GadgetHand hand;
    private final ToolPlan.Block anchor;
    private boolean picked;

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

    @Override protected void show(@Nonnull View view) {
        view.text("#Part", GadgetSettings.name(anchor.id()));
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
