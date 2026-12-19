package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.BitSet;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The tool remembers the operator and a specific pinned layout. The reusable sheet stays in cargo. */
public final class MobileDrawing {
    private final UUID operator;
    private final String key;
    private volatile Index recent;

    private final BitSet approved = new BitSet();
    private record Entry(int index, BlueprintPlan.Cell cell) {}
    private record Index(UUID world, ItemStack sheet, String key, BlueprintPlan layout, Vector3i origin,
                         Long2ObjectOpenHashMap<Entry> cells) {}

    private MobileDrawing(UUID operator, String key) {
        this.operator = operator;
        this.key = key;
    }

    public String stamp() { return operator + "/" + key; }

    public synchronized String save() {
        return approved.isEmpty() ? stamp() : stamp() + "/" + PrintOrder.encode(approved);
    }

    @Nullable
    public static MobileDrawing load(String value) {
        if (value == null || value.length() < 101 || value.charAt(36) != '/'
                || value.length() > 101 && value.charAt(101) != '/') return null;
        try {
            var drawing = new MobileDrawing(UUID.fromString(value.substring(0, 36)), value.substring(37, 101));
            if (value.length() > 101) drawing.approved.or(PrintOrder.bits(value.substring(102)));
            return drawing;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    @Nullable
    public static MobileDrawing bind(World world, PlayerRef viewer, ItemStack sheet) {
        if (BlueprintPreview.owner(world, viewer) == null) return null;
        var indexed = index(world, sheet);
        if (indexed == null || indexed.cells.isEmpty()) return null;
        var result = new MobileDrawing(viewer.getUuid(), indexed.key);
        result.recent = indexed;
        return result;
    }

    @Nullable
    private static Index index(World world, ItemStack sheet) {
        var pose = BlueprintPose.read(world, sheet);
        var at = pose.anchor();
        if (at == null) return null;
        var plan = BlueprintPlan.read(sheet);
        if (plan == null) return null;
        var dimension = world.getWorldConfig().getUuid();
        String id = DrawingKey.of(world, at, pose.turns(), pose.mirror(), plan);
        if (id == null) return null;
        var cells = new Long2ObjectOpenHashMap<Entry>();
        var layout = pose.layout(plan);
        for (int i = 0; i < layout.cells().size(); i++) {
            var cell = layout.cells().get(i);
            if (cell.connector() || cell.mount() && !PlanDisplays.secondHalf(cell)) continue;
            var shape = Footprint.of(cell);
            if (shape == null) continue;
            int x = at.x + cell.x(), y = at.y + cell.y(), z = at.z + cell.z();
            long pos = BlockPos.pack(x, y, z);
            if (BlockPos.x(pos) == x && BlockPos.y(pos) == y && BlockPos.z(pos) == z) cells.put(pos, new Entry(i, cell));
        }
        return new Index(dimension, sheet, id, layout, at, cells);
    }

    @Nullable
    private BlueprintPlan.Cell cell(World world, ItemStack sheet, long pos) {
        var index = recent;
        if (index == null || !world.getWorldConfig().getUuid().equals(index.world) || !sheet.equals(index.sheet)) {
            index = index(world, sheet);
            if (index == null) return null;
            recent = index;
        }
        if (!key.equals(index.key)) return null;
        var entry = index.cells.get(pos);
        if (entry == null) return null;
        var cell = entry.cell;
        if (cell.water()) {
            var fluid = Fluids.fluid(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (fluid != null && (!Fluids.isWater(fluid) || Fluids.isSource(fluid))) return null;
        }
        if (BlockMotion.clear(world, pos) || BlockMotion.printSurface(world, pos) != null) {
            // A pair is indexed by the last operation at this address. The first visit still
            // lays a single half and consumes one item. A later pass can complete it.
            return cell.mount() ? new BlueprintPlan.Cell(cell.x(), cell.y(), cell.z(), cell.item(), cell.rotation()) : cell;
        }
        if (!cell.mount()) return null;
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return PlanDisplays.clear(world, cell, at, false) ? cell : null;
    }

    /** A saved approval applies only to a dry, empty site in this exact pinned layout. */
    public void review(World world, PlayerRef viewer, BooleanSupplier current, Runnable changed) {
        var index = recent;
        if (index == null || !key.equals(index.key) || !operator.equals(viewer.getUuid())) return;
        var at = index.origin;
        var job = new BlueprintPreview(viewer, index.layout, at.x, at.y, at.z, BlueprintStation.Mode.STRICT);
        SurveyTasks.review(world, viewer, current, new BooleanSupplier() {
            int next;

            @Override public boolean getAsBoolean() {
                var actor = BlueprintPreview.owner(world, viewer);
                if (actor == null || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return false;
                int budget = Math.min(32, com.hytaleinfinite.kinetic.KineticSettings.current().printerCheckBudget());
                boolean update = false;
                while (next < job.layout.cells().size() && budget-- > 0) {
                    int i = next++;
                    var target = job.target(i);
                    long pos = BlockPos.pack(target.x, target.y, target.z);
                    var entry = index.cells.get(pos);
                    if (entry == null || entry.index != i || entry.cell.mount() || !BlockMotion.clear(world, pos)) continue;
                    boolean allow = BlueprintPlacement.review(world, job, i, actor, index.sheet);
                    if (!current.getAsBoolean() || !actor.equals(BlueprintPreview.owner(world, viewer))) return false;
                    if (allow && BlockMotion.clear(world, pos)) {
                        synchronized (MobileDrawing.this) { approved.set(i); }
                        update = true;
                    }
                }
                if (update) changed.run();
                return next < job.layout.cells().size();
            }
        });
    }

    @Nullable
    public String material(World world, ItemStack sheet, long pos) {
        var cell = cell(world, sheet, pos);
        return cell == null ? null : cell.material();
    }

    public boolean fits(World world, ItemStack sheet, long pos, java.util.function.LongPredicate space) {
        var cell = cell(world, sheet, pos);
        if (cell == null) return false;
        var shape = Footprint.of(cell);
        return shape != null && shape.inside(pos, space);
    }

    public boolean accepts(World world, ItemStack sheet, long pos, ItemStack stack) {
        var cell = cell(world, sheet, pos);
        return cell != null && cell.pays(stack) && BlueprintStation.supply(stack);
    }

    /** Callers without a cargo return path receive the empty container at the stroke. */
    public boolean place(World world, ItemStack sheet, long pos, ItemStack paid, BooleanSupplier active) {
        return place(world, sheet, pos, paid, active, empty -> com.hytaleinfinite.api.item.DroppedItems.scatter(
            world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), java.util.List.of(empty)));
    }

    public boolean place(World world, ItemStack sheet, long pos, ItemStack paid, BooleanSupplier active,
                         java.util.function.Consumer<ItemStack> remainder) {
        var cell = cell(world, sheet, pos);
        if (cell == null || !cell.pays(paid) || paid.getQuantity() != 1) return false;
        var actor = MachineOwners.player(world, operator);
        var entry = recent.cells.get(pos);
        boolean replace = BlockMotion.printSurface(world, pos) != null;
        if (actor == null && (replace || entry.cell.mount() || !approved.get(entry.index))) return false;
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var result = BlueprintPlacement.mobile(world, actor, cell, at, sheet, replace,
            () -> java.util.Objects.equals(actor, MachineOwners.player(world, operator)) && active.getAsBoolean()
                && (!cell.water() || PlanWater.allowed(world, operator, at)));
        if (actor != null && result == BlueprintPlacement.Step.DENIED) {
            synchronized (this) { approved.clear(entry.index); }
        }
        // A settings failure still leaves the new block in the world and must consume its supply.
        if (result != BlueprintPlacement.Step.PLACED && result != BlueprintPlacement.Step.SETTINGS) return false;
        if (cell.water()) {
            remainder.accept(PlanWater.remainder(paid));
        } else if (actor == null) {
            MachineOwners.printed(world, cell.item(), at, operator);
            com.hytaleinfinite.kinetic.freight.StockTuning.printed(world, cell.item(), at, operator);
        }
        return true;
    }
}
