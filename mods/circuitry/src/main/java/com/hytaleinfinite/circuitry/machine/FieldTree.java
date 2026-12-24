package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.TreePlants;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import com.hytaleinfinite.circuitry.machine.FieldWork.Job;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongFunction;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A bounded crown rooted at the adjacent trunk. Never follow foliage into neighbouring timber. */
final class FieldTree {
    private FieldTree() {}

    static boolean leaves(Cell cell) {
        return cell.block().getId().startsWith("Plant_Leaves_") || TreePlants.winterBush(cell.block());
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

    private static LongFunction<String> reader(World world) {
        return pos -> {
            var block = FieldWork.block(world, pos);
            return block == null || block.isUnknown() ? null : block == BlockType.EMPTY ? "" : block.getId();
        };
    }

    /** A planter or feeder aimed at this very root can stand beside its own cutter.
     * It is never a timber cell. Keep unrelated machines and construction as survey barriers. */
    private static LongFunction<String> grove(World world, long controller, Cell root, FieldMachine saw) {
        var read = reader(world);
        if (saw.builder == null) return read;
        var tending = new ArrayList<Long>(2);
        for (var side : Direction.ALL) {
            if (side.dy != 0) continue;
            long pos = BlockPos.offset(root.pos(), side);
            if (pos == controller) continue;
            int x = BlockPos.x(pos), y = root.y(), z = BlockPos.z(pos);
            var head = FieldMachines.at(world, x, y, z);
            if (head != null && (head.kind() == FieldMachine.Kind.PLACER || head.kind() == FieldMachine.Kind.FERTILIZER)
                    && saw.builder.equals(head.builder) && !head.framed()
                    && FieldMachines.front(world, x, y, z) == side.opposite()) tending.add(pos);
        }
        return tending.isEmpty() ? read : pos -> tending.contains(pos) ? "" : read.apply(pos);
    }

    // Azure limbs can hang from clay with no support beneath the oak. A normal leaf break
    // starts a physics cascade into later, unpaid strokes. Only the final stroke may do that.
    static boolean holdLimbs(World world, Job job) {
        return !job.change().isEmpty() && TreeSurvey.clayCore(job.at().pos(), reader(world));
    }

    /** A tree grown by native farming keeps a component on the former sapling even
     * though its new trunk has no entity template. Bind this exact installation to the cut. */
    static boolean safeWood(World world, Cell cell) {
        var ref = cell.source();
        if (ref == null) return FieldWork.plain(world, cell);
        int x = cell.x(), y = cell.y(), z = cell.z();
        return ref.isValid() && ref == BlockModule.getBlockEntity(world, x, y, z) && cell.fluid() == null
            && BlockBreaking.hardness(cell.block()) >= 0 && Blocks.base(world, x, y, z) == cell.pos()
            && Blocks.spaces(world, x, y, z).length == 1 && TreePlants.grown(world, cell.pos(), cell.block());
    }

    /** Keep the native break and drop tables without starting a neighbouring support update. */
    static boolean cutOne(World world, Cell cell) {
        var section = Blocks.sectionRef(world, cell.x(), cell.y(), cell.z());
        if (section == null || !FieldWork.plain(world, cell) || !cell.unchanged(world)) return false;
        var gathering = cell.block().getGathering();
        var soft = gathering.isSoft();
        var item = soft ? gathering.getSoft().getItemId() : gathering.getBreaking().getItemId();
        var table = soft ? gathering.getSoft().getDropListId() : gathering.getBreaking().getDropListId();
        int count = soft ? 1 : gathering.getBreaking().getQuantity();
        BlockHarvestUtils.naturallyRemoveBlock(new Vector3i(cell.x(), cell.y(), cell.z()), cell.block(),
            0, count, item, table, SetBlockSettings.NONE, section,
            world.getEntityStore().getStore(), world.getChunkStore().getStore());
        return FieldWork.block(world, cell.pos()) == BlockType.EMPTY;
    }

    @Nullable
    static Job plan(World world, long controller, Cell root, FieldMachine machine) {
        if (!TreeSurvey.trunk(root.block().getId()) || !safeWood(world, root)) return null;
        var read = grove(world, controller, root, machine);
        var tree = TreeSurvey.forCutter(root.pos(), controller, read, machine.tree, world);
        if (tree == null) return null;

        var rules = world.getGameplayConfig().getWorldConfig();
        var timber = new ArrayList<Cell>();
        var batch = new ArrayList<Cell>();
        for (long pos : tree.wood()) {
            var cell = pos == root.pos() ? root : Cell.read(world, pos, FieldWork.block(world, pos));
            // When aimed at a side trunk, the former sapling can be a different foot of the tree.
            if (!rules.isBlockBreakingAllowed(cell.block()) || pos != root.pos() && !safeWood(world, cell)
                    || decoration(world, cell)) return null;
            if (TreePlants.crystal(cell.block())) {
                long above = BlockPos.offset(pos, Direction.UP);
                var bush = FieldWork.block(world, above);
                if (TreePlants.winterBush(bush)) {
                    // Harvest the supporting log only after its own separately authorized crop.
                    var fruit = Cell.read(world, above, bush);
                    if (!rules.isBlockBreakingAllowed(bush) || !TreePlants.fruit(world, above, bush)
                            || decoration(world, fruit)) return null;
                    if (batch.size() < 120) batch.add(fruit);
                }
            }
            timber.add(cell);
        }
        // Work in reverse discovery order. Every remaining limb still has a route back to the root.
        // One second of work fits 120 leaves or 20 logs, including on trees larger than the buffer.
        for (long pos : tree.foliage().reversed()) {
            if (batch.size() == 120) break;
            var cell = Cell.read(world, pos, FieldWork.block(world, pos));
            if (!rules.isBlockBreakingAllowed(cell.block()) || !FieldWork.plain(world, cell) || decoration(world, cell)) {
                return null;
            }
            batch.add(cell);
        }
        int leaves = batch.size();
        int logs = Math.min((120 - leaves) / 6, timber.size());
        batch.addAll(timber.reversed().subList(0, logs));
        if (batch.isEmpty() || occupied(world, root, batch)) return null;
        // A cutter may start work with one log's worth of energy. Do not demand the price of
        // an entire crown up front. A deposit during a stroke must not enlarge the approved cut.
        long budget = machine.job == null ? machine.getAmount() : machine.job.cost();
        int fit = Math.max(1, FieldDrops.fit(machine, batch));
        int affordable = (int) Math.min(leaves, budget / 10);
        if (affordable == leaves) affordable += (int) Math.min(logs, (budget - leaves * 10) / 100);
        fit = Math.max(1, Math.min(fit, affordable));
        int wood = Math.max(0, fit - leaves);
        int cost = 100 * wood + 10 * (fit - wood);
        // Charge time only for the approved batch. A small top-up or a nearly full tray can
        // allow just one log. Each twentieth of a second covers a log or up to six leaves.
        int steps = wood + Math.ceilDiv(fit - wood, 6);
        String remaining = tree.remaining(wood, read, world);
        return new Job(root, remaining, cost, steps / 20d, List.copyOf(batch.subList(0, fit)));
    }

    private static boolean occupied(World world, Cell root, List<Cell> cuts) {
        var min = new Vector3d(root.x(), root.y(), root.z());
        var max = new Vector3d(min);
        for (var cell : cuts) {
            min.min(new Vector3d(cell.x(), cell.y(), cell.z()));
            max.max(new Vector3d(cell.x() + 1, cell.y() + 2, cell.z() + 1));
        }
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
