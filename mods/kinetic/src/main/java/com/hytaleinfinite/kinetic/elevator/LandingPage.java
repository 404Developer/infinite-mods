package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import java.util.List;
import java.util.regex.Pattern;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Landing names live on the call contact so that removing a lower floor cannot move a label. */
public final class LandingPage extends BlockScreen {
    static final String ID = "Kinetic_Landing_Name";
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} ._'-]{0,17}");
    private final ElevatorStop contact;
    private final long pos;
    private String expected;
    private String entry;
    private String notice = "Up to 18 characters · Save an empty name to clear";

    static void setup() { BlockScreen.register(ID, LandingPage::open); }

    static String clean(String raw) {
        if (raw == null || raw.length() > 64) return "";
        String name = raw.strip().replaceAll(" +", " ");
        return NAME.matcher(name).matches() ? name : "";
    }

    private LandingPage(PlayerRef player, World world, Vector3i block, ElevatorStop contact) {
        super(player, world, block, "Pages/Infinite/" + ID + ".ui");
        this.contact = contact;
        pos = BlockPos.pack(x, y, z);
        expected = contact.name;
    }

    @Nullable
    public static LandingPage open(PlayerRef player, World world, Vector3i block) {
        var contact = ElevatorStop.at(world, BlockPos.pack(block.x, block.y, block.z));
        if (contact == null) return null;
        var page = new LandingPage(player, world, block, contact);
        return page.isThere() ? page : null;
    }

    @Override protected boolean isThere() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
            || contact != ElevatorStop.at(world, pos) || !Elevators.CONTACT.equals(Elevators.id(world, pos))
            || !contact.name.equals(expected)) return false;
        var store = ref.getStore();
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (pose == null || pose.getPosition().distanceSquared(x + .5, y + .5, z + .5) > 64
            || store.getComponent(ref, DeathComponent.getComponentType()) != null || bar == null
            || bar.getActiveSlot() < 0 || bar.getActiveSlot() >= bar.getInventory().getCapacity()) return false;
        var held = bar.getInventory().getItemStack(bar.getActiveSlot());
        return !ItemStack.isEmpty(held) && RailDispatch.TIMETABLE.equals(held.getItemId());
    }

    @Override @Nonnull protected List<String> buttons() { return List.of("Save"); }
    @Override @Nonnull protected List<String> textFields() { return List.of("Entry"); }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        entry = value.length() > 64 ? null : value;
    }

    @Override protected void click(@Nonnull String button) {
        if (!"Save".equals(button) || !isThere()) return;
        String name = clean(entry);
        if (entry == null || name.isEmpty() && !entry.isBlank()) {
            notice = "Enter a short floor name starting with a letter or number";
            return;
        }
        expected = contact.name = name;
        Elevators.dirty(world, pos);
        notice = name.isEmpty() ? "Floor number restored" : "Floor name saved";
    }

    @Override protected void show(@Nonnull View view) {
        view.text("#Current", expected.isEmpty() ? "Numbered" : expected);
        view.text("#Notice", notice);
    }
}
