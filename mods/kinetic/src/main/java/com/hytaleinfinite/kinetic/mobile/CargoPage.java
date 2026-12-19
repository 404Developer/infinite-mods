package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.glue.MovingUse;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A moving cargo window. Every action resolves the original carrier and the current live slots. */
public final class CargoPage extends BlockScreen {
    static final class Location {
        long pos;
        Location(long pos) { this.pos = pos; }
    }

    /** One manifest per carrier. A retired manifest must return null instead of following a replacement. */
    public interface Manifest {
        @Nullable Vector3d center();
        void changed();
    }

    private record Sheet(@Nullable MobileHold hold, @Nullable Location mobile, @Nullable StorageTransfer.Watch box, int start) {
        long pos() { return box != null ? box.pos() : mobile.pos; }

        @Nullable ItemContainer items(World world) {
            if (box != null) return box.live();
            var source = hold != null ? hold : MobileHold.at(world, mobile.pos);
            if (source == null || source.tank || source.inTransit || source.retired
                || mobile != null && source.viewed != mobile) return null;
            return source.items;
        }
    }

    private final Manifest manifest;
    private final List<Sheet> sheets;
    private final ItemContainer blank = new SimpleItemContainer((short) 1);
    private int page;
    private int displayed;
    private int start;
    private int count;
    private List<Slot> slots;
    private ItemContainer current;

    private CargoPage(PlayerRef player, World world, Vector3i block,
                      @Nullable Manifest manifest, List<Sheet> sheets, int page) {
        super(player, world, block, "Pages/Infinite/Kinetic_Mobile_Chest.ui");
        this.manifest = manifest;
        this.sheets = sheets;
        this.page = page;
    }

    @Nullable public static CargoPage open(PlayerRef player, World world, Vector3i block) {
        long pos = BlockPos.pack(block.x, block.y, block.z);
        var hold = MobileHold.at(world, pos);
        if (hold == null || hold.tank || hold.inTransit || hold.retired) return null;
        if (hold.viewed == null) hold.viewed = new Location(pos);
        var sheets = new ArrayList<Sheet>();
        sheets.add(new Sheet(null, hold.viewed, null, 0));
        for (long part : Bonds.group(world, pos)) {
            if (part == pos) continue;
            var extra = MobileHold.at(world, part);
            if (extra != null) {
                if (extra.tank || extra.inTransit || extra.retired) continue;
                if (extra.viewed == null) extra.viewed = new Location(part);
                sheets.add(new Sheet(null, extra.viewed, null, 0));
                continue;
            }
            var type = Blocks.type(world, BlockPos.x(part), BlockPos.y(part), BlockPos.z(part));
            if (BlockMotion.storageTemplate(type) == null) continue;
            var watch = StorageTransfer.watch(world, part);
            if (watch == null) continue;
            var inventory = watch.live();
            if (inventory == null) continue;
            for (int i = 0; i < inventory.getCapacity(); i += MobileHold.SLOTS)
                sheets.add(new Sheet(null, null, watch, i));
        }
        var page = new CargoPage(player, world, block, null, List.copyOf(sheets), 0);
        return page.isThere() ? page : null;
    }

    /** Bind to the selected wooden box. Its watch moves only with a committed transfer. */
    @Nullable public static CargoPage storage(PlayerRef player, World world, Vector3i block, StorageTransfer.Watch watch) {
        var slots = watch.live();
        if (slots == null || slots.getCapacity() <= 0 || BlockPos.pack(block.x, block.y, block.z) != watch.pos()) return null;
        var sheets = new ArrayList<Sheet>();
        for (int i = 0; i < slots.getCapacity(); i += MobileHold.SLOTS)
            sheets.add(new Sheet(null, null, watch, i));
        var page = new CargoPage(player, world, block, null, List.copyOf(sheets), 0);
        return page.isThere() ? page : null;
    }

    @Nullable public static CargoPage aboard(PlayerRef player, World world, Vector3i block, Manifest manifest,
                                            List<MobileHold> holds, MobileHold first) {
        var sheets = new ArrayList<Sheet>();
        int selected = -1;
        for (var hold : holds) {
            if (hold.tank || hold.slots() <= 0) continue;
            if (hold == first) selected = sheets.size();
            for (int i = 0; i < hold.slots(); i += MobileHold.SLOTS) sheets.add(new Sheet(hold, null, null, i));
        }
        if (selected < 0) return null;
        var page = new CargoPage(player, world, block, manifest, List.copyOf(sheets), selected);
        return page.isThere() ? page : null;
    }

    @Override protected boolean isThere() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
        var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (pose == null || ref.getStore().getComponent(ref, DeathComponent.getComponentType()) != null) return false;
        var sheet = sheets.get(page);
        if (manifest != null) {
            var target = manifest.center();
            if (target == null || !target.isFinite() || pose.getPosition().distanceSquared(target) > 144) return false;
        } else {
            long pos = sheets.getFirst().pos();
            if (!MovingUse.near(world, pos, pose.getPosition()))
                return false;
            if (page != 0 && sheet.pos() != pos) {
                if (sheets.getFirst().items(world) == null) return false;
                boolean connected = false;
                for (long member : Bonds.group(world, pos)) if (member == sheet.pos()) { connected = true; break; }
                if (!connected) return false;
            }
        }
        var items = sheet.items(world);
        if (items == null || sheet.start >= items.getCapacity()) return false;
        if (items != current || start != sheet.start) {
            current = items;
            start = sheet.start;
            count = Math.min(MobileHold.SLOTS, items.getCapacity() - start);
            // Bind the full grid once. Short final rows have no insertion targets.
            var fresh = new ArrayList<Slot>(MobileHold.SLOTS);
            for (int i = 0; i < MobileHold.SLOTS; i++) {
                String grid = "Cargo" + i;
                fresh.add(i < count ? new Slot(grid, items, (short) (start + i), stack -> true)
                    : Slot.output(grid, blank, 0));
            }
            slots = List.copyOf(fresh);
        }
        return true;
    }

    /** A slot click queued before a page turn still refers to the old inventory. */
    @Override protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        return displayed != page;
    }

    @Override protected void inventoryChanged() {
        if (manifest != null) manifest.changed();
        else MobileWorkshop.changed(world, sheets.get(page).pos());
    }

    @Override @Nonnull protected List<Slot> slots() { return slots; }
    @Override @Nonnull protected List<String> buttons() { return List.of("Previous", "Next"); }

    @Override protected void click(@Nonnull String button) {
        if (sheets.size() < 2) return;
        if ("Next".equals(button)) page = (page + 1) % sheets.size();
        else if ("Previous".equals(button)) page = Math.floorMod(page - 1, sheets.size());
    }

    @Override protected void show(@Nonnull View view) {
        boolean canTurn = sheets.size() > 1;
        view.visible("#Previous", canTurn);
        view.visible("#Next", canTurn);
        view.visible("#PageNumber", canTurn);
        view.visible("#MobileTitle", manifest == null);
        view.visible("#TrainTitle", manifest != null);
    }

    @Override protected void showLive(@Nonnull View view) {
        displayed = page;
        view.text("#Used", Containers.stacks(current).size() + " / " + current.getCapacity());
        view.text("#PageNumber", (page + 1) + " / " + sheets.size());
        if (manifest == null) view.text("#Position", BlockPos.toString(sheets.get(page).pos()));
        else view.text("#Position", (start + 1) + " – " + (start + count) + " / " + current.getCapacity());
        for (int i = 0; i < MobileHold.SLOTS; i++) view.visible("#Cargo" + i, i < count);
    }
}
