package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.mobile.ToolSettings.Mode;
import com.hytaleinfinite.kinetic.mobile.WorkshopJobs.Stroke;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.offset;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** A paid cross-section. Each column starts at the ground and is checked again before spending. */
public record RollerBed(WorkshopJobs jobs) {
    private record Column(long top, int depth, String old) {}
    private static int limit() { return KineticSettings.current().rollerDepth(); }

    /** Include the whole possible bank when checking for another train. */
    public static void reach(LongSet reach, long head, Direction way, MobileTool tool) {
        int radius = tool.settings.mode(ROLLER) == Mode.BANK ? limit() : 0;
        for (int side = -radius; side <= radius; side++) {
            for (int below = Math.max(1, Math.abs(side)); below <= limit(); below++)
                reach.add(offset(head, way.dz * side, -below, -way.dx * side));
        }
    }

    @Nullable
    Stroke plan(long pos, Direction face, Mode mode, MobileTool tool) {
        var bed = new ArrayList<Column>();
        String existing = id(jobs.world(), pos);
        if (!jobs.available(pos)) return null;
        if (jobs.block(pos) == BlockType.EMPTY) {
            if (face != Direction.DOWN || !column(bed, pos, limit())) {
                tool.status = "Needs a dry, solid bed within " + limit() + " blocks";
                return null;
            }
        } else if ((mode == Mode.PAVE || mode == Mode.BANK) && WorkshopJobs.STONE.contains(existing)
                && jobs.safeCut(pos, null, false)) {
            bed.add(new Column(pos, 0, existing));
        } else if (mode != Mode.BANK || !WorkshopSupply.floor(jobs, pos)) {
            return null;
        }
        if (mode == Mode.BANK) {
            if (face != Direction.DOWN || jobs.way().dy != 0) return null;
            for (int sign : new int[]{-1, 1}) {
                for (int distance = 1; distance <= limit(); distance++) {
                    int side = sign * distance, drop = distance - 1;
                    long top = offset(pos, jobs.way().dz * side, -drop, -jobs.way().dx * side);
                    // A slope stops when it meets terrain, a protected cell or an unsupported gap.
                    if (!column(bed, top, limit() - drop)) break;
                }
            }
        }
        if (bed.isEmpty()) return null;
        ItemStack material = jobs.freight().extract(1,
            s -> tool.settings.accepts(s.getItemId()) && WorkshopSupply.paving(s), true);
        int needed = 0, deepest = 1;
        for (var col : bed) {
            if (!ItemStack.isEmpty(material) && col.old.equals(material.getItemId())) continue;
            needed += Math.max(1, col.depth);
            deepest = Math.max(deepest, col.depth);
        }
        if (needed == 0) return null;
        if (ItemStack.isEmpty(material) || stock(material, needed) < needed) {
            tool.status = "Supply " + needed + " matching paving blocks";
            return null;
        }
        int count = needed;
        return new Stroke(pos + "/" + material.getItemId() + "/" + bed.hashCode(), deepest * .18,
            () -> lay(bed, material, count));
    }

    private boolean column(List<Column> bed, long pos, int max) {
        int depth = 0;
        long at = pos;
        while (depth < max && jobs.block(at) == BlockType.EMPTY && jobs.clear(at)) {
            at = offset(at, Direction.DOWN);
            depth++;
        }
        if (depth == 0 || !WorkshopSupply.floor(jobs, at)) return false;
        bed.add(new Column(pos, depth, ""));
        return true;
    }

    private boolean lay(List<Column> bed, ItemStack material, int count) {
        if (stock(material, count) < count) return false;
        String block = material.getItemId();
        for (var col : bed) {
            long top = col.top;
            if (col.depth == 0) {
                if (!col.old.equals(id(jobs.world(), top)) || !jobs.safeCut(top, null, false)) return false;
            } else {
                if (!WorkshopSupply.floor(jobs, offset(top, 0, -col.depth, 0))) return false;
                for (int i = 0; i < col.depth; i++) {
                    long at = offset(top, 0, -i, 0);
                    if (jobs.block(at) != BlockType.EMPTY || !jobs.clear(at)) return false;
                }
            }
        }
        boolean changed = false;
        for (var col : bed) {
            if (col.old.equals(block)) continue;
            if (col.depth == 0) {
                if (!WorkshopSupply.spend(jobs, col.top, material, paid -> col.old.equals(id(jobs.world(), col.top))
                        && jobs.safeCut(col.top, null, false) && HoldMove.write(jobs.world(), col.top, block,
                            Blocks.rotationFacing(Direction.UP)))) return changed;
                changed = true;
            }
            for (int i = col.depth - 1; i >= 0; i--) {
                long at = offset(col.top, 0, -i, 0);
                if (!WorkshopSupply.spend(jobs, at, material, paid -> WorkshopSupply.put(jobs, at, block))) return changed;
                changed = true;
            }
        }
        return changed;
    }

    private int stock(ItemStack material, int needed) {
        int total = 0;
        for (var store : jobs.freight().outOf()) {
            for (var item : Containers.stacks(store)) {
                if (item.withQuantity(1).equals(material)) total += item.getQuantity();
                if (total >= needed) return total;
            }
        }
        return total;
    }
}
