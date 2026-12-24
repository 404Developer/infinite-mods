package com.hytaleinfinite.api.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.function.LongFunction;
import javax.annotation.Nullable;

/** A tree above a cut plane. Never follow foliage into another tree, even under a shared canopy. */
public record NaturalTree(List<Long> wood, List<Long> foliage) {
    private static final int LIMIT = 8192;
    private static final int LEAF_REACH = 6;
    private static final String CLAY = "Soil_Clay_Red";
    private static final String AZURE = "Plant_Leaves_Azure";
    private static final String OAK_JOINT = "Wood_Oak_Trunk_Full";
    private static final String CRYSTAL_FOOT = "Wood_Crystal_Trunk_Full";

    public static boolean trunk(String id) {
        return id.startsWith("Wood_") && (id.endsWith("_Trunk") || id.endsWith("_Trunk_Full"));
    }

    private static boolean leaves(String id) {
        return id.startsWith("Plant_Leaves_") && !id.endsWith("_Floor");
    }

    /** Natural attachments can touch the trunk. They are never members of the cut list. */
    private static boolean natural(String id, int height, Timber timber) {
        if (id.isEmpty() || id.startsWith("Plant_") || id.startsWith("*Plant_")) return true;
        if (id.startsWith("Soil_") || height <= 1 && ground(id)) return true;
        if (id.startsWith("Rock_Crystal_")) return true;
        // Some species sprout from the side of a crag. A rock wall beside an ordinary tree
        // still stops the survey, as does any chest, furnishing or construction block.
        if (timber.rock(id) || timber.crystal() && id.startsWith("Rubble_Shale")) return true;
        if (id.startsWith("Wood_") && (id.endsWith("_Roots") || id.contains("_Branch_"))) return true;
        return id.equals("Deco_Nest") || id.equals("Deco_Fire") || id.equals("Deco_Spider_Cocoon")
            || id.equals("Deco_SpiderWeb") || id.equals("Deco_SpiderWeb_Full");
    }

    private static boolean ground(String id) {
        return id.startsWith("Soil_") || id.equals("Rock_Stone") || id.equals("Rock_Shale");
    }

    private record Timber(String stem, String full, String branch, String roots) {
        Timber(String kind) {
            this(kind + "_Trunk", kind + "_Trunk_Full", kind + "_Branch_", kind + "_Roots");
        }

        boolean matches(@Nullable String id) {
            if (id == null) return false;
            // A partially burned cedar has charred lower bark and a living crown.
            return stem.equals(id) || full.equals(id) || id.startsWith(branch) && !id.endsWith("_Deco")
                || stem.equals("Wood_Burnt_Trunk") && (id.equals("Wood_Cedar_Trunk") || id.equals("Wood_Cedar_Trunk_Full"));
        }

        boolean crystal() { return stem.equals("Wood_Crystal_Trunk"); }
        boolean burnt() { return stem.equals("Wood_Burnt_Trunk"); }
        boolean supports(String id) { return matches(id) || roots.equals(id); }
        boolean rock(String id) {
            return crystal() && id.equals("Rock_Shale") || stem.equals("Wood_Banyan_Trunk") && id.equals("Rock_Stone");
        }
    }

    /** A null reading is an unloaded or unsafe cell. No survey requests a chunk load. */
    @Nullable
    public static NaturalTree scan(long root, long controller, LongFunction<String> read) {
        return scan(root, controller, read, false);
    }

    private static int claySides(long root, LongFunction<String> read) {
        int sides = 0;
        for (var face : Direction.ALL) {
            if (face.dy == 0 && CLAY.equals(read.apply(BlockPos.offset(root, face)))) sides++;
        }
        return sides;
    }

    public static boolean clayCore(long root, LongFunction<String> read) {
        return OAK_JOINT.equals(read.apply(root)) && CLAY.equals(read.apply(BlockPos.offset(root, Direction.DOWN)))
            && claySides(root, read) >= 2;
    }

    /** Only a previously paid stroke with an exact match on the remaining wood may use a
     * continuation. A fresh cut always uses the three-argument method. */
    @Nullable
    public static NaturalTree scan(long root, long controller, LongFunction<String> read, boolean continuing) {
        String log = read.apply(root);
        if (log == null || !trunk(log)) return null;
        String kind = log.substring(0, log.lastIndexOf("_Trunk"));
        Timber timber = new Timber(kind);
        String below = read.apply(BlockPos.offset(root, Direction.DOWN));
        if (OAK_JOINT.equals(log) && below != null && (below.isEmpty() || ground(below))) {
            // Azure trees grow oak joints on red clay. One kind uses a hanging fork of ash,
            // the other interleaves the crown with a narrow upright clay core.
            int sides = claySides(root, read);
            if (sides > 0) {
                boolean core = CLAY.equals(below) && sides >= 2;
                var tree = new Survey(root, controller, timber, read, continuing).azure(core);
                // A rejected clay core must not fall through to the more permissive oak search.
                if (core || tree != null) return tree;
            }
        }
        if (below == null || !(ground(below) || below.equals(timber.stem) || below.equals(timber.full) || below.equals(timber.roots))) {
            return null;
        }

        return new Survey(root, controller, timber, read, continuing).plan(below);
    }

    /** All discovery passes share the same frontier and cut limit. */
    private static final class Survey {
        private final long root;
        private final long controller;
        private final Timber timber;
        private final LongFunction<String> read;
        private final boolean continuing;
        private final int floor;
        private final List<Long> wood = new ArrayList<>();
        private final List<Long> canopy = new ArrayList<>();
        private final HashMap<Long, Integer> distance = new HashMap<>();
        private final HashSet<Long> visited = new HashSet<>();
        private boolean broad, crag, giant, bare;

        Survey(long root, long controller, Timber timber, LongFunction<String> read, boolean continuing) {
            this.root = root;
            this.controller = controller;
            this.timber = timber;
            this.read = read;
            this.continuing = continuing;
            this.floor = BlockPos.y(root);
        }

        @Nullable
        NaturalTree plan(String below) {
            HashSet<Long> base = null;
            int feet = 1, buried = timber.supports(below) ? 1 : 0, rocks = 0;
            boolean crystalContact = false;
            wood.add(root);
            distance.put(root, 0);
            // Some wide oaks have a short, buried corner root touching the central trunk only
            // diagonally. Permit that single block, never a diagonal route into a second tree.
            for (int dx = -1; dx <= 1; dx += 2) {
                for (int dz = -1; dz <= 1; dz += 2) {
                    long corner = BlockPos.offset(root, dx, 0, dz);
                    if (corner != controller && timber.full.equals(read.apply(corner))
                            && timber.full.equals(read.apply(BlockPos.offset(corner, Direction.DOWN)))
                            && isolated(corner, controller, read)) {
                        wood.add(corner);
                        distance.put(corner, 0);
                    }
                }
            }
            for (int i = 0; i < wood.size(); i++) {
                long here = wood.get(i);
                for (Direction side : Direction.ALL) {
                    long next = BlockPos.offset(here, side);
                    if (BlockPos.y(next) < floor || next == controller || distance.containsKey(next)) continue;
                    String id = read.apply(next);
                    if (id == null) return null;
                    if (timber.matches(id)) {
                        if (trunk(id) && BlockPos.y(next) == floor) {
                            String support = read.apply(BlockPos.offset(next, Direction.DOWN));
                            if (support == null || !support.isEmpty() && !ground(support) && !timber.supports(support)
                                    && !(timber.burnt() && CRYSTAL_FOOT.equals(support))) return null;
                            feet++;
                            if (timber.supports(support)) buried++;
                            if (!continuing && !support.isEmpty() && (BlockPos.y(here) > floor || !trunk(read.apply(here)))) {
                                if (base == null) base = buttress(root, controller, timber, read);
                                if (!base.contains(next)) return null;
                            }
                        }
                        wood.add(next);
                        distance.put(next, 0);
                    } else if (leaves(id)) {
                        canopy.add(next);
                        distance.put(next, 1);
                    } else if (timber.rock(id)) {
                        rocks++;
                    } else if (timber.burnt() && CRYSTAL_FOOT.equals(id) && BlockPos.y(next) <= floor + 2) {
                        crystalContact = true;
                    } else if (!natural(id, BlockPos.y(next) - floor, timber)) {
                        return null;
                    }
                    if (distance.size() > LIMIT) return null;
                }
            }

            giant = timber.burnt() && feet >= 10 && buried >= 6;
            broad = feet >= 2 && buried >= 2;
            crag = rocks >= 2;
            bare = canopy.isEmpty();
            if (crystalContact && !giant && !continuing) return null;
            if (!collect() || (crystalContact || giant) && !crystalFeet()) return null;
            return finish();
        }

        /** Follow a face-connected fork only. Clay links never become drops or canopy seeds.
         * A saved, exact remaining-wood signature is required to resume a stripped crown. */
        @Nullable
        private NaturalTree azure(boolean core) {
            var fringe = new ArrayList<Long>();
            fringe.add(root);
            visited.add(root);
            int clay = 0, limbs = 0, roots = 0;
            for (int i = 0; i < fringe.size(); i++) {
                long here = fringe.get(i);
                boolean joint = CLAY.equals(read.apply(here));
                if (!joint) {
                    wood.add(here);
                    distance.put(here, 0);
                }
                for (var face : Direction.ALL) {
                    long next = BlockPos.offset(here, face);
                    if (next == controller || BlockPos.y(next) < floor || visited.contains(next)) continue;
                    String id = read.apply(next);
                    if (id == null) return null;
                    if (AZURE.equals(id)) {
                        if (!joint && distance.putIfAbsent(next, 1) == null) canopy.add(next);
                        continue;
                    }
                    if (CLAY.equals(id)) {
                        if (!core) continue;
                        if (++clay > 64) return null; // No path through a clay bank or hillside.
                    } else if (core && timber.full.equals(id)) {
                        if (BlockPos.y(next) == floor) {
                            String foot = read.apply(BlockPos.offset(next, Direction.DOWN));
                            if (foot == null || !foot.isEmpty() && !ground(foot)) return null;
                        }
                    } else if (core ? id.startsWith("Wood_Azure_Branch_") : id.equals("Wood_Ash_Branch_Long")) {
                        if (id.endsWith("_Deco")) return null;
                        limbs++;
                    } else {
                        if (id.equals("Wood_Azure_Roots")) roots++;
                        else if (!id.isEmpty() && !id.startsWith("Plant_") || leaves(id)) return null;
                        continue;
                    }
                    if (fringe.size() >= (core ? 256 : 32) || BlockPos.y(next) - floor > 16
                            || Math.abs(BlockPos.x(next) - BlockPos.x(root)) > 12
                            || Math.abs(BlockPos.z(next) - BlockPos.z(root)) > 12) return null;
                    visited.add(next);
                    fringe.add(next);
                }
            }
            if (!continuing && (limbs < 3 || canopy.size() < 2
                    || core && (clay < 8 || roots == 0 || wood.size() < 16))) return null;
            return finish();
        }

        @Nullable
        private NaturalTree finish() {
            // Grow outwards from all limbs, then remove leaves equally close or closer to a foreign tree.
            var contested = new HashSet<Long>();
            var rivals = new ArrayList<Long>();
            for (int i = 0; i < canopy.size(); i++) {
                long here = canopy.get(i);
                int level = distance.get(here);
                for (Direction side : Direction.ALL) {
                    long next = BlockPos.offset(here, side);
                    if (BlockPos.y(next) < floor || distance.containsKey(next)) continue;
                    String id = read.apply(next);
                    if (id == null || trunk(id) || id.contains("_Branch_")) {
                        if (contested.add(here)) rivals.add(here);
                    } else if (level < LEAF_REACH && leaves(id)) {
                        if (distance.size() == LIMIT) return null;
                        canopy.add(next);
                        distance.put(next, level + 1);
                    }
                }
            }
            int end = 0;
            for (int depth = 1; end < rivals.size(); depth++) {
                int start = end;
                end = rivals.size();
                for (int i = start; i < end; i++) {
                    for (Direction side : Direction.ALL) {
                        long next = BlockPos.offset(rivals.get(i), side);
                        if (distance.getOrDefault(next, 0) > depth && contested.add(next)) rivals.add(next);
                    }
                }
            }
            canopy.removeIf(contested::contains);
            return new NaturalTree(wood, canopy);
        }

        /** Check the whole face-connected limb before taking an edge into it. */
        private boolean collect() {
            int primary = wood.size();
            for (int i = 0; i < wood.size(); i++) {
                long here = wood.get(i);
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) < 2 || BlockPos.y(here) + dy < floor) continue;
                    if (!tryLimb(BlockPos.offset(here, dx, dy, dz), false, i < primary)) return false;
                }
            }

            // A few crowns leave one empty cell between a fork and a small tuft.
            // Look up one step only. A suspended tuft cannot lead to another search.
            if (bare && !continuing) return true;
            int attached = wood.size();
            for (int i = 0; i < attached; i++) {
                long here = wood.get(i);
                if (BlockPos.y(here) < floor + 2) continue;
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    long seed = BlockPos.offset(here, 2 * dx, 2, 2 * dz);
                    if (distance.containsKey(seed) || visited.contains(seed) || !timber.matches(read.apply(seed))) continue;
                    String gap = read.apply(BlockPos.offset(here, dx, 1, dz));
                    if (gap != null && (gap.isEmpty() || leaves(gap)) && !tryLimb(seed, true, false)) return false;
                }
            }
            return true;
        }

        private boolean tryLimb(long seed, boolean tuft, boolean primary) {
            if (seed == controller || distance.containsKey(seed) || visited.contains(seed) || !timber.matches(read.apply(seed))) return true;
            var limb = inspect(seed, tuft, primary);
            if (visited.size() > LIMIT) return false;
            if (limb == null) return true;
            for (long log : limb) {
                wood.add(log);
                distance.put(log, 0);
                for (Direction side : Direction.ALL) {
                    long p = BlockPos.offset(log, side);
                    String id = read.apply(p);
                    if (id != null && leaves(id) && distance.putIfAbsent(p, 1) == null) canopy.add(p);
                }
            }
            return distance.size() <= LIMIT;
        }

        @Nullable
        private List<Long> inspect(long seed, boolean tuft, boolean primary) {
            var limb = new ArrayList<Long>();
            var found = new HashSet<Long>();
            limb.add(seed);
            found.add(seed);
            visited.add(seed);
            int low = Integer.MAX_VALUE, high = 0, leaves = 0, rocks = 0, feet = 0;
            boolean capped = false, buried = false;
            for (int i = 0; i < limb.size(); i++) {
                long pos = limb.get(i);
                int height = BlockPos.y(pos) - floor;
                low = Math.min(low, height);
                high = Math.max(high, height);
                if (tuft && height < 4) return null;
                if (height == 0) feet++;
                if (height <= 4 && timber.full.equals(read.apply(pos))) capped = true;
                for (Direction side : Direction.ALL) {
                    long next = BlockPos.offset(pos, side);
                    if (found.contains(next) || next == controller) continue;
                    String id = read.apply(next);
                    if (id == null) return null;
                    if (BlockPos.y(next) < floor) {
                        if (timber.supports(id)) buried = true;
                        else if (!id.isEmpty() && !ground(id)) return null;
                    } else if (timber.matches(id)) {
                        if (limb.size() >= (tuft ? 12 : 256) || !visited.add(next)) return null;
                        found.add(next);
                        limb.add(next);
                    } else if (leaves(id)) {
                        leaves++;
                    } else if (tuft) {
                        if (!id.isEmpty()) return null;
                    } else if (timber.rock(id)) {
                        rocks++;
                    } else if (giant && CRYSTAL_FOOT.equals(id) && height <= 3) {
                        // Verified separately once all the charred limbs are known.
                    } else if (!natural(id, BlockPos.y(next) - floor, timber) || ground(id)) return null;
                }
            }

            if (tuft) return (leaves >= 3 || continuing) && isolatedTip(found) ? limb : null;
            if (low > (timber.crystal() ? 0 : 1)) return limb;
            // A rock-wrapped crystal crown can meet a small exposed root only at an edge.
            if (crag && timber.crystal() && bare && feet == 1 && buried && rocks >= 12) return limb;
            if (leaves != 0) return null;
            if (!primary && !crag || Math.abs(BlockPos.x(seed) - BlockPos.x(root)) > 12
                    || Math.abs(BlockPos.z(seed) - BlockPos.z(root)) > 12) return null;
            if (giant && high <= 8 && limb.size() <= 48 && feet <= 3) return limb;
            if (high > 4 || limb.size() > 12 || feet > 2) return null;
            if (continuing || crag && rocks >= 2) return limb;
            // Ordinary short, bark-capped side roots need a wide buried main trunk.
            // Neither a lone standing log nor a second independently rooted tree qualifies.
            if (!broad || low != 0 || limb.size() > 6 || !capped && !(buried && limb.size() == 1)) return null;
            if (buried && high > 0 && limb.stream().allMatch(p -> timber.full.equals(read.apply(p)))) return null;
            if (!buried && (high > 1 || !timber.full.equals(read.apply(seed)) || !interlocked(limb))) return null;
            return limb;
        }

        /** A loose block on soil needs more than one point of contact with this trunk. */
        private boolean interlocked(List<Long> limb) {
            long first = 0;
            boolean seen = false;
            for (long pos : limb) {
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    long p = BlockPos.offset(pos, dx, dy, dz);
                    if (distance.getOrDefault(p, -1) != 0) continue;
                    if (seen && first != p) return true;
                    seen = true;
                    first = p;
                }
            }
            return false;
        }

        /** Even an edge contact with a neighbouring stem rules out a loose tip. */
        private boolean isolatedTip(HashSet<Long> tip) {
            for (long pos : tip) {
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    long p = BlockPos.offset(pos, dx, dy, dz);
                    if (tip.contains(p)) continue;
                    String id = read.apply(p);
                    if (id == null || id.startsWith("Wood_")) return false;
                }
            }
            return true;
        }

        /** Giant burned roots occasionally terminate in a few exposed crystal blocks.
         * Verify a buried continuation and reject independent crystal stems and foliage. */
        private boolean crystalFeet() {
            int primary = wood.size();
            for (int i = 0; i < primary; i++) {
                long here = wood.get(i);
                if (BlockPos.y(here) > floor + 3) continue;
                for (Direction side : Direction.ALL) {
                    long seed = BlockPos.offset(here, side);
                    if (BlockPos.y(seed) < floor || distance.containsKey(seed) || !CRYSTAL_FOOT.equals(read.apply(seed))) continue;
                    var foot = new ArrayList<Long>();
                    boolean buried = false;
                    foot.add(seed);
                    for (int j = 0; j < foot.size(); j++) {
                        long pos = foot.get(j);
                        if (BlockPos.y(pos) > floor + 2) return false;
                        for (Direction dir : Direction.ALL) {
                            long next = BlockPos.offset(pos, dir);
                            if (distance.getOrDefault(next, -1) == 0 || next == controller || foot.contains(next)) continue;
                            String id = read.apply(next);
                            if (id == null) return false;
                            if (BlockPos.y(next) < floor) {
                                if (CRYSTAL_FOOT.equals(id)) buried = true;
                                else if (!ground(id) && !id.isEmpty()) return false;
                            } else if (CRYSTAL_FOOT.equals(id)) {
                                if (foot.size() == 4) return false;
                                foot.add(next);
                            } else if (!id.isEmpty()) return false;
                        }
                    }
                    if (!buried && !continuing || distance.size() + foot.size() > LIMIT) return false;
                    for (long p : foot) {
                        wood.add(p);
                        distance.put(p, 0);
                    }
                }
            }
            return true;
        }
    }

    /** Find low forks independently of which side of a wide trunk the collector visits first.
     * Evidence of a buried connection is useful, but the search never fells a buried block. */
    private static HashSet<Long> buttress(long root, long controller, Timber timber, LongFunction<String> read) {
        int x = BlockPos.x(root), y = BlockPos.y(root), z = BlockPos.z(root);
        var base = new HashSet<Long>();
        var queue = new ArrayList<Long>();
        base.add(root);
        queue.add(root);
        int buried = 0, feet = 1;
        var low = new HashSet<Long>();
        var forks = new HashSet<Long>();
        int rockFaces = 0, bark = 0;
        boolean straight = false;
        // The second pass rejects high bridges between upright trees. Only a boulder
        // wrapped in stems or a massive system of charred roots warrants a third pass.
        boolean crag = timber.crystal() || timber.stem.equals("Wood_Banyan_Trunk");
        for (int pass = 0; pass < (crag || timber.burnt() ? 3 : 2); pass++) {
            int height = pass == 0 ? 1 : pass == 2 && timber.burnt() ? 10 : 6;
            if (pass == 1) low.addAll(base);
            if (pass == 2) forks.addAll(feet >= 4 || feet >= 3 && buried >= 4 ? base : low);
            for (int i = 0; i < queue.size(); i++) {
                long here = queue.get(i);
                if (pass == 2 && BlockPos.y(here) >= y && timber.full.equals(read.apply(here))) bark++;
                if (pass == 2 && BlockPos.y(here) == y && trunk(read.apply(here))) {
                    int rise = 1;
                    while (rise <= 5 && timber.matches(read.apply(BlockPos.offset(here, 0, rise, 0)))) rise++;
                    if (rise > 5) straight = true;
                }
                for (Direction side : Direction.ALL) {
                    long next = BlockPos.offset(here, side);
                    if (next == controller || BlockPos.y(next) > y + height || BlockPos.y(next) < y - 2
                            || Math.abs(BlockPos.x(next) - x) > 16 || Math.abs(BlockPos.z(next) - z) > 16
                            || base.contains(next)) continue;
                    String id = read.apply(next);
                    if (pass == 2 && id != null && BlockPos.y(next) >= y && timber.rock(id)) rockFaces++;
                    if (id == null || !timber.supports(id)) continue;
                    if (pass < 2 && BlockPos.y(next) > y + 2 && (!trunk(id) || crossbeam(next, timber, read))) continue;
                    if (base.size() == LIMIT) return low;
                    if (BlockPos.y(next) < y) buried++;
                    if (BlockPos.y(next) == y && trunk(id)) feet++;
                    base.add(next);
                    queue.add(next);
                }
            }
        }
        // A row of timber bridging two separate upright trees is never enough. Higher
        // forks need a broad ground footprint or an established buried root system.
        if (crag || timber.burnt()) {
            boolean sprawling = crag ? rockFaces >= 12 && bark >= 8 : feet >= 10 && buried >= 30;
            return sprawling && !straight ? base : forks;
        }
        return feet >= 4 || feet >= 3 && buried >= 4 ? base : low;
    }

    /** An unsupported straight beam between standing trunks is not evidence of a common root. */
    private static boolean crossbeam(long pos, Timber timber, LongFunction<String> read) {
        if (timber.matches(read.apply(BlockPos.offset(pos, Direction.DOWN)))
                || timber.matches(read.apply(BlockPos.offset(pos, Direction.UP)))) return false;
        boolean ns = timber.matches(read.apply(BlockPos.offset(pos, Direction.NORTH)))
            || timber.matches(read.apply(BlockPos.offset(pos, Direction.SOUTH)));
        boolean ew = timber.matches(read.apply(BlockPos.offset(pos, Direction.EAST)))
            || timber.matches(read.apply(BlockPos.offset(pos, Direction.WEST)));
        return !ns || !ew;
    }

    private static boolean isolated(long corner, long controller, LongFunction<String> read) {
        for (Direction side : Direction.ALL) {
            if (side == Direction.DOWN) continue;
            long pos = BlockPos.offset(corner, side);
            if (pos == controller) continue;
            String id = read.apply(pos);
            if (id == null || !id.isEmpty() && !id.startsWith("Plant_")) return false;
        }
        return true;
    }
}
