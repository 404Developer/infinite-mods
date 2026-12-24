package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.builtin.adventure.farming.FarmingUtil;
import com.hypixel.hytale.builtin.blockphysics.BlockPhysicsUtil;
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
import com.hytaleinfinite.api.world.NaturalTree;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Follow a severed trunk and its connected roots. Leaves never link separate stands of timber. */
public final class TreeFelling {
    private static final int LEAF_REACH = 6;
    private static final long[] NONE = {};

    private TreeFelling() {}

    public static boolean trunk(@Nullable BlockType type) {
        var block = Blocks.withoutState(type);
        return block != null && NaturalTree.trunk(block.getId());
    }

    private static BlockType block(World world, long p) {
        return Blocks.withoutState(Blocks.type(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)));
    }

    public static boolean roots(@Nullable BlockType type) {
        var block = Blocks.withoutState(type);
        return block != null && block.getId().startsWith("Wood_") && block.getId().endsWith("_Roots");
    }

    static boolean leaves(String id) {
        return id.startsWith("Plant_Leaves_") && !id.endsWith("_Floor");
    }

    private record Timber(String trunk, String full, String prefix, String roots) {
        boolean branch(String id) { return id.startsWith(prefix) && !id.endsWith("_Deco"); }
        boolean limb(String id) { return trunk.equals(id) || full.equals(id) || branch(id); }
    }

    /** A neighbouring stem joined only higher up
     * must keep supporting its own crown. Ordinary wood below the cut stays as a stump. */
    public static long[] logs(World world, long base) {
        if (!world.isInThread()) return NONE;
        BlockType root = block(world, base);
        if (!trunk(root) && !roots(root)) return NONE;
        String kind = root.getId().substring(0, root.getId().lastIndexOf(roots(root) ? "_Roots" : "_Trunk"));
        var species = new Timber(kind + "_Trunk", kind + "_Trunk_Full", kind + "_Branch_", kind + "_Roots");
        int y = BlockPos.y(base), limit = KineticSettings.current().treeLimit();
        if (trunk(root)) {
            var survey = NaturalTree.scan(base, sawFacing(world, base), p -> {
                var type = block(world, p);
                if (type == null || type.isUnknown()) return null;
                return type == BlockType.EMPTY ? "" : type.getId();
            });
            if (survey != null && survey.wood().size() >= 2 && !survey.foliage().isEmpty()) {
                return withRoots(world, base, survey, species.roots, limit);
            }
        }

        // A saw also works on bare timber, exposed roots and trunks beside a solid wall.
        var queue = new ArrayList<Long>();
        var seen = new HashSet<Long>();
        var seeds = new ArrayList<Long>();
        seeds.add(base);
        boolean tree = false;
        for (int i = 0; i < seeds.size(); i++) {
            long seed = seeds.get(i);
            if (!seen.add(seed)) continue;
            int start = queue.size();
            queue.add(seed);
            boolean rooted = false, natural = roots(root) || species.branch(block(world, seed).getId());
            // A face-connected group reached by a diagonal step can belong to another tree.
            // Follow it down before keeping any of its wood or looking for the next step.
            for (int j = start; j < queue.size(); j++) {
                if (seen.size() > limit) return NONE;
                long current = queue.get(j);
                int cx = BlockPos.x(current), cy = BlockPos.y(current), cz = BlockPos.z(current);
                if (Blocks.origin(world, cx, cy, cz) != current) return NONE;
                for (Direction side : Direction.ALL) {
                    long next = BlockPos.offset(current, side);
                    if (seen.contains(next)) continue;
                    int bx = BlockPos.x(next), by = BlockPos.y(next), bz = BlockPos.z(next);
                    if (bx - cx != side.dx || by - cy != side.dy || bz - cz != side.dz) return NONE;
                    BlockType adjacent = block(world, next);
                    if (adjacent == null || adjacent.isUnknown()) return NONE;
                    if (adjacent == BlockType.EMPTY) continue;
                    String id = adjacent.getId();
                    if (seed != base && side == Direction.DOWN && !leaves(id)
                            && (by <= y || !species.limb(id))) rooted = true;
                    if (by < y && !species.roots.equals(id)) continue;
                    if (species.limb(id) || species.roots.equals(id)) {
                        if (seed == base && by == y && cy > y && (species.trunk.equals(id) || species.full.equals(id))) {
                            var below = block(world, BlockPos.offset(next, Direction.DOWN));
                            if (below != BlockType.EMPTY) return NONE;
                        }
                        natural |= species.branch(id) || species.roots.equals(id);
                        seen.add(next);
                        queue.add(next);
                    } else if (leaves(id)) natural = true;
                }
            }
            if (rooted) {
                queue.subList(start, queue.size()).clear();
                continue;
            }
            tree |= natural;
            for (int j = start; j < queue.size(); j++) {
                long current = queue.get(j);
                if (BlockPos.y(current) >= y) higherLimbs(world, current, species, seen, seeds);
            }
        }
        if (queue.size() < 2 || !tree) return NONE;
        return crownFirst(queue, base);
    }

    private static long sawFacing(World world, long base) {
        for (Direction side : Direction.ALL) {
            if (side.dy != 0) continue;
            long p = BlockPos.offset(base, side);
            int x = BlockPos.x(p), y = BlockPos.y(p), z = BlockPos.z(p);
            if (Saws.at(world, x, y, z) != null && Drills.front(world, x, y, z) == side.opposite()) return p;
        }
        return base;
    }

    /** Collect only connected root blocks. A buried root may never become a route to another trunk. */
    private static long[] withRoots(World world, long base, NaturalTree survey, String roots, int limit) {
        var queue = new ArrayList<>(survey.wood());
        var seen = new HashSet<>(queue);
        for (int i = 0; i < queue.size(); i++) {
            long p = queue.get(i);
            if (queue.size() > limit || Blocks.origin(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)) != p) return NONE;
            for (Direction face : Direction.ALL) {
                long next = BlockPos.offset(p, face);
                if (seen.contains(next)) continue;
                var other = block(world, next);
                if (other == null || other.isUnknown()) return NONE;
                if (roots.equals(other.getId()) && seen.add(next)) queue.add(next);
            }
        }
        return crownFirst(queue, base);
    }

    private static long[] crownFirst(ArrayList<Long> queue, long base) {
        queue.sort(Comparator.<Long>comparingInt(BlockPos::y).reversed().thenComparingLong(Long::longValue));
        queue.remove(Long.valueOf(base));
        queue.add(base);
        return queue.stream().mapToLong(Long::longValue).toArray();
    }

    private static void higherLimbs(World world, long current, Timber species, Set<Long> seen, ArrayList<Long> seeds) {
        int x = BlockPos.x(current), z = BlockPos.z(current);
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dz == 0) continue;
            long next = BlockPos.offset(current, dx, 1, dz);
            if (seen.contains(next) || BlockPos.x(next) - x != dx || BlockPos.z(next) - z != dz) continue;
            BlockType tip = block(world, next);
            if (tip != null && species.limb(tip.getId())) seeds.add(next);
        }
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
                if (BlockPos.y(next) < BlockPos.y(base) || distance.containsKey(next)) continue;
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
        return CutSupports.include(world, plan, false, limit);
    }

    enum Obstacle { OCCUPIED, GLUED, SUPPORT }

    /** A retry may cheaply prove a cut is still unsafe. Only a fresh plan may approve it. */
    record Hold(long at, Obstacle cause, @Nullable BlockType block, long until) {
        boolean remains(World world) {
            if (world.getTick() >= until) return false;
            return switch (cause) {
                case OCCUPIED -> BlockMotion.occupied(world, at);
                case GLUED -> Bonds.group(world, at).length > 1;
                case SUPPORT -> Blocks.type(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at)) == block;
            };
        }

        String message() {
            String reason = switch (cause) {
                case OCCUPIED -> "Clear the occupied space";
                case GLUED -> "Remove glue";
                case SUPPORT -> "Check attached block";
            };
            return reason + " · " + BlockPos.toString(at);
        }
    }

    private static boolean hold(World world, Drill drill, long pos, Obstacle cause) {
        drill.hold = new Hold(pos, cause, Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)),
            world.getTick() + 2L * Math.max(1, world.getTps()));
        return false;
    }

    /** The stationary head still cuts a lone post. Never propagate through a protected or occupied tree. */
    static boolean cut(World world, long base, Drill drill) {
        if (drill.hold != null && drill.hold.remains(world)) return false;
        drill.hold = null;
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
                        && !Fluids.isWater(Fluids.fluid(world, x, y, z))) return false;
            var support = attached(world, p, wood, cutting);
            if (support != null) return hold(world, drill, support, Obstacle.SUPPORT);
            if (Bonds.group(world, p).length > 1) return hold(world, drill, p, Obstacle.GLUED);
            if (BlockMotion.occupied(world, p)) return hold(world, drill, p, Obstacle.OCCUPIED);
            long above = BlockPos.offset(p, Direction.UP);
            if (BlockMotion.occupied(world, above)) return hold(world, drill, above, Obstacle.OCCUPIED);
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

    /** A trunk can accept diagonal support from our tree without depending on it. */
    public static boolean rootedElsewhere(World world, long pos, BlockType type, LongPredicate cutting) {
        if (!trunk(type)) return false;
        int x = BlockPos.x(pos), z = BlockPos.z(pos);
        for (int y = BlockPos.y(pos) - 1; y >= 0; y--) {
            if (cutting.test(BlockPos.pack(x, y, z))) return false;
            var below = Blocks.type(world, x, y, z);
            if (below == null || below == BlockType.EMPTY || below.isUnknown()) return false;
            if (trunk(below) || roots(below)) continue;
            var faces = below.getSupporting(Blocks.rotation(world, x, y, z).index());
            return faces != null && BlockPhysicsUtil.doesMatchFaceType(new Vector3i(), "Full", BlockFace.UP, faces);
        }
        return false;
    }

    /** Refusing a whole crown must also prevent taking a supporting log out from under it. */
    @Nullable private static Long attached(World world, long p, BlockType wood, Set<Long> cutting) {
        for (var face : BlockFace.VALUES) {
            var d = face.getDirection();
            long next = BlockPos.offset(p, -d.x(), -d.y(), -d.z());
            if (cutting.contains(next)) continue;
            int x = BlockPos.x(next), y = BlockPos.y(next), z = BlockPos.z(next);
            var other = Blocks.type(world, x, y, z);
            if (other == null || other.isUnknown()) return next;
            if (other == BlockType.EMPTY || other.getId().startsWith("Plant_Leaves_")
                || Blocks.origin(world, x, y, z) == p) continue;
            if (BlockMotion.dependsOn(other, Blocks.rotation(world, x, y, z).index(), face, wood)
                    && !rootedElsewhere(world, next, other, cutting::contains)) return next;
        }
        return null;
    }
}
