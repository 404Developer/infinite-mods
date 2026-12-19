package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mobile.ToolSettings.Mode;
import com.hytaleinfinite.kinetic.mobile.WorkshopJobs.Stroke;
import java.util.Set;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** A plough works the soil. A paving drum clears two cells ahead and lays the road below. */
record SurfaceWork(WorkshopJobs jobs) {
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
        if (!ROLLER.equals(head) || forward != Direction.DOWN || jobs.way().dy != 0) return false;
        if (mode.cutsTunnel()) return jobs.drillable(next);
        return mode == Mode.LEVEL && WorkshopJobs.STONE.contains(id(jobs.world(), next)) && jobs.safeCut(next, null, false);
    }

    @Nullable
    Stroke plan(long head, String name, Direction forward, MobileTool tool, boolean end) {
        Direction way = jobs.way();
        if (forward == way.opposite()) return null;
        Mode mode = tool.settings.mode(name);
        boolean plough = PLOUGH.equals(name);
        long face = BlockPos.offset(head, forward);
        long next = BlockPos.offset(head, way);
        if (!plough && mode == Mode.TRACK) {
            tool.status = "Face down from a wagon to lay a track bed";
            return null;
        }
        Stroke clear = null;
        if (!plough && mode.cutsTunnel()) {
            if (!end && forward == Direction.DOWN && way.dy == 0) clear = tunnel(next, tool);
            if (mode == Mode.TUNNEL) return clear;
        } else if (!end && jobs.available(next) && canClear(name, forward, next, mode)) {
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
                ground = new RollerBed(jobs).plan(face, forward, mode, tool);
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

    /** Check both layers before cutting the roof first. Floor work is a separate part of the stroke. */
    @Nullable
    private Stroke tunnel(long low, MobileTool tool) {
        long high = BlockPos.offset(low, Direction.UP);
        BlockType a = jobs.block(high), b = jobs.block(low);
        if (a == null || b == null || a == BlockType.EMPTY && b == BlockType.EMPTY) return null;
        if (a != BlockType.EMPTY && !jobs.drillable(high) || b != BlockType.EMPTY && !jobs.drillable(low)) return null;
        if (a == BlockType.EMPTY) return jobs.gather(low, tool, false);
        if (b == BlockType.EMPTY) return jobs.gather(high, tool, false);
        var roof = jobs.gather(high, tool, false);
        var lower = jobs.gather(low, tool, false);
        return new Stroke(roof.key() + "/" + lower.key(), roof.seconds() + lower.seconds(), () -> {
            if (!WorkshopDrops.fitsAll(jobs.capacity(), new BlockType[]{a, b})) {
                tool.status = "Fit or empty a Mobile Chest";
                return false;
            }
            return roof.action().getAsBoolean() && jobs.drillable(low) && lower.action().getAsBoolean();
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
}
