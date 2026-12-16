package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;

/** The bearing remembers a pattern of occupied cells. The actual blocks always stay in the world. */
final class BearingLoad {
    static final BearingLoad EMPTY = new BearingLoad(List.of());
    static final int RADIUS = 8;
    static final int HEIGHT = 16;
    static final int MAX = 128;
    private static final String GLUE = "Kinetic_Adhesive_Block";
    private static final String LINEAR = "Kinetic_Linear_Chassis";
    private final List<Piece> pieces;
    private final boolean hasControl;

    // A nonzero group identifies pieces bonded together at attachment. It is local to this selection.
    private record Piece(int x, int y, int z, String block, int group) {
        long at(long pivot, int turn) {
            return switch (turn & 3) {
                case 1 -> BlockPos.offset(pivot, z, y, -x);
                case 2 -> BlockPos.offset(pivot, -x, y, -z);
                case 3 -> BlockPos.offset(pivot, -z, y, x);
                default -> BlockPos.offset(pivot, x, y, z);
            };
        }
    }

    private BearingLoad(List<Piece> pieces) {
        this.pieces = List.copyOf(pieces);
        hasControl = pieces.stream().anyMatch(p -> LinearMotion.CONTROL.equals(p.block));
    }

    boolean paused(World world, long pivot, int index) {
        if (!hasControl) return false;
        long[] cells = new long[pieces.size()];
        for (int i = 0; i < cells.length; i++) cells[i] = pieces.get(i).at(pivot, index);
        return LinearMotion.paused(world, cells);
    }

    int size() {
        return pieces.size();
    }

    String[] write() {
        return pieces.stream().map(p -> p.x + "," + p.y + "," + p.z + "," + p.block
            + (p.group == 0 ? "" : "," + p.group)).toArray(String[]::new);
    }

    /** Switching programs with a running deck treats its current cardinal pose as the closed door. */
    BearingLoad rebase(int turn) {
        if (turn == 0) {
            return this;
        }
        List<Piece> rotated = new ArrayList<>(size());
        for (Piece piece : pieces) {
            long offset = piece.at(0, turn);
            rotated.add(new Piece(BlockPos.x(offset), piece.y, BlockPos.z(offset), piece.block, piece.group));
        }
        return new BearingLoad(rotated);
    }

    /** Keep all offsets relative. Missing or malformed data must never select a new load. */
    static BearingLoad read(String[] data) {
        if (data == null || data.length < 1 || data.length > MAX) {
            return EMPTY;
        }
        List<Piece> pieces = new ArrayList<>(data.length);
        LongOpenHashSet seen = new LongOpenHashSet();
        for (String entry : data) {
            if (entry == null) {
                return EMPTY;
            }
            String[] values = entry.split(",", 5);
            if (values.length < 4 || values[3].isEmpty()) {
                return EMPTY;
            }
            try {
                int dx = Integer.parseInt(values[0]);
                int dy = Integer.parseInt(values[1]);
                int dz = Integer.parseInt(values[2]);
                int group = values.length == 5 ? Integer.parseInt(values[4]) : 0;
                if (group < 0 || group > MAX || !inside(dx, dy, dz) || !seen.add(BlockPos.pack(dx, dy, dz))) {
                    return EMPTY;
                }
                pieces.add(new Piece(dx, dy, dz, values[3], group));
            } catch (NumberFormatException bad) {
                return EMPTY;
            }
        }
        Piece first = pieces.getFirst();
        return first.x == 0 && first.z == 0 ? new BearingLoad(pieces) : EMPTY;
    }

    private static boolean inside(int dx, int dy, int dz) {
        return dy >= 1 && dy <= HEIGHT && dx >= -RADIUS && dx <= RADIUS && dz >= -RADIUS && dz <= RADIUS
            && dx * dx + dz * dz <= RADIUS * RADIUS;
    }

    /** Glue chooses the exact body above the spindle. Chassis can also pick up bonded branches. */
    @Nullable
    static BearingLoad attach(World world, long pivot, int height, boolean clock) {
        long root = BlockPos.offset(pivot, 0, height, 0);
        String center = block(world, root);
        if (height == 2 && !Bearings.CHASSIS.equals(center) && !GLUE.equals(center)) {
            // An explicit glue joint is also a hub. Never annex a loose ceiling block.
            if (center == null) return EMPTY;
            long[] hand = Bonds.group(world, root);
            if (hand.length == 0) return null;
            if (hand.length == 1) return EMPTY;
        }
        if (center == null) {
            return null;
        }
        ArrayDeque<Long> queue = new ArrayDeque<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        Long2IntOpenHashMap groups = new Long2IntOpenHashMap();
        int groupCount = 0;
        List<Piece> selected = new ArrayList<>();
        boolean[] radial = new boolean[HEIGHT + 1];
        for (int i = height; i <= (clock ? height : HEIGHT); i++) {
            radial[i] = Bearings.CHASSIS.equals(block(world, BlockPos.offset(pivot, 0, i, 0)));
        }
        queue.add(root);
        while (!queue.isEmpty()) {
            long pos = queue.removeFirst();
            if (!seen.add(pos)) {
                continue;
            }
            int dx = BlockPos.x(pos) - BlockPos.x(pivot);
            int dy = BlockPos.y(pos) - BlockPos.y(pivot);
            int dz = BlockPos.z(pos) - BlockPos.z(pivot);
            String name = block(world, pos);
            if (name == null || !inside(dx, dy, dz) || clock && dy != height || selected.size() >= MAX
                || Bearings.swinging(world, pos) || !available(world, pos)) {
                return null;
            }
            if (!groups.containsKey(pos)) {
                long[] members = Bonds.group(world, pos);
                if (members.length == 0 || members.length > MAX) {
                    return null;
                }
                if (members.length > 1) {
                    int group = ++groupCount;
                    for (long member : members) {
                        groups.put(member, group);
                        if (member != pos) {
                            queue.addLast(member);
                        }
                    }
                }
            }
            selected.add(new Piece(dx, dy, dz, name, groups.get(pos)));
            if (groups.containsKey(root)) {
                continue; // No incidental pickup of a touching frame, wall or neighbouring door.
            }
            Direction end = LINEAR.equals(name) ? face(world, pos) : null;
            if (end != null && (!clock || end.dy == 0)) {
                long tip = pos;
                for (int i = 0; i < RADIUS; i++) {
                    tip = BlockPos.offset(tip, end);
                    if (BlockPos.y(tip) <= BlockPos.y(pivot) || block(world, tip) == null) {
                        break;
                    }
                    queue.addLast(tip);
                }
            }
            for (Direction d : Direction.ALL) {
                if (clock && d.dy != 0 || dy + d.dy < 1) {
                    continue;
                }
                long next = BlockPos.offset(pos, d);
                if (seen.contains(next)) {
                    continue;
                }
                var type = Blocks.type(world, BlockPos.x(next), BlockPos.y(next), BlockPos.z(next));
                if (type == null) {
                    return null;
                }
                if (Blocks.isClear(type)) {
                    continue;
                }
                String adjacent = Blocks.withoutState(type).getId();
                if ("Kinetic_Sticker".equals(adjacent)) {
                    continue; // A dock stays fixed. Its live grip is checked again at every step.
                }
                boolean hub = Bearings.CHASSIS.equals(name);
                if (GLUE.equals(name) || GLUE.equals(adjacent)
                    || d.dy == 0 && (radial[dy] || hub)
                    || d.dy != 0 && hub && Bearings.CHASSIS.equals(adjacent)
                    || LINEAR.equals(adjacent) && (face(world, next) == d.opposite() || end != null && end.axis() == face(world, next).axis())) {
                    queue.addLast(next);
                }
            }
        }
        return new BearingLoad(selected);
    }

    @Nullable
    private static String block(World world, long pos) {
        var type = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (type != null && LinearMotion.CONTROL.equals(Blocks.withoutState(type).getId())) return LinearMotion.CONTROL;
        return type == null || Blocks.isClear(type) ? null : type.getId();
    }

    private static Direction face(World world, long pos) {
        var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return Direction.of(Blocks.rotate(rotation, 0, 1, 0));
    }

    /** A moving carriage still owns its solid source cells while scenery is in flight. */
    private static boolean available(World world, long pos) {
        return !GantryDisplays.sceneryMoving(world, pos) && !GantryDisplays.hidden(world, pos)
            && BlockMotion.movable(world, pos);
    }

    private static boolean docked(World world, long from) {
        for (Direction d : Direction.ALL) {
            long pos = BlockPos.offset(from, d);
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var type = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (type != null && "Kinetic_Sticker".equals(type.getId()) && face(world, pos) == d.opposite()) {
                var dock = LinearDrive.at(world, x, y, z);
                if (dock == null || dock.gripping()) {
                    return true;
                }
            }
        }
        return false;
    }

    enum Result { CLEAR, MOVED, BLOCKED, EDITED }

    /** A world-free plan, used for both the drive's preview and the final atomic block write. */
    final class Turn {
        private final long pivot;
        private final int step;
        private final long[] from = new long[size()];
        private final long[] to = new long[size()];
        private final int[] rotations = new int[size()];
        private final String[] ids = new String[size()];
        private final Map<Long, Long> moves = HashMap.newHashMap(size());
        private final LongOpenHashSet swept = new LongOpenHashSet();
        private boolean valid;
        private long nextCheck;

        Turn(World world, long pivot, int index, int step) {
            this.pivot = pivot;
            this.step = step;
            int px = BlockPos.x(pivot), py = BlockPos.y(pivot), pz = BlockPos.z(pivot);
            for (int i = 0; i < size(); i++) {
                Piece piece = pieces.get(i);
                long cell = piece.at(pivot, index);
                from[i] = cell;
                to[i] = piece.at(pivot, index + step);
                if (!inside(BlockPos.x(cell) - px, BlockPos.y(cell) - py, BlockPos.z(cell) - pz)
                    || !inside(BlockPos.x(to[i]) - px, BlockPos.y(to[i]) - py, BlockPos.z(to[i]) - pz)) {
                    return; // An offset crossed a signed packed-coordinate boundary.
                }
                var facing = Blocks.rotation(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
                if (facing == null) return;
                rotations[i] = facing.index();
                ids[i] = piece.block;
                moves.put(cell, to[i]);
                // A negative arc traverses the positive arc from its other end.
                long start = piece.at(0, step > 0 ? index : index + step);
                for (long offset : arc(BlockPos.x(start), BlockPos.z(start))) {
                    int dx = BlockPos.x(offset), dz = BlockPos.z(offset);
                    long at = BlockPos.offset(pivot, dx, piece.y, dz);
                    if (BlockPos.x(at) - px != dx || BlockPos.z(at) - pz != dz) {
                        return;
                    }
                    swept.add(at);
                }
            }
            valid = true;
        }

        boolean show(World world, long view, double turns) {
            return valid && DoorDisplays.show(world, view, from, ids, rotations, turns);
        }

        int direction() {
            return step;
        }

        long[] cells() {
            return from;
        }

        /** Check the entire connected component once per group, including formerly loose pieces. */
        private Result bindings(World world) {
            Long2IntOpenHashMap groups = new Long2IntOpenHashMap();
            int[] count = new int[MAX + 1];
            for (int i = 0; i < size(); i++) {
                int group = pieces.get(i).group;
                groups.put(from[i], group);
                count[group]++;
            }
            for (int i = 0; i < size(); i++) {
                int group = pieces.get(i).group;
                if (group != 0 && count[group] == 0) {
                    continue;
                }
                long[] members = Bonds.group(world, from[i]);
                if (members.length == 0) {
                    return Result.BLOCKED;
                }
                if (members.length != (group == 0 ? 1 : count[group]) || group != 0 && members.length == 1) {
                    return Result.EDITED;
                }
                for (long member : members) {
                    if (!moves.containsKey(member) || groups.get(member) != group) {
                        return Result.EDITED;
                    }
                }
                count[group] = 0;
            }
            return Result.CLEAR;
        }

        /** A full sweep before starting and before landing. Never remove a rider's floor. */
        private Result check(World world) {
            for (int i = 0; i < size(); i++) {
                long cell = from[i];
                long above = BlockPos.offset(cell, Direction.UP);
                if (docked(world, cell) || !available(world, cell)
                    || !moves.containsKey(above) && BlockMotion.occupied(world, above)
                    || cell != to[i] && Bearing.at(world, BlockPos.x(cell), BlockPos.y(cell) - 1, BlockPos.z(cell)) != null) {
                    return Result.BLOCKED;
                }
            }
            Result bonds = bindings(world);
            if (bonds != Result.CLEAR) {
                return bonds;
            }
            var networks = KineticNetworks.of(world);
            for (long cell : swept) {
                if (networks.isSwept(BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell))
                    || (moves.containsKey(cell) ? BlockMotion.occupied(world, cell) : !BlockMotion.clear(world, cell))) {
                    return Result.BLOCKED;
                }
            }
            return Result.CLEAR;
        }

        Result advance(World world, LongOpenHashSet touched, boolean commit) {
            return advance(world, touched, commit, null);
        }

        Result advance(World world, LongOpenHashSet touched, boolean commit, @Nullable Turn landed) {
            if (!valid) {
                return Result.BLOCKED;
            }
            for (int i = 0; i < size(); i++) {
                long cell = from[i];
                var section = Blocks.section(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
                if (section == null) {
                    return Result.BLOCKED;
                }
                if (!ids[i].equals(block(world, cell))
                    || rotations[i] != section.getRotationIndex(BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell))) {
                    return Result.EDITED;
                }
            }
            for (long cell : swept) {
                if (touched.contains(cell) && (landed == null || !landed.swept.contains(cell))) {
                    return Result.BLOCKED;
                }
            }
            // A large leaf can cross hundreds of cells. Bound the spatial queries during preview.
            if (commit || world.getTick() >= nextCheck) {
                Result ready = check(world);
                if (ready != Result.CLEAR) {
                    return ready;
                }
                nextCheck = world.getTick() + Math.max(1, world.getTps() / 5);
            }
            if (commit) {
                if (!BlockMotion.move(world, moves, step)) {
                    return Result.BLOCKED;
                }
                Bonds.relocate(world, from, to);
            }
            touched.addAll(swept);
            return commit ? Result.MOVED : Result.CLEAR;
        }
    }

    // Only finite local offsets are cached. No references to a world or a block survive a tick here.
    private static final Map<Long, long[]> SWEEPS = new ConcurrentHashMap<>();

    private static long[] arc(int x, int z) {
        return SWEEPS.computeIfAbsent(BlockPos.pack(x, 0, z), key -> sweep(x, z));
    }

    /** Test rotated unit footprints against nearby cells on all four separating axes. */
    private static long[] sweep(int x, int z) {
        LongOpenHashSet cells = new LongOpenHashSet();
        double reach = Math.hypot(x, z) + Math.sqrt(.5);
        int samples = (int) Math.ceil(32 * reach);
        double slice = (Math.PI / 2) / samples;
        // The furthest corner can travel at most this distance from each sampled midpoint.
        double margin = reach * slice / 2;
        for (int i = 0; i < samples; i++) {
            double angle = (i + .5) * slice;
            double c = Math.cos(angle), s = Math.sin(angle);
            double cx = x * c + z * s, cz = z * c - x * s;
            double extent = (1 + c + s) / 2 + margin;
            for (int u = (int) Math.ceil(cx - extent); u <= cx + extent; u++) {
                for (int v = (int) Math.ceil(cz - extent); v <= cz + extent; v++) {
                    double a = u - cx, b = v - cz;
                    if (Math.abs(a * c - b * s) <= extent && Math.abs(a * s + b * c) <= extent) {
                        cells.add(BlockPos.pack(u, 0, v));
                    }
                }
            }
        }
        return cells.toLongArray();
    }
}
