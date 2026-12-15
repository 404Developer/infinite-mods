package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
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
    static final int HEIGHT = 4;
    static final int MAX = 96;
    private static final String GLUE = "Kinetic_Adhesive_Block";
    private static final String LINEAR = "Kinetic_Linear_Chassis";
    private final List<Piece> pieces;

    private record Piece(int x, int y, int z, String block) {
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
    }

    int size() {
        return pieces.size();
    }

    String[] write() {
        return pieces.stream().map(p -> p.x + "," + p.y + "," + p.z + "," + p.block).toArray(String[]::new);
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
            String[] values = entry.split(",", 4);
            if (values.length != 4 || values[3].isEmpty()) {
                return EMPTY;
            }
            try {
                int dx = Integer.parseInt(values[0]);
                int dy = Integer.parseInt(values[1]);
                int dz = Integer.parseInt(values[2]);
                if (!inside(dx, dy, dz) || !seen.add(BlockPos.pack(dx, dy, dz))) {
                    return EMPTY;
                }
                pieces.add(new Piece(dx, dy, dz, values[3]));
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

    /** A radial hub carries connected tiles in its plane. Adhesive can join decks above a mechanical hub. */
    @Nullable
    static BearingLoad attach(World world, long pivot, int height, boolean clock) {
        long root = BlockPos.offset(pivot, 0, height, 0);
        String center = block(world, root);
        if (height == 2 && !Bearings.CHASSIS.equals(center) && !GLUE.equals(center)) {
            return EMPTY; // An upper hand needs its own hub. Never pick up an unrelated ceiling.
        }
        if (center == null) {
            return null;
        }
        ArrayDeque<Long> queue = new ArrayDeque<>();
        LongOpenHashSet seen = new LongOpenHashSet();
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
            if (name == null || !inside(dx, dy, dz) || selected.size() >= MAX || !BlockMotion.movable(world, pos)) {
                return null;
            }
            selected.add(new Piece(dx, dy, dz, name));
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
        return type == null || Blocks.isClear(type) ? null : type.getId();
    }

    private static Direction face(World world, long pos) {
        var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return Direction.of(Blocks.rotate(rotation, 0, 1, 0));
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

    enum Result { MOVED, BLOCKED, EDITED }

    Result rotate(World world, long pivot, int turn, int step, LongOpenHashSet touched) {
        Map<Long, Long> moves = HashMap.newHashMap(pieces.size());
        LongOpenHashSet swept = new LongOpenHashSet();
        for (Piece piece : pieces) {
            long from = piece.at(pivot, turn);
            long to = piece.at(pivot, turn + step);
            if (touched.contains(from) || touched.contains(to)
                || Blocks.sectionRef(world, BlockPos.x(from), BlockPos.y(from), BlockPos.z(from)) == null) {
                return Result.BLOCKED;
            }
            if (!piece.block.equals(block(world, from))) {
                return Result.EDITED;
            }
            // Never carry a second bearing's deck away or remove the floor beneath a rider.
            if (docked(world, from) || from != to && (BlockMotion.occupied(world, BlockPos.offset(from, Direction.UP))
                || piece.y == 1 && Bearing.at(world, BlockPos.x(from), BlockPos.y(from) - 1, BlockPos.z(from)) != null)) {
                return Result.BLOCKED;
            }
            moves.put(from, to);
            // A negative arc traverses the positive arc from its other end.
            long start = step > 0 ? from : to;
            int x = BlockPos.x(start) - BlockPos.x(pivot);
            int z = BlockPos.z(start) - BlockPos.z(pivot);
            for (long offset : arc(x, z)) {
                swept.add(BlockPos.offset(pivot, BlockPos.x(offset), piece.y, BlockPos.z(offset)));
            }
        }
        var networks = KineticNetworks.of(world);
        for (long pos : swept) {
            if (touched.contains(pos) || networks.isSwept(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))
                || (moves.containsKey(pos) ? BlockMotion.occupied(world, pos) : !BlockMotion.clear(world, pos))) {
                return Result.BLOCKED;
            }
        }
        if (!BlockMotion.move(world, moves, step)) {
            return Result.BLOCKED;
        }
        touched.addAll(swept);
        return Result.MOVED;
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
