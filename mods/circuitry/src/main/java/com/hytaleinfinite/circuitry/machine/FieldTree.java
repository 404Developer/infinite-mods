package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import com.hytaleinfinite.circuitry.machine.FieldWork.Job;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A bounded crown rooted at the adjacent trunk. Never follow foliage into neighbouring timber. */
final class FieldTree {
    private static final int LIMIT = 320;
    private static final int RADIUS = 5;
    private static final int HEIGHT = 24;

    private FieldTree() {}

    static boolean leaves(Cell cell) {
        return cell.block().getId().startsWith("Plant_Leaves_");
    }

    private static boolean decoration(World world, Cell cell) {
        var section = Blocks.sectionRef(world, cell.x(), cell.y(), cell.z());
        if (section == null) {
            return true;
        }
        var physics = world.getChunkStore().getStore().getComponent(section, BlockPhysics.getComponentType());
        int mask = ChunkUtil.SIZE_MASK;
        return physics != null && physics.isDeco(cell.x() & mask, cell.y() & mask, cell.z() & mask);
    }

    @Nullable
    static Job plan(World world, Cell root) {
        String log = root.block().getId();
        if (!log.startsWith("Wood_") || !log.endsWith("_Trunk")) {
            return null;
        }
        var ground = Blocks.type(world, root.x(), root.y() - 1, root.z());
        if (ground == null || !ground.getId().startsWith("Soil_")
                || Blocks.type(world, root.x(), root.y() + 1, root.z()) != root.block()) {
            return null;
        }
        String species = log.substring(5, log.length() - "_Trunk".length());
        String branch = "Wood_" + species + "_Branch_";
        var rules = world.getGameplayConfig().getWorldConfig();
        var pending = new ArrayDeque<Cell>();
        var seen = new HashSet<Long>();
        var cuts = new ArrayList<Cell>();
        pending.add(root);
        seen.add(root.pos());
        int foliage = 0;
        while (!pending.isEmpty()) {
            Cell here = pending.removeFirst();
            if (cuts.size() == LIMIT || here.y() - root.y() >= HEIGHT
                    || Math.abs(here.x() - root.x()) > RADIUS || Math.abs(here.z() - root.z()) > RADIUS
                    || !rules.isBlockBreakingAllowed(here.block()) || !FieldWork.plain(world, here)
                    || decoration(world, here)) {
                return null;
            }
            cuts.add(here);
            if (leaves(here)) {
                foliage++;
            }
            for (Direction side : Direction.ALL) {
                long pos = BlockPos.offset(here.pos(), side);
                if (BlockPos.y(pos) < root.y() || !seen.add(pos)) {
                    continue;
                }
                BlockType adjacent = FieldWork.block(world, pos);
                if (adjacent == null) {
                    return null;
                }
                if (adjacent == BlockType.EMPTY) {
                    continue;
                }
                String id = adjacent.getId();
                if (id.equals(log) || id.startsWith(branch)) {
                    // A second rooted trunk, horizontal beam or timber behind the leaves could be a build.
                    if (BlockPos.y(pos) == root.y() || leaves(here) || id.equals(log)
                            && Blocks.rotate(Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)), 0, 1, 0).y == 0) {
                        return null;
                    }
                    pending.addFirst(new Cell(pos, adjacent));
                } else if (id.startsWith("Plant_Leaves_")) {
                    pending.addLast(new Cell(pos, adjacent));
                } else if (!id.startsWith("Plant_") && !(here == root && Blocks.withoutState(adjacent).getId().equals(FieldMachines.CUTTER))) {
                    return null;
                }
            }
        }
        if (foliage == 0 || occupied(world, root, cuts)) {
            return null;
        }
        // Unsupported wood can fall on the next physics tick. Work from the top in a single world step.
        cuts.sort(Comparator.comparingInt(Cell::y).reversed());
        int wood = cuts.size() - foliage;
        return new Job(root, "", 100 * wood + 10 * foliage, Math.max(1, wood / 20.0 + foliage / 120.0), cuts);
    }

    private static boolean occupied(World world, Cell root, List<Cell> cuts) {
        var min = new Vector3d(root.x() - RADIUS, root.y(), root.z() - RADIUS);
        var max = new Vector3d(root.x() + RADIUS + 1, root.y() + HEIGHT + 1, root.z() + RADIUS + 1);
        var nearby = Creatures.touching(world, min, max);
        if (nearby.isEmpty()) {
            return false;
        }
        var store = world.getEntityStore().getStore();
        for (Cell cell : cuts) {
            min.set(cell.x(), cell.y(), cell.z());
            max.set(cell.x() + 1, cell.y() + 2, cell.z() + 1);
            for (var ref : nearby) {
                if (Creatures.isIn(store, ref, min, max)) {
                    return true;
                }
            }
        }
        return false;
    }
}
