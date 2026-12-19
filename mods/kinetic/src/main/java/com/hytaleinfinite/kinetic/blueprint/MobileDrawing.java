package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The tool remembers the operator and a specific pinned layout. The reusable sheet stays in cargo. */
public final class MobileDrawing {
    private final UUID operator;
    private final String key;
    private volatile Index recent;

    private record Index(UUID world, ItemStack sheet, String key, Long2ObjectOpenHashMap<BlueprintPlan.Cell> cells) {}

    private MobileDrawing(UUID operator, String key) {
        this.operator = operator;
        this.key = key;
    }

    public String save() { return operator + "/" + key; }

    @Nullable
    public static MobileDrawing load(String value) {
        if (value == null || value.length() != 101 || value.charAt(36) != '/') return null;
        try {
            return new MobileDrawing(UUID.fromString(value.substring(0, 36)), value.substring(37));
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
        var cells = new Long2ObjectOpenHashMap<BlueprintPlan.Cell>();
        for (var cell : pose.layout(plan).cells()) {
            if (cell.connector() || cell.mount() && !PlanDisplays.secondHalf(cell)) continue;
            var shape = Footprint.of(BlockType.getAssetMap().getAsset(cell.item()), cell.rotation());
            if (shape == null) continue;
            int x = at.x + cell.x(), y = at.y + cell.y(), z = at.z + cell.z();
            long pos = BlockPos.pack(x, y, z);
            if (BlockPos.x(pos) == x && BlockPos.y(pos) == y && BlockPos.z(pos) == z) cells.put(pos, cell);
        }
        return new Index(dimension, sheet, id, cells);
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
        var cell = index.cells.get(pos);
        if (cell == null) return null;
        if (BlockMotion.clear(world, pos) || BlockMotion.printSurface(world, pos) != null) {
            // A pair is indexed by the last operation at this address. The first visit still
            // lays a single half and consumes one item. A later pass can complete it.
            return cell.mount() ? new BlueprintPlan.Cell(cell.x(), cell.y(), cell.z(), cell.item(), cell.rotation()) : cell;
        }
        if (!cell.mount()) return null;
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return PlanDisplays.clear(world, cell, at, false) ? cell : null;
    }

    @Nullable
    public String material(World world, ItemStack sheet, long pos) {
        var cell = cell(world, sheet, pos);
        return cell == null ? null : cell.item();
    }

    public boolean fits(World world, ItemStack sheet, long pos, java.util.function.LongPredicate space) {
        var cell = cell(world, sheet, pos);
        if (cell == null) return false;
        var shape = Footprint.of(BlockType.getAssetMap().getAsset(cell.item()), cell.rotation());
        return shape != null && shape.inside(pos, space);
    }

    public boolean place(World world, ItemStack sheet, long pos, ItemStack paid, BooleanSupplier active) {
        var cell = cell(world, sheet, pos);
        if (cell == null || !new ItemStack(cell.item()).equals(paid)) return false;
        var actor = MachineOwners.player(world, operator);
        if (actor == null) return false;
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var result = BlueprintPlacement.mobile(world, actor, cell, at, sheet, BlockMotion.printSurface(world, pos) != null,
            () -> actor.equals(MachineOwners.player(world, operator)) && active.getAsBoolean());
        // A settings failure still leaves the new block in the world and must consume its supply.
        return result == BlueprintPlacement.Step.PLACED || result == BlueprintPlacement.Step.SETTINGS;
    }
}
