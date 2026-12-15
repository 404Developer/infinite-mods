package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemTool;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Survey the loaded cells at the moment of use. No cached targets or background breaking jobs. */
public final class EquipmentWork {
    private static final int REACH = 5;
    private static final int SEAM = 9;
    private static final int TREE = 48;
    private static final Set<String> TERRAIN = Set.of(
        "Rock_Basalt", "Rock_Calcite", "Rock_Chalk", "Rock_Lime", "Rock_Marble", "Rock_Quartzite", "Rock_Salt",
        "Rock_Sandstone", "Rock_Shale", "Rock_Slate", "Rock_Stone", "Rock_Volcanic",
        "Soil_Clay", "Soil_Dirt", "Soil_Grass", "Soil_Gravel", "Soil_Mud", "Soil_Sand");
    private static final Set<String> ORES = Set.of("OreCopper", "OreIron", "OreSilver", "OreGold", "OreCobalt", "OreThorium");

    private EquipmentWork() {}

    /** Bad aim data is not a request to run the motor in open air. */
    static boolean validRay(Vector3d eye, Vector3d aim) {
        double length = aim.lengthSquared();
        return eye.isFinite() && Double.isFinite(length) && length >= 1e-8;
    }

    /** Traverse the server's eye ray, stopping on a missing section, fluid or the first non-air cell. */
    @Nullable
    public static Vector3i target(World world, Vector3d eye, Vector3d aim) {
        if (!world.isInThread() || !validRay(eye, aim)) {
            return null;
        }
        Vector3d ray = new Vector3d(aim).normalize();
        int x = (int) Math.floor(eye.x), y = (int) Math.floor(eye.y), z = (int) Math.floor(eye.z);
        double tx = firstFace(x, eye.x, ray.x), ty = firstFace(y, eye.y, ray.y), tz = firstFace(z, eye.z, ray.z);
        for (double distance = 0; distance <= REACH;) {
            if (y < 1 || !inBounds(world, x, y, z)) {
                return null;
            }
            var here = Blocks.type(world, x, y, z);
            if (here == null || Fluids.fluid(world, x, y, z) != null) {
                return null;
            }
            if (here != BlockType.EMPTY) {
                return new Vector3i(x, y, z);
            }
            distance = Math.min(tx, Math.min(ty, tz));
            if (distance == tx) {
                x += ray.x > 0 ? 1 : -1;
                tx += Math.abs(1 / ray.x);
            }
            if (distance == ty) {
                y += ray.y > 0 ? 1 : -1;
                ty += Math.abs(1 / ray.y);
            }
            if (distance == tz) {
                z += ray.z > 0 ? 1 : -1;
                tz += Math.abs(1 / ray.z);
            }
        }
        return null;
    }

    private static double firstFace(int cell, double p, double v) {
        return v == 0 ? Double.POSITIVE_INFINITY : (cell + (v > 0 ? 1 : 0) - p) / v;
    }

    private static boolean inBounds(World world, int x, int y, int z) {
        long packed = BlockPos.pack(x, y, z);
        return y >= 0 && BlockPos.y(packed) == y && BlockPos.x(packed) == x && BlockPos.z(packed) == z
            && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x),
                ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z));
    }

    /** Read-only preview. Executing a stroke always requires a fresh survey and the actual player. */
    public record Estimate(int blocks, long cost) {}

    public static Estimate preview(World world, ItemStack stack, Vector3i at) {
        var cuts = plan(world, stack, at);
        return new Estimate(cuts.size(), cost(cuts));
    }

    static long cost(List<Cut> cuts) {
        long sum = 0;
        for (var cut : cuts) {
            sum += cut.cost;
        }
        return sum;
    }

    record Cut(long pos, BlockType type, ItemTool tool, int cost) {
        int x() { return BlockPos.x(pos); }
        int y() { return BlockPos.y(pos); }
        int z() { return BlockPos.z(pos); }

        /** Keep the player attached to every block's native damage, protection and drop events. */
        boolean harvest(World world, Ref<EntityStore> player, ComponentAccessor<EntityStore> entities, ItemStack held) {
            if (!plain(world, pos, type) || playerAbove(world)) {
                return false;
            }
            var section = Blocks.sectionRef(world, x(), y(), z());
            if (section == null) {
                return false;
            }
            BlockHarvestUtils.performBlockDamage(player, player, new Vector3i(x(), y(), z()), held, tool, null,
                false, 100f, 0, false, section, entities, world.getChunkStore().getStore());
            return Blocks.type(world, x(), y(), z()) == BlockType.EMPTY;
        }

        /** A player may have stepped or teleported here since the spatial index was last refreshed. */
        private boolean playerAbove(World world) {
            var store = world.getEntityStore().getStore();
            var min = new Vector3d(x(), y(), z());
            var max = new Vector3d(x() + 1, y() + 2, z() + 1);
            for (var player : world.getPlayerRefs()) {
                var ref = player.getReference();
                if (ref != null && ref.isValid() && ref.getStore() == store && Creatures.isIn(store, ref, min, max)) {
                    return true;
                }
            }
            return false;
        }
    }

    static List<Cut> plan(World world, ItemStack stack, @Nullable Vector3i at) {
        var kind = Equipment.of(stack);
        if (kind == null || !kind.tool() || at == null || at.y < 1 || !world.isInThread()
                || !inBounds(world, at.x, at.y, at.z) || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()) {
            return List.of();
        }
        long pos = BlockPos.pack(at.x, at.y, at.z);
        var block = Blocks.type(world, at.x, at.y, at.z);
        if (block == null || block == BlockType.EMPTY || block.isUnknown()) {
            return List.of();
        }
        boolean group = Equipment.alternate(stack);
        return kind == Equipment.DRILL ? drill(world, pos, block, group) : timber(world, pos, block, group);
    }

    private static boolean plain(World world, long pos, BlockType block) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (y < 1 || !inBounds(world, x, y, z) || Blocks.type(world, x, y, z) != block
                || block.isState() || block.getBlockEntity() != null || BlockBreaking.hardness(block) < 0
                || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(block)
                || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()
                || Blocks.base(world, x, y, z) != pos || Blocks.spaces(world, x, y, z).length != 1
                || BlockModule.getBlockEntity(world, x, y, z) != null || Fluids.fluid(world, x, y, z) != null) {
            return false;
        }
        var section = Blocks.sectionRef(world, x, y, z);
        if (section == null) {
            return false;
        }
        var physics = world.getChunkStore().getStore().getComponent(section, BlockPhysics.getComponentType());
        int mask = ChunkUtil.SIZE_MASK;
        if (physics != null && physics.isDeco(x & mask, y & mask, z & mask)) {
            return false;
        }
        // Protect anyone standing over the block, including the operator.
        return Creatures.touching(world, new Vector3d(x, y, z), new Vector3d(x + 1, y + 2, z + 1)).isEmpty();
    }

    private static boolean ore(BlockType block) {
        var gathering = block.getGathering();
        var breaking = gathering == null ? null : gathering.getBreaking();
        return block.getId().startsWith("Ore_") && breaking != null && breaking.getGatherType() != null
            && ORES.contains(breaking.getGatherType());
    }

    @Nullable
    private static ItemTool head(BlockType block, String item) {
        var gathering = block.getGathering();
        var breaking = gathering == null ? null : gathering.getBreaking();
        var measure = Item.getAssetMap().getAsset(item);
        var tool = measure == null ? null : measure.getTool();
        if (breaking != null && tool != null && tool.getSpecs() != null) {
            for (var spec : tool.getSpecs()) {
                if (spec.getGatherType() != null && spec.getGatherType().equals(breaking.getGatherType())
                        && !spec.isIncorrect() && spec.getQuality() >= breaking.getQuality() && spec.getPower() > 0) {
                    return tool;
                }
            }
        }
        return null;
    }

    private static int price(BlockType block) {
        return Math.max(1, (int) Math.ceil(10 * BlockBreaking.hardness(block)));
    }

    @Nullable
    private static BlockType dry(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return !inBounds(world, x, y, z) || Fluids.fluid(world, x, y, z) != null ? null : Blocks.type(world, x, y, z);
    }

    /** The optional seam follows only this exact ore through shared faces, never across a gap. */
    private static List<Cut> drill(World world, long origin, BlockType block, boolean group) {
        boolean ore = ore(block);
        if (!ore && !TERRAIN.contains(block.getId()) || !block.isCubeDrawType()) {
            return List.of();
        }
        var head = head(block, block.getId().startsWith("Soil_") ? "Tool_Shovel_Iron" : "Tool_Pickaxe_Iron");
        if (head == null) {
            return List.of();
        }
        var seen = new HashSet<Long>();
        var pending = new ArrayDeque<Long>();
        var cuts = new ArrayList<Cut>();
        pending.add(origin);
        seen.add(origin);
        while (!pending.isEmpty() && cuts.size() < SEAM) {
            long pos = pending.removeFirst();
            if (!plain(world, pos, block)) {
                return List.of();
            }
            for (var side : Direction.ALL) {
                long neighbour = BlockPos.offset(pos, side);
                var adjacent = dry(world, neighbour);
                if (adjacent == null || adjacent != BlockType.EMPTY && !TERRAIN.contains(adjacent.getId())
                        && !ore(adjacent) && !adjacent.getId().startsWith("Plant_Grass_")) {
                    return List.of();
                }
                if (group && ore && adjacent == block && within(neighbour, origin, 2, 2) && seen.add(neighbour)) {
                    pending.addLast(neighbour);
                }
            }
            cuts.add(new Cut(pos, block, head, price(block)));
        }
        return cuts;
    }

    private static boolean within(long pos, long origin, int radius, int height) {
        return Math.abs(BlockPos.x(pos) - BlockPos.x(origin)) <= radius
            && Math.abs(BlockPos.y(pos) - BlockPos.y(origin)) <= height
            && Math.abs(BlockPos.z(pos) - BlockPos.z(origin)) <= radius;
    }

    /** Never follow leaves to another tree. Require a single root on soil and reject adjoining builds. */
    private static List<Cut> timber(World world, long root, BlockType block, boolean group) {
        String log = block.getId();
        if (!log.startsWith("Wood_") || !log.endsWith("_Trunk")) {
            return List.of();
        }
        var ground = dry(world, BlockPos.offset(root, Direction.DOWN));
        if (ground == null || group && (!ground.getId().startsWith("Soil_") || !TERRAIN.contains(ground.getId())
                || dry(world, BlockPos.offset(root, Direction.UP)) != block)) {
            return List.of();
        }
        String branch = log.substring(0, log.length() - "Trunk".length()) + "Branch_";
        var seen = new HashSet<Long>();
        var pending = new ArrayDeque<Long>();
        var cuts = new ArrayList<Cut>();
        boolean leaves = false;
        pending.add(root);
        seen.add(root);
        while (!pending.isEmpty()) {
            long pos = pending.removeFirst();
            var wood = dry(world, pos);
            if (wood == null || cuts.size() >= TREE || !within(pos, root, 4, 19)
                    || !plain(world, pos, wood) || wood == block && Blocks.rotate(Blocks.rotation(world,
                        BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)), 0, 1, 0).y == 0) {
                return List.of();
            }
            var head = head(wood, "Tool_Hatchet_Iron");
            if (head == null) {
                return List.of();
            }
            cuts.add(new Cut(pos, wood, head, pos == root ? price(wood) : 5));
            for (var side : Direction.ALL) {
                long next = BlockPos.offset(pos, side);
                if (!seen.add(next)) {
                    continue;
                }
                var adjacent = dry(world, next);
                if (adjacent == null) {
                    return List.of();
                }
                if (adjacent == BlockType.EMPTY) {
                    continue;
                }
                String id = adjacent.getId();
                if (adjacent == block || id.startsWith(branch)) {
                    if (group) {
                        if (BlockPos.y(next) <= BlockPos.y(root)) {
                            return List.of();
                        }
                        pending.addLast(next);
                    }
                } else if (id.startsWith("Plant_Leaves_")) {
                    leaves = true;
                } else if (!id.startsWith("Plant_Grass_") && !(pos == root && side == Direction.DOWN && id.startsWith("Soil_"))) {
                    return List.of();
                }
            }
        }
        if (group && !leaves) {
            return List.of();
        }
        // The root must be permitted before any extra cuts. Finish the crown before the next physics tick.
        cuts.subList(1, cuts.size()).sort(Comparator.comparingInt(Cut::y).reversed());
        return cuts;
    }
}
