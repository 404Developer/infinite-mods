package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Two deliberate actions. Clicking a support previews, Deploy submits the displayed offer once. */
public final class ColumnPage extends BlockScreen {
    private final ReturnTrip.Slot hand;
    private final ItemStack held;
    private final long pos;
    private ColumnOrder preview;
    private String notice = "";

    private ColumnPage(Carry carry, Vector3i block) {
        super(carry.player(), carry.world(), block, "Pages/Infinite/Stowage_Column.ui");
        hand = carry.hand();
        held = hand.get();
        pos = pack(x, y, z);
    }

    public static ColumnPage open(World world, PlayerRef player, Vector3i block) {
        var carry = Carry.of(world, player);
        if (carry == null || block == null || ColumnCase.read(carry.hand().get()) == null) return null;
        var page = new ColumnPage(carry, block);
        if (!page.isThere()) return null;
        page.preview = ColumnOrder.place(carry, page.pos);
        return page;
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world, playerRef);
        var support = Blocks.type(world, x, y, z);
        return support != null && !Blocks.isClear(support) && carry != null && hand.equals(carry.hand())
            && hand.get() == held && carry.at().distanceSquared(x + .5, y + .5, z + .5) <= 36
            && Wall.permitted(world, pos, null, playerRef.getUuid());
    }

    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String action) { return true; }
    @Override protected List<String> buttons() { return List.of("Deploy", "Refresh"); }

    @Override protected void show(View view) {
        view.text("#Summary", preview.summary());
        view.text("#Position", "Build upwards from   " + x + ", " + (y + 1) + ", " + z + "   /   original facing");
        view.text("#Notice", !notice.isEmpty() ? notice : preview.error.isEmpty()
            ? "Deploy uses this case. No extra tape needed." : preview.error);
        view.visible("#Deploy", preview.error.isEmpty());
    }

    @Override protected void click(String button) {
        if (!stillViewing() || !isThere()) return;
        var carry = Carry.of(world, playerRef);
        if ("Deploy".equals(button) && preview.error.isEmpty()) {
            if (preview.commit(carry)) close();
            else notice = "Move cancelled. Check the site and refresh.";
        } else if ("Refresh".equals(button)) {
            preview = ColumnOrder.place(carry, pos);
            notice = "";
        }
    }
}
