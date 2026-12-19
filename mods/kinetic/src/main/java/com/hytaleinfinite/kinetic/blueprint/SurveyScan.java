package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.building.Masonry;
import com.hytaleinfinite.kinetic.blueprint.BlueprintPlan.Cell;
import com.hytaleinfinite.kinetic.blueprint.BlueprintPlan.Survey;
import com.hytaleinfinite.kinetic.workshop.ControlNotes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Walk loaded terrain in drawing order. Empty space consumes time but no per-cell memory. */
final class SurveyScan {
    private final int budget = KineticSettings.current().surveyCellsPerTick();
    private final int x0, y0, z0, w, h, d;
    private final List<Cell> cells = new ArrayList<>();
    private final HashSet<String> palette = new HashSet<>();
    private final PlanBelts.Capture belts = new PlanBelts.Capture();
    private final PlanCarriages carriages = new PlanCarriages(this::inside);
    private final long volume;
    private long next;
    private int settingsBytes;
    private long omitted, firstOmission;

    private void omit(long pos) {
        if (omitted++ == 0) firstOmission = pos;
    }

    private boolean inside(long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return x >= x0 && x - x0 < w && y >= y0 && y - y0 < h && z >= z0 && z - z0 < d;
    }

    SurveyScan(Vector3i a, Vector3i b) {
        x0 = Math.min(a.x, b.x);
        y0 = Math.min(a.y, b.y);
        z0 = Math.min(a.z, b.z);
        w = span(a.x, b.x);
        h = span(a.y, b.y);
        d = span(a.z, b.z);
        volume = (long) w * h * d;
    }

    private static int span(int a, int b) {
        long n = Math.abs((long) a - b) + 1;
        return n <= BlueprintPlan.SIDE ? (int) n : 0;
    }

    boolean large() { return volume > budget; }
    int percent() { return volume == 0 ? 0 : (int) (100 * next / volume); }

    /** Null while scanning. Only a complete, validated drawing is written back to an item. */
    @Nullable
    Survey advance(World world) {
        if (volume == 0) return new Survey("bounds");
        if (!world.isInThread() || !BlueprintPlan.loaded(world, x0, y0, z0)
                || !BlueprintPlan.loaded(world, x0 + (w - 1), y0 + (h - 1), z0 + (d - 1))) return new Survey("unloaded");
        long end = Math.min(next + budget, volume);
        for (; next < end; next++) {
            int dx = (int) (next % w), dy = (int) (next / w / d), dz = (int) (next / w % d);
            int x = x0 + dx, y = y0 + dy, z = z0 + dz;
            if (!BlueprintPlan.loaded(world, x, y, z)) return new Survey("unloaded");
            BlockType type = Blocks.type(world, x, y, z);
            if (type == null) return new Survey("unloaded");
            long pos = BlockPos.pack(x, y, z);
            var fluid = Fluids.fluid(world, x, y, z);
            if (fluid != null) {
                if (type == BlockType.EMPTY && PlanWater.available(fluid.getId())
                        && Blocks.origin(world, x, y, z) == pos && Fluids.level(world, x, y, z) > 0) {
                    palette.add(fluid.getId());
                    if (palette.size() > BlueprintPlan.MATERIALS || cells.size() >= BlueprintPlan.MAX_BLOCKS)
                        return new Survey("bounds");
                    cells.add(new Cell(dx, dy, dz, fluid.getId(), RotationTuple.NONE));
                } else omit(pos);
                continue;
            }
            var raised = carriages.pending.isEmpty() ? null : carriages.pending.remove(pos);
            if (raised != null) {
                String id = raised.item();
                if (type != BlockType.EMPTY || !BlueprintPlan.printable(id)) return new Survey(null, "unsupported", pos);
                palette.add(id);
                if (palette.size() > BlueprintPlan.MATERIALS || cells.size() == BlueprintPlan.MAX_BLOCKS) return new Survey("bounds");
                cells.add(new Cell(dx, dy, dz, id, raised.rotation()));
                continue;
            }
            long master = Blocks.origin(world, x, y, z);
            if (master != pos) {
                if (!inside(master) || Blocks.type(world, BlockPos.x(master), BlockPos.y(master), BlockPos.z(master)) == BlockType.EMPTY)
                    omit(pos);
                continue;
            }
            if (type == BlockType.EMPTY) continue;
            var belt = com.hytaleinfinite.kinetic.belt.Belts.at(world, x, y, z);
            if (belt != null) {
                var path = belt.path(world, x, y, z);
                if (path == null || !inside(path.block(0)) || !inside(path.block(path.length() - 1))) {
                    omit(pos);
                    continue;
                }
                if (cells.size() >= BlueprintPlan.MAX_BLOCKS) return new Survey("bounds");
                if (!belts.add(world, cells, belt, x, y, z, dx, dy, dz)) omit(pos);
                continue;
            }
            var base = Masonry.stock(type);
            String id = base == null ? "" : base.getId();
            var rotation = Blocks.rotation(world, x, y, z);
            var footprint = Footprint.of(base, rotation);
            if (footprint == null || !footprint.inside(pos, this::inside)
                    || !palette.contains(id) && !BlueprintPlan.printable(id) || !BlueprintMaterials.readable(world, pos, id)) {
                omit(pos);
                continue;
            }
            String settings;
            if (PlanWires.SURFACE.equals(id)) {
                settings = PlanWires.capture(world, new Vector3i(x, y, z));
            } else if (PlanDisplays.backing(id)) {
                settings = PlanDisplays.capture(world, x, y, z, id, carriages);
            } else if (CraftingPlan.ID.equals(id)) {
                var sheet = CraftingPlan.at(world, x, y, z);
                settings = sheet == null ? null : sheet.drawing();
            } else settings = BlueprintMaterials.machine(id) ? ControlNotes.drawing(world, new Vector3i(x, y, z)) : "";
            if (settings == null) {
                omit(pos);
                continue;
            }
            palette.add(id);
            if (palette.size() > BlueprintPlan.MATERIALS || cells.size() == BlueprintPlan.MAX_BLOCKS) return new Survey("bounds");
            settingsBytes += settings.length();
            if (settingsBytes > BlueprintPlan.NOTES) return new Survey("bounds");
            cells.add(new Cell(dx, dy, dz, id, rotation, settings));
        }
        if (next < volume) return null;
        if (!carriages.pending.isEmpty()) return new Survey(null, "unsupported", carriages.pending.keySet().iterator().nextLong());
        int bytes = belts.finish(cells, palette);
        if (bytes < 0) return new Survey("bounds");
        if (belts.discarded > 0) {
            if (omitted == 0) firstOmission = belts.firstDiscard;
            omitted += belts.discarded;
        }
        if (settingsBytes + bytes > BlueprintPlan.NOTES || palette.size() > BlueprintPlan.MATERIALS) return new Survey("bounds");
        if (cells.isEmpty()) return omitted > 0 ? new Survey(null, "unsupported", firstOmission) : new Survey("empty");
        if (!Footprint.valid(w, h, d, cells)) return new Survey(null, "unsupported", BlockPos.pack(x0, y0, z0));
        var plan = new BlueprintPlan(w, h, d, List.copyOf(cells), PlanBonds.survey(world, cells, x0, y0, z0, carriages));
        try {
            if (BlueprintArchive.pack(plan.drawing()).length > BlueprintArchive.LIMIT) return new Survey("bounds");
        } catch (java.io.IOException invalid) {
            return new Survey("bounds");
        }
        return new Survey(plan, "", firstOmission, omitted);
    }
}
