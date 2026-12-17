package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.builtin.adventure.farming.FarmingUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Follow timber from the foot of one living tree. Leaves are evidence, never a route into another tree. */
public final class TreeFelling {
    private static final int LEAF_REACH = 6;
    private static final long[] NONE = {};

    private TreeFelling() {}

    public static boolean trunk(@Nullable BlockType type) {
        var block = Blocks.withoutState(type);
        if (block == null) return false;
        String id = block.getId();
        return id.startsWith("Wood_") && (id.endsWith("_Trunk") || id.endsWith("_Trunk_Full"));
    }

    private static BlockType block(World world, long p) {
        return Blocks.withoutState(Blocks.type(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)));
    }

    private static boolean grounded(@Nullable BlockType ground) {
        if (ground == null) return false;
        String id = ground.getId();
        return id.startsWith("Soil_") || id.equals("Rock_Stone") || id.equals("Rock_Basalt")
            || id.equals("Rock_Granite") || id.equals("Rock_Limestone");
    }

    private static boolean leaves(String id) {
        return id.startsWith("Plant_Leaves_") && !id.endsWith("_Floor");
    }

    /** Follow connected upright wood only. Contact with a wall is fine, relying on it is checked at impact. */
    public static long[] logs(World world, long base) {
        if (!world.isInThread()) return NONE;
        BlockType root = block(world, base);
        if (!trunk(root) || !grounded(block(world, BlockPos.offset(base, Direction.DOWN)))) return NONE;
        String kind = root.getId().substring(0, root.getId().lastIndexOf("_Trunk"));
        String log = kind + "_Trunk", full = log + "_Full", branch = kind + "_Branch_";
        int x = BlockPos.x(base), y = BlockPos.y(base), z = BlockPos.z(base);
        int limit = KineticSettings.current().treeLimit();
        var queue = new ArrayList<Long>();
        var seen = new HashSet<Long>();
        queue.add(base);
        seen.add(base);
        boolean crown = false;
        for (int i = 0; i < queue.size(); i++) {
            long current = queue.get(i);
            int cx = BlockPos.x(current), cy = BlockPos.y(current), cz = BlockPos.z(current);
            var wood = block(world, current);
            if (wood == null || Blocks.origin(world, cx, cy, cz) != current
                    || trunk(wood) && Blocks.rotate(Blocks.rotation(world, cx, cy, cz), 0, 1, 0).y == 0) return NONE;
            for (Direction side : Direction.ALL) {
                long next = BlockPos.offset(current, side);
                int bx = BlockPos.x(next), by = BlockPos.y(next), bz = BlockPos.z(next);
                if (by < y || !seen.add(next)) continue;
                if (bx - cx != side.dx || by - cy != side.dy || bz - cz != side.dz) return NONE;
                BlockType adjacent = block(world, next);
                if (adjacent == null || adjacent.isUnknown()) return NONE;
                if (adjacent == BlockType.EMPTY) continue;
                String id = adjacent.getId();
                if (id.equals(log) || id.equals(full) || id.startsWith(branch) && !id.endsWith("_Deco")) {
                    if (queue.size() >= limit) return NONE;
                    // A crown joined to another rooted column outside a wide trunk is ambiguous.
                    if (by == y || trunk(adjacent) && grounded(block(world, BlockPos.offset(next, Direction.DOWN)))) {
                        if (Math.abs(bx - x) > 2 || Math.abs(bz - z) > 2 || !trunk(adjacent)
                            || !grounded(block(world, BlockPos.offset(next, Direction.DOWN)))) return NONE;
                    }
                    queue.add(next);
                } else if (leaves(id) && by > y) {
                    crown = true;
                }
            }
        }
        if (!crown || queue.size() < 2) return NONE;
        queue.sort(Comparator.<Long>comparingInt(BlockPos::y).reversed().thenComparingLong(Long::longValue));
        queue.remove(Long.valueOf(base));
        queue.add(base);
        return queue.stream().mapToLong(Long::longValue).toArray();
    }

    /** Include leaves nearer this tree than any other stem. Never cross the canopy to select more wood. */
    public static long[] plan(World world, long base) {
        if (!world.isInThread()) return NONE;
        long[] wood = logs(world, base);
        if (wood.length == 0) return SawPlants.plan(world, base);
        int limit = KineticSettings.current().treeLimit();
        var distance = new HashMap<Long, Integer>();
        var queue = new ArrayList<Long>();
        var rivals = new ArrayList<Long>();
        var contested = new HashSet<Long>();
        for (long p : wood) {
            distance.put(p, 0);
            queue.add(p);
        }
        for (int i = 0; i < queue.size(); i++) {
            long p = queue.get(i);
            int level = distance.get(p);
            for (Direction face : Direction.ALL) {
                long next = BlockPos.offset(p, face);
                if (BlockPos.y(next) <= BlockPos.y(base) || distance.containsKey(next)) continue;
                var other = block(world, next);
                if (other == null || other.isUnknown() || trunk(other) || other.getId().contains("_Branch_")) {
                    if (level > 0 && contested.add(p)) rivals.add(p);
                } else if (level < LEAF_REACH && leaves(other.getId())) {
                    if (queue.size() >= limit) return NONE;
                    queue.add(next);
                    distance.put(next, level + 1);
                }
            }
        }
        int end = 0;
        for (int depth = 1; end < rivals.size(); depth++) {
            int start = end;
            end = rivals.size();
            for (int i = start; i < end; i++) {
                for (Direction face : Direction.ALL) {
                    long next = BlockPos.offset(rivals.get(i), face);
                    if (distance.getOrDefault(next, 0) > depth && contested.add(next)) rivals.add(next);
                }
            }
        }
        long[] plan = new long[queue.size() - contested.size()];
        int cursor = 0;
        for (int i = queue.size() - 1; i >= wood.length; i--) {
            long p = queue.get(i);
            if (!contested.contains(p)) plan[cursor++] = p;
        }
        System.arraycopy(wood, 0, plan, cursor, wood.length);
        return plan;
    }

    /** The stationary head still cuts a lone post. Never propagate through a protected or occupied tree. */
    static boolean cut(World world, long base) {
        long[] plan = plan(world, base);
        if (plan.length == 0) {
            if (SawPlants.accepts(Blocks.type(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)))) return false;
            plan = new long[]{base};
        }
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed()) return false;
        var cutting = new HashSet<Long>();
        for (long p : plan) cutting.add(p);
        for (long p : plan) {
            int x = BlockPos.x(p), y = BlockPos.y(p), z = BlockPos.z(p);
            var wood = Blocks.type(world, x, y, z);
            if (wood == null || BlockBreaking.hardness(wood) < 0 || !rules.isBlockBreakingAllowed(wood)
                    || Blocks.base(world, x, y, z) != p || KineticNetworks.of(world).isSwept(x, y, z)
                    || Fluids.fluid(world, x, y, z) != null && !SawPlants.underwater(world, p)
                    || attached(world, p, wood, cutting)
                    || Bonds.group(world, p).length > 1 || BlockMotion.occupied(world, p)
                    || BlockMotion.occupied(world, BlockPos.offset(p, Direction.UP))) return false;
        }
        for (long p : plan) {
            int x = BlockPos.x(p), y = BlockPos.y(p), z = BlockPos.z(p);
            if (SawPlants.pumpkin(Blocks.type(world, x, y, z))) {
                return FarmingUtil.harvest(world.getChunkStore().getStore(), world.getEntityStore().getStore(), null,
                    new Vector3i(x, y, z));
            }
            if (!BlockBreaking.shatter(world, x, y, z)) return false;
        }
        return true;
    }

    /** Refusing a whole crown must also prevent taking a supporting log out from under it. */
    private static boolean attached(World world, long p, BlockType wood, Set<Long> cutting) {
        for (var face : BlockFace.VALUES) {
            var d = face.getDirection();
            long next = BlockPos.offset(p, -d.x(), -d.y(), -d.z());
            if (cutting.contains(next)) continue;
            int x = BlockPos.x(next), y = BlockPos.y(next), z = BlockPos.z(next);
            var other = Blocks.type(world, x, y, z);
            if (other == null || other.isUnknown()) return true;
            if (other == BlockType.EMPTY || other.getId().startsWith("Plant_Leaves_")
                || Blocks.origin(world, x, y, z) == p) continue;
            if (BlockMotion.dependsOn(other, Blocks.rotation(world, x, y, z).index(), face, wood)) return true;
        }
        return false;
    }
}
