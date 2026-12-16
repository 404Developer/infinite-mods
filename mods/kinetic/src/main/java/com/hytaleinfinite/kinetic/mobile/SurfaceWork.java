package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mobile.ToolSettings.Mode;
import com.hytaleinfinite.kinetic.mobile.WorkshopJobs.Stroke;
import java.util.Set;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** A blade works its own lane. A drum builds up from firm ground, never across a bottomless gap. */
record SurfaceWork(WorkshopJobs jobs) {
    private static final int FILL_LIMIT = 4;
    private static final Set<String> EARTH = Set.of("Soil_Dirt", "Soil_Grass", "Soil_Clay", "Soil_Gravel", "Soil_Sand");

    private boolean brush(long pos) {
        String id = id(jobs.world(), pos);
        return (id.startsWith("Plant_Grass_") || id.startsWith("Plant_Fern_") || id.startsWith("Plant_Bush_")
            || id.equals("Soil_Snow") || id.equals("Soil_Snow_Half"))
            && jobs.block(pos).getFarming() == null && jobs.safeCut(pos, null, true);
    }

    boolean canClear(String head, Direction forward, long next, Mode mode) {
        if (PLOUGH.equals(head) && forward == jobs.way()) {
            return brush(next) || mode == Mode.STRIP && EARTH.contains(id(jobs.world(), next))
                && jobs.safeCut(next, null, false);
        }
        return ROLLER.equals(head) && mode == Mode.LEVEL && forward == Direction.DOWN && jobs.way().dy == 0
            && WorkshopJobs.STONE.contains(id(jobs.world(), next)) && jobs.safeCut(next, null, false);
    }

    @Nullable
    Stroke plan(long head, String name, Direction forward, MobileTool tool, boolean end) {
        Direction way = jobs.way();
        if (forward == way.opposite()) return null;
        Mode mode = tool.settings.mode(name);
        boolean plough = PLOUGH.equals(name);
        long face = BlockPos.offset(head, forward);
        long next = BlockPos.offset(head, way);
        Stroke clear = null;
        if (!end && jobs.available(next) && canClear(name, forward, next, mode)) {
            clear = jobs.gather(next, tool, false);
        } else if (plough && forward.axis() != way.axis() && jobs.available(face)
            && (brush(face) || mode == Mode.STRIP && EARTH.contains(id(jobs.world(), face))
            && jobs.safeCut(face, null, false))) {
            clear = jobs.gather(face, tool, false);
        }
        Stroke ground = null;
        if (jobs.world().getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) {
            if (plough && mode == Mode.TILL && way.dy == 0 && forward != Direction.UP) {
                ground = till(BlockPos.offset(head, Direction.DOWN));
            } else if (!plough && forward.axis() != way.axis()) {
                ground = road(face, forward, mode, tool);
            }
        }
        if (clear == null) return ground;
        if (ground == null) return clear;
        // The forward cut must complete before work proceeds beneath the carriage.
        Stroke cut = clear, bed = ground;
        return new Stroke(cut.key() + "/" + bed.key(), cut.seconds() + bed.seconds(), () -> {
            if (!cut.action().getAsBoolean()) return false;
            bed.action().getAsBoolean();
            return true;
        });
    }

    @Nullable
    private Stroke till(long pos) {
        String soil = id(jobs.world(), pos);
        if (!("Soil_Dirt".equals(soil) || "Soil_Grass".equals(soil)) || !jobs.safeCut(pos, null, false)) return null;
        return new Stroke(pos + "/hoe/" + soil, .15, () -> soil.equals(id(jobs.world(), pos))
            && jobs.safeCut(pos, null, false) && replace(pos, "Soil_Dirt_Tilled"));
    }

    /** An in-place conversion consumes the old surface. Only excavation gives a drop. */
    private boolean replace(long pos, String target) {
        return HoldMove.write(jobs.world(), pos, target, Blocks.rotationFacing(Direction.UP));
    }

    @Nullable
    private Stroke road(long pos, Direction face, Mode mode, MobileTool tool) {
        if (!jobs.available(pos)) return null;
        boolean empty = jobs.block(pos) == BlockType.EMPTY;
        String existing = id(jobs.world(), pos);
        if (!empty && (mode != Mode.PAVE || !WorkshopJobs.STONE.contains(existing)
            || !jobs.safeCut(pos, null, false))) return null;
        int depth = 0;
        long foundation = pos;
        if (empty) {
            if (face != Direction.DOWN) return null;
            while (depth < FILL_LIMIT && jobs.clear(foundation)) {
                foundation = BlockPos.offset(foundation, Direction.DOWN);
                depth++;
            }
            if (depth == 0 || !WorkshopSupply.floor(jobs, foundation)) {
                tool.status = "Needs a dry, solid bed within four blocks";
                return null;
            }
        }
        int count = Math.max(1, depth);
        ItemStack material = jobs.freight().extract(1,
            s -> tool.settings.accepts(s.getItemId()) && WorkshopSupply.paving(s), true);
        if (ItemStack.isEmpty(material) || stock(material) < count) {
            tool.status = "Supply " + count + " matching paving blocks";
            return null;
        }
        String id = material.getItemId();
        if (id.equals(existing)) return null;
        return new Stroke(pos + "/" + existing + "/" + id + "/" + depth, count * .18, () -> {
            if (!empty) {
                return existing.equals(id(jobs.world(), pos)) && jobs.safeCut(pos, null, false)
                    && WorkshopSupply.spend(jobs, pos, material, paid -> replace(pos, id));
            }
            // Validate the whole column before spending anything. Debit one real block per successful cell.
            if (stock(material) < count || !WorkshopSupply.floor(jobs, BlockPos.offset(pos, 0, -count, 0))) return false;
            for (int i = 0; i < count; i++) {
                if (!jobs.clear(BlockPos.offset(pos, 0, -i, 0))) return false;
            }
            for (int i = count - 1; i >= 0; i--) {
                long target = BlockPos.offset(pos, 0, -i, 0);
                if (!WorkshopSupply.spend(jobs, target, material, paid -> WorkshopSupply.put(jobs, target, id))) return i < count - 1;
            }
            return true;
        });
    }

    private int stock(ItemStack material) {
        int total = 0;
        for (var store : jobs.freight().outOf()) {
            for (var item : Containers.stacks(store)) {
                if (item.withQuantity(1).equals(material)) total += item.getQuantity();
                if (total >= FILL_LIMIT) return total;
            }
        }
        return total;
    }
}
