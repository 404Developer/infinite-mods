package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Keep following one physical chest. A replacement at an old position cannot inherit its page. */
public final class CargoPage extends BlockScreen {
    static final class Location {
        long pos;
        Location(long pos) { this.pos = pos; }
    }

    private final Location location;
    private List<Slot> slots;
    private MobileHold current;

    private CargoPage(PlayerRef player, World world, Vector3i block, Location location) {
        super(player, world, block, "Pages/Infinite/Kinetic_Mobile_Chest.ui");
        this.location = location;
    }

    @Nullable public static CargoPage open(PlayerRef player, World world, Vector3i block) {
        long pos = BlockPos.pack(block.x, block.y, block.z);
        var hold = MobileHold.at(world, pos);
        if (hold == null || hold.tank || hold.inTransit || hold.retired) return null;
        if (hold.viewed == null) hold.viewed = new Location(pos);
        var page = new CargoPage(player, world, block, hold.viewed);
        return page.isThere() ? page : null;
    }

    @Override protected boolean isThere() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
        var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        long pos = location.pos;
        if (pose == null || pose.getPosition().distanceSquared(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5,
            BlockPos.z(pos) + .5) > 144 || ref.getStore().getComponent(ref, DeathComponent.getComponentType()) != null)
            return false;
        var hold = MobileHold.at(world, pos);
        if (hold == null || hold.inTransit || hold.retired || hold.tank || hold.viewed != location) return false;
        if (hold != current) {
            var fresh = new ArrayList<Slot>(hold.slots());
            for (short i = 0; i < hold.slots(); i++) fresh.add(new Slot("Cargo" + i, hold.items, i, stack -> true));
            current = hold;
            slots = List.copyOf(fresh);
        }
        return true;
    }

    @Override protected void inventoryChanged() { MobileWorkshop.changed(world, location.pos); }
    @Override @Nonnull protected List<Slot> slots() { return slots; }
    @Override @Nonnull protected List<String> buttons() { return List.of(); }
    @Override protected void click(@Nonnull String button) {}
    @Override protected void show(@Nonnull View view) {}

    @Override protected void showLive(@Nonnull View view) {
        var stacks = current.contents();
        view.text("#Used", stacks.size() + " / " + current.slots());
        view.text("#Position", BlockPos.toString(location.pos));
    }
}
