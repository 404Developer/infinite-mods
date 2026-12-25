package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.MovementRules;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** What gives way to one stroke: anything soft in its path, what the load can no longer hold, and any liquid. */
final class PistonBreaks {
    private record Drop(long cell, List<ItemStack> items) {}
    private record Pool(long cell, String liquid, int level) {}

    private final LongLinkedOpenHashSet cells = new LongLinkedOpenHashSet();
    private final LongLinkedOpenHashSet path;
    private final List<Drop> drops = new ArrayList<>();
    private final List<Pool> pools = new ArrayList<>();

    private PistonBreaks(LongLinkedOpenHashSet path) { this.path = path; }

    /** Every cell that a stroke empties or fills. No liquid stays in one, nor moves along with the load. */
    private static LongLinkedOpenHashSet path(PistonLoad load, Direction travel, @Nullable Long tip) {
        var path = new LongLinkedOpenHashSet();
        for (long pos : load.blocks()) {
            path.add(pos);
            path.add(offset(pos, travel));
        }
        if (tip != null) path.add((long) tip);
        return path;
    }

    /** Whether any liquid in the way can go now. While its section is being saved it has to stay for a moment. */
    static boolean ready(World world, PistonLoad load, Direction travel, @Nullable Long tip) {
        for (long pos : path(load, travel, tip)) {
            if (Fluids.fluid(world, x(pos), y(pos), z(pos)) != null && !Fluids.writeReady(world, x(pos), y(pos), z(pos), null)) return false;
        }
        return true;
    }

    /** The game marks whatever breaks at a touch as soft. A cactus and any door taller than a block join them. */
    static boolean fragile(BlockType type) {
        if (MovementRules.current().fixed(type) || type.getExplosionConfig() != null) {
            return false;
        }
        var base = Blocks.withoutState(type);
        if (base.getId().startsWith("Plant_Cactus")) {
            return true;
        }
        if (base.getId().startsWith("Signals_")) {
            var logic = Blocks.template(type, SignalLogic.type);
            return SignalPart.of(type) != null || SignalFixtures.BELL.equals(base.getId()) || Controls.DOOR.equals(base.getId())
                || SignalMounts.mounted(logic) && logic.kind != SignalLogic.Kind.DAYLIGHT;
        }
        if (type.isTrigger() || base.getBlockEntity() != null && base.getFarming() == null || Assembly.of(type) != null) {
            return false;
        }
        if (MachineControls.ordinaryDoor(base)) return !GameFixtures.hatch(base);
        var gathering = type.getGathering();
        return gathering != null && gathering.isSoft();
    }

    /** Null if the stroke would tear something off that can't break. Signal parts look after themselves. */
    @Nullable
    static PistonBreaks plan(World world, PistonLoad load, Direction travel, @Nullable Long tip) {
        var result = new PistonBreaks(path(load, travel, tip));
        for (long pos : load.breaks()) {
            result.cells.add(pos);
        }
        for (long pos : load.blocks()) {
            if (replaced(world, pos, load, travel)) {
                continue;
            }
            for (BlockFace face : BlockFace.VALUES) {
                var d = face.getDirection();
                long beside = pack(x(pos) - d.x(), y(pos) - d.y(), z(pos) - d.z());
                if (load.contains(beside) || !Pistons.inBounds(world, beside)) {
                    continue;
                }
                var type = Pistons.block(world, beside);
                if (type == null) {
                    return null;
                }
                if (BlockMotion.dependsOn(type, Blocks.rotation(world, x(beside), y(beside), z(beside)).index(),
                        face, Pistons.block(world, pos))) {
                    if (!fragile(type)) {
                        return null;
                    }
                    result.cells.add(beside);
                }
            }
        }
        return result;
    }

    /** An identical block following behind keeps holding whatever is fitted here. */
    private static boolean replaced(World world, long pos, PistonLoad load, Direction travel) {
        long behind = offset(pos, travel.opposite());
        return load.contains(behind) && Pistons.block(world, behind) == Pistons.block(world, pos)
            && Blocks.rotation(world, x(behind), y(behind), z(behind)).index()
                == Blocks.rotation(world, x(pos), y(pos), z(pos)).index();
    }

    /** Whether a cell is empty, or will be once this has broken and drained. */
    boolean leaves(World world, long pos) {
        return cells.contains(pos) || PistonGates.leaf(world, pos) || BlockMotion.open(world, pos);
    }

    /** Break and drain everything but hold on to the items, as the load is about to land on them. */
    boolean apply(World world) {
        for (long cell : cells) {
            long pos = Blocks.origin(world, x(cell), y(cell), z(cell));
            int x = x(pos), y = y(pos), z = z(pos);
            var type = Pistons.block(world, pos);
            var section = Blocks.sectionRef(world, x, y, z);
            if (type == null || section == null) {
                return false;
            }
            if (type == BlockType.EMPTY) {
                continue; // The other half of a tall plant.
            }
            List<ItemStack> items = items(world, pos, type);
            if (!BlockOperations.setBlock(world.getChunkStore(), section, x, y, z, BlockType.EMPTY_ID, BlockType.EMPTY, 0,
                    FillerBlockUtil.NO_FILLER, SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK)
                    || Pistons.block(world, cell) != BlockType.EMPTY) {
                return false;
            }
            drops.add(new Drop(cell, items));
        }
        for (long cell : path) {
            int x = x(cell), y = y(cell), z = z(cell);
            var liquid = Fluids.fluid(world, x, y, z);
            if (liquid == null) continue;
            int level = Fluids.level(world, x, y, z);
            if (!Fluids.set(world, x, y, z, null, 0)) return false;
            pools.add(new Pool(cell, liquid.getId(), level));
        }
        return true;
    }

    /** Pour back what was drained for a stroke that didn't happen. */
    void refill(World world) {
        for (var pool : pools) Fluids.set(world, x(pool.cell), y(pool.cell), z(pool.cell), pool.liquid, pool.level);
        pools.clear();
    }

    private static List<ItemStack> items(World world, long pos, BlockType type) {
        String id = Blocks.withoutState(type).getId();
        if (SurfaceWires.ITEM.equals(id)) {
            var wires = SurfaceWires.at(world, x(pos), y(pos), z(pos));
            return wires == null ? List.of() : wires.strip();
        }
        if (id.startsWith("Signals_")) {
            return List.of(new ItemStack(id, 1));
        }
        var gathering = type.getGathering();
        if (gathering != null && gathering.isSoft()) {
            var soft = gathering.getSoft();
            return BlockHarvestUtils.getDrops(type, 1, soft.getItemId(), soft.getDropListId());
        }
        var breaking = gathering == null ? null : gathering.getBreaking();
        return breaking == null ? List.of()
            : BlockHarvestUtils.getDrops(type, breaking.getQuantity(), breaking.getItemId(), breaking.getDropListId());
    }

    /** Pay out what broke, ahead of anything that has landed in its place. */
    void drop(World world, Direction travel) {
        for (var drop : drops) {
            PistonDrops.release(world, drop.cell, travel, drop.items);
        }
        drops.clear();
    }
}
