package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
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
import com.hypixel.hytale.protocol.packets.world.ServerSetBlock;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.gadgets.DriveFittings;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3i;

/** One client-local model preview per viewer. No temporary blocks, entities or world edits. */
public final class BlueprintGhosts implements Resource<EntityStore> {
    /** An open tool can use the same private projection channel as a drawing. */
    public interface Tool {
        @Nullable Preview preview();
    }
    public record Preview(int x, int y, int z, String item, RotationTuple rotation) { }


    static ResourceType<EntityStore, BlueprintGhosts> type;
    private static final int WHITE = 0xffffff;
    private final Map<PlayerRef, BlueprintPreview> requests = new HashMap<>();
    private final Map<PlayerRef, Projection> visible = new HashMap<>();
    private final Map<PlayerRef, LongOpenHashSet> driveClicks = new HashMap<>();

    /** A gear mesh or the end of a shaft can be several cells from the cursor. */
    public static void placingDrive(Store<EntityStore> store, PlayerRef builder, Vector3i cursor) {
        store.getResource(type).driveClicks.computeIfAbsent(builder, ignored -> new LongOpenHashSet())
            .add(BlockPos.pack(cursor.x, cursor.y, cursor.z));
    }

    /** Resolve after placement and permission checks. A second click can already have filled this cell. */
    private static void correct(World world, PlayerRef viewer, LongOpenHashSet cells) {
        var chunks = world.getChunkStore();
        var it = cells.iterator();
        while (it.hasNext()) {
            long pos = it.nextLong();
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            if (!viewer.getChunkTracker().isLoaded(chunks, ChunkUtil.chunkCoordinate(x),
                    ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z))) continue;
            var section = Blocks.section(world, x, y, z);
            if (section != null) viewer.getPacketHandler().writeNoCache(new ServerSetBlock(chunks.getNetworkId(),
                x, y, z, section.get(x, y, z), (short) section.getFiller(x, y, z), (byte) section.getRotationIndex(x, y, z)));
        }
    }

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
        @Nullable FluidChange[] fluids;
        @Nullable BlueprintPose pose;
        @Nullable Preview tool;
        long nextAim;
        long nextMark;

        private boolean part(PlayerRef viewer, @Nullable Preview current) {
            if (current == null) return false;
            if (current.equals(tool)) return true;
            var cell = new BlueprintPlan.Cell(0, 0, 0, current.item, current.rotation);
            held = null;
            tool = current;
            return show(viewer, new BlueprintPlan(1, 1, 1, List.of(cell), List.of()),
                new Vector3i(current.x, current.y, current.z));
        }

        boolean refresh(World world, PlayerRef viewer, @Nullable BlueprintPreview job) {
            var ref = BlueprintPreview.owner(world, viewer);
            if (ref == null) return false;
            var body = ref.getStore().getComponent(ref, Player.getComponentType());
            var options = KineticSettings.current();
            var page = body == null ? null : body.getPageManager().getCustomPage();
            if (page instanceof Tool menu) return options.blueprintGhosts() && part(viewer, menu.preview());
            if (job != null) {
                held = null;
                tool = null;
                return options.blueprintGhosts() && show(viewer, job.layout, job.targetOrigin());
            }
            var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            int slot = bar == null ? -1 : bar.getActiveSlot();
            if (slot < 0 || slot >= bar.getInventory().getCapacity()) return false;
            var item = bar.getInventory().getItemStack((short) slot);
            if (ItemStack.isEmpty(item)) return false;
            if (!BlueprintPlan.ITEM.equals(item.getItemId())) {
                if (!options.placementPreviews() || page != null || options.placementRange() == 0) return false;
                long now = world.getTick();
                if (tool != null && tool.item.equals(item.getItemId()) && now < nextAim) return true;
                nextAim = now + Math.max(1, world.getTps() / 10);
                boolean mark = now >= nextMark;
                if (mark) nextMark = now + Math.max(1, world.getTps() / 3);
                return part(viewer, DriveFittings.preview(world, viewer, mark));
            }
            if (!options.blueprintGhosts()) return false;
            tool = null;
            boolean changed = held == null || !item.equals(held);
            if (!changed && world.getTick() < nextAim) return true;
            var selected = plan;
            if (changed) {
                var source = BlueprintPlan.read(item);
                if (source == null) {
                    var box = SurveyBox.read(world, item);
                    if (box != null) box.outline(world, viewer, ref, item, page instanceof ScrollPage);
                    else if (SurveyInteraction.blank(item)) SurveyBox.outlineAim(world, viewer, ref, item);
                    return false;
                }
                pose = BlueprintPose.read(world, item);
                selected = pose.layout(source);
            }
            if (pose == null || selected == null) return false;
            nextAim = world.getTick() + 5 + selected.cells().size() / 512;
            held = item;
            var target = pose.target(world, ref, selected);
            if (target == null || !BlueprintPose.inRange(world, ref, target)) return false;
            return show(viewer, selected, target);
        }

        boolean show(PlayerRef viewer, BlueprintPlan drawing, Vector3i at) {
            if (plan == drawing && at.equals(origin)) return true;
            if (drawing != plan) {
                var cells = drawing.cells();
                var changes = new java.util.ArrayList<BlockChange>(cells.size());
                var sources = new java.util.ArrayList<FluidChange>();
                var palette = new HashMap<String, Integer>();
                var pairs = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
                for (var cell : cells) if (PlanDisplays.secondHalf(cell)) {
                    pairs.add(BlockPos.pack(cell.x(), cell.y(), cell.z()));
                }
                for (var cell : cells) {
                    if (cell.mount() && !PlanWires.first(cell)) continue;
                    if (cell.water()) {
                        int id = com.hypixel.hytale.server.core.asset.type.fluid.Fluid.getAssetMap().getIndex(cell.item());
                        if (id <= 0) return false;
                        sources.add(new FluidChange(cell.x(), cell.y(), cell.z(), id, (byte) 1));
                        continue;
                    }
                    var part = cell.belt();
                    if (part != null && !part.connector()) continue;
                    int n = part == null ? 1 : part.path().length();
                    for (int i = 0; i < n; i++) {
                        var item = part == null ? cell.item() : part.model(i);
                        if (!pairs.isEmpty() && pairs.contains(BlockPos.pack(cell.x(), cell.y(), cell.z()))) {
                            item = BlockType.getAssetMap().getAsset(item).getBlockForState("Block").getId();
                        }
                        int block = palette.computeIfAbsent(item, id -> BlockType.getAssetMap().getIndex(id));
                        if (block <= 0) return false;
                        int x = cell.x(), y = cell.y(), z = cell.z();
                        if (part != null) {
                            x += i * part.path().dx();
                            y += i * part.path().dy();
                            z += i * part.path().dz();
                        }
                        changes.add(new BlockChange(x, y, z, block, (byte) cell.rotation().index()));
                    }
                }
                plan = drawing;
                blocks = changes.toArray(BlockChange[]::new);
                fluids = sources.toArray(FluidChange[]::new);
            }
            origin = new Vector3i(at);
            viewer.getPacketHandler().writeNoCache(new ShowTriggerVolumePastePrefabPreview(
                new Vector3f(at.x, at.y, at.z), blocks, fluids, new ClipboardEntityChange[0], WHITE, WHITE));
            return true;
        }
    }

    void finish(World world) {
        boolean enabled = KineticSettings.current().blueprintGhosts() || KineticSettings.current().placementPreviews();
        for (var viewer : world.getPlayerRefs()) {
            if (!viewer.isValid()) continue;
            var job = requests.get(viewer);
            var before = visible.get(viewer);
            var clicks = driveClicks.get(viewer);
            if (clicks != null) {
                // Consume the old helper immediately, before its next scheduled aim sample.
                if (before != null && before.tool != null) {
                    viewer.getPacketHandler().writeNoCache(new HideTriggerVolumePastePrefabPreview());
                    visible.remove(viewer);
                    before = null;
                }
                correct(world, viewer, clicks);
                if (job == null) continue;
            }
            if (job == null && before == null && world.getTick() % 5 != 0) continue;
            var next = before == null ? new Projection() : before;
            if (enabled && next.refresh(world, viewer, job)) {
                if (before == null) visible.put(viewer, next);
            } else if (before != null) {
                visible.remove(viewer);
                viewer.getPacketHandler().writeNoCache(new HideTriggerVolumePastePrefabPreview());
            }
        }
        driveClicks.clear();
        requests.clear();
        visible.keySet().removeIf(viewer -> !viewer.isValid() || !world.getPlayerRefs().contains(viewer));
    }
}
