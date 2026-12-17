package com.hytaleinfinite.kinetic.machine;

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
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import javax.annotation.Nullable;

/** Follow timber from the foot of one living tree. Leaves are evidence, never a route into another tree. */
public final class TreeFelling {
    private static final int HEIGHT = 24, RADIUS = 5, LIMIT = 64;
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

    /** Returns only wood, crown first and base last. A partial or ambiguous crown gives no plan. */
    public static long[] logs(World world, long base) {
        if (!world.isInThread()) return NONE;
        BlockType root = block(world, base);
        if (!trunk(root)) return NONE;
        var ground = block(world, BlockPos.offset(base, Direction.DOWN));
        if (ground == null || !ground.getId().startsWith("Soil_")) return NONE;
        String kind = root.getId().substring(0, root.getId().lastIndexOf("_Trunk"));
        String log = kind + "_Trunk", full = log + "_Full", branch = kind + "_Branch_";
        int x = BlockPos.x(base), y = BlockPos.y(base), z = BlockPos.z(base);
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
                if (id.equals(log) || id.equals(full) || id.startsWith(branch)) {
                    if (by == y || by - y >= HEIGHT || Math.abs(bx - x) > RADIUS
                            || Math.abs(bz - z) > RADIUS || queue.size() == LIMIT) return NONE;
                    queue.add(next);
                } else if (id.startsWith("Plant_Leaves_")) {
                    if (cy > y) crown = true;
                } else if (cy > y && !id.startsWith("Plant_")) {
                    // A beam, wall, attached machine or different tree shares its support.
                    return NONE;
                }
            }
        }
        if (!crown || queue.size() < 2) return NONE;
        queue.sort(Comparator.<Long>comparingInt(BlockPos::y).reversed().thenComparingLong(Long::longValue));
        return queue.stream().mapToLong(Long::longValue).toArray();
    }

    /** The stationary head still cuts a lone post. Never propagate through a protected or occupied tree. */
    static boolean cut(World world, long base) {
        long[] plan = logs(world, base);
        if (plan.length == 0) plan = new long[]{base};
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed()) return false;
        var cutting = new HashSet<Long>();
        for (long p : plan) cutting.add(p);
        for (long p : plan) {
            int x = BlockPos.x(p), y = BlockPos.y(p), z = BlockPos.z(p);
            var wood = Blocks.type(world, x, y, z);
            if (wood == null || BlockBreaking.hardness(wood) < 0 || !rules.isBlockBreakingAllowed(wood)
                    || Blocks.base(world, x, y, z) != p || KineticNetworks.of(world).isSwept(x, y, z)
                    || Fluids.fluid(world, x, y, z) != null || attached(world, p, wood, cutting)
                    || Bonds.group(world, p).length > 1 || BlockMotion.occupied(world, p)
                    || BlockMotion.occupied(world, BlockPos.offset(p, Direction.UP))) return false;
        }
        for (long p : plan) {
            if (!BlockBreaking.shatter(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p))) return false;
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
            if (other == BlockType.EMPTY || other.getId().startsWith("Plant_Leaves_")) continue;
            if (BlockMotion.dependsOn(other, Blocks.rotation(world, x, y, z).index(), face, wood)) return true;
        }
        return false;
    }
}
