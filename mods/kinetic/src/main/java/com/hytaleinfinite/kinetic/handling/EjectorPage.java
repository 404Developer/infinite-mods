package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Live controls for an empty spring. Close when a loader takes it over. */
final class EjectorPage extends BlockScreen {
    private static final List<String> BUTTONS = List.of(
        "LoadLessTen", "LoadLess", "LoadMore", "LoadMoreTen",
        "ReachLessTen", "ReachLess", "ReachMore", "ReachMoreTen",
        "RiseLessTen", "RiseLess", "RiseMore", "RiseMoreTen", "Any", "Level");
    private static final int[] STEPS = {-10, -1, 1, 10};
    private final HandlingUnit pad;

    private EjectorPage(PlayerRef player, World world, Vector3i block, HandlingUnit pad) {
        super(player, world, block, "Pages/Infinite/Kinetic_Weighted_Ejector.ui");
        this.pad = pad;
    }

    @Nullable static EjectorPage open(PlayerRef player, World world, Vector3i block) {
        var pad = HandlingUnit.at(world, block.x, block.y, block.z);
        if (pad == null) return null;
        var page = new EjectorPage(player, world, block, pad);
        return page.isThere() ? page : null;
    }

    @Override protected boolean isThere() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
        var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (pose == null || !(pose.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 144)) return false;
        var at = Handling.station(world, x, y, z);
        return at != null && at.unit() == pad && Handling.EJECTOR.equals(at.id()) && pad.contents().isEmpty();
    }

    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }

    @Override protected void show(@Nonnull View view) {
        view.text("#Load", pad.loadLabel());
        view.text("#Reach", Integer.toString(pad.distance));
        view.text("#Rise", (pad.rise > 0 ? "+" : "") + pad.rise);
        view.text("#Landing", BlockPos.toString(Ejector.landing(Handling.station(world, x, y, z))));
    }

    @Override protected void click(@Nonnull String button) {
        int index = BUTTONS.indexOf(button);
        if (index < 0 || !isThere()) return;
        var at = Handling.station(world, x, y, z);
        int change = STEPS[index % STEPS.length];
        if (index < 4 || button.equals("Any")) {
            pad.launchSize = button.equals("Any") ? 0 : Math.clamp(pad.launchSize() + change, 0, HandlingUnit.MAX_LOAD);
            at.save();
            return;
        }
        int reach = Math.clamp(pad.distance + (index < 8 ? change : 0), 1, HandlingUnit.RANGE);
        int rise = button.equals("Level") ? 0
            : Math.clamp(pad.rise + (index >= 8 ? change : 0), -HandlingUnit.RISE, HandlingUnit.RISE);
        Ejector.aim(at, BlockPos.offset(at.pos(), at.front().dx * reach, rise, at.front().dz * reach));
    }
}
