package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.protocol.packets.buildertools.ClipboardEntityChange;
import com.hypixel.hytale.protocol.packets.interface_.BlockChange;
import com.hypixel.hytale.protocol.packets.interface_.FluidChange;
import com.hypixel.hytale.protocol.packets.player.HideTriggerVolumePastePrefabPreview;
import com.hypixel.hytale.protocol.packets.player.ShowTriggerVolumePastePrefabPreview;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3i;

/** One client-local model preview per viewer. No temporary blocks, entities or world edits. */
final class BlueprintGhosts implements Resource<EntityStore> {
    static ResourceType<EntityStore, BlueprintGhosts> type;
    private static final int WHITE = 0xffffff;
    private final Map<PlayerRef, BlueprintPreview> requests = new HashMap<>();
    private final Map<PlayerRef, Projection> visible = new HashMap<>();

    @Override public BlueprintGhosts clone() { return new BlueprintGhosts(); }

    void request(BlueprintPreview job) {
        var previous = requests.get(job.viewer);
        if (previous == null || previous.order < job.order) requests.put(job.viewer, job);
    }

    private static final class Projection {
        @Nullable ItemStack held;
        @Nullable BlueprintPlan plan;
        @Nullable Vector3i origin;
        @Nullable BlockChange[] blocks;
        long nextAim;

        boolean refresh(World world, PlayerRef viewer, @Nullable BlueprintPreview job) {
            var ref = BlueprintPreview.owner(world, viewer);
            if (ref == null) return false;
            if (job != null) {
                held = null;
                return show(viewer, job.layout, job.targetOrigin());
            }
            var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            int slot = bar == null ? -1 : bar.getActiveSlot();
            if (slot < 0 || slot >= bar.getInventory().getCapacity()) return false;
            var item = bar.getInventory().getItemStack((short) slot);
            if (ItemStack.isEmpty(item) || !BlueprintPlan.ITEM.equals(item.getItemId())) return false;
            boolean changed = held == null || !item.equals(held);
            if (!changed && world.getTick() < nextAim) return true;
            nextAim = world.getTick() + 5;
            var selected = changed ? BlueprintPlan.read(item) : plan;
            if (selected == null) return false;
            held = item;
            var aim = WorkshopAim.survey(world, ref, 75);
            if (aim == null) return false;
            var hit = BlockHit.of(world, ref.getStore(), ref, aim);
            if (hit == null) return false;
            var normal = hit.face();
            var target = new Vector3i(aim).add(normal.dx, normal.dy, normal.dz);
            if (normal.dx < 0) target.x -= selected.width() - 1;
            if (normal.dy < 0) target.y -= selected.height() - 1;
            if (normal.dz < 0) target.z -= selected.depth() - 1;
            if (!BlueprintPlan.loaded(world, target.x, target.y, target.z)) return false;
            return show(viewer, selected, target);
        }

        boolean show(PlayerRef viewer, BlueprintPlan drawing, Vector3i at) {
            if (plan == drawing && at.equals(origin)) return true;
            if (drawing != plan) {
                var cells = drawing.cells();
                var changes = new BlockChange[cells.size()];
                var palette = new HashMap<String, Integer>();
                for (int i = 0; i < cells.size(); i++) {
                    var cell = cells.get(i);
                    int block = palette.computeIfAbsent(cell.item(), id -> BlockType.getAssetMap().getIndex(id));
                    if (block <= 0) return false;
                    changes[i] = new BlockChange(cell.x(), cell.y(), cell.z(), block, (byte) cell.rotation().index());
                }
                plan = drawing;
                blocks = changes;
            }
            origin = new Vector3i(at);
            viewer.getPacketHandler().writeNoCache(new ShowTriggerVolumePastePrefabPreview(
                new Vector3f(at.x, at.y, at.z), blocks, new FluidChange[0], new ClipboardEntityChange[0], WHITE, WHITE));
            return true;
        }
    }

    void finish(World world) {
        boolean enabled = KineticSettings.current().blueprintGhosts();
        for (var viewer : world.getPlayerRefs()) {
            if (!viewer.isValid()) continue;
            var job = requests.get(viewer);
            var before = visible.get(viewer);
            if (job == null && before == null && world.getTick() % 5 != 0) continue;
            var next = before == null ? new Projection() : before;
            if (enabled && next.refresh(world, viewer, job)) {
                if (before == null) visible.put(viewer, next);
            } else if (before != null) {
                visible.remove(viewer);
                viewer.getPacketHandler().writeNoCache(new HideTriggerVolumePastePrefabPreview());
            }
        }
        requests.clear();
        visible.keySet().removeIf(viewer -> !viewer.isValid() || !world.getPlayerRefs().contains(viewer));
    }
}
