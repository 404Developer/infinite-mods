package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.gadgets.PrinterEdit;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A rigid furnishing has one paid anchor. The other occupied cells are engine-owned fillers. */
record Footprint(int left, int right, int top, int back, int front) {
    private static final Footprint ONE = new Footprint(0, 0, 0, 0, 0);

    @Nullable static Footprint of(BlueprintPlan.Cell cell) {
        return cell.water() ? ONE : of(BlockType.getAssetMap().getAsset(cell.item()), cell.rotation());
    }

    @Nullable static Footprint of(BlockType type, RotationTuple rotation) {
        return shape(type, rotation, false);
    }

    /** Live placement creates a new component from a real item. Nothing is copied from the original. */
    @Nullable static Footprint live(BlockType type, RotationTuple rotation) {
        return shape(type, rotation, true);
    }

    @Nullable private static Footprint shape(BlockType type, RotationTuple rotation, boolean live) {
        if (type == null) return null;
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (boxes == null) return null;
        if (!boxes.protrudesUnitBox()) return ONE;
        if (type.getVariantRotation() != VariantRotation.NESW || rotation.pitch() != Rotation.None
                || rotation.roll() != Rotation.None) return null;
        if (!live && !BlueprintMaterials.furnishing(type) && (type.getBlockEntity() != null
                || type.getState() != null && !type.getState().getStateNames().isEmpty()
                || type.getConnectedBlockRuleSet() != null
                || type.getInteractions() != null && !type.getInteractions().isEmpty())) return null;
        var offsets = new HashSet<Vector3i>();
        offsets.add(new Vector3i());
        FillerBlockUtil.forEachFillerBlock(boxes.get(rotation.index()),
            (dx, dy, dz) -> offsets.add(new Vector3i(dx, dy, dz)));
        if (offsets.size() < 2 || offsets.size() > 64) return null;
        int l = 0, r = 0, t = 0, b = 0, f = 0;
        for (var at : offsets) {
            if (at.y < 0) return null;
            l = Math.min(l, at.x);
            r = Math.max(r, at.x);
            t = Math.max(t, at.y);
            b = Math.min(b, at.z);
            f = Math.max(f, at.z);
        }
        if ((r - l + 1) * (f - b + 1) * (t + 1) != offsets.size()) return null;
        return new Footprint(l, r, t, b, f);
    }

    boolean single() { return this == ONE; }

    @FunctionalInterface private interface Test { boolean check(int dx, int dy, int dz); }
    boolean inside(long pos, java.util.function.LongPredicate allowed) {
        return all((dx, dy, dz) -> allowed.test(BlockPos.offset(pos, dx, dy, dz)));
    }

    private boolean all(Test test) {
        for (int y = 0; y <= top; y++) for (int z = back; z <= front; z++) for (int x = left; x <= right; x++) {
            if (!test.check(x, y, z)) return false;
        }
        return true;
    }

    /** Also validate imported scrolls. A second anchor may never occupy a filler, even on a later layer. */
    static boolean valid(int w, int h, int d, List<BlueprintPlan.Cell> cells) {
        if (cells.stream().anyMatch(cell -> PlanBelts.marked(cell) || PlanDisplays.marked(cell)
                || PlanWires.SURFACE.equals(cell.item()))) {
            cells = new java.util.ArrayList<>(cells);
            if (!PlanBelts.expand(cells, 1) || !PlanDisplays.expand(cells, 1)
                    || PlanWires.expand(cells, 1, List.of()) == null) return false;
            if (cells.stream().map(BlueprintPlan.Cell::item).distinct().count() > BlueprintPlan.MATERIALS) return false;
        }
        return occupied(w, h, d, cells) != null;
    }

    @Nullable
    static LongOpenHashSet occupied(int w, int h, int d, List<BlueprintPlan.Cell> cells) {
        var used = new LongOpenHashSet(cells.size());
        for (var cell : cells) {
            if (cell.mount() && !PlanWires.first(cell)) continue;
            if (cell.connector()) {
                if (!cell.belt().reserve(used, w, d)) return null;
                continue;
            }
            var fp = of(cell);
            if (fp == null || !fp.all((dx, dy, dz) -> {
                int x = cell.x() + dx, y = cell.y() + dy, z = cell.z() + dz;
                if (x < 0 || x >= w || y < 0 || y >= h || z < 0 || z >= d) return false;
                return used.add(((long) y * d + z) * w + x);
            })) return null;
        }
        return used;
    }

    boolean complete(World world, int x, int y, int z) {
        long base = BlockPos.pack(x, y, z);
        if (single()) return Blocks.origin(world, x, y, z) == base;
        return all((dx, dy, dz) -> BlueprintPlan.loaded(world, x + dx, y + dy, z + dz)
            && Blocks.origin(world, x + dx, y + dy, z + dz) == base);
    }

    boolean clear(World world, int x, int y, int z, BlockType block, RotationTuple rotation, boolean support) {
        if (single()) return true;
        return all((dx, dy, dz) -> {
            if (!BlueprintPlan.loaded(world, x + dx, y + dy, z + dz)) return false;
            long pos = BlockPos.pack(x + dx, y + dy, z + dz);
            if (support && dy == 0 && !BlueprintMaterials.furnishing(block) && block.hasSupport() && !block.shouldIgnoreSupportWhenPlaced()
                    && !BlockMotion.canStand(world, pos, block, rotation)) return false;
            if (dx == 0 && dy == 0 && dz == 0) return true;
            var cell = PrinterEdit.prepare(world, pos, block.getId(), rotation, false);
            return cell != null && cell.allowed(world);
        });
    }

    /** A reflection reverses the local right axis. Re-anchor the mirrored rectangle by its bounds. */
    static BlueprintPlan.Cell reflect(BlueprintPlan.Cell original, BlueprintPlan.Cell copy, int axis) {
        if (original.water()) return copy;
        var type = BlockType.getAssetMap().getAsset(original.item());
        var before = live(type, original.rotation());
        if (before == null || before.single()) return copy;
        var after = live(type, copy.rotation());
        if (after == null) return copy;
        int dx = (axis == 1 ? -before.right : before.left) - after.left;
        int dz = (axis == 2 ? -before.front : before.back) - after.back;
        int dy = axis == 3 ? -before.top : 0;
        return new BlueprintPlan.Cell(copy.x() + dx, copy.y() + dy, copy.z() + dz,
            copy.item(), copy.rotation(), copy.settings());
    }
}
